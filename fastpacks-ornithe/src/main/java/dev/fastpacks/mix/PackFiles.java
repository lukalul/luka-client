package dev.fastpacks.mix;

import dev.fastpacks.pack.SafeZips;
import dev.fastpacks.pack.WrappedZips;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * An open pack, zip or folder, read by paths relative to {@code assets/minecraft/}. Reads are bounded: the sizes a zip
 * claims are never trusted, so a file that unpacks to far more than it says ends in an IOException, not in a full memory.
 */
final class PackFiles implements Closeable {
    static final int MAX_PICTURE = 48 << 20, MAX_TEXT = 1 << 20, MAX_OTHER = 64 << 20;
    private static final int MAX_NAMES = 200000, MAX_DEPTH = 16;
    static final String ASSETS = "assets/minecraft/";

    /** One file inside a pack: where it is and a cheap number that changes when its contents do. */
    static final class Entry {
        final String path;
        final long key;

        Entry(String path, long key) {
            this.path = path;
            this.key = key;
        }
    }

    private final ZipFile zip;
    /** Folder packs: the folder {@code assets/minecraft}, null when there is none. */
    private final File folder;
    /** The real files by lower-case path, because the game finds them without regard to case on Windows. Null until needed. */
    private Map<String, File> files;
    private final Map<String, Long> keys = new HashMap<String, Long>();
    /** Zip: everything before {@code assets/minecraft/}. */
    private final String root;
    private final Map<String, ZipEntry> odd = new HashMap<String, ZipEntry>();
    /** Mixed into the keys when the zip's own checksums cannot be trusted. */
    private final long salt;

    private PackFiles(ZipFile zip, File folder, String root, long salt) {
        this.zip = zip;
        this.folder = folder;
        this.root = root;
        this.salt = salt;
    }

    static PackFiles open(File file) throws IOException {
        if (file.isDirectory()) return new PackFiles(null, assets(file), "", 0);
        ZipFile zip = SafeZips.open(file);
        try {
            if (zip.size() > MAX_NAMES) throw new IOException("too many files in " + file.getName());
            String root = WrappedZips.findRoot(zip.entries());
            return new PackFiles(zip, null, root, Hash.of(file.getPath() + "|" + file.length() + "|" + file.lastModified()));
        } catch (IOException | RuntimeException e) {
            zip.close();
            throw e;
        }
    }

    private static File assets(File folder) throws IOException {
        File usual = new File(folder, "assets/minecraft");
        if (usual.isDirectory()) return usual;
        final Path base = folder.toPath();
        final int[] seen = {0};
        final Path[] assets = {null};
        // the shallowest assets folder: some packs were unpacked into a folder of their own
        Files.walkFileTree(base, EnumSet.noneOf(FileVisitOption.class), 5, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) {
                if (++seen[0] > 5000) return FileVisitResult.TERMINATE;
                if (dir.getFileName() != null && dir.getFileName().toString().equalsIgnoreCase("assets")
                        && Files.isDirectory(dir.resolve("minecraft"))) {
                    if (assets[0] == null || dir.getNameCount() < assets[0].getNameCount()) assets[0] = dir;
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                return FileVisitResult.CONTINUE;
            }
        });
        return assets[0] == null ? null : assets[0].resolve("minecraft").toFile();
    }

    /** Lists a folder pack; size and date come with the names, asking for them file by file takes seconds. */
    private void walk() throws IOException {
        final Map<String, File> found = new HashMap<String, File>();
        files = found;
        if (folder == null) return;
        final Path in = folder.toPath();
        final int[] seen = {0};
        Files.walkFileTree(in, EnumSet.noneOf(FileVisitOption.class), MAX_DEPTH, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes a) {
                if (++seen[0] > MAX_NAMES) return FileVisitResult.TERMINATE;
                if (a.isRegularFile()) {
                    String path = in.relativize(file).toString().replace('\\', '/').toLowerCase(Locale.ROOT);
                    found.put(path, file.toFile());
                    keys.put(path, Hash.mix(Hash.of(file.toString()), a.size() * 31 + a.lastModifiedTime().toMillis()));
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** A file of a folder pack; only where names depend on case is the whole folder listed for it. */
    private File file(String path) {
        if (files == null && folder != null) {
            File f = new File(folder, path);
            if (f.isFile()) return f;
            if (File.separatorChar == '\\') return null;
            try {
                walk();
            } catch (IOException e) {
                return null;
            }
        }
        return files == null ? null : files.get(path.toLowerCase(Locale.ROOT));
    }

    /** Every file under assets/minecraft, once. Paths that try to leave the pack are not listed. */
    List<Entry> list() throws IOException {
        List<Entry> out = new ArrayList<Entry>();
        if (zip == null) {
            if (files == null) walk();
            for (String path : files.keySet()) out.add(new Entry(path, keys.get(path)));
            return out;
        }
        String prefix = root + ASSETS;
        // equal checksums with different sizes only happen in zips whose index was tampered with
        Map<Long, Long> sizes = new HashMap<Long, Long>();
        int clashes = 0;
        List<ZipEntry> kept = new ArrayList<ZipEntry>();
        List<String> names = new ArrayList<String>();
        Map<String, Boolean> once = new HashMap<String, Boolean>();
        Enumeration<? extends ZipEntry> all = zip.entries();
        while (all.hasMoreElements()) {
            ZipEntry e = all.nextElement();
            String name = e.getName();
            if (!name.startsWith(prefix)) continue;
            String path = name.substring(prefix.length());
            // a name ending in a slash that still has contents opens like a file in the game
            boolean disguised = path.endsWith("/") && e.getSize() > 0;
            if (disguised) path = path.substring(0, path.length() - 1);
            if (path.isEmpty() || path.endsWith("/") || !safe(path) || once.put(path, true) != null) continue;
            if (disguised) odd.put(path, e);
            Long before = sizes.put(e.getCrc(), e.getSize());
            if (before != null && before != e.getSize()) clashes++;
            kept.add(e);
            names.add(path);
        }
        for (int i = 0; i < kept.size(); i++) {
            ZipEntry e = kept.get(i);
            long key = Hash.mix(e.getCrc() << 32 ^ e.getSize(), e.getCompressedSize());
            if (clashes > 2 || e.getCrc() <= 0) key = Hash.mix(key ^ salt, Hash.of(names.get(i)));
            out.add(new Entry(names.get(i), key));
        }
        return out;
    }

    static boolean safe(String path) {
        if (path.indexOf('\\') >= 0 || path.indexOf(':') >= 0 || path.indexOf('\0') >= 0 || path.startsWith("/") || path.length() > 400) return false;
        return !(path.equals("..") || path.startsWith("../") || path.contains("/../") || path.endsWith("/.."));
    }

    boolean has(String path) {
        if (!safe(path)) return false;
        if (zip == null) return file(path) != null;
        ZipEntry e = entry(path);
        return e != null && (!e.isDirectory() || e.getSize() > 0);
    }

    private ZipEntry entry(String path) {
        ZipEntry e = odd.get(path);
        return e != null ? e : zip.getEntry(root + ASSETS + path);
    }

    /** The whole file; an IOException when it is missing, damaged or longer than {@code max}. */
    byte[] read(String path, int max) throws IOException {
        if (!has(path)) throw new FileNotFoundException(path);
        InputStream in = zip == null ? new FileInputStream(file(path)) : zip.getInputStream(entry(path));
        if (in == null) throw new FileNotFoundException(path);
        return readAll(in, max);
    }

    static byte[] readAll(InputStream in, int max) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) > 0) {
                if (out.size() + n > max) throw new IOException("file too large");
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } catch (RuntimeException e) {
            throw new IOException("unreadable file", e);
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
                // reading is done
            }
        }
    }

    @Override
    public void close() {
        if (zip != null) try {
            zip.close();
        } catch (IOException ignored) {
            // only read from
        }
    }
}
