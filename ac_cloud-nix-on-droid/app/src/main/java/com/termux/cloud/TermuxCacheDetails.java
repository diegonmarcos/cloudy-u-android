package com.termux.cloud;

import android.content.Context;

import com.diegonmarcos.superapp.fleetconfigs.CacheChild;
import com.diegonmarcos.superapp.fleetconfigs.CacheReading;
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail;
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails;
import com.termux.R;
import com.termux.shared.termux.TermuxConstants;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import kotlin.jvm.functions.Function0;

/**
 * #2030 Cloud Terminal (Nix-on-Droid)'s own sections of Configs &gt; Cache &amp; Data (libs:ui-nav-bars FleetCacheDetails), measured by CacheDetailScan
 * (test/test-cache-details-2030.sh). Linux environment: the proot root and home, one line per
 * first-level folder. Nix store: one line per store path. The store lies inside the root (usr/nix/store), so the two sections overlap
 * there; each section's total is its own.
 * Read only when the page measures; nothing here deletes anything.
 */
public final class TermuxCacheDetails {
    private TermuxCacheDetails() {}

    public static final String LINUX = "linux";
    public static final String NIX_STORE = "nix-store";

    public static void register(Context ctx) {
        Context app = ctx.getApplicationContext();
        final File files = new File(TermuxConstants.TERMUX_FILES_DIR_PATH);
        FleetCacheDetails.INSTANCE.register(new FleetCacheDetail(LINUX, app.getString(R.string.cloud_cache_detail_linux_title),
            app.getString(R.string.cloud_cache_detail_linux_note), cancelled -> linux(files, cancelled)));
        FleetCacheDetails.INSTANCE.register(new FleetCacheDetail(NIX_STORE, app.getString(R.string.cloud_cache_detail_nix_store_title),
            app.getString(R.string.cloud_cache_detail_nix_store_note), cancelled -> nixStore(files, cancelled)));
    }

    /** The Nix-on-Droid root (files/usr) and home (files/home), one line per first-level folder or file of each. */
    public static CacheReading linux(File files, Function0<Boolean> cancelled) {
        return reading(CacheDetailScan.scan(Arrays.asList(
            new CacheDetailScan.Root("usr", new File(files, "usr")),
            new CacheDetailScan.Root("home", new File(files, "home"))), cancelled::invoke));
    }

    /** The Nix store (files/usr/nix/store): one line per store path, largest first. */
    public static CacheReading nixStore(File files, Function0<Boolean> cancelled) {
        return reading(CacheDetailScan.scan(Arrays.asList(
            new CacheDetailScan.Root("nix/store", new File(files, "usr/nix/store"))), cancelled::invoke));
    }

    static CacheReading reading(List<CacheDetailScan.Entry> entries) {
        long[] t = CacheDetailScan.total(entries);
        List<CacheChild> kids = new ArrayList<>();
        for (CacheDetailScan.Entry e : entries) kids.add(new CacheChild(e.name, e.bytes, e.files, e.newest));
        return new CacheReading(t[0], t[1], t[2], kids);
    }
}
