package dev.fastpacks.mix;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 1.8.9 item and block models a pack ships. A model only works together with its parents and their textures, so everything
 * it needs is taken along; whatever belongs to another part goes to a folder of its own with the references rewritten,
 * because the player may pick that other part from a different pack.
 */
final class Models {
    private static final int MAX_DEPTH = 24;
    private final Catalogue catalogue;
    private final VanillaFiles vanilla;
    private final Map<String, Part> owners = new HashMap<String, Part>();
    private static final Part NONE = new Part("", "", null, -1);

    /** Receives the files of a part. */
    interface Out {
        /** Copies a file of the open pack, together with its .mcmeta. */
        void copy(String to, String from) throws IOException;

        void write(String to, byte[] data) throws IOException;
    }

    /** Thrown when a model cannot work outside its pack; the message is shown to the player. */
    static final class Unfit extends IOException {
        Unfit(String why) {
            super(why);
        }
    }

    Models(Catalogue catalogue, VanillaFiles vanilla) {
        this.catalogue = catalogue;
        this.vanilla = vanilla;
    }

    static boolean isModel(String path) {
        return path.endsWith(".json") && (path.startsWith("models/item/") || path.startsWith("models/block/") || path.startsWith("blockstates/"));
    }

    private JsonObject vanilla(String path) {
        if (vanilla == null) return null;
        try {
            InputStream in = vanilla.open(PackFiles.ASSETS + path);
            return in == null ? null : parse(PackFiles.readAll(in, PackFiles.MAX_TEXT));
        } catch (IOException e) {
            return null;
        }
    }

    /** Whether a pack's model shows something else than the texture the game's own model of that name shows. */
    boolean replaces(PackFiles pack, String path, Slot slot) throws IOException {
        String texture = slot.paths[slot.paths.length - 1], name = texture.substring(9, texture.length() - 4);
        if (!path.startsWith("models/item/") && !path.startsWith("models/block/") || !texture.startsWith("textures/items/") && !texture.startsWith("textures/blocks/")) return false;
        JsonObject own = vanilla(path);
        return own != null && own.toString().contains('"' + name + '"') && !new String(pack.read(path, PackFiles.MAX_TEXT), StandardCharsets.UTF_8).contains(name + '"');
    }

    /** Whether the game itself has this model. */
    boolean inGame(String path) {
        return vanilla(path) != null;
    }

    static JsonObject parse(byte[] data) throws IOException {
        try {
            JsonElement e = new JsonParser().parse(new InputStreamReader(new ByteArrayInputStream(data), StandardCharsets.UTF_8));
            if (!e.isJsonObject()) throw new IOException("not an object");
            return e.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException("damaged JSON", e);
        } catch (StackOverflowError e) {
            throw new IOException("damaged JSON");
        }
    }

    /**
     * The part a model file belongs to, judged by the textures the game's own model of that name shows, or null when it is
     * not a model the game asks for by itself. Without the game's files the pack's model is judged.
     */
    Part owner(String path, PackFiles pack) {
        synchronized (owners) {
            Part known = owners.get(path);
            if (known != null) return known == NONE ? null : known;
        }
        JsonObject json = vanilla(path);
        boolean own = json == null && vanilla == null;
        if (own) try {
            json = parse(pack.read(path, PackFiles.MAX_TEXT));
        } catch (IOException e) {
            return null;
        }
        Part part = null;
        if (json != null) {
            Map<Part, Integer> votes = new LinkedHashMap<Part, Integer>();
            vote(json, path.startsWith("blockstates/"), own ? pack : null, votes, 0);
            String name = path.substring(path.lastIndexOf('/') + 1, path.length() - 5);
            Part named = named(name);
            int best = 0;
            for (Map.Entry<Part, Integer> v : votes.entrySet()) {
                int score = v.getValue() * 2 + (v.getKey() == named ? 3 : 0);
                if (score > best) {
                    best = score;
                    part = v.getKey();
                }
            }
            if (part == null && !path.startsWith("models/block/")) part = named;
        }
        if (!own) synchronized (owners) {
            if (owners.size() < 20000) owners.put(path, part == null ? NONE : part);
        }
        return part;
    }

    private Part named(String name) {
        Part p = catalogue.ownerOf("textures/items/" + name + ".png");
        if (p == null) p = catalogue.ownerOf("textures/blocks/" + name + ".png");
        return p != null ? p : GameIds.part(catalogue, name);
    }

    private void vote(JsonObject json, boolean blockstate, PackFiles pack, Map<Part, Integer> votes, int depth) {
        if (depth > MAX_DEPTH) return;
        if (blockstate) {
            JsonElement variants = json.get("variants");
            if (variants == null || !variants.isJsonObject()) return;
            int seen = 0;
            for (Map.Entry<String, JsonElement> e : variants.getAsJsonObject().entrySet()) {
                if (++seen > 64) return;
                JsonElement v = e.getValue().isJsonArray() && e.getValue().getAsJsonArray().size() > 0 ? e.getValue().getAsJsonArray().get(0) : e.getValue();
                String model = v.isJsonObject() ? string(v.getAsJsonObject(), "model") : null;
                JsonObject next = model == null ? null : load("models/block/" + strip(model) + ".json", pack);
                if (next != null) vote(next, false, pack, votes, depth + 1);
            }
            return;
        }
        boolean any = false;
        if (json.has("textures") && json.get("textures").isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("textures").entrySet()) {
                if (!e.getValue().isJsonPrimitive()) continue;
                Part p = catalogue.ownerOf("textures/" + strip(e.getValue().getAsString()) + ".png");
                if (p == null) continue;
                Integer n = votes.get(p);
                votes.put(p, n == null ? 1 : n + 1);
                any = true;
            }
        }
        String parent = string(json, "parent");
        if (!any && parent != null && !parent.startsWith("builtin/")) {
            JsonObject next = load("models/" + strip(parent) + ".json", pack);
            if (next != null) vote(next, false, pack, votes, depth + 1);
        }
    }

    private JsonObject load(String path, PackFiles pack) {
        if (pack != null && pack.has(path)) try {
            return parse(pack.read(path, PackFiles.MAX_TEXT));
        } catch (IOException e) {
            return null;
        }
        return vanilla(path);
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    private static String strip(String name) {
        return name.startsWith("minecraft:") ? name.substring(10) : name;
    }

    /**
     * Takes one model file of {@code part} along with all it needs. Nothing is written when an {@link Unfit} is thrown.
     *
     * @param tag names the folder for what belongs elsewhere
     */
    void carry(PackFiles pack, String path, Part part, String tag, Out out) throws IOException {
        Bundle b = new Bundle(pack, part, tag);
        b.file(path, path, 0);
        for (Map.Entry<String, Object> e : b.files.entrySet()) {
            if (e.getValue() instanceof String) out.copy(e.getKey(), (String) e.getValue());
            else out.write(e.getKey(), (byte[]) e.getValue());
        }
    }

    private final class Bundle {
        private final PackFiles pack;
        private final Part part;
        private final String folder;
        /** Target path to a source path in the pack, or to finished bytes. */
        final Map<String, Object> files = new LinkedHashMap<String, Object>();
        private final Map<String, String> moved = new HashMap<String, String>();

        Bundle(PackFiles pack, Part part, String tag) {
            this.pack = pack;
            this.part = part;
            this.folder = "mix/" + tag + "/";
        }

        void file(String from, String to, int depth) throws IOException {
            if (depth > MAX_DEPTH || files.size() > 2000) throw new Unfit("its parents never end");
            if (files.containsKey(to)) return;
            byte[] raw = pack.read(from, PackFiles.MAX_TEXT);
            JsonObject json;
            try {
                json = parse(raw);
            } catch (IOException e) {
                throw new Unfit("it is damaged");
            }
            files.put(to, raw);
            boolean changed = false;
            if (from.startsWith("blockstates/")) {
                JsonElement variants = json.get("variants");
                if (variants == null || !variants.isJsonObject()) throw new Unfit("it is damaged");
                for (Map.Entry<String, JsonElement> e : variants.getAsJsonObject().entrySet()) {
                    if (e.getValue().isJsonArray()) {
                        JsonArray list = e.getValue().getAsJsonArray();
                        for (JsonElement v : list) changed |= variant(v, depth);
                    } else changed |= variant(e.getValue(), depth);
                }
            } else {
                String parent = string(json, "parent");
                if (parent != null && !strip(parent).startsWith("builtin/")) {
                    String now = model("models/", strip(parent), depth);
                    if (!now.equals(strip(parent))) {
                        json.add("parent", new JsonPrimitive(now));
                        changed = true;
                    }
                }
                if (json.has("textures")) {
                    if (!json.get("textures").isJsonObject()) throw new Unfit("it is damaged");
                    JsonObject textures = json.getAsJsonObject("textures");
                    for (Map.Entry<String, JsonElement> e : textures.entrySet()) {
                        if (!e.getValue().isJsonPrimitive()) throw new Unfit("it is damaged");
                        String name = strip(e.getValue().getAsString());
                        if (name.startsWith("#")) continue;
                        String now = texture(name);
                        if (now.equals(name)) continue;
                        e.setValue(new JsonPrimitive(now));
                        changed = true;
                    }
                }
            }
            if (changed) files.put(to, json.toString().getBytes(StandardCharsets.UTF_8));
        }

        private boolean variant(JsonElement v, int depth) throws IOException {
            if (!v.isJsonObject()) throw new Unfit("it is damaged");
            String name = string(v.getAsJsonObject(), "model");
            if (name == null) throw new Unfit("it is damaged");
            String now = model("models/block/", strip(name), depth);
            if (now.equals(strip(name))) return false;
            v.getAsJsonObject().add("model", new JsonPrimitive(now));
            return true;
        }

        /** The name to use for a model another file refers to. */
        private String model(String base, String name, int depth) throws IOException {
            String path = base + name + ".json";
            if (!pack.has(path)) {
                if (vanilla != null && vanilla(path) == null) throw new Unfit("the pack lacks its model " + name);
                return name;
            }
            if (owner(path, pack) == part) {
                file(path, path, depth + 1);
                return name;
            }
            String target = base + folder + name + ".json";
            file(path, target, depth + 1);
            return folder + name;
        }

        private String texture(String name) throws IOException {
            String known = moved.get(name);
            if (known != null) return known;
            String path = "textures/" + name + ".png", now = name;
            if (!pack.has(path)) {
                if (catalogue.ownerOf(path) == null && !vanillaHas(path)) throw new Unfit("the pack lacks its texture " + name);
            } else if (catalogue.ownerOf(path) != part) {
                now = folder + name;
                files.put("textures/" + now + ".png", path);
            }
            moved.put(name, now);
            return now;
        }

        private boolean vanillaHas(String path) {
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
    }
}
