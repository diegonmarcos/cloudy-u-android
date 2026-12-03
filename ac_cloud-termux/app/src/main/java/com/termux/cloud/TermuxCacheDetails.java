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
 * #2030 Cloud Terminal (Termux)'s own sections of Configs &gt; Cache &amp; Data (libs:ui-nav-bars FleetCacheDetails), measured by CacheDetailScan
 * (test/test-cache-details-2030.sh). Linux environment: the Termux prefix and home, one line per
 * first-level folder. Cloud Linux root: the unpacked root of cloud-lib-rootfs-termux and its staged files. The root lives inside
 * the prefix (usr/var/lib/cloud-rootfs), so the two sections overlap there; each section's total is its own.
 * Read only when the page measures; nothing here deletes anything.
 */
public final class TermuxCacheDetails {
    private TermuxCacheDetails() {}

    public static final String LINUX = "linux";
    public static final String ROOTFS = "cloud-rootfs";

    public static void register(Context ctx) {
        Context app = ctx.getApplicationContext();
        final File files = new File(TermuxConstants.TERMUX_FILES_DIR_PATH);
        final File stage = new File(TermuxConstants.TERMUX_PREFIX_DIR_PATH, "var/lib/" + com.termux.BuildConfig.CLOUD_ROOTFS_ASSET_DIR);
        FleetCacheDetails.INSTANCE.register(new FleetCacheDetail(LINUX, app.getString(R.string.cloud_cache_detail_linux_title),
            app.getString(R.string.cloud_cache_detail_linux_note), cancelled -> linux(files, cancelled)));
        FleetCacheDetails.INSTANCE.register(new FleetCacheDetail(ROOTFS, app.getString(R.string.cloud_cache_detail_rootfs_title),
            app.getString(R.string.cloud_cache_detail_rootfs_note), cancelled -> rootfs(stage, cancelled)));
    }

    /** The Termux prefix (files/usr) and home (files/home), one line per first-level folder or file of each. */
    public static CacheReading linux(File files, Function0<Boolean> cancelled) {
        return reading(CacheDetailScan.scan(Arrays.asList(
            new CacheDetailScan.Root("usr", new File(files, "usr")),
            new CacheDetailScan.Root("home", new File(files, "home"))), cancelled::invoke));
    }

    /**
     * The cloud Linux root staged by CloudRootfs (files/usr/var/lib/cloud-rootfs): one line per first-level folder of the unpacked
     * root, plus the staged tarball, proot and the login script, each as one line.
     */
    public static CacheReading rootfs(File stage, Function0<Boolean> cancelled) {
        List<CacheDetailScan.Entry> e = new ArrayList<>(CacheDetailScan.scan(Arrays.asList(
            new CacheDetailScan.Root("rootfs", new File(stage, "rootfs"))), cancelled::invoke));
        e.addAll(CacheDetailScan.folders(Arrays.asList(
            new CacheDetailScan.Root("rootfs.tar.zst", new File(stage, "rootfs.tar.zst")),
            new CacheDetailScan.Root("proot", new File(stage, "proot")),
            new CacheDetailScan.Root("enter.sh", new File(stage, "enter.sh"))), cancelled::invoke));
        e.sort((a, b) -> Long.compare(b.bytes, a.bytes));
        return reading(e);
    }

    static CacheReading reading(List<CacheDetailScan.Entry> entries) {
        long[] t = CacheDetailScan.total(entries);
        List<CacheChild> kids = new ArrayList<>();
        for (CacheDetailScan.Entry e : entries) kids.add(new CacheChild(e.name, e.bytes, e.files, e.newest));
        return new CacheReading(t[0], t[1], t[2], kids);
    }
}
