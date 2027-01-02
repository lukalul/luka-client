package dev.fastpacks.mix;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The textures the player drew, in a folder of their own: one picture for each {@link Texture}, for an area of a sheet only
 * that area. They lie above every chosen look in a mix; no pack is ever changed. One that is switched off stays in the folder.
 */
public final class Drawn {
    /** One drawn texture as it is on the disk. */
    public static final class Item {
        public final Texture texture;
        final File file;

        Item(Texture texture, File file) {
            this.texture = texture;
            this.file = file;
        }

        File animation() {
            return new File(file.getPath() + ".mcmeta");
        }

        /** Says which look it is a copy of; there is none for a picture drawn by hand. */
        private File origin() {
            return new File(file.getPath() + ".from");
        }

        private Origin from;
        private boolean read;

        /** What it was copied from, or null. */
        synchronized Origin from() {
            if (read) return from;
            read = true;
            try {
                if (origin().isFile()) {
                    String[] lines = new String(Files.readAllBytes(origin().toPath()), StandardCharsets.UTF_8).split("\n", -1);
                    if (lines.length >= 3) from = new Origin(lines[0], lines[1], lines[2]);
                }
            } catch (IOException unreadable) {
                // then it counts as drawn by hand
            }
            return from;
        }
    }

    private final File folder;
    private final Map<String, Texture> all = new HashMap<String, Texture>();
    private final Map<String, Item> items = new TreeMap<String, Item>();
    private final Set<String> off = new HashSet<String>();

    public Drawn(Catalogue catalogue, File folder) {
        this.folder = folder.getAbsoluteFile();
        for (Slot s : catalogue.slots) {
            Texture t = Texture.of(s, catalogue);
            if (t != null) all.put(t.id, t);
        }
        boolean crits = split("crit", 16, 64, 32, 16, "crit", "sharpness"), others = split("rest", 0, 0, 256, 256, REST);
        find(this.folder, "", 0);
        File f = new File(this.folder, "off.txt");
        if (f.isFile()) try {
            off.addAll(Arrays.asList(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n")));
        } catch (IOException unreadable) {
            // then all are on
        }
        String id = "textures/particle/particles@particles.";
        if (crits && off.contains(id + "crit")) off.add(id + "sharpness");
        if (others && off.remove(id + "rest")) for (String name : REST) off.add(id + name);
        if (crits || others) try {
            saveOff();
        } catch (IOException unwritable) {
            // then they are on next time
        }
    }

    /** What "Other particles" was made of. */
    static final String[] REST = {"bobber", "smoke", "fire", "hearts", "water", "fireworks", "enchant", "note"};

    /** Drawings from when several particles were one part become one for each; x to h: the old part's place on the sheet. */
    private boolean split(String old, int x, int y, int w, int h, String... names) {
        File dir = new File(folder, "textures/particle"), file = new File(dir, "particles@particles." + old + ".png");
        if (!file.isFile()) return false;
        try {
            Png p = Png.read(Files.readAllBytes(file.toPath()));
            if ((long) p.width * h != (long) p.height * w || p.width < w) return false; // a new one
            int k = p.width / w;
            Map<File, byte[]> made = new java.util.LinkedHashMap<File, byte[]>();
            for (String name : names) {
                Texture t = all.get("textures/particle/particles@particles." + name);
                if (t == null) continue;
                int[] px = new int[t.unitsWide * k * t.unitsHigh * k];
                int seen = 0;
                for (int[] a : t.areas) for (int row = a[1] * k; row < (a[1] + a[3]) * k; row++) for (int col = a[0] * k; col < (a[0] + a[2]) * k; col++) {
                    int c = p.argb[((t.top - y) * k + row) * p.width + (t.left - x) * k + col];
                    px[row * t.unitsWide * k + col] = c;
                    seen |= c;
                }
                if (seen >>> 24 != 0) made.put(new File(dir, "particles@particles." + name + ".png"), Png.write(t.unitsWide * k, t.unitsHigh * k, px));
            }
            Files.move(file.toPath(), new File(file.getPath() + ".old").toPath(), StandardCopyOption.REPLACE_EXISTING);
            for (Map.Entry<File, byte[]> e : made.entrySet()) write(e.getKey(), e.getValue());
            return true;
        } catch (IOException | RuntimeException broken) {
            return false; // it stays as it is and is not used
        }
    }

    private void find(File dir, String path, int depth) {
        File[] list = dir.listFiles();
        if (list == null || depth > 8) return;
        for (File f : list) {
            String name = path + f.getName();
            if (f.isDirectory()) find(f, name + "/", depth + 1);
            else if (name.endsWith(".png")) {
                Texture t = all.get(name.substring(0, name.length() - 4));
                if (t != null) items.put(t.id, new Item(t, f));
            }
        }
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    public boolean has(Texture t) {
        return items.containsKey(t.id);
    }

    Item item(Texture t) {
        return items.get(t.id);
    }

    /** The textures drawn for a part. */
    public List<Texture> of(Part part) {
        List<Texture> out = new ArrayList<Texture>();
        for (Item i : items.values()) if (part.covers(i.texture.part)) out.add(i.texture);
        return out;
    }

    public boolean on(Texture t) {
        return has(t) && !off.contains(t.id);
    }

    /** The drawn textures in use, for {@link BuildOptions#drawn}. */
    public List<Item> on() {
        List<Item> out = new ArrayList<Item>();
        for (Item i : items.values()) if (!off.contains(i.texture.id)) out.add(i);
        return Collections.unmodifiableList(out);
    }

    /** These drawings, also those that are left out at the moment. */
    public List<Item> all(List<Texture> of) {
        List<Item> out = new ArrayList<Item>();
        for (Texture t : of) if (has(t)) out.add(items.get(t.id));
        return out;
    }

    /** Uses the textures drawn for a part or leaves them out; true when that changed something. */
    public boolean use(Part part, boolean on) throws IOException {
        boolean changed = false;
        for (Texture t : of(part)) changed |= on ? off.remove(t.id) : off.add(t.id);
        if (changed) saveOff();
        return changed;
    }

    private void saveOff() throws IOException {
        StringBuilder b = new StringBuilder();
        for (String id : new java.util.TreeSet<String>(off)) if (items.containsKey(id)) b.append(id).append('\n');
        write(new File(folder, "off.txt"), b.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** The look of another item a texture is a copy of. */
    public static final class Origin {
        /** The id of the other part. */
        public final String part;
        /** {@link Look#id}, or empty for what was in use then. */
        public final String look;
        /** The pack's name; empty for the game's own look. */
        public final String pack;

        public Origin(String part, String look, String pack) {
            this.part = part;
            this.look = look;
            this.pack = pack;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Origin && ((Origin) o).part.equals(part) && ((Origin) o).look.equals(look) && ((Origin) o).pack.equals(pack);
        }

        @Override
        public int hashCode() {
            return part.hashCode() * 31 + look.hashCode();
        }
    }

    /** What a texture was copied from; null when the player drew it or there is none. */
    public Origin origin(Texture t) {
        Item i = items.get(t.id);
        return i == null ? null : i.from();
    }

    /** Keeps a copy of another item's look and uses it. */
    public void save(Texture t, Drawing d, Origin from) throws IOException {
        save(t, d);
        write(items.get(t.id).origin(), (from.part + '\n' + from.look + '\n' + from.pack.replace('\n', ' ')).getBytes(StandardCharsets.UTF_8));
    }

    /** Keeps a drawing and uses it. */
    public void save(Texture t, Drawing d) throws IOException {
        Item i = new Item(t, new File(folder, t.id + ".png"));
        i.origin().delete();
        // the frames first: the picture without them would be one stretched strip
        if (d.animation() != null) write(i.animation(), d.animation().getBytes(StandardCharsets.UTF_8));
        else i.animation().delete();
        write(i.file, d.png());
        items.put(t.id, i);
        if (off.remove(t.id)) saveOff();
    }

    /** Forgets a drawing: the texture looks as the packs have it again. */
    public void remove(Texture t) throws IOException {
        Item i = items.get(t.id);
        if (i == null) return;
        Files.deleteIfExists(i.file.toPath());
        Files.deleteIfExists(i.animation().toPath());
        Files.deleteIfExists(i.origin().toPath());
        items.remove(t.id);
        if (off.remove(t.id)) saveOff();
    }

    /** Different whenever another set of drawings is in use; empty when there is none. */
    public String stamp() {
        StringBuilder b = new StringBuilder();
        for (Item i : on()) b.append(i.texture.id).append('|').append(i.file.length()).append('|').append(i.file.lastModified()).append('\n');
        return b.toString();
    }

    private static void write(File to, byte[] data) throws IOException {
        Files.createDirectories(to.getParentFile().toPath());
        File tmp = new File(to.getPath() + ".tmp");
        Files.write(tmp.toPath(), data);
        Files.move(tmp.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
