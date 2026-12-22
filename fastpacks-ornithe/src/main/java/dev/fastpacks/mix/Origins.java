package dev.fastpacks.mix;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Finds what a texture looks like now: the player's drawing, the chosen looks, the packs below, then the game itself. */
final class Origins implements Closeable {
    private final PackMaker maker;
    private final Reader reader;
    private final Recipe recipe;
    private final List<PackSource> below = new ArrayList<PackSource>();
    private final Map<String, Drawn.Item> drawn = new HashMap<String, Drawn.Item>();
    private final Map<String, Reader.Source> open = new HashMap<String, Reader.Source>();

    Origins(PackMaker maker, Reader reader, Recipe recipe, List<File> below, List<Drawn.Item> drawn) {
        this.maker = maker;
        this.reader = reader;
        this.recipe = recipe;
        for (File f : below) if (f != null && f.exists()) this.below.add(new PackSource(f, null));
        for (Drawn.Item i : drawn) this.drawn.put(i.texture.id, i);
    }

    /** A picture and where it was. */
    private static final class Found {
        final Png picture;
        final String animation, from;

        Found(Png picture, String animation, String from) {
            this.picture = picture;
            this.animation = animation;
            this.from = from;
        }
    }

    private List<PackSource> packs(Slot slot, Look look) {
        List<PackSource> out = new ArrayList<PackSource>();
        if (look != null) out.add(look.isDefault ? Reader.VANILLA : look.pack);
        for (Part p = slot.part; p != null; p = p.parent) {
            Recipe.Choice c = recipe.choice(p);
            if (c == null) continue;
            if (c.isDefault) out.add(Reader.VANILLA);
            else if (!c.packPath.isEmpty() && new File(c.packPath).exists()) out.add(new PackSource(new File(c.packPath), c.packName));
        }
        out.addAll(below);
        out.add(Reader.VANILLA);
        return out;
    }

    private Found find(Texture t, Look look) {
        for (PackSource p : packs(t.slot, look)) {
            String path = null;
            if (p == Reader.VANILLA) path = t.slot.paths[t.slot.paths.length - 1];
            else for (Listing.Item i : maker.listing(p).items) if (i.slot == t.slot) path = i.path();
            if (path == null) continue;
            try {
                Reader.Source s = open.get(p.path());
                if (s == null) open.put(p.path(), s = reader.new Source(p));
                if (!s.has(path)) continue;
                Png picture = s.picture(path);
                String animation = t.strips() && s.has(path + ".mcmeta") ? new String(s.read(path + ".mcmeta", PackFiles.MAX_TEXT), StandardCharsets.UTF_8) : null;
                return new Found(picture, animation, p == Reader.VANILLA ? null : p.name);
            } catch (IOException broken) {
                // the next one then, as the game does
            }
        }
        return null;
    }

    private Found drawn(Texture t) {
        Drawn.Item i = drawn.get(t.id);
        if (i == null) return null;
        try {
            Png p = reader.decode(Files.readAllBytes(i.file.toPath()));
            return new Found(p, i.animation().isFile() ? new String(Files.readAllBytes(i.animation().toPath()), StandardCharsets.UTF_8) : null, null);
        } catch (IOException broken) {
            return null;
        }
    }

    /** The game's own size of a texture, or nulls sizes when it has none. */
    private int[] plainSize(Texture t) {
        try (Reader.Source s = reader.new Source(Reader.VANILLA)) {
            int[] size = Png.size(s.read(t.slot.paths[t.slot.paths.length - 1], PackFiles.MAX_PICTURE));
            if (size != null) return t.strips() && size[1] % size[0] == 0 ? new int[] {size[0], size[0]} : size;
        } catch (IOException none) {
            // a texture only packs have
        }
        return new int[2];
    }

    /** @param look start from this look, or null for the player's drawing or what is in use */
    Original original(Texture t, Look look) throws IOException {
        int[] size = t.sheet() ? new int[2] : plainSize(t);
        Found now = find(t, null), start = look == null ? now : find(t, look), own = look == null ? drawn(t) : null;
        Drawing plain = drawing(t, now, size);
        Drawing d;
        if (own == null) d = start == now ? plain.copy() : drawing(t, start, size);
        else if (!t.sheet()) d = drawing(t, own, size);
        else {
            d = plain.copy();
            d.begin(Drawing.ALL);
            d.resize(own.picture.width, own.picture.height);
            System.arraycopy(own.picture.argb, 0, d.argb(0), 0, d.argb(0).length);
            d = d.copy();
        }
        return new Original(t, d, plain, start == null ? null : start.from, own != null, now == null || !t.sheet() ? null : now.picture);
    }

    private static Drawing drawing(Texture t, Found f, int[] size) {
        return Drawing.of(t, f == null ? null : f.picture, f == null ? null : f.animation, size[0], size[1]);
    }

    /** A small picture of a texture; null when it has none. */
    Picture thumb(Texture t, Look look) {
        Found own = look == null ? drawn(t) : null, f = own != null ? own : find(t, look);
        if (f == null) return null;
        Png p = f.picture;
        int w = p.width, h = p.height;
        if (own == null && t.sheet()) {
            Drawing d = Drawing.of(t, p, null, 0, 0);
            p = new Png(w = d.width(), h = d.height(), d.argb(0));
        } else if (t.strips() && h > w && h % w == 0) h = w;
        Png small = Previews.fit(p.argb, p.width, w, h, 48);
        return new Picture(t.label, small.width, small.height, small.argb);
    }

    @Override
    public void close() {
        for (Reader.Source s : open.values()) s.close();
        open.clear();
    }
}
