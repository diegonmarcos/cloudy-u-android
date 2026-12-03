package io.element.android.features.preferences.impl.cloud;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * #2030 the measuring half of this app's own section of Configs &gt; Cache &amp; Data (libs:ui-nav-bars FleetCacheDetails). Plain
 * Java with no Android type, so test/test-cache-details-2030.sh compiles and runs it with javac on the runner. One {@link Entry}
 * per first-level child of each root, a folder summed over its whole tree; a symbolic link is never followed (a Linux root holds
 * links to /proc, /storage and itself) and counts as nothing; a root that does not exist yields no entry. Real values only.
 */
public final class CacheDetailScan {
    private CacheDetailScan() {}

    /** One line of the section: [name], [bytes] in [files] files, [newest] modification time (0 = none). */
    public static final class Entry {
        public final String name;
        public final long bytes;
        public final long files;
        public final long newest;

        public Entry(String name, long bytes, long files, long newest) {
            this.name = name;
            this.bytes = bytes;
            this.files = files;
            this.newest = newest;
        }
    }

    /** One root of the section: the folder and the label its lines start with. */
    public static final class Root {
        public final String label;
        public final File dir;

        public Root(String label, File dir) {
            this.label = label;
            this.dir = dir;
        }
    }

    /** Every first-level child of every root as one entry, largest first. Stops early (keeping what it read) once [cancelled]. */
    public static List<Entry> scan(List<Root> roots, BooleanSupplier cancelled) {
        List<Entry> out = new ArrayList<>();
        for (Root r : roots) {
            File[] kids = r.dir.listFiles();
            if (kids == null) continue;
            for (File k : kids) {
                if (cancelled.getAsBoolean()) return sorted(out);
                if (isLink(k)) continue;
                long[] t = tree(k, cancelled);
                out.add(new Entry(r.label + " · " + k.getName(), t[0], t[1], t[2]));
            }
        }
        return sorted(out);
    }

    /** One entry per root itself, the whole folder summed, largest first; a root that does not exist gives none. */
    public static List<Entry> folders(List<Root> roots, BooleanSupplier cancelled) {
        List<Entry> out = new ArrayList<>();
        for (Root r : roots) {
            if (cancelled.getAsBoolean()) return sorted(out);
            if (!r.dir.exists()) continue;
            long[] t = tree(r.dir, cancelled);
            out.add(new Entry(r.label, t[0], t[1], t[2]));
        }
        return sorted(out);
    }

    /** [bytes, files, newest] of [f]: a file itself, or every regular file under a folder; links are not followed. */
    public static long[] tree(File f, BooleanSupplier cancelled) {
        long bytes = 0, files = 0, newest = 0;
        ArrayDeque<File> todo = new ArrayDeque<>();
        todo.push(f);
        while (!todo.isEmpty()) {
            if (cancelled.getAsBoolean()) break;
            File x = todo.pop();
            if (x != f && isLink(x)) continue;
            if (x.isDirectory()) {
                File[] kids = x.listFiles();
                if (kids != null) for (File k : kids) todo.push(k);
            } else if (x.isFile()) {
                bytes += x.length();
                files++;
                newest = Math.max(newest, x.lastModified());
            }
        }
        return new long[] {bytes, files, newest};
    }

    /** Sum of [entries]: [bytes, files, newest]. */
    public static long[] total(List<Entry> entries) {
        long bytes = 0, files = 0, newest = 0;
        for (Entry e : entries) {
            bytes += e.bytes;
            files += e.files;
            newest = Math.max(newest, e.newest);
        }
        return new long[] {bytes, files, newest};
    }

    static boolean isLink(File f) {
        try {
            File parent = f.getParentFile();
            if (parent == null) return false;
            File inCanonicalParent = new File(parent.getCanonicalFile(), f.getName());
            return !inCanonicalParent.getCanonicalFile().equals(inCanonicalParent.getAbsoluteFile());
        } catch (IOException e) {
            return true;
        }
    }

    private static List<Entry> sorted(List<Entry> out) {
        Collections.sort(out, (a, b) -> Long.compare(b.bytes, a.bytes));
        return out;
    }
}
