package dev.fastpacks.mix;

import com.google.gson.JsonObject;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.GregorianCalendar;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Turns a recipe into a pack. The same recipe and packs always give the same bytes. */
final class MixBuilder {
    private static final int MAX_SHEET = 8192;
    private final PackMaker maker;
    private final Catalogue catalogue;
    private final Reader reader;
    private final Scanner scanner;
    private final Store store;
    private final Set<String> notes = new LinkedHashSet<String>();
    /** What the player drew: files of their own, and areas of sheets by the path of the sheet. */
    private final Map<Slot, Drawn.Item> drawnFiles = new LinkedHashMap<Slot, Drawn.Item>();
    private final Map<String, Map<Slot, Png>> drawnAreas = new TreeMap<String, Map<Slot, Png>>();

    /** A pack (or the plain game) that something is taken from. */
    private static final class Donor {
        final PackSource pack;
        final Listing listing;
        final List<Copy> copies = new ArrayList<Copy>();

        Donor(PackSource pack, Listing listing) {
            this.pack = pack;
            this.listing = listing;
        }

        boolean plain() {
            return pack == Reader.VANILLA;
        }

        Listing.Item item(Slot slot) {
            for (Listing.Item i : listing.items) if (i.slot == slot) return i;
            return null;
        }
    }

    /** Something to write while its donor is open. */
    private interface Copy {
        void run(Reader.Source from) throws IOException;
    }

    /** The zip being written. */
    private static final class Zip implements AutoCloseable {
        private static final long DATE = new GregorianCalendar(2000, 0, 1).getTimeInMillis();
        private final ZipOutputStream out;
        final Set<String> names = new HashSet<String>();

        Zip(File file) throws IOException {
            out = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(file), 1 << 16), StandardCharsets.UTF_8);
        }

        /** The first file of a name stays. */
        boolean add(String name, byte[] data) throws IOException {
            if (!PackFiles.safe(name) || !names.add(name)) return false;
            ZipEntry e = new ZipEntry(name);
            e.setTime(DATE);
            // pictures and sounds are packed already
            if (name.endsWith(".png") || name.endsWith(".ogg")) {
                CRC32 crc = new CRC32();
                crc.update(data);
                e.setMethod(ZipEntry.STORED);
                e.setSize(data.length);
                e.setCompressedSize(data.length);
                e.setCrc(crc.getValue());
            }
            out.putNextEntry(e);
            out.write(data);
            out.closeEntry();
            return true;
        }

        @Override
        public void close() throws IOException {
            out.close();
        }
    }

    MixBuilder(PackMaker maker, Reader reader, Scanner scanner, Store store) {
        this.maker = maker;
        this.catalogue = maker.catalogue();
        this.reader = reader;
        this.scanner = scanner;
        this.store = store;
    }

    BuildResult build(Recipe recipe, BuildOptions options, BuildListener listener, Request request) throws IOException {
        File target = options.target;
        if (target.exists() && !options.replace) throw new IOException(target.getName() + " already exists");
        Map<Part, Recipe.Choice> choices = recipe.all(catalogue);
        List<Drawn.Item> own = drawn(options.drawn);
        if (choices.isEmpty() && own.isEmpty()) throw new IOException("nothing is chosen");
        Map<Part, Donor> donors = donors(choices, request);
        if (donors.isEmpty() && own.isEmpty()) throw new IOException("none of the chosen packs can be read");
        List<Listing> below = new ArrayList<Listing>();
        List<PackSource> belowPacks = new ArrayList<PackSource>();
        for (File f : options.below) {
            if (f == null || f.getAbsoluteFile().equals(target)) continue;
            PackSource p = new PackSource(f, null);
            belowPacks.add(p);
            below.add(maker.listing(p));
        }

        Files.createDirectories(target.getParentFile().toPath());
        File tmp = File.createTempFile("mix", ".tmp", target.getParentFile());
        try {
            int entries;
            try (Zip zip = new Zip(tmp)) {
                JsonObject meta = new JsonObject(), pack = new JsonObject();
                pack.addProperty("pack_format", 1);
                pack.addProperty("description", options.description == null ? "" : options.description);
                meta.add("pack", pack);
                zip.add("pack.mcmeta", meta.toString().getBytes(StandardCharsets.UTF_8));
                zip.add("pack.png", icon(donors, own, request));
                files(zip, donors, below, belowPacks, listener, request);
                zip.add("sources.txt", sources(recipe, donors, own).getBytes(StandardCharsets.UTF_8));
                entries = zip.names.size();
            }
            stop(request);
            if (target.exists() && !options.replace) throw new IOException(target.getName() + " already exists");
            move(tmp, target);
            return new BuildResult(target, entries, new ArrayList<String>(notes));
        } finally {
            tmp.delete();
        }
    }

    /** The drawings that can be read. */
    private List<Drawn.Item> drawn(List<Drawn.Item> all) {
        List<Drawn.Item> out = new ArrayList<Drawn.Item>();
        for (Drawn.Item i : all) {
            Slot slot = i.texture.slot;
            try {
                if (!slot.shared()) {
                    if (Png.size(Files.readAllBytes(i.file.toPath())) == null) throw new IOException("damaged");
                    drawnFiles.put(slot, i);
                } else {
                    Map<Slot, Png> m = drawnAreas.get(slot.paths[0]);
                    if (m == null) drawnAreas.put(slot.paths[0], m = new LinkedHashMap<Slot, Png>());
                    m.put(slot, around(i.texture, reader.decode(Files.readAllBytes(i.file.toPath()))));
                }
                out.add(i);
            } catch (IOException broken) {
                notes.add(i.texture.label + ": your drawing cannot be read, left out");
            }
        }
        return out;
    }

    /** A sheet with only a drawn area on it. */
    private static Png around(Texture t, Png area) throws IOException {
        int k = area.width / t.unitsWide;
        if (k < 1 || area.width != t.unitsWide * k || area.height != t.unitsHigh * k || k * 256 > MAX_SHEET) throw new IOException("wrong size");
        int side = 256 * k;
        int[] out = new int[side * side];
        for (int y = 0; y < area.height; y++) System.arraycopy(area.argb, y * area.width, out, (t.top * k + y) * side + t.left * k, area.width);
        return new Png(side, side, out);
    }

    private void drawnFiles(Zip zip) throws IOException {
        for (Map.Entry<Slot, Drawn.Item> e : drawnFiles.entrySet()) {
            byte[] data = Files.readAllBytes(e.getValue().file.toPath());
            File animation = e.getValue().animation();
            // every place the game or a mod may look for it, so nothing below wins over it
            for (String path : e.getKey().paths) {
                zip.add(PackFiles.ASSETS + path, data);
                if (animation.isFile()) zip.add(PackFiles.ASSETS + path + ".mcmeta", Files.readAllBytes(animation.toPath()));
            }
        }
    }

    /** Whether something a pack adds through a rule or model would hide a drawing. */
    private boolean hides(PackFiles pack, Listing.Companion c) {
        for (Slot s : drawnFiles.keySet()) if (c.part.covers(s.part)) try {
            if (c.kind == Listing.Companion.MODEL ? scanner.models.replaces(pack, c.path, s) : scanner.rules.replaces(pack, c, s)) return true;
        } catch (IOException unreadable) {
            return false;
        }
        return false;
    }

    private static void move(File tmp, File target) throws IOException {
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void stop(Request request) throws IOException {
        if (request != null && request.cancelled()) throw new IOException("cancelled");
    }

    /** The pack behind every choice; a pack that is gone is looked for among the others by what it showed. */
    private Map<Part, Donor> donors(Map<Part, Recipe.Choice> choices, Request request) throws IOException {
        Map<String, Donor> open = new LinkedHashMap<String, Donor>();
        Map<Part, Donor> out = new LinkedHashMap<Part, Donor>();
        for (Map.Entry<Part, Recipe.Choice> e : choices.entrySet()) {
            stop(request);
            Part part = e.getKey();
            Recipe.Choice c = e.getValue();
            PackSource pack = null;
            if (c.isDefault) {
                if (!reader.hasVanilla()) notes.add(part.label + ": the game's own files cannot be read, so it stays as it is");
                else pack = Reader.VANILLA;
            } else {
                File f = new File(c.packPath);
                if (!c.packPath.isEmpty() && f.exists()) pack = new PackSource(f, c.packName);
                else {
                    for (PackSource p : maker.packs()) {
                        stop(request);
                        if (!maker.found(p, part, null).id().equals(c.look)) continue;
                        pack = p;
                        notes.add(part.label + ": " + c.packName + " is gone, taken from " + p.name + " which looks the same");
                        break;
                    }
                    if (pack == null) notes.add(part.label + ": left out, " + (c.packName.isEmpty() ? "its pack" : c.packName) + " is gone");
                }
            }
            if (pack == null) continue;
            Donor d = open.get(pack.path());
            if (d == null) {
                Listing l = pack == Reader.VANILLA ? Listing.EMPTY : maker.listing(pack);
                if (l.error != null) {
                    notes.add(part.label + ": left out, " + pack.name + " cannot be read");
                    continue;
                }
                open.put(pack.path(), d = new Donor(pack, l));
            }
            out.put(part, d);
        }
        return out;
    }

    /** The donors that count for a smaller part, the strongest first. */
    private static List<Donor> candidates(Map<Part, Donor> donors, Part part) {
        List<Donor> out = new ArrayList<Donor>(2);
        for (Part p = part; p != null; p = p.parent) {
            Donor d = donors.get(p);
            if (d != null && !out.contains(d)) out.add(d);
        }
        return out;
    }

    private void files(final Zip zip, Map<Part, Donor> donors, List<Listing> below, List<PackSource> belowPacks, BuildListener listener, Request request) throws IOException {
        // shared sheets are put together at the end, when it is known who gives what
        Map<String, Map<Slot, Donor>> sheets = new TreeMap<String, Map<Slot, Donor>>();
        Set<Donor> used = new LinkedHashSet<Donor>();
        final Map<Part, Donor> rulesFrom = new LinkedHashMap<Part, Donor>();
        drawnFiles(zip);
        for (String path : drawnAreas.keySet()) sheets.put(path, new LinkedHashMap<Slot, Donor>());
        for (final Part part : catalogue.all) {
            List<Donor> candidates = candidates(donors, part);
            if (candidates.isEmpty()) continue;
            used.addAll(candidates);
            for (final Slot slot : part.own) {
                if (drawnFiles.containsKey(slot)) continue;
                for (Donor d : candidates) {
                    final Listing.Item item = d.item(slot);
                    if (d.plain() ? reader.vanilla(slot) == null : item == null) continue;
                    if (slot.shared()) {
                        Map<Slot, Donor> m = sheets.get(slot.paths[0]);
                        if (m == null) sheets.put(slot.paths[0], m = new LinkedHashMap<Slot, Donor>());
                        m.put(slot, d);
                    } else {
                        final Set<String> cover = covered(slot, below);
                        d.copies.add(new Copy() {
                            @Override
                            public void run(Reader.Source from) throws IOException {
                                slot(zip, from, slot, item == null ? slot.paths[slot.paths.length - 1] : item.path(), cover);
                            }
                        });
                    }
                    break;
                }
            }
            // font pages and colour maps: whatever the packs have, each from the stronger choice
            Set<String> taken = new HashSet<String>();
            for (Donor d : candidates) {
                Set<String> own = new HashSet<String>();
                for (final Listing.Item i : d.listing.items) {
                    if (i.slot.part != part || i.slot.id < catalogue.slots.size() || taken.contains(plainName(i.path()))) continue;
                    own.add(plainName(i.path()));
                    final Set<String> cover = new LinkedHashSet<String>();
                    for (Listing l : below) for (Listing.Item o : l.items)
                        if (o.slot.part == part && plainName(o.path()).equals(plainName(i.path())) && d.item(o.slot) == null) cover.add(o.path());
                    d.copies.add(new Copy() {
                        @Override
                        public void run(Reader.Source from) throws IOException {
                            copy(zip, from, i.path(), i.path());
                            for (String other : cover) copy(zip, from, i.path(), other);
                        }
                    });
                }
                taken.addAll(own);
            }
            for (int world = 0; world < 2; world++) if (catalogue.sky(world) == part) sky(zip, candidates, world, below);
            for (Donor d : candidates) {
                if (!d.plain() && !has(d, part)) continue;
                rulesFrom.put(part, d);
                break;
            }
        }
        for (Map.Entry<Part, Donor> e : rulesFrom.entrySet()) companions(zip, e.getKey(), e.getValue());

        int done = 0, total = used.size() + sheets.size() + 1;
        for (Donor d : used) {
            stop(request);
            if (listener != null) listener.progress(done, total);
            done++;
            try (Reader.Source from = reader.new Source(d.pack)) {
                for (Copy c : d.copies) {
                    stop(request);
                    c.run(from);
                }
            }
        }
        for (Map.Entry<String, Map<Slot, Donor>> e : sheets.entrySet()) {
            stop(request);
            if (listener != null) listener.progress(done, total);
            done++;
            sheet(zip, e.getKey(), e.getValue(), belowPacks);
        }
        hide(zip, rulesFrom.keySet(), below, belowPacks);
        if (listener != null) listener.progress(total, total);
    }

    /** A path without the folder that says who reads it: the same file can lie in "mcpatcher", "optifine" or "textures". */
    private static String plainName(String path) {
        return path.substring(path.indexOf('/') + 1);
    }

    private boolean has(Donor d, Part part) {
        for (Listing.Item i : d.listing.items) if (i.slot.part == part) return true;
        for (Listing.Companion c : d.listing.companions) if (c.part == part) return true;
        for (int world = 0; world < 2; world++) if (catalogue.sky(world) == part && !d.listing.sky[world].isEmpty()) return true;
        return false;
    }

    /** The slot's other paths that a pack below the mix uses, which would win over the chosen file. */
    private static Set<String> covered(Slot slot, List<Listing> below) {
        if (slot.paths.length == 1) return Collections.emptySet();
        Set<String> out = new LinkedHashSet<String>();
        for (Listing l : below) for (Listing.Item i : l.items) if (i.slot == slot) out.add(i.path());
        return out;
    }

    private void slot(Zip zip, Reader.Source from, Slot slot, String path, Set<String> cover) throws IOException {
        copy(zip, from, path, path);
        for (String other : slot.paths) if (!other.equals(path) && !other.contains("/sky/") && from.has(other)) copy(zip, from, other, other);
        for (String other : cover) copy(zip, from, path, other);
        // a sun or moon is looked for in the sky folder when there is a custom sky, else beside the plain ones
        if (slot.paths[0].contains("/sky/")) {
            copy(zip, from, path, slot.paths[0]);
            copy(zip, from, path, slot.paths[slot.paths.length - 1]);
        }
    }

    /** Copies a file, for pictures with the animation file beside it. */
    private void copy(Zip zip, Reader.Source from, String path, String to) throws IOException {
        if (zip.names.contains(PackFiles.ASSETS + to)) return;
        byte[] data;
        try {
            data = from.read(path, PackFiles.MAX_OTHER);
        } catch (IOException broken) {
            notes.add(from.pack.name + ": " + path.substring(path.lastIndexOf('/') + 1) + " cannot be read, left out");
            return;
        }
        if (path.endsWith(".png") && Png.size(data) == null) {
            notes.add(from.pack.name + ": " + path.substring(path.lastIndexOf('/') + 1) + " is damaged, left out");
            return;
        }
        zip.add(PackFiles.ASSETS + to, data);
        if (path.endsWith(".png") && from.has(path + ".mcmeta")) try {
            zip.add(PackFiles.ASSETS + to + ".mcmeta", from.read(path + ".mcmeta", PackFiles.MAX_TEXT));
        } catch (IOException broken) {
            notes.add(from.pack.name + ": the animation of " + path.substring(path.lastIndexOf('/') + 1) + " cannot be read");
        }
    }

    private void sky(final Zip zip, List<Donor> candidates, final int world, List<Listing> below) {
        Donor from = null;
        for (Donor d : candidates) if (d.plain() || !d.listing.sky[world].isEmpty()) {
            from = d;
            break;
        }
        if (from == null) return;
        final String folder = "mcpatcher/sky/world" + world + "/";
        final Set<String> hidden = new LinkedHashSet<String>();
        // layers of the packs below that the chosen sky does not replace would shine through
        for (Listing l : below) for (Listing.Layer layer : l.sky[world]) hidden.add(layer.properties);
        final List<Listing.Layer> layers = from.listing.sky[world];
        from.copies.add(new Copy() {
            @Override
            public void run(Reader.Source source) throws IOException {
                Map<String, String> pictures = new LinkedHashMap<String, String>();
                for (Listing.Layer l : layers) {
                    String name = pictures.get(l.picture);
                    if (name == null) {
                        pictures.put(l.picture, name = "sky" + l.index + ".png");
                        copy(zip, source, l.picture, folder + name);
                    }
                    if (!zip.names.contains(PackFiles.ASSETS + folder + name)) continue;
                    Properties p = Props.read(source.files(), l.properties);
                    p.setProperty("source", "./" + name);
                    zip.add(PackFiles.ASSETS + folder + "sky" + l.index + ".properties", Props.write(p));
                }
                for (String path : hidden) zip.add(PackFiles.ASSETS + path, "# hidden by the mix\nstartFadeIn=off\n".getBytes(StandardCharsets.US_ASCII));
            }
        });
    }

    private void companions(final Zip zip, final Part part, final Donor d) {
        for (final Listing.Companion c : d.listing.companions) {
            if (c.part != part) continue;
            if (c.kind == Listing.Companion.NOTE) {
                notes.add(d.pack.name + ": " + c.path);
                continue;
            }
            final String tag = Hash.hex(Hash.of(d.pack.file.getName() + "|" + part.id)).substring(0, 8);
            d.copies.add(new Copy() {
                @Override
                public void run(final Reader.Source from) throws IOException {
                    if (from.files() != null && hides(from.files(), c)) return;
                    Models.Out out = new Models.Out() {
                        @Override
                        public void copy(String to, String path) throws IOException {
                            MixBuilder.this.copy(zip, from, path, to);
                        }

                        @Override
                        public void write(String to, byte[] data) throws IOException {
                            zip.add(PackFiles.ASSETS + to, data);
                        }
                    };
                    try {
                        if (c.kind == Listing.Companion.COPY) out.copy(c.path, c.path);
                        else if (c.kind == Listing.Companion.MODEL) scanner.models.carry(from.files(), c.path, part, tag, out);
                        else {
                            String note = scanner.rules.carry(from.files(), c, tag, out);
                            if (note != null) notes.add(d.pack.name + ": " + note);
                        }
                    } catch (IOException left) {
                        notes.add(d.pack.name + ": " + c.path.substring(c.path.lastIndexOf('/') + 1) + " was left out");
                    }
                }
            });
        }
    }

    /** Switches off what packs below the mix add to the chosen parts through rules and models of their own. */
    private void hide(Zip zip, Set<Part> parts, List<Listing> below, List<PackSource> belowPacks) throws IOException {
        try (Reader.Source plain = reader.new Source(Reader.VANILLA)) {
            for (int i = 0; i < below.size(); i++) hide(zip, parts, below.get(i), belowPacks.get(i), plain);
        }
    }

    private void hide(Zip zip, Set<Part> parts, Listing l, PackSource from, Reader.Source plain) throws IOException {
        PackFiles pack = null;
        try {
            for (Listing.Companion c : l.companions) {
                boolean drawn = false;
                if (!parts.contains(c.part)) for (Slot s : drawnFiles.keySet()) drawn |= c.part.covers(s.part);
                if (drawn && pack == null) try {
                    pack = PackFiles.open(from.file);
                } catch (IOException gone) {
                    drawn = false;
                }
                if (!parts.contains(c.part) && !(drawn && hides(pack, c)) || zip.names.contains(PackFiles.ASSETS + c.path)) continue;
                if (c.kind == Listing.Companion.CTM || c.kind == Listing.Companion.CIT || c.kind == Listing.Companion.ANIM)
                    zip.add(PackFiles.ASSETS + c.path, "# hidden by the mix\nmethod=none\n".getBytes(StandardCharsets.US_ASCII));
                else if (c.kind == Listing.Companion.MODEL && plain.has(c.path)) zip.add(PackFiles.ASSETS + c.path, plain.read(c.path, PackFiles.MAX_TEXT));
            }
        } finally {
            if (pack != null) pack.close();
        }
    }

    // ---- shared sheets

    private void sheet(Zip zip, String path, Map<Slot, Donor> chosen, List<PackSource> below) throws IOException {
        Map<PackSource, Png> pictures = new LinkedHashMap<PackSource, Png>();
        Set<PackSource> broken = new HashSet<PackSource>();
        for (Donor d : chosen.values()) if (!pictures.containsKey(d.pack) && !broken.contains(d.pack)) {
            Png p = open(d.pack, path);
            if (p != null) pictures.put(d.pack, p);
            else {
                broken.add(d.pack);
                notes.add(d.pack.name + ": " + path.substring(path.lastIndexOf('/') + 1) + " cannot be read, left out");
            }
        }
        Map<Slot, Png> drawn = drawnAreas.get(path);
        if (pictures.isEmpty() && drawn == null) return;
        // the rest of the sheet: what the player sees today, else the game's own, else the first chosen pack's
        Png base = null;
        for (PackSource p : below) if (base == null) base = open(p, path);
        if (base == null) base = open(Reader.VANILLA, path);
        if (base == null) base = pictures.isEmpty() ? new Png(256, 256, new int[256 * 256]) : pictures.values().iterator().next();

        List<Png> all = new ArrayList<Png>(pictures.values());
        all.add(base);
        if (drawn != null) all.addAll(drawn.values());
        int w = side(all, true), h = side(all, false);
        int[] out = new int[w * h];
        int[][] everything = {{0, 0, 256, 256}};
        draw(out, w, h, base, everything);
        for (Map.Entry<Slot, Donor> e : chosen.entrySet()) {
            Png p = pictures.get(e.getValue().pack);
            if (p != null) draw(out, w, h, p, e.getKey().copy);
        }
        if (drawn != null) for (Map.Entry<Slot, Png> e : drawn.entrySet()) draw(out, w, h, e.getValue(), e.getKey().view);
        zip.add(PackFiles.ASSETS + path, Png.write(w, h, out));
    }

    private Png open(PackSource pack, String path) {
        try (Reader.Source s = reader.new Source(pack)) {
            return s.has(path) ? s.picture(path) : null;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * The side of the finished sheet: the smallest one every source fits into without uneven pixels, as long as that is
     * not much larger than the largest source.
     */
    private static int side(List<Png> all, boolean width) {
        int largest = 0, common = 1;
        for (Png p : all) {
            int s = width ? p.width : p.height;
            largest = Math.max(largest, s);
        }
        // whole steps, so the rectangles of the sheet end between pixels
        largest = Math.min(MAX_SHEET, (largest + 255) / 256 * 256);
        for (Png p : all) {
            int s = width ? p.width : p.height;
            if (s % 256 != 0) return largest;
            int step = s / 256, a = common, b = step;
            while (b != 0) {
                int t = a % b;
                a = b;
                b = t;
            }
            common = common / a * step;
            if (common * 256 > Math.max(2048, largest)) return largest;
        }
        return common * 256;
    }

    /** Copies rectangles between sheets of different sizes, each target pixel from the source pixel under its middle. */
    private static void draw(int[] out, int w, int h, Png from, int[][] rects) {
        for (int[] rect : rects) {
            int[] t = Print.pixels(rect, w, h);
            for (int y = t[1]; y < t[1] + t[3]; y++) {
                int sy = (int) ((2L * y + 1) * from.height / (2L * h));
                for (int x = t[0]; x < t[0] + t[2]; x++) out[y * w + x] = from.argb[sy * from.width + (int) ((2L * x + 1) * from.width / (2L * w))];
            }
        }
    }

    // ---- the pack's own picture and list

    private static final String[] ICON_ORDER = {"swords", "blocks", "food", "armor", "hearts", "sky", "tools", "bow", "throwables", "potions", "crosshair", "inventory", "hotbar", "mobs"};

    /** Up to four of the chosen looks. */
    private byte[] icon(Map<Part, Donor> donors, List<Drawn.Item> own, Request request) {
        List<Part> parts = new ArrayList<Part>();
        for (String id : ICON_ORDER) for (Part p : donors.keySet()) if ((p.parent == null ? p : p.parent).id.equals(id) && !parts.contains(p)) {
            parts.add(p);
            break;
        }
        for (Part p : donors.keySet()) if (!parts.contains(p)) parts.add(p);
        List<Picture> shown = new ArrayList<Picture>();
        for (Drawn.Item i : own) if (shown.size() < (donors.isEmpty() ? 4 : 2)) try {
            Png p = reader.decode(Files.readAllBytes(i.file.toPath()));
            p = Previews.fit(p.argb, p.width, p.width, i.texture.strips() && p.height % p.width == 0 ? p.width : p.height, 64);
            shown.add(new Picture(i.texture.label, p.width, p.height, p.argb));
        } catch (IOException gone) {
            // then without it
        }
        for (Part p : parts) {
            Donor d = donors.get(p);
            if (shown.size() == 4 || d.plain() || !p.hasPictures()) continue;
            Grouper.Found f = maker.found(d.pack, p, request);
            List<Previews.Shot> plan = Previews.plan(p, catalogue, f, Collections.<Slot>emptyList());
            if (plan.isEmpty()) continue;
            List<Picture> one = Previews.draw(plan.subList(0, 1), reader, store, request);
            if (!one.isEmpty()) shown.add(one.get(0));
        }
        int size = 128, cell = shown.size() == 1 ? 128 : 64;
        int[] out = new int[size * size];
        java.util.Arrays.fill(out, 0xFF1B1E26);
        for (int i = 0; i < shown.size(); i++) {
            Picture p = shown.get(i);
            int room = cell - 8, longest = Math.max(p.width, p.height), grow = Math.max(1, room / longest);
            Png small = longest <= room ? null : Previews.fit(p.argb, p.width, p.width, p.height, room);
            int[] px = small == null ? p.argb : small.argb;
            int pw = small == null ? p.width : small.width, ph = small == null ? p.height : small.height;
            if (small != null) grow = 1;
            int x0 = i % 2 * 64 + (cell - pw * grow) / 2, y0 = (shown.size() == 2 ? 32 : i / 2 * 64) + (cell - ph * grow) / 2;
            for (int y = 0; y < ph * grow; y++) for (int x = 0; x < pw * grow; x++) {
                int at = (y0 + y) * size + x0 + x;
                out[at] = Previews.over(px[y / grow * pw + x / grow], out[at]);
            }
        }
        return Png.write(size, size, out);
    }

    private String sources(Recipe recipe, Map<Part, Donor> donors, List<Drawn.Item> own) {
        StringBuilder b = new StringBuilder("Where every part of this pack comes from. The pictures belong to the makers of these packs.\r\n\r\n");
        if (!recipe.name().isEmpty()) b.append(recipe.name().replaceAll("[\\r\\n]", " ")).append("\r\n\r\n");
        for (Map.Entry<Part, Donor> e : donors.entrySet()) {
            Part p = e.getKey();
            b.append(p.parent == null ? "" : p.parent.label + " / ").append(p.label).append(": ")
                    .append(e.getValue().plain() ? "the game's own" : e.getValue().pack.name + " (" + e.getValue().pack.file.getName() + ")").append("\r\n");
        }
        for (Drawn.Item i : own) {
            Drawn.Origin from = i.from();
            Part other = from == null ? null : catalogue.part(from.part);
            b.append(i.texture.label).append(other == null ? ": drawn in the Pack Maker" : ": the look of " + other.label + (from.pack.isEmpty() ? "" : " from " + from.pack)).append("\r\n");
        }
        return b.toString();
    }
}
