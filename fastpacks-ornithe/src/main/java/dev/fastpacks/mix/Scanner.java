package dev.fastpacks.mix;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/** Lists one pack once and sorts its files into the catalogue. */
final class Scanner {
    private static final int MAX_RULES = 4000, MAX_LAYERS = 32;
    private final Catalogue catalogue;
    final Rules rules;
    final Models models;

    Scanner(Catalogue catalogue, Rules rules, Models models) {
        this.catalogue = catalogue;
        this.rules = rules;
        this.models = models;
    }

    /** Never fails: an unreadable pack gives an empty listing that says why. */
    Listing scan(File file) {
        try (PackFiles pack = PackFiles.open(file)) {
            return scan(pack);
        } catch (IOException | RuntimeException | StackOverflowError e) {
            Listing l = new Listing();
            l.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return l;
        }
    }

    Listing scan(PackFiles pack) throws IOException {
        Listing out = new Listing();
        Map<Slot, Listing.Item> best = new HashMap<Slot, Listing.Item>();
        List<PackFiles.Entry> entries = pack.list();
        // rules are read in name order, so a pack always gives the same listing
        Collections.sort(entries, new Comparator<PackFiles.Entry>() {
            @Override
            public int compare(PackFiles.Entry x, PackFiles.Entry y) {
                return x.path.compareTo(y.path);
            }
        });
        Map<String, Long> keys = new HashMap<String, Long>();
        TreeMap<Integer, String>[] sky = skies();
        for (PackFiles.Entry e : entries) {
            String p = e.path;
            if (p.endsWith(".png")) keys.put(p, e.key);
            for (int root = 0; root < 2; root++) for (int world = 0; world < 2; world++) {
                String dir = (root == 0 ? "mcpatcher" : "optifine") + "/sky/world" + world + "/sky";
                if (p.startsWith(dir) && p.endsWith(".properties")) {
                    String n = p.substring(dir.length(), p.length() - 11);
                    if (n.matches("0|[1-9]\\d{0,2}")) sky[root * 2 + world].put(Integer.parseInt(n), p);
                }
            }
        }
        for (int world = 0; world < 2; world++) for (int root = 0; root < 2 && out.sky[world].isEmpty(); root++) layers(pack, sky[root * 2 + world], keys, out.sky[world]);

        int read = 0;
        for (PackFiles.Entry e : entries) {
            String p = e.path;
            if (p.endsWith(".mcmeta") || p.charAt(p.lastIndexOf('/') + 1) == '.') continue;
            for (Catalogue.Hit h : catalogue.lookup(p)) {
                // the game only looks at a sun or moon in the sky folder when the pack has a custom sky
                if (p.contains("/sky/world0/") && out.sky[0].isEmpty()) continue;
                Listing.Item old = best.get(h.slot);
                if (old == null || h.alternative < old.alternative) best.put(h.slot, new Listing.Item(h.slot, h.alternative, e.key));
            }
            Listing.Companion c = null;
            int kind = Rules.kind(p);
            if (kind >= 0) {
                if (kind != Listing.Companion.MOB && ++read > MAX_RULES) continue;
                try {
                    c = rules.classify(pack, kind, p);
                } catch (IOException damaged) {
                    continue;
                }
            } else if (catalogue.modern && Models.isModel(p)) {
                if (++read > MAX_RULES) continue;
                Part owner = models.owner(p, pack);
                if (owner != null) c = model(pack, p, owner);
                else if (p.startsWith("models/block/") && models.inGame(p)) c = new Listing.Companion(Listing.Companion.NOTE, catalogue.part("blocks"),
                        "A block shape used by several parts was left out (" + p.substring(13) + ")");
            } else c = sidecar(p);
            if (c != null) out.companions.add(c);
        }
        out.items.addAll(best.values());
        Collections.sort(out.items, new Comparator<Listing.Item>() {
            @Override
            public int compare(Listing.Item x, Listing.Item y) {
                return Integer.compare(x.slot.id, y.slot.id);
            }
        });
        return out;
    }

    @SuppressWarnings("unchecked")
    private static TreeMap<Integer, String>[] skies() {
        TreeMap<Integer, String>[] out = new TreeMap[4];
        for (int i = 0; i < 4; i++) out[i] = new TreeMap<Integer, String>();
        return out;
    }

    private static void layers(PackFiles pack, TreeMap<Integer, String> files, Map<String, Long> keys, List<Listing.Layer> into) {
        int last = 0;
        for (Map.Entry<Integer, String> e : files.entrySet()) {
            // the game stops looking after a gap of eight numbers
            if (e.getKey() - last > 8 || into.size() >= MAX_LAYERS) break;
            last = e.getKey();
            try {
                Properties p = Props.read(pack, e.getValue());
                SkyRule rule = SkyRule.parse(p, e.getValue());
                if (rule == null || !PackFiles.safe(rule.source) || !pack.has(rule.source)) continue;
                Long key = keys.get(rule.source);
                if (key == null) key = keys.get(rule.source.toLowerCase(java.util.Locale.ROOT));
                into.add(new Listing.Layer(e.getKey(), e.getValue(), rule.source, key == null ? Hash.of(rule.source) : key));
            } catch (IOException damaged) {
                // the game skips it too
            }
        }
    }

    /** Checks now that a model can leave its pack, so the look can say so before it is chosen. */
    private Listing.Companion model(PackFiles pack, String path, Part owner) {
        try {
            models.carry(pack, path, owner, "x", new Models.Out() {
                @Override
                public void copy(String to, String from) {}

                @Override
                public void write(String to, byte[] data) {}
            });
            return new Listing.Companion(Listing.Companion.MODEL, owner, path);
        } catch (IOException unfit) {
            String name = path.substring(path.lastIndexOf('/') + 1, path.length() - 5);
            return new Listing.Companion(Listing.Companion.NOTE, owner, "Model " + name + " left out: " + (unfit instanceof Models.Unfit ? unfit.getMessage() : "it cannot be read"));
        }
    }

    /** Files that only mean something beside a certain texture. */
    private Listing.Companion sidecar(String p) {
        Part part = null;
        if (p.equals("font/glyph_sizes.bin")) part = catalogue.part("font.unicode");
        else if (p.endsWith("font/ascii.properties")) part = catalogue.part("font.main");
        else if (p.endsWith("font/ascii_sga.properties")) part = catalogue.part("font.runes");
        else if (p.endsWith(".png") || p.endsWith(".properties")) part = catalogue.colourCompanion(p);
        return part == null ? null : new Listing.Companion(Listing.Companion.COPY, part, p);
    }
}
