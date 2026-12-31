/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package com.wireguard.android.backend;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.system.OsConstants;
import android.util.Log;

import com.diegonmarcos.superapp.netwg.FirestackMeshEngine;
import com.diegonmarcos.superapp.netwg.MeshEngine;
import com.diegonmarcos.superapp.netwg.MeshEngineSelector;
import com.wireguard.android.backend.BackendException.Reason;
import com.wireguard.android.backend.Tunnel.State;
import com.wireguard.android.util.SharedLibraryLoader;
import com.wireguard.config.Config;
import com.wireguard.config.InetEndpoint;
import com.wireguard.config.InetNetwork;
import com.wireguard.config.Peer;
import com.wireguard.crypto.Key;
import com.wireguard.crypto.KeyFormatException;
import com.wireguard.util.NonNullForAll;

import java.net.InetAddress;
import java.util.List;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import androidx.annotation.Nullable;
import androidx.collection.ArraySet;

/**
 * Implementation of {@link Backend} that uses the wireguard-go userspace implementation to provide
 * WireGuard tunnels.
 */
@NonNullForAll
public final class GoBackend implements Backend {
    private static final int DNS_RESOLUTION_RETRIES = 10;
    private static final String TAG = "WireGuard/GoBackend";
    @Nullable private static AlwaysOnCallback alwaysOnCallback;
    private boolean switching;
    private static CompletableFuture<VpnService> vpnService = new CompletableFuture<>();
    private final Context context;
    @Nullable private Config currentConfig;
    @Nullable private Tunnel currentTunnel;
    private int currentTunnelHandle = -1;

    /**
     * Public constructor for GoBackend.
     *
     * @param context An Android {@link Context}
     */
    public GoBackend(final Context context) {
        // #1881 runtime engine switch. Default (no flag) loads libwg-go exactly as before;
        // firestack is used only when asked for AND present, else this stays on wg-go.
        final String chosen = MeshEngineSelector.choose(context.getFilesDir(), () -> {
            engine = FirestackMeshEngine.load();
            return engine != null;
        });
        if (!MeshEngineSelector.FIRESTACK.equals(chosen)) {
            engine = null;
            SharedLibraryLoader.loadSharedLibrary(context, "wg-go");
        }
        Log.i(TAG, "mesh engine: " + chosen);
        this.context = context;
    }

    /**
     * Set a {@link AlwaysOnCallback} to be invoked when {@link VpnService} is started by the
     * system's Always-On VPN mode.
     *
     * @param cb Callback to be invoked
     */
    public static void setAlwaysOnCallback(final AlwaysOnCallback cb) {
        alwaysOnCallback = cb;
    }

    /**
     * Cloud fleet addition (not upstream): exempt {@code socket} from the VPN exactly as
     * wireguard-go's own sockets are, through {@link android.net.VpnService#protect}. The engine's
     * TCP/443 relay (com.diegonmarcos.superapp.netwg.MeshRelay) needs it: its TLS socket must reach
     * the relay over the underlying network even when the tunnel's allowed IPs cover that address.
     * False when no VpnService is running (then there is no tunnel to escape).
     */
    public static boolean protectSocket(final java.net.Socket socket) {
        final VpnService service = vpnService.getNow(null);
        if (service == null) return false;
        try {
            return service.protect(socket);
        } catch (final RuntimeException e) {
            // A socket with no descriptor yet (never bound) cannot be marked.
            Log.w(TAG, "protectSocket: " + e);
            return false;
        }
    }

    public static boolean protectSocket(final java.net.DatagramSocket socket) {
        final VpnService service = vpnService.getNow(null);
        return service != null && service.protect(socket);
    }

    /** #2516 the local DNS: its loopback port, the addresses handed to apps, the fleet resolvers left untouched. */
    private static volatile int dnsPort;
    private static volatile List<String> dnsAddresses = Collections.emptyList();
    private static volatile String dnsDirect = "";

    /** Empty {@code addresses} = no local DNS. True when a running tunnel must be rebuilt to take it. */
    public static boolean setDnsRouter(final int port, final List<String> addresses, final String direct) {
        final boolean changed = port != dnsPort || !addresses.equals(dnsAddresses) || !direct.equals(dnsDirect);
        dnsPort = port;
        dnsAddresses = addresses;
        dnsDirect = direct;
        return changed;
    }

    /** #2516 Rebuild the running tunnel so it takes the current local DNS; no-op when down. */
    public void reapply() throws Exception {
        final Tunnel tunnel = currentTunnel;
        final Config config = currentConfig;
        if (tunnel == null) return;
        switching = true;
        try {
            setStateInternal(tunnel, null, State.DOWN);
        } finally {
            switching = false;
        }
        setStateInternal(tunnel, config, State.UP);
    }

    /** #1881: the firestack engine when selected, else null (the libwg-go JNI path below). */
    @Nullable private static volatile MeshEngine engine;

    private static int engineTurnOn(final String ifName, final int tunFd, final String settings) {
        final MeshEngine e = engine;
        return e == null ? wgTurnOn(ifName, tunFd, settings) : e.turnOn(ifName, tunFd, settings);
    }

    private static void engineTurnOff(final int handle) {
        final MeshEngine e = engine;
        if (e == null) wgTurnOff(handle); else e.turnOff(handle);
    }

    private static int engineSocketV4(final int handle) {
        final MeshEngine e = engine;
        return e == null ? wgGetSocketV4(handle) : e.socketV4(handle);
    }

    private static int engineSocketV6(final int handle) {
        final MeshEngine e = engine;
        return e == null ? wgGetSocketV6(handle) : e.socketV6(handle);
    }

    @Nullable private static String engineConfig(final int handle) {
        final MeshEngine e = engine;
        return e == null ? wgGetConfig(handle) : e.config(handle);
    }

    private static String engineVersion() {
        final MeshEngine e = engine;
        return e == null ? wgVersion() : e.version();
    }

    @Nullable private static native String wgGetConfig(int handle);

    private static native void wgDnsRouter(int port, String direct);

    private static native int wgGetSocketV4(int handle);

    private static native int wgGetSocketV6(int handle);

    private static native void wgTurnOff(int handle);

    private static native int wgTurnOn(String ifName, int tunFd, String settings);

    private static native String wgVersion();

    /**
     * Method to get the names of running tunnels.
     *
     * @return A set of string values denoting names of running tunnels.
     */
    @Override
    public Set<String> getRunningTunnelNames() {
        if (currentTunnel != null) {
            final Set<String> runningTunnels = new ArraySet<>();
            runningTunnels.add(currentTunnel.getName());
            return runningTunnels;
        }
        return Collections.emptySet();
    }

    /**
     * Get the associated {@link State} for a given {@link Tunnel}.
     *
     * @param tunnel The tunnel to examine the state of.
     * @return {@link State} associated with the given tunnel.
     */
    @Override
    public State getState(final Tunnel tunnel) {
        return currentTunnel == tunnel ? State.UP : State.DOWN;
    }

    /**
     * The engine's raw {@code wgGetConfig} text for {@code tunnel}, or "" when
     * it is not the running tunnel.
     *
     * Exists for NetBackendService: Statistics is not parcelable, and inventing
     * an AIDL type for it would mean keeping a parcelable in step with a class
     * we re-sync from upstream WireGuard. Shipping the raw text and parsing it
     * on the far side with {@link Statistics#parse} avoids that entirely.
     *
     * Not an @Override - Backend does not declare it.
     */
    public String getStatisticsRaw(final Tunnel tunnel) {
        if (tunnel != currentTunnel || currentTunnelHandle == -1)
            return "";
        final String config = engineConfig(currentTunnelHandle);
        return config == null ? "" : config;
    }

    /**
     * Get the associated {@link Statistics} for a given {@link Tunnel}.
     *
     * @param tunnel The tunnel to retrieve statistics for.
     * @return {@link Statistics} associated with the given tunnel.
     */
    @Override
    public Statistics getStatistics(final Tunnel tunnel) {
        if (tunnel != currentTunnel || currentTunnelHandle == -1)
            return Statistics.parse(null);
        // Parsing lives in Statistics so the AIDL client, which cannot see
        // this class, reads the same text with the same code.
        return Statistics.parse(engineConfig(currentTunnelHandle));
    }

    /**
     * Get the version of the underlying wireguard-go library.
     *
     * @return {@link String} value of the version of the wireguard-go library.
     */
    @Override
    public String getVersion() {
        return engineVersion();
    }

    /**
     * Determines if the service is running in always-on VPN mode.
     * @return {@link boolean} whether the service is running in always-on VPN mode.
     */
    @Override
    public boolean isAlwaysOn() throws ExecutionException, InterruptedException, TimeoutException {
        return vpnService.get(0, TimeUnit.NANOSECONDS).isAlwaysOn();
    }

    /**
     * Determines if the service is running in always-on VPN lockdown mode.
     * @return {@link boolean} whether the service is running in always-on VPN lockdown mode.
     */
    @Override
    public boolean isLockdownEnabled() throws ExecutionException, InterruptedException, TimeoutException {
        return vpnService.get(0, TimeUnit.NANOSECONDS).isLockdownEnabled();
    }

    /**
     * Change the state of a given {@link Tunnel}, optionally applying a given {@link Config}.
     *
     * @param tunnel The tunnel to control the state of.
     * @param state  The new state for this tunnel. Must be {@code UP}, {@code DOWN}, or
     *               {@code TOGGLE}.
     * @param config The configuration for this tunnel, may be null if state is {@code DOWN}.
     * @return {@link State} of the tunnel after state changes are applied.
     * @throws Exception Exception raised while changing tunnel state.
     */
    @Override
    public State setState(final Tunnel tunnel, State state, @Nullable final Config config) throws Exception {
        final State originalState = getState(tunnel);

        if (state == State.TOGGLE)
            state = originalState == State.UP ? State.DOWN : State.UP;
        if (state == originalState && tunnel == currentTunnel && config == currentConfig)
            return originalState;
        if (state == State.UP) {
            final Config originalConfig = currentConfig;
            final Tunnel originalTunnel = currentTunnel;
            if (currentTunnel != null) {
                // #751 A SWITCH KEEPS THE SERVICE. Stopping it here races the
                // establish() that follows: once the old interface is gone the
                // system unbinds, the stop goes through, and the late onDestroy()
                // tears down the tunnel just raised. The engine now switches on
                // every mesh connect and disconnect (mesh <-> its DNS-only tunnel).
                switching = true;
                try {
                    setStateInternal(currentTunnel, null, State.DOWN);
                } finally {
                    switching = false;
                }
            }
            try {
                setStateInternal(tunnel, config, state);
            } catch (final Exception e) {
                if (originalTunnel != null)
                    setStateInternal(originalTunnel, originalConfig, State.UP);
                throw e;
            }
        } else if (state == State.DOWN && tunnel == currentTunnel) {
            setStateInternal(tunnel, null, State.DOWN);
        }
        return getState(tunnel);
    }

    private void setStateInternal(final Tunnel tunnel, @Nullable final Config config, final State state)
            throws Exception {
        Log.i(TAG, "Bringing tunnel " + tunnel.getName() + ' ' + state);

        if (state == State.UP) {
            if (config == null)
                throw new BackendException(Reason.TUNNEL_MISSING_CONFIG);

            if (VpnService.prepare(context) != null)
                throw new BackendException(Reason.VPN_NOT_AUTHORIZED);

            final VpnService service;
            if (!vpnService.isDone()) {
                Log.d(TAG, "Requesting to start VpnService");
                context.startService(new Intent(context, VpnService.class));
            }

            try {
                service = vpnService.get(2, TimeUnit.SECONDS);
            } catch (final TimeoutException e) {
                final Exception be = new BackendException(Reason.UNABLE_TO_START_VPN);
                be.initCause(e);
                throw be;
            }
            service.setOwner(this);

            if (currentTunnelHandle != -1) {
                Log.w(TAG, "Tunnel already up");
                return;
            }


            dnsRetry: for (int i = 0; i < DNS_RESOLUTION_RETRIES; ++i) {
                // Pre-resolve IPs so they're cached when building the userspace string
                for (final Peer peer : config.getPeers()) {
                    final InetEndpoint ep = peer.getEndpoint().orElse(null);
                    if (ep == null)
                        continue;
                    if (ep.getResolved().orElse(null) == null) {
                        if (i < DNS_RESOLUTION_RETRIES - 1) {
                            Log.w(TAG, "DNS host \"" + ep.getHost() + "\" failed to resolve; trying again");
                            Thread.sleep(1000);
                            continue dnsRetry;
                        } else
                            throw new BackendException(Reason.DNS_RESOLUTION_FAILURE, ep.getHost());
                    }
                }
                break;
            }

            // Build config
            final String goConfig = config.toWgUserspaceString();

            // Create the vpn tunnel with android API
            final VpnService.Builder builder = service.getBuilder();
            builder.setSession(tunnel.getName());

            for (final String excludedApplication : config.getInterface().getExcludedApplications())
                builder.addDisallowedApplication(excludedApplication);

            for (final String includedApplication : config.getInterface().getIncludedApplications())
                builder.addAllowedApplication(includedApplication);

            for (final InetNetwork addr : config.getInterface().getAddresses())
                builder.addAddress(addr.getAddress(), addr.getMask());

            // #2516 the local DNS replaces the profile's servers: apps are handed it and nothing else.
            boolean ipv6 = false;
            for (final InetNetwork addr : config.getInterface().getAddresses())
                ipv6 |= addr.getAddress() instanceof java.net.Inet6Address;
            final boolean routed = engine == null && !dnsAddresses.isEmpty();
            if (routed) {
                for (final String address : dnsAddresses) {
                    final boolean six = address.indexOf(':') >= 0;
                    if (six && !ipv6) continue;
                    builder.addDnsServer(address);
                    builder.addRoute(address, six ? 128 : 32);
                }
            } else {
                for (final InetAddress addr : config.getInterface().getDnsServers())
                    builder.addDnsServer(addr.getHostAddress());
            }
            if (engine == null)
                wgDnsRouter(routed ? dnsPort : 0, dnsDirect);

            for (final String dnsSearchDomain : config.getInterface().getDnsSearchDomains())
                builder.addSearchDomain(dnsSearchDomain);

            boolean sawDefaultRoute = false;
            for (final Peer peer : config.getPeers()) {
                for (final InetNetwork addr : peer.getAllowedIps()) {
                    if (addr.getMask() == 0)
                        sawDefaultRoute = true;
                    builder.addRoute(addr.getAddress(), addr.getMask());
                }
            }

            // "Kill-switch" semantics
            if (!(sawDefaultRoute && config.getPeers().size() == 1)) {
                builder.allowFamily(OsConstants.AF_INET);
                builder.allowFamily(OsConstants.AF_INET6);
            }

            builder.setMtu(config.getInterface().getMtu().orElse(1280));

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                builder.setMetered(false);
            service.setUnderlyingNetworks(null);

            builder.setBlocking(true);
            try (final ParcelFileDescriptor tun = builder.establish()) {
                if (tun == null)
                    throw new BackendException(Reason.TUN_CREATION_ERROR);
                Log.d(TAG, "Go backend " + engineVersion());
                currentTunnelHandle = engineTurnOn(tunnel.getName(), tun.detachFd(), goConfig);
            }
            if (currentTunnelHandle < 0)
                throw new BackendException(Reason.GO_ACTIVATION_ERROR_CODE, currentTunnelHandle);

            currentTunnel = tunnel;
            currentConfig = config;

            service.protect(engineSocketV4(currentTunnelHandle));
            service.protect(engineSocketV6(currentTunnelHandle));
        } else {
            if (currentTunnelHandle == -1) {
                Log.w(TAG, "Tunnel already down");
                return;
            }
            int handleToClose = currentTunnelHandle;
            currentTunnel = null;
            currentTunnelHandle = -1;
            currentConfig = null;
            engineTurnOff(handleToClose);
            if (!switching) try {
                vpnService.get(0, TimeUnit.NANOSECONDS).stopSelf();
            } catch (final TimeoutException ignored) { }
        }

        tunnel.onStateChange(state);
    }

    /**
     * Callback for {@link GoBackend} that is invoked when {@link VpnService} is started by the
     * system's Always-On VPN mode.
     */
    public interface AlwaysOnCallback {
        void alwaysOnTriggered();
    }

    /**
     * {@link android.net.VpnService} implementation for {@link GoBackend}
     */
    public static class VpnService extends android.net.VpnService {
        @Nullable private GoBackend owner;

        public Builder getBuilder() {
            return new Builder();
        }

        @Override
        public void onCreate() {
            vpnService.complete(this);
            super.onCreate();
        }

        @Override
        public void onDestroy() {
            if (owner != null) {
                final Tunnel tunnel = owner.currentTunnel;
                if (tunnel != null) {
                    if (owner.currentTunnelHandle != -1)
                        engineTurnOff(owner.currentTunnelHandle);
                    owner.currentTunnel = null;
                    owner.currentTunnelHandle = -1;
                    owner.currentConfig = null;
                    tunnel.onStateChange(State.DOWN);
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                vpnService = vpnService.newIncompleteFuture();
            else
                vpnService = new CompletableFuture<>();
            super.onDestroy();
        }

        @Override
        public int onStartCommand(@Nullable final Intent intent, final int flags, final int startId) {
            vpnService.complete(this);
            if (intent == null || intent.getComponent() == null || !intent.getComponent().getPackageName().equals(getPackageName())) {
                Log.d(TAG, "Service started by Always-on VPN feature");
                if (alwaysOnCallback != null)
                    alwaysOnCallback.alwaysOnTriggered();
            }
            return super.onStartCommand(intent, flags, startId);
        }

        public void setOwner(final GoBackend owner) {
            this.owner = owner;
        }
    }
}
