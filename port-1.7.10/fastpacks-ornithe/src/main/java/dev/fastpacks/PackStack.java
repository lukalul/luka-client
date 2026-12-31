package dev.fastpacks;

import dev.fastpacks.pack.SafeZips;
import dev.fastpacks.pack.WrappedZips;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** What a list of chosen packs shows for every file, without reading the files: enough to tell which ones differ from another list. */
final class PackStack {
    /** A pack file as it was when the game read it. */
    static final class Pack {
        final File file;
        final long stamp;

        Pack(File file) {
            this.file = file;
            this.stamp = stamp(file);
        }

        private static long stamp(File file) {
            return file.lastModified() * 31 + (file.isFile() ? file.length() : 0);
        }

        /** Another file has taken its place on the disk since. */
        boolean changed() {
            return stamp != stamp(file);
        }

        String key() {
            return file.getPath() + '|' + stamp;
        }
    }

    private static final int KEPT = 12;
    /** The lists of files of the packs last looked at. */
    private static final Map<String, Map<String, Long>> KNOWN = new LinkedHashMap<String, Map<String, Long>>(16, 0.75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Map<String, Long>> eldest) {
            return size() > KEPT;
        }
    };

    final List<Pack> packs;

    /** @param packs weakest first */
    PackStack(List<Pack> packs) {
        this.packs = new ArrayList<Pack>(packs);
    }

    /** A number for every file in the packs that changes when another picture, text or sound is to be seen or heard. */
    Map<String, Long> looks() throws IOException {
        Map<String, Long> files = new HashMap<String, Long>(), beside = new HashMap<String, Long>();
        for (Pack pack : packs) {
            Map<String, Long> own = files(pack);
            for (Map.Entry<String, Long> e : own.entrySet()) {
                String name = e.getKey();
                if (name.endsWith(".mcmeta")) continue;
                Long under = merged(name) ? files.get(name) : null;
                files.put(name, under == null ? e.getValue() : under * 31 + e.getValue());
                beside.remove(name);
            }
            // how a picture moves may also be said by a pack above the one with the picture
            for (Map.Entry<String, Long> e : own.entrySet()) if (e.getKey().endsWith(".mcmeta")) beside.put(e.getKey().substring(0, e.getKey().length() - 7), e.getValue());
        }
        for (Map.Entry<String, Long> e : beside.entrySet()) {
            Long picture = files.get(e.getKey());
            files.put(e.getKey(), (picture == null ? 0 : picture) * 31 + e.getValue());
        }
        return files;
    }

    /** The game reads these from all packs together. */
    private static boolean merged(String name) {
        return name.endsWith("/sounds.json") || name.contains("/lang/") || name.contains("/blockstates/");
    }

    private static Map<String, Long> files(Pack pack) throws IOException {
        synchronized (KNOWN) {
            Map<String, Long> known = KNOWN.get(pack.key());
            if (known != null) return known;
        }
        if (!pack.file.exists()) throw new FileNotFoundException(pack.file.getName());
        Map<String, Long> out = new HashMap<String, Long>();
        if (pack.file.isDirectory()) folder(new File(pack.file, "assets"), "assets/", out);
        else zip(pack.file, out);
        // the files the game has read were others: all of them count as changed
        if (pack.changed()) {
            for (Map.Entry<String, Long> e : out.entrySet()) e.setValue(~e.getValue());
            return out;
        }
        synchronized (KNOWN) { KNOWN.put(pack.key(), out); }
        return out;
    }

    private static void zip(File file, Map<String, Long> out) throws IOException {
        ZipFile zip = SafeZips.open(file);
        try {
            String root = WrappedZips.findRoot(zip.entries());
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry one = e.nextElement();
                if (!one.isDirectory() && one.getName().startsWith(root)) out.put(one.getName().substring(root.length()), one.getCrc() << 24 ^ one.getSize());
            }
        } finally {
            zip.close();
        }
    }

    private static void folder(File folder, String name, Map<String, Long> out) {
        File[] all = folder.listFiles();
        if (all != null) for (File f : all) {
            // the names of files on the disk are not told apart by large and small letters
            String own = name + f.getName().toLowerCase(Locale.ROOT);
            if (f.isDirectory()) folder(f, own + "/", out);
            else out.put(own, (f.lastModified() * 31 + f.length()) * 31 + f.getPath().hashCode());
        }
    }
}
