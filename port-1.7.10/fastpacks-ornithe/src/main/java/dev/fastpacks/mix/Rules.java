package dev.fastpacks.mix;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * The rule files of the mcpatcher and optifine folders: connected textures, custom item textures, animations and extra mob
 * skins. A rule travels with the part it is about. It moves into a folder of its own, so rules of two packs never overwrite
 * each other's numbered pictures.
 */
final class Rules {
    private static final int MAX_TILES = 1024;
    private final Catalogue catalogue;
    /** "zombie" to "textures/entity/zombie/zombie.png", for packs that keep extra skins in one flat folder. */
    private final Map<String, String> entities = new HashMap<String, String>();

    Rules(Catalogue catalogue) {
        this.catalogue = catalogue;
        for (Slot s : catalogue.slots) for (String p : s.paths) if (p.startsWith("textures/entity/")) entities.put(s.name(), p);
    }

    static int kind(String path) {
        int slash = path.indexOf('/');
        if (slash < 0 || !path.startsWith("mcpatcher/") && !path.startsWith("optifine/")) return -1;
        String rest = path.substring(slash + 1);
        if (path.charAt(path.lastIndexOf('/') + 1) == '.') return -1;
        if (rest.startsWith("mob/")) return rest.endsWith(".png") || rest.endsWith(".properties") ? Listing.Companion.MOB : -1;
        if (!rest.endsWith(".properties")) return -1;
        return rest.startsWith("ctm/") ? Listing.Companion.CTM : rest.startsWith("cit/") ? Listing.Companion.CIT : rest.startsWith("anim/") ? Listing.Companion.ANIM : -1;
    }

    /** The part a rule is about; null with nothing noted when it is about nothing known. */
    Listing.Companion classify(PackFiles pack, int kind, String path) throws IOException {
        if (kind == Listing.Companion.MOB) {
            Part p = mob(path);
            return p == null ? null : new Listing.Companion(kind, p, path);
        }
        Properties p = Props.read(pack, path);
        List<Part> parts = new ArrayList<Part>();
        if (kind == Listing.Companion.ANIM) {
            String to = Props.resolve(Props.get(p, "to"), path);
            List<Catalogue.Hit> hits = to == null ? null : catalogue.lookup(to);
            if (hits == null || hits.isEmpty()) return null;
            Slot slot = hits.get(0).slot;
            if (slot.shared()) return new Listing.Companion(Listing.Companion.NOTE, slot.part, "An animation inside " + slot.name() + ".png was left out");
            return new Listing.Companion(kind, slot.part, path);
        } else if (kind == Listing.Companion.CTM) {
            for (String t : words(Props.get(p, "matchTiles"))) add(parts, tile(t, path));
            if (parts.isEmpty()) for (String b : words(Props.get(p, "matchBlocks"))) add(parts, ids(b, false));
            if (parts.isEmpty()) {
                String name = path.substring(path.lastIndexOf('/') + 1, path.length() - 11);
                add(parts, tile(name, path));
                if (parts.isEmpty() && name.startsWith("block")) add(parts, GameIds.block(catalogue, name.substring(5).split("[^0-9]", 2)[0]));
            }
        } else {
            String type = Props.get(p, "type");
            if (type.equalsIgnoreCase("enchantment")) return new Listing.Companion(kind, catalogue.part("glint"), path);
            String items = Props.get(p, "items");
            for (String i : words(items.isEmpty() ? Props.get(p, "matchItems") : items)) add(parts, ids(i, true));
        }
        if (parts.isEmpty()) return null;
        Part one = parts.get(0);
        for (Part q : parts) {
            if (q == one) continue;
            Part a = one.parent == null ? one : one.parent, b = q.parent == null ? q : q.parent;
            if (a != b) return new Listing.Companion(Listing.Companion.NOTE, one, "A rule for several parts at once was left out (" + path.substring(path.lastIndexOf('/') + 1) + ")");
            one = a;
        }
        return new Listing.Companion(kind, one, path);
    }

    /** Whether a rule would show something else in the place of a texture the player drew. */
    boolean replaces(PackFiles pack, Listing.Companion c, Slot slot) throws IOException {
        if (c.kind == Listing.Companion.MODEL || c.kind == Listing.Companion.MOB || c.kind == Listing.Companion.COPY || c.kind == Listing.Companion.NOTE) return false;
        String path = slot.paths[slot.paths.length - 1], name = slot.name();
        Properties p = Props.read(pack, c.path);
        if (c.kind == Listing.Companion.ANIM) return path.equals(Props.resolve(Props.get(p, "to"), c.path));
        String stem = c.path.substring(c.path.lastIndexOf('/') + 1, c.path.length() - 11);
        if (c.kind == Listing.Companion.CTM) {
            if (!path.startsWith("textures/blocks/")) return false;
            String[] tiles = words(Props.get(p, "matchTiles")), blocks = words(Props.get(p, "matchBlocks"));
            for (String t : tiles) {
                String n = strip(t.endsWith(".png") ? t.substring(0, t.length() - 4) : t);
                if (n.substring(n.lastIndexOf('/') + 1).equals(name)) return true;
            }
            if (tiles.length > 0) return false;
            for (String b : blocks) if (GameIds.means(b, name)) return true;
            return blocks.length == 0 && (stem.equals(name) || stem.startsWith("block") && GameIds.means(stem.substring(5).split("[^0-9]", 2)[0], name));
        }
        // a sword of another name or enchantment keeps the look its pack gives it
        if (!path.startsWith("textures/items/") || Props.get(p, "type").equalsIgnoreCase("enchantment")) return false;
        for (String key : p.stringPropertyNames()) if (key.startsWith("nbt.") || key.startsWith("enchantment")) return false;
        String items = Props.get(p, "items");
        for (String i : words(items.isEmpty() ? Props.get(p, "matchItems") : items)) if (GameIds.means(i, name)) return true;
        return false;
    }

    private static void add(List<Part> parts, Part p) {
        if (p != null && !parts.contains(p)) parts.add(p);
    }

    static String[] words(String text) {
        String t = text.trim();
        return t.isEmpty() ? new String[0] : t.split("[\\s,]+");
    }

    private Part tile(String name, String owner) {
        String n = name.endsWith(".png") ? name.substring(0, name.length() - 4) : name;
        if (n.indexOf('/') < 0) return catalogue.ownerOf("textures/blocks/" + strip(n) + ".png");
        String path = Props.resolve(n, owner);
        if (path == null) return null;
        Part p = catalogue.ownerOf(path + ".png");
        return p != null ? p : catalogue.ownerOf("textures/" + path + ".png");
    }

    private static String strip(String n) {
        return n.startsWith("minecraft:") ? n.substring(10) : n;
    }

    /** A block or item by name, number or the first number of a range. */
    private Part ids(String token, boolean item) {
        String t = token;
        int dash = t.indexOf('-');
        if (dash > 0 && Character.isDigit(t.charAt(0))) t = t.substring(0, dash);
        return item ? GameIds.item(catalogue, t) : GameIds.block(catalogue, t);
    }

    private Part mob(String path) {
        String rel = path.substring(path.indexOf("mob/") + 4, path.lastIndexOf('.'));
        int end = rel.length();
        while (end > 0 && Character.isDigit(rel.charAt(end - 1))) end--;
        if (end == 0) return null;
        if (path.endsWith(".png") && end == rel.length()) return null;
        String base = rel.substring(0, end);
        Part p = catalogue.ownerOf("textures/entity/" + base + ".png");
        if (p != null || base.indexOf('/') >= 0) return p;
        String full = entities.get(base);
        return full == null ? null : catalogue.ownerOf(full);
    }

    /** Copies a rule and its pictures; a sentence when something had to be left out, else null. */
    String carry(PackFiles pack, Listing.Companion c, String tag, Models.Out out) throws IOException {
        String path = c.path;
        if (c.kind == Listing.Companion.MOB) {
            out.copy(path, path);
            return null;
        }
        String root = path.substring(0, path.indexOf('/', path.indexOf('/') + 1) + 1);
        String target = root + "mix_" + tag + "/" + path.substring(root.length());
        String dir = path.substring(0, path.lastIndexOf('/') + 1), targetDir = target.substring(0, target.lastIndexOf('/') + 1);
        String stem = path.substring(dir.length(), path.length() - 11);
        Properties p = Props.read(pack, path);
        if (c.kind == Listing.Companion.ANIM) {
            String from = Props.resolve(Props.get(p, "from"), path);
            if (from == null || !pack.has(from)) return "An animation without its picture was left out";
            out.copy(targetDir + stem + "_frames.png", from);
            p.setProperty("from", "./" + stem + "_frames.png");
            p.setProperty("to", Props.resolve(Props.get(p, "to"), path));
            out.write(target, Props.write(p));
            return null;
        }
        return c.kind == Listing.Companion.CTM ? ctm(pack, p, path, dir, stem, target, targetDir, out) : cit(pack, p, path, dir, stem, target, targetDir, out);
    }

    private String ctm(PackFiles pack, Properties p, String path, String dir, String stem, String target, String targetDir, Models.Out out) throws IOException {
        String tiles = Props.get(p, "tiles");
        boolean changed = false;
        int found = 0, seen = 0;
        StringBuilder names = new StringBuilder();
        if (tiles.isEmpty()) {
            for (int i = 0; i < 100; i++) if (pack.has(dir + i + ".png")) {
                out.copy(targetDir + i + ".png", dir + i + ".png");
                found++;
            }
        }
        for (String t : words(tiles)) {
            if (names.length() > 0) names.append(' ');
            if (t.startsWith("<")) {
                names.append(t);
                found++;
                continue;
            }
            if (t.matches("\\d{1,5}(-\\d{1,5})?")) {
                String[] r = t.split("-");
                for (int i = Integer.parseInt(r[0]), end = Integer.parseInt(r[r.length - 1]); i <= end; i++) {
                    if (++seen > MAX_TILES) return "Connected textures with too many pictures were left out";
                    if (!pack.has(dir + i + ".png")) continue;
                    out.copy(targetDir + i + ".png", dir + i + ".png");
                    found++;
                }
                names.append(t);
                continue;
            }
            if (++seen > MAX_TILES) return "Connected textures with too many pictures were left out";
            String n = t.endsWith(".png") ? t : t + ".png";
            String from = n.indexOf('/') < 0 && n.indexOf(':') < 0 ? dir + n : Props.resolve(n, path);
            if (from != null && !pack.has(from) && pack.has("textures/" + from)) from = "textures/" + from;
            if (from == null || !pack.has(from)) {
                // a texture of the game itself, or a gap the game copes with
                names.append(t);
                if (from != null && from.startsWith("textures/")) found++;
                continue;
            }
            found++;
            if (from.equals(dir + n)) {
                out.copy(targetDir + n, from);
                names.append(t);
            } else {
                String now = stem.replaceAll("[^A-Za-z0-9_]", "_") + "_" + seen;
                out.copy(targetDir + now + ".png", from);
                names.append(now);
                changed = true;
            }
        }
        if (found == 0) return "Connected textures without their pictures were left out";
        if (changed) p.setProperty("tiles", names.toString());
        out.write(target, changed ? Props.write(p) : pack.read(path, PackFiles.MAX_TEXT));
        return null;
    }

    private String cit(PackFiles pack, Properties p, String path, String dir, String stem, String target, String targetDir, Models.Out out) throws IOException {
        int pictures = 0;
        boolean plain = false, model = false;
        for (String key : p.stringPropertyNames()) {
            if (key.equals("model") || key.startsWith("model.")) {
                p.remove(key);
                model = true;
                continue;
            }
            boolean main = key.equals("texture") || key.equals("tile");
            if (!main && !key.startsWith("texture.") || Props.get(p, key).isEmpty()) continue;
            plain |= main;
            String v = Props.get(p, key).replace('\\', '/');
            if (!v.endsWith(".png")) v += ".png";
            String from = v.indexOf('/') < 0 && v.indexOf(':') < 0 ? dir + v : Props.resolve(v, path);
            if (from == null || !pack.has(from)) continue;
            String now = from.startsWith(dir) && from.indexOf('/', dir.length()) < 0 ? from.substring(dir.length())
                    : (stem + "_" + key).replaceAll("[^A-Za-z0-9_]", "_") + ".png";
            out.copy(targetDir + now, from);
            p.setProperty(key, "./" + now);
            pictures++;
        }
        if (!plain && pack.has(dir + stem + ".png")) {
            out.copy(targetDir + stem + ".png", dir + stem + ".png");
            pictures++;
        }
        if (pictures > 0) out.write(target, Props.write(p));
        return model ? "A custom item model was left out" : pictures == 0 ? "A custom item rule without its picture was left out" : null;
    }
}
