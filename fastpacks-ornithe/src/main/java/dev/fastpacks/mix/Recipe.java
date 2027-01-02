package dev.fastpacks.mix;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The player's choices: which look for which part. Saved as JSON; fields this version does not know are kept as they are.
 * Not safe to use from several threads.
 */
public final class Recipe {
    /** One chosen look. */
    public static final class Choice {
        /** {@link Look#id} of the chosen look. */
        public final String look;
        /** The pack it was taken from; empty for the default look. */
        public final String packPath, packName;
        public final boolean isDefault;

        Choice(String look, String packPath, String packName, boolean isDefault) {
            this.look = look;
            this.packPath = packPath;
            this.packName = packName;
            this.isDefault = isDefault;
        }
    }

    private final JsonObject json;

    public Recipe() {
        this(new JsonObject());
        json.addProperty("format", 1);
    }

    private Recipe(JsonObject json) {
        this.json = json;
    }

    /** A missing file is an empty recipe; a damaged one an IOException. */
    public static Recipe load(File file) throws IOException {
        if (!file.isFile()) return new Recipe();
        if (file.length() > 4 << 20) throw new IOException("recipe too large");
        return parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
    }

    static Recipe parse(String text) throws IOException {
        try {
            Recipe r = new Recipe(new JsonParser().parse(text).getAsJsonObject());
            r.particles();
            return r;
        } catch (RuntimeException e) {
            throw new IOException("damaged recipe", e);
        } catch (StackOverflowError e) {
            throw new IOException("damaged recipe");
        }
    }

    /** Sharpness was part of the crits once, and what has names of its own now was "Other particles". */
    private void particles() {
        JsonElement e = json.get("parts");
        if (json.has(SINGLE) || e == null || !e.isJsonObject()) return;
        JsonObject parts = e.getAsJsonObject();
        JsonElement crit = parts.get("particles.crit"), rest = parts.remove("particles.rest");
        if (crit != null) parts.add("particles.sharpness", crit);
        if (rest != null) for (String name : Drawn.REST) parts.add("particles." + name, rest);
        if (crit != null || rest != null) json.addProperty(SINGLE, true);
    }

    private static final String SINGLE = "singleParticles";

    public void save(File file) throws IOException {
        File to = file.getAbsoluteFile();
        Files.createDirectories(to.getParentFile().toPath());
        File tmp = new File(to.getParentFile(), to.getName() + ".tmp");
        Files.write(tmp.toPath(), text().getBytes(StandardCharsets.UTF_8));
        Files.move(tmp.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    String text() {
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(json);
    }

    public String name() {
        return text(json, "name");
    }

    public void name(String name) {
        json.addProperty("name", name == null ? "" : name);
    }

    private JsonObject parts() {
        JsonElement e = json.get("parts");
        if (e == null || !e.isJsonObject()) json.add("parts", e = new JsonObject());
        return e.getAsJsonObject();
    }

    /** Chooses a look for its part. */
    public void choose(Look look) {
        JsonObject o = new JsonObject();
        JsonElement old = parts().get(look.part.id);
        if (old != null && old.isJsonObject()) for (Map.Entry<String, JsonElement> e : old.getAsJsonObject().entrySet()) o.add(e.getKey(), e.getValue());
        o.addProperty("look", look.id);
        o.addProperty("default", look.isDefault);
        o.addProperty("pack", look.pack == null ? "" : look.pack.path());
        o.addProperty("packName", look.pack == null ? "" : look.pack.name);
        parts().add(look.part.id, o);
        if (look.part.id.startsWith("particles.")) json.addProperty(SINGLE, true);
    }

    /** Takes the choice for exactly this part back. */
    public void clear(Part part) {
        parts().remove(part.id);
    }

    /** The choice made for exactly this part, or null. */
    public Choice choice(Part part) {
        JsonElement e = parts().get(part.id);
        if (e == null || !e.isJsonObject()) return null;
        JsonObject o = e.getAsJsonObject();
        boolean isDefault = o.has("default") && o.get("default").isJsonPrimitive() && o.get("default").getAsBoolean();
        String look = text(o, "look"), pack = text(o, "pack");
        return !isDefault && look.isEmpty() && pack.isEmpty() ? null : new Choice(look, pack, text(o, "packName"), isDefault);
    }

    /** What counts for a part: its own choice, else the one of its group, else null. */
    public Choice effective(Part part) {
        Choice c = choice(part);
        return c != null || part.parent == null ? c : choice(part.parent);
    }

    public boolean isEmpty() {
        return parts().entrySet().isEmpty();
    }

    public Recipe copy() {
        try {
            return parse(json.toString());
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String text(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    /** Every choice for a part of the catalogue, in the catalogue's order. */
    Map<Part, Choice> all(Catalogue catalogue) {
        Map<Part, Choice> out = new LinkedHashMap<Part, Choice>();
        for (Part p : catalogue.all) {
            Choice c = choice(p);
            if (c != null) out.put(p, c);
        }
        return out;
    }
}
