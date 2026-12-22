package dev.fastpacks.mix;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Collects the looks of one part, pack by pack in list order, and keeps one entry for each different look. Every picture
 * first gets a number shared by all pictures of the same slot that look the same; a look is then just a list of numbers.
 */
final class Grouper {
    /** The number of the plain game's own picture. */
    private static final int PLAIN = 1;
    private static final int SKY = 1 << 28;

    /** A different picture of a slot, and where to find it. */
    private static final class Kind {
        final Print print;
        final Reader.Place place;
        final int number;

        Kind(Print print, Reader.Place place, int number) {
            this.print = print;
            this.place = place;
            this.number = number;
        }
    }

    private static final class Pool {
        final List<Kind> kinds = new ArrayList<Kind>();
        final Map<Long, List<Kind>> exact = new HashMap<Long, List<Kind>>();
    }

    /** What a pack has for the part. */
    static final class Found {
        final PackSource pack;
        final Listing listing;
        final Map<Slot, Print> prints;
        /** Usable sky layers per world with their fingerprints; empty when the part has no sky. */
        final List<Listing.Layer> layers = new ArrayList<Listing.Layer>(0);
        final List<Print> layerPrints = new ArrayList<Print>(0);
        final List<Integer> layerWorlds = new ArrayList<Integer>(0);

        Found(PackSource pack, Listing listing, Map<Slot, Print> prints) {
            this.pack = pack;
            this.listing = listing;
            this.prints = prints;
        }

        private Map<Slot, String> paths;

        /** Where the pack keeps a slot. */
        String path(Slot slot) {
            if (paths == null) {
                paths = new HashMap<Slot, String>();
                for (Listing.Item i : listing.items) if (prints.containsKey(i.slot)) paths.put(i.slot, i.path());
            }
            String p = paths.get(slot);
            return p != null ? p : slot.paths[slot.paths.length - 1];
        }

        /** The look's name: what is in it, not where it came from. */
        String id() {
            long h = 7, g = 11;
            for (Map.Entry<Slot, Print> e : prints.entrySet()) {
                long slot = Hash.of(e.getKey().toString());
                h += Hash.mix(slot, e.getValue().a);
                g += Hash.mix(slot + 1, e.getValue().b);
            }
            for (int i = 0; i < layers.size(); i++) h += Hash.mix(layerPrints.get(i).a, layerWorlds.get(i) + 5);
            return Hash.hex(h) + Hash.hex(g);
        }

        long pixels() {
            long sum = 0;
            for (Print p : prints.values()) sum += (long) p.fileWidth * p.fileHeight;
            for (Print p : layerPrints) sum += (long) p.fileWidth * p.fileHeight;
            return sum;
        }
    }

    /** One different look. */
    static final class Group {
        /** Slot number and picture number of every file, sorted. */
        long[] look;
        Found best;
        long bestPixels;
        int bestExtras;
        final List<PackSource> packs = new ArrayList<PackSource>();
        final Set<String> ids = new HashSet<String>();
        /** Made again when the group changed. */
        Look shown;
        long shownPlan;
    }

    private final Part part;
    private final Catalogue catalogue;
    private final Reader reader;
    private final Map<Integer, Pool> pools = new HashMap<Integer, Pool>();
    private final List<Group> groups = new ArrayList<Group>();
    private Look plain;
    /** Looks before any was found to be a repeat. */
    int before;

    Grouper(Part part, Catalogue catalogue, Reader reader) {
        this.part = part;
        this.catalogue = catalogue;
        this.reader = reader;
    }

    /** Adds what a pack has; packs must come in list order for a stable result. */
    void add(Found f) {
        long[] look = new long[f.prints.size() + f.layers.size()];
        int n = 0;
        boolean changes = false;
        for (Map.Entry<Slot, Print> e : f.prints.entrySet()) {
            Slot slot = e.getKey();
            int number = number(slot.id, slot, e.getValue(), new Reader.Place(f.pack, f.path(slot), slot));
            changes |= number != PLAIN;
            look[n++] = (long) slot.id << 32 | number;
        }
        Set<Long> sky = new LinkedHashSet<Long>();
        for (int i = 0; i < f.layers.size(); i++) {
            int number = number(-1, null, f.layerPrints.get(i), new Reader.Place(f.pack, f.layers.get(i).picture, null));
            sky.add((long) (SKY + f.layerWorlds.get(i)) << 32 | number);
        }
        for (long s : sky) look[n++] = s;
        look = Arrays.copyOf(look, n);
        Arrays.sort(look);
        // in the whole group a custom sky is what is seen; other rain below it would show the same picture again, and
        // rain, clouds and snow have parts of their own to choose from
        if (part.isGroup() && !sky.isEmpty()) look = Arrays.copyOfRange(look, sky(look), look.length);
        if (n == 0) return;
        before++;
        // only the game's own pictures: that is the default look
        if (!changes && sky.isEmpty()) return;

        Group into = null;
        for (int i = 0; i < groups.size(); i++) {
            Group g = groups.get(i);
            if (Arrays.equals(g.look, look)) {
                join(g, f);
                return;
            }
            if (inside(look, g.look)) {
                g.packs.add(f.pack);
                g.ids.add(f.id());
                g.shown = null;
                return;
            }
            if (inside(g.look, look)) {
                // the new one shows all of it and more: it takes the place
                if (into == null) {
                    into = g;
                    g.look = look;
                    g.best = null;
                    g.bestPixels = -1;
                } else {
                    into.packs.addAll(g.packs);
                    into.ids.addAll(g.ids);
                    groups.remove(i--);
                }
            }
        }
        if (into == null) {
            into = new Group();
            into.look = look;
            into.bestPixels = -1;
            groups.add(into);
        }
        join(into, f);
    }

    private static void join(Group g, Found f) {
        g.packs.add(f.pack);
        g.ids.add(f.id());
        g.shown = null;
        long pixels = f.pixels();
        int extras = f.listing.companions.size();
        if (g.best == null || pixels > g.bestPixels || pixels == g.bestPixels && extras > g.bestExtras) {
            g.best = f;
            g.bestPixels = pixels;
            g.bestExtras = extras;
        }
    }

    /** Whether everything in {@code a} is the same in {@code b}. A different set of sky layers is always another look. */
    private static boolean inside(long[] a, long[] b) {
        if (a.length >= b.length) return false;
        int sa = sky(a), sb = sky(b);
        if (sa < a.length && !Arrays.equals(Arrays.copyOfRange(a, sa, a.length), Arrays.copyOfRange(b, sb, b.length))) return false;
        int j = 0;
        for (int i = 0; i < sa; i++) {
            while (j < sb && b[j] < a[i]) j++;
            if (j >= sb || b[j++] != a[i]) return false;
        }
        return true;
    }

    private static int sky(long[] look) {
        int n = look.length;
        while (n > 0 && look[n - 1] >>> 32 >= SKY) n--;
        return n;
    }

    private int number(int pool, Slot slot, Print print, Reader.Place place) {
        Pool p = pools.get(pool);
        if (p == null) {
            pools.put(pool, p = new Pool());
            Print plain = slot == null ? null : reader.vanilla(slot);
            if (plain != null && plain.usable()) put(p, plain, new Reader.Place(Reader.VANILLA, slot.paths[slot.paths.length - 1], slot), PLAIN);
        }
        List<Kind> same = p.exact.get(print.a);
        if (same != null) for (Kind k : same) if (k.print.same(print)) return k.number;
        for (Kind k : p.kinds) {
            if (!k.print.maybeClose(print) || !reader.close(k.print, k.place, print, place)) continue;
            // the next copy of these bytes is found at once
            remember(p, new Kind(print, place, k.number));
            return k.number;
        }
        int number = PLAIN + 1 + p.kinds.size();
        put(p, print, place, number);
        return number;
    }

    private static void put(Pool p, Print print, Reader.Place place, int number) {
        Kind k = new Kind(print, place, number);
        p.kinds.add(k);
        remember(p, k);
    }

    private static void remember(Pool p, Kind k) {
        List<Kind> l = p.exact.get(k.print.a);
        if (l == null) p.exact.put(k.print.a, l = new ArrayList<Kind>(1));
        l.add(k);
    }

    /** The looks so far. */
    List<Look> looks() {
        List<Look> out = new ArrayList<Look>(groups.size() + 1);
        if (reader.hasVanilla()) {
            if (plain == null) plain = plain();
            out.add(plain);
        }
        // entries whose first pictures are equal also get one that tells them apart
        Map<Long, List<Group>> alike = new HashMap<Long, List<Group>>();
        Map<Group, List<Slot>> extra = new HashMap<Group, List<Slot>>();
        for (Group g : groups) {
            long key = 1;
            for (int s : Previews.slots(part, catalogue, slotsOf(g))) key = Hash.mix(key, find(g.look, s) + s);
            for (int i = sky(g.look); i < g.look.length; i++) key = Hash.mix(key, g.look[i]);
            List<Group> l = alike.get(key);
            if (l == null) alike.put(key, l = new ArrayList<Group>(1));
            l.add(g);
        }
        for (List<Group> l : alike.values()) for (int i = 1; i < l.size(); i++) for (int j = 0; j < i; j++) tell(l.get(j), l.get(i), extra);
        for (Group g : groups) {
            if (reader.hasVanilla()) tellPlain(g, extra);
            List<Slot> more = extra.get(g);
            long plan = more == null ? 0 : more.hashCode();
            if (g.shown == null || g.shownPlan != plan) {
                g.shown = make(g, more == null ? Collections.<Slot>emptyList() : more);
                g.shownPlan = plan;
            }
            out.add(g.shown);
        }
        return Collections.unmodifiableList(out);
    }

    /** Ores have a part of their own and colour maps say little; among all blocks they are only shown when nothing else differs. */
    private boolean late(Slot s) {
        return part.id.equals("blocks") && (s.part.id.equals("blocks.ores") || s.paths[0].startsWith("textures/colormap/"));
    }

    /** The same against the plain game, which a look often repeats in everything shown first. */
    private void tellPlain(Group g, Map<Group, List<Slot>> extra) {
        if (sky(g.look) < g.look.length) return;
        List<Slot> own = extra.get(g);
        if (own != null) for (Slot s : own) if (find(g.look, s.id) != PLAIN) return;
        for (int s : Previews.slots(part, catalogue, slotsOf(g))) if (find(g.look, s) != PLAIN) return;
        for (int pass = 0; pass < 2; pass++) for (long entry : g.look) {
            Slot s = catalogue.slot((int) (entry >>> 32));
            if ((int) entry == PLAIN || s == null || !s.picture() || pass == 0 && late(s)) continue;
            if (own == null) extra.put(g, own = new ArrayList<Slot>(1));
            own.add(s);
            return;
        }
    }

    private void tell(Group a, Group b, Map<Group, List<Slot>> extra) {
        List<Slot> ea = extra.get(a), eb = extra.get(b);
        if (ea != null) for (Slot s : ea) if (find(a.look, s.id) != find(b.look, s.id)) return;
        if (eb != null) for (Slot s : eb) if (find(a.look, s.id) != find(b.look, s.id)) return;
        for (int pass = 0; pass < 4; pass++) {
            Group g = pass % 2 == 0 ? b : a, o = pass % 2 == 0 ? a : b;
            for (int i = 0; i < sky(g.look); i++) {
                int slot = (int) (g.look[i] >>> 32);
                if (find(o.look, slot) == (int) g.look[i]) continue;
                Slot s = catalogue.slot(slot);
                if (s == null || !s.picture() || pass < 2 && late(s)) continue;
                List<Slot> l = extra.get(g);
                if (l == null) extra.put(g, l = new ArrayList<Slot>(1));
                if (l.size() < Previews.EXTRA) l.add(s);
                // the other one shows its version of the same file, when it has one
                List<Slot> m = extra.get(o);
                if (find(o.look, slot) != 0 && (m == null || m.size() < Previews.EXTRA && !m.contains(s))) {
                    if (m == null) extra.put(o, m = new ArrayList<Slot>(1));
                    m.add(s);
                }
                return;
            }
        }
    }

    private static Set<Integer> slotsOf(Group g) {
        Set<Integer> out = new HashSet<Integer>();
        for (int i = 0; i < sky(g.look); i++) out.add((int) (g.look[i] >>> 32));
        return out;
    }

    private static int find(long[] look, int slot) {
        int lo = 0, hi = look.length - 1;
        while (lo <= hi) {
            int mid = lo + hi >>> 1;
            int s = (int) (look[mid] >>> 32);
            if (s == slot) return (int) look[mid];
            if (s < slot) lo = mid + 1;
            else hi = mid - 1;
        }
        return 0;
    }

    private Look make(Group g, List<Slot> extra) {
        Found f = g.best;
        Set<String> also = new LinkedHashSet<String>(), paths = new HashSet<String>();
        for (PackSource p : g.packs) {
            if (p != f.pack) also.add(p.name);
            paths.add(p.path());
        }
        Set<String> notes = new LinkedHashSet<String>();
        String[] with = {null, "Connected textures included", "Custom item textures included", "Animations included", "Models included", "Extra mob skins included"};
        for (Listing.Companion c : f.listing.companions) {
            if (!part.covers(c.part)) continue;
            if (c.kind == Listing.Companion.NOTE) {
                if (notes.size() < 12) notes.add(c.path);
            } else if (with[c.kind] != null) notes.add(with[c.kind]);
        }
        return new Look(part, f.id(), false, f.pack, new ArrayList<String>(also), resolution(f), f.prints.size() + f.layers.size(), new ArrayList<String>(notes),
                Previews.plan(part, catalogue, f, extra), g.ids, paths);
    }

    private static int resolution(Found f) {
        Map<Integer, Integer> count = new HashMap<Integer, Integer>();
        int best = 0, most = 0;
        for (Map.Entry<Slot, Print> e : f.prints.entrySet()) {
            int nominal = e.getKey().nominalWidth();
            if (nominal == 0) continue;
            int r = Math.max(1, e.getValue().fileWidth * 16 / nominal);
            Integer n = count.get(r);
            count.put(r, n = n == null ? 1 : n + 1);
            if (n > most || n == most && r > best) {
                most = n;
                best = r;
            }
        }
        return best;
    }

    private Look plain() {
        Map<Slot, Print> prints = new LinkedHashMap<Slot, Print>();
        List<Slot> all = new ArrayList<Slot>(part.own);
        for (Part c : part.children) all.addAll(c.own);
        for (Slot s : all) {
            Print p = reader.vanilla(s);
            if (p != null && p.usable()) prints.put(s, p);
        }
        // the plain sky has no files of its own, but it is still something to choose
        Found f = new Found(Reader.VANILLA, Listing.EMPTY, prints);
        return new Look(part, "default", true, null, Collections.<String>emptyList(), resolution(f), prints.size(), Collections.<String>emptyList(),
                Previews.plan(part, catalogue, f, Collections.<Slot>emptyList()), Collections.<String>emptySet(), Collections.<String>emptySet());
    }
}
