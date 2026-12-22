package dev.fastpacks.mix;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;

/** Gets fingerprints and pictures out of packs, through the cache where possible. */
final class Reader {
    /** Pictures above this many pixels share a budget, so several huge skies never fill the memory together. */
    private static final int BIG = 4 << 20;
    /** Stands for the plain game where a pack is expected. */
    static final PackSource VANILLA = new PackSource(new File("vanilla"), "Default");

    /** Skies keep the shape of their three by two sides, finely enough that a single star still counts. */
    private static final int SKY_WIDTH = 384, SKY_HEIGHT = 256;
    /** Pixels kept for comparing: 48 MB at most. */
    private static final int RECENT = 12 << 20;

    private final Catalogue catalogue;
    private final Store store;
    /** The last reduced pictures by where they are: one picture is often compared with several others in a row. */
    private final Map<Long, Png> recent = new LinkedHashMap<Long, Png>(64, 0.75f, true);
    private int recentPixels;
    private final Set<Long> busy = new HashSet<Long>();
    private final VanillaFiles vanilla;
    private final Semaphore big = new Semaphore(Png.MAX_PIXELS, true);
    private final Map<Integer, Print> vanillaPrints = new HashMap<Integer, Print>();

    /** A picture somewhere: enough to read it again when two have to be compared closely. */
    static final class Place {
        final PackSource pack;
        final String path;
        /** Null for a layer of a sky. */
        final Slot slot;

        Place(PackSource pack, String path, Slot slot) {
            this.pack = pack;
            this.path = path;
            this.slot = slot;
        }
    }

    /** An open pack or the plain game, whichever a {@link PackSource} means. */
    final class Source implements Closeable {
        final PackSource pack;
        private PackFiles files;
        private String lastPath;
        private Png last;

        Source(PackSource pack) throws IOException {
            this.pack = pack;
            if (pack != VANILLA) files = PackFiles.open(pack.file);
        }

        byte[] read(String path, int max) throws IOException {
            if (files != null) return files.read(path, max);
            InputStream in = vanilla == null ? null : vanilla.open(PackFiles.ASSETS + path);
            if (in == null) throw new IOException("missing " + path);
            return PackFiles.readAll(in, max);
        }

        boolean has(String path) {
            if (files != null) return files.has(path);
            if (vanilla == null) return false;
            try {
                InputStream in = vanilla.open(PackFiles.ASSETS + path);
                if (in == null) return false;
                in.close();
                return true;
            } catch (IOException e) {
                return false;
            }
        }

        PackFiles files() {
            return files;
        }

        /** The picture; the last one is kept, because a sheet serves several parts in a row. */
        Png picture(String path) throws IOException {
            if (path.equals(lastPath)) return last;
            last = null;
            lastPath = null;
            Png p = decode(read(path, PackFiles.MAX_PICTURE));
            if (p.argb.length <= BIG) {
                last = p;
                lastPath = path;
            }
            return p;
        }

        @Override
        public void close() {
            last = null;
            if (files != null) files.close();
        }
    }

    Reader(Catalogue catalogue, Store store, VanillaFiles vanilla) {
        this.catalogue = catalogue;
        this.store = store;
        this.vanilla = vanilla;
    }

    boolean hasVanilla() {
        return vanilla != null;
    }

    Png decode(byte[] data) throws IOException {
        int[] size = Png.size(data);
        if (size == null) throw new IOException("not a usable picture");
        int pixels = size[0] * size[1];
        if (pixels <= BIG) return Png.read(data);
        big.acquireUninterruptibly(pixels);
        try {
            return Png.read(data);
        } finally {
            big.release(pixels);
        }
    }

    private static long key(long file, Slot slot) {
        return Hash.mix(file, slot.view == null ? slot.picture() ? 1 : 2 : Arrays.deepHashCode(slot.view));
    }

    /** Fingerprints of a pack's files; those that are no usable pictures are left out. */
    Map<Slot, Print> prints(PackSource pack, Listing listing, Collection<Listing.Item> wanted, Request request) {
        Map<Slot, Print> out = new LinkedHashMap<Slot, Print>();
        Map<String, List<Listing.Item>> missing = new LinkedHashMap<String, List<Listing.Item>>();
        for (Listing.Item i : wanted) {
            Print p = store.print(key(i.key, i.slot));
            if (p == null) {
                if (!missing.containsKey(i.path())) missing.put(i.path(), new ArrayList<Listing.Item>(1));
            } else if (p.usable()) out.put(i.slot, p);
        }
        if (missing.isEmpty()) return out;
        // a sheet is unpacked once for all its parts, also those nobody asked for yet
        for (Listing.Item i : listing.items) {
            List<Listing.Item> l = missing.get(i.path());
            if (l != null) l.add(i);
        }
        try (Source source = new Source(pack)) {
            for (Map.Entry<String, List<Listing.Item>> e : missing.entrySet()) {
                if (request != null && request.cancelled()) return out;
                Png picture = null;
                byte[] data = null;
                try {
                    if (e.getValue().get(0).slot.picture()) picture = source.picture(e.getKey());
                    else data = source.read(e.getKey(), PackFiles.MAX_OTHER);
                } catch (IOException broken) {
                    // the game shows its missing texture for these; nobody picks that
                }
                for (Listing.Item i : e.getValue()) {
                    Print p = picture != null ? Print.of(picture, i.slot) : data != null ? Print.ofBytes(data) : Print.BROKEN;
                    store.print(key(i.key, i.slot), p);
                    if (p.usable() && wanted.contains(i)) out.put(i.slot, p);
                }
            }
        } catch (IOException gone) {
            // moved or deleted since it was listed
        }
        return out;
    }

    private static long key(Listing.Layer layer) {
        return Hash.mix(layer.key, 3);
    }

    /** Fingerprints of the layers of a pack's sky, in their order. */
    List<Print> prints(PackSource pack, List<Listing.Layer> layers, Request request) {
        List<Print> out = new ArrayList<Print>(layers.size());
        Source source = null;
        try {
            for (Listing.Layer layer : layers) {
                long key = key(layer);
                Print p = store.print(key);
                if (p == null) {
                    if (request != null && request.cancelled()) return Collections.emptyList();
                    // packs of one maker follow each other and share their skies: the second waits for the first
                    begin(key);
                    try {
                        p = store.print(key);
                        if (p == null) {
                            if (source == null) source = new Source(pack);
                            store.print(key, p = print(source, layer));
                        }
                    } finally {
                        end(key);
                    }
                }
                out.add(p);
            }
        } catch (IOException gone) {
            // moved or deleted since it was listed
            while (out.size() < layers.size()) out.add(Print.BROKEN);
        } finally {
            if (source != null) source.close();
        }
        return out;
    }

    private Print print(Source source, Listing.Layer layer) {
        try {
            byte[] data = source.read(layer.picture, PackFiles.MAX_PICTURE);
            int[] size = Png.size(data);
            Png small = small(data);
            Print p = Print.ofSmall(small, size[0], size[1]);
            keep(place(source.pack, layer.picture, null), small);
            store.thumb(SkyPainter.key(layer), SkyPainter.sides(small));
            return p;
        } catch (IOException broken) {
            return Print.BROKEN;
        }
    }

    /** A sky picture in the one size skies are compared and shown in. */
    private Png small(byte[] data) throws IOException {
        Png p = Png.shrunk(data, SKY_WIDTH, SKY_HEIGHT);
        if (p != null) return p;
        p = decode(data);
        int[] out = new int[SKY_WIDTH * SKY_HEIGHT];
        for (int y = 0; y < SKY_HEIGHT; y++) for (int x = 0; x < SKY_WIDTH; x++) {
            int x0 = (int) ((long) x * p.width / SKY_WIDTH), x1 = Math.max(x0 + 1, (int) ((long) (x + 1) * p.width / SKY_WIDTH));
            int y0 = (int) ((long) y * p.height / SKY_HEIGHT), y1 = Math.max(y0 + 1, (int) ((long) (y + 1) * p.height / SKY_HEIGHT));
            out[y * SKY_WIDTH + x] = Previews.average(p.argb, p.width, x0, y0, x1 - x0, y1 - y0);
        }
        return new Png(SKY_WIDTH, SKY_HEIGHT, out);
    }

    Png sky(Source source, String path) throws IOException {
        return small(source.read(path, PackFiles.MAX_PICTURE));
    }

    private void keep(long key, Png picture) {
        if (picture.argb.length > RECENT / 2) return;
        synchronized (recent) {
            Png old = recent.put(key, picture);
            recentPixels += picture.argb.length - (old == null ? 0 : old.argb.length);
            java.util.Iterator<Png> all = recent.values().iterator();
            while (recentPixels > RECENT && all.hasNext()) {
                recentPixels -= all.next().argb.length;
                all.remove();
            }
        }
    }

    private void begin(long key) {
        synchronized (busy) {
            while (!busy.add(key)) try {
                busy.wait();
            } catch (InterruptedException e) {
                // nobody interrupts these threads; if so, the same work is done twice
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void end(long key) {
        synchronized (busy) {
            busy.remove(key);
            busy.notifyAll();
        }
    }

    /** The plain game's fingerprint of a slot, or null. */
    Print vanilla(Slot slot) {
        if (vanilla == null) return null;
        synchronized (vanillaPrints) {
            if (vanillaPrints.containsKey(slot.id)) return vanillaPrints.get(slot.id);
        }
        Print print = null;
        String path = slot.paths[slot.paths.length - 1];
        try (Source source = new Source(VANILLA)) {
            byte[] data = source.read(path, PackFiles.MAX_OTHER);
            print = slot.picture() ? Print.of(decode(data), slot) : Print.ofBytes(data);
        } catch (IOException none) {
            // sounds and languages are not in the game's own jar
        }
        synchronized (vanillaPrints) {
            vanillaPrints.put(slot.id, print);
        }
        return print;
    }

    /** Whether two pictures with alike coarse colours really look the same. The answer is remembered. */
    boolean close(Print p, Place at, Print q, Place other) {
        long key = Hash.mix(p.a ^ q.a, p.b ^ q.b);
        Boolean known = store.verdict(key);
        if (known != null) return known;
        boolean same = false;
        try {
            same = Print.close(reduced(at), reduced(other));
        } catch (IOException gone) {
            return false;
        }
        store.verdict(key, same);
        return same;
    }

    private static long place(PackSource pack, String path, Slot slot) {
        return Hash.mix(Hash.of(pack.path()), Hash.mix(Hash.of(path), slot == null ? -1 : slot.id));
    }

    private Png reduced(Place at) throws IOException {
        long key = place(at.pack, at.path, at.slot);
        synchronized (recent) {
            Png known = recent.get(key);
            if (known != null) return known;
        }
        Png p;
        try (Source source = new Source(at.pack)) {
            if (at.slot == null) p = sky(source, at.path);
            else {
                Png whole = source.picture(at.path);
                p = Print.reduce(Print.cut(whole, at.slot));
                // packs that share one area of a sheet nearly always share more of them
                if (at.slot.view != null) for (Catalogue.Hit h : catalogue.lookup(at.path)) if (h.slot != at.slot && h.slot.view != null)
                    keep(place(at.pack, at.path, h.slot), Print.reduce(Print.cut(whole, h.slot)));
            }
        }
        keep(key, p);
        return p;
    }
}
