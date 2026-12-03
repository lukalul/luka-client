package dev.fastpacks.pack;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pack folders outside the game's own resourcepacks folder, offered in the pack list and only ever read (nothing is
 * created, moved or deleted in them):
 * - the standard launcher's folder (.minecraft/resourcepacks), under a folder named ".minecraft". The system property
 *   luka.extraPacks names another folder to use instead, or turns it off with "false";
 * - folders the player adds (2026-12-03, owner: "in resource packs, make it so you can point it at multiple folders"),
 *   kept one path per line in config/fastpacks-folders.txt, each under "@" + its own folder name.
 * A pack in one of them is listed and saved as "<label>/<path inside>", so the game finds it again at the next start.
 */
public final class ExtraPacks {
    /** The label of the standard launcher's folder. */
    public static final String FOLDER = ".minecraft";
    /** How many folders a player can add. */
    public static final int MAX_USER_FOLDERS = 8;
    private static final String LIST_FILE = "fastpacks-folders.txt";

    /** One extra folder: the name it is listed under, and where it is. */
    public static final class Extra {
        public final String label;
        public final File dir;

        Extra(String label, File dir) {
            this.label = label;
            this.dir = dir;
        }
    }

    private static String cachedFor;
    private static List<Extra> cached = Collections.emptyList();
    /** Labels of the last listing, for the path checks that have no root at hand. */
    private static volatile Set<String> labels = Collections.emptySet();

    private ExtraPacks() {}

    /** Every extra folder for the game whose own pack folder is {@code ownRoot}, in a fixed order. */
    public static synchronized List<Extra> roots(File ownRoot) {
        File list = listFile(ownRoot);
        String key = ownRoot + "|" + System.getProperty("luka.extraPacks", "") + "|" + (list == null ? 0 : list.lastModified() + ":" + list.length());
        if (key.equals(cachedFor)) return cached;
        cachedFor = key;
        List<Extra> out = new ArrayList<Extra>();
        Set<Path> seen = new HashSet<Path>();
        Path own = canonical(ownRoot);
        File standard = standardFolder(ownRoot);
        if (standard != null) addIfUsable(out, seen, own, ownRoot, FOLDER, standard);
        for (String line : userFolders(ownRoot)) addIfUsable(out, seen, own, ownRoot, null, new File(line));
        cached = Collections.unmodifiableList(out);
        Set<String> names = new HashSet<String>();
        for (Extra e : cached) names.add(e.label);
        labels = Collections.unmodifiableSet(names);
        return cached;
    }

    private static void addIfUsable(List<Extra> out, Set<Path> seen, Path own, File ownRoot, String label, File dir) {
        if (dir == null || !dir.isDirectory()) return;
        Path extra = canonical(dir);
        if (extra == null || !seen.add(extra)) return;
        // the game already uses that folder, or one holds the other: nothing to add
        if (own != null && (own.equals(extra) || own.startsWith(extra) || extra.startsWith(own))) return;
        if (label == null) {
            String base = "@" + clean(dir.getName());
            label = base;
            for (int n = 2; taken(out, label); n++) label = base + " " + n;
        }
        // a real folder of that name in the game's own folder takes the name
        if (ownRoot != null && new File(ownRoot, label).exists()) return;
        out.add(new Extra(label, extra.toFile()));
    }

    private static boolean taken(List<Extra> out, String label) {
        for (Extra e : out) if (e.label.equalsIgnoreCase(label)) return true;
        return false;
    }

    private static String clean(String name) {
        String c = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|]", "").trim();
        if (c.length() > 40) c = c.substring(0, 40).trim();
        return c.isEmpty() ? "packs" : c;
    }

    private static Path canonical(File f) {
        try {
            return f == null ? null : f.getCanonicalFile().toPath();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static File standardFolder(File ownRoot) {
        String setting = System.getProperty("luka.extraPacks", "").trim();
        if ("false".equalsIgnoreCase(setting)) return null;
        if (!setting.isEmpty()) return new File(setting);
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String home = System.getProperty("user.home", "");
        if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            return appData == null || appData.isEmpty() ? null : new File(appData, ".minecraft" + File.separator + "resourcepacks");
        }
        if (os.contains("mac")) return new File(home, "Library/Application Support/minecraft/resourcepacks");
        return new File(home, ".minecraft/resourcepacks");
    }

    // ---- the player's own folders (config/fastpacks-folders.txt)

    private static File listFile(File ownRoot) {
        File game = ownRoot == null ? null : ownRoot.getAbsoluteFile().getParentFile();
        return game == null ? null : new File(new File(game, "config"), LIST_FILE);
    }

    /** The folders the player added, as written (blank lines and # comments skipped). */
    public static List<String> userFolders(File ownRoot) {
        File list = listFile(ownRoot);
        List<String> out = new ArrayList<String>();
        if (list == null || !list.isFile() || list.length() > 64 * 1024) return out;
        try {
            for (String line : Files.readAllLines(list.toPath(), StandardCharsets.UTF_8)) {
                String t = line.trim();
                if (!t.isEmpty() && !t.startsWith("#") && out.size() < MAX_USER_FOLDERS) out.add(t);
            }
        } catch (IOException | RuntimeException ignored) {
            // an unreadable list counts as empty
        }
        return out;
    }

    /** Saves the player's folders. */
    public static synchronized void saveUserFolders(File ownRoot, List<String> folders) throws IOException {
        File list = listFile(ownRoot);
        if (list == null) throw new IOException("no game folder");
        Files.createDirectories(list.getParentFile().toPath());
        StringBuilder b = new StringBuilder("# luka FastPacks: extra resource pack folders, one per line (read only)\n");
        for (String f : folders) b.append(f.trim()).append('\n');
        Files.write(list.toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
        cachedFor = null;
    }

    /** Why {@code path} cannot be added, or null when it can. */
    public static String checkNewFolder(File ownRoot, String path) {
        if (path == null || path.trim().isEmpty()) return "Paste a folder path";
        File dir = new File(path.trim());
        if (!dir.isAbsolute()) return "Use the full path, e.g. C:\\Users\\you\\Packs";
        if (!dir.isDirectory()) return "That folder does not exist";
        Path p = canonical(dir), own = canonical(ownRoot);
        if (p == null) return "That folder cannot be read";
        if (own != null && (own.equals(p) || own.startsWith(p) || p.startsWith(own))) return "That is luka's own pack folder";
        for (String f : userFolders(ownRoot)) if (p.equals(canonical(new File(f)))) return "That folder is already added";
        if (userFolders(ownRoot).size() >= MAX_USER_FOLDERS) return "At most " + MAX_USER_FOLDERS + " folders";
        return null;
    }

    // ---- names and paths

    /** The extra folder holding {@code pack}, or null. */
    private static Extra holderOf(File ownRoot, File pack) {
        if (pack == null) return null;
        Path p = pack.getAbsoluteFile().toPath().normalize();
        for (Extra e : roots(ownRoot)) {
            Path rel = e.dir.toPath().relativize(p);
            if (rel.getNameCount() > 0 && !rel.startsWith("..") && !rel.toString().isEmpty()) return e;
        }
        return null;
    }

    /** The name a pack in an extra folder is listed and saved under ("@Packs/Pack.zip"), or null for any other file. */
    public static String nameOf(File ownRoot, File pack) {
        try {
            Extra e = holderOf(ownRoot, pack);
            if (e == null) return null;
            Path rel = e.dir.toPath().relativize(pack.getAbsoluteFile().toPath().normalize());
            return e.label + "/" + rel.toString().replace('\\', '/');
        } catch (RuntimeException ex) {
            return null;
        }
    }

    public static boolean isExtra(File ownRoot, File pack) {
        return nameOf(ownRoot, pack) != null;
    }

    /** True for an extra folder itself and anything listed below it (".minecraft", "@Packs/sub"). */
    public static boolean isExtraPath(String relativePath) {
        if (relativePath == null) return false;
        String p = relativePath.replace('\\', '/');
        if (p.equals(FOLDER) || p.startsWith(FOLDER + "/")) return true;
        for (String label : labels) if (p.equals(label) || p.startsWith(label + "/")) return true;
        return false;
    }

    /** File names of the packs at the top of the game's own folder: a pack of the same name in an extra folder is left out. */
    public static Set<String> ownNames(File ownRoot) {
        Set<String> names = new HashSet<String>();
        File[] files = ownRoot == null ? null : ownRoot.listFiles();
        if (files != null) for (File f : files) names.add(f.getName().toLowerCase(Locale.ROOT));
        return names;
    }

    /** Adds every pack of every extra folder (top level and up to three folders down) to {@code out}. */
    public static void collect(File ownRoot, List<File> out) {
        Set<String> own = ownNames(ownRoot);
        for (Extra e : roots(ownRoot)) {
            File[] children = e.dir.listFiles();
            if (children == null) continue;
            for (File child : children) {
                boolean pack = child.isFile() ? child.getName().toLowerCase(Locale.ROOT).endsWith(".zip") : NestedPacks.isPackDirectory(child);
                if (pack && !own.contains(child.getName().toLowerCase(Locale.ROOT))) out.add(child);
            }
            NestedPacks.collect(e.dir, out);
        }
    }
}
