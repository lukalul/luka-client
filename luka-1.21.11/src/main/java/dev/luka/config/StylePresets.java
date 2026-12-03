package dev.luka.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.luka.Luka;
import dev.luka.module.HudModule;
import dev.luka.module.Module;
import dev.luka.module.Modules;
import java.io.File;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Saved looks for the HUD boxes (1.8.9's style presets, top of the settings cog's STYLE tab): Background, Text shadow,
 * Text colour and (luka V2) Background colour, Border and Border colour, applied to every HUD box at once. Kept in config/luka-style-presets.json, in the order they were made.
 */
public final class StylePresets {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private StylePresets() { }

    private static File file() {
        return new File(Config.file().getParentFile(), "luka-style-presets.json");
    }

    /** The file's content, read once (the menu asks every frame); writes go through {@link #write}. */
    private static JsonObject cache;

    private static JsonObject read() {
        if (cache == null) cache = load();
        return cache.deepCopy();
    }

    private static JsonObject load() {
        File f = file();
        if (!f.isFile()) return new JsonObject();
        try (Reader r = Files.newBufferedReader(f.toPath(), StandardCharsets.UTF_8)) {
            JsonObject o = GSON.fromJson(r, JsonObject.class);
            return o == null ? new JsonObject() : o;
        } catch (Exception e) {
            Luka.report("style presets read", e);
            return new JsonObject();
        }
    }

    private static void write(JsonObject o) {
        cache = o.deepCopy();
        File f = file(), tmp = new File(f.getPath() + ".tmp");
        try {
            Files.createDirectories(f.getParentFile().toPath());
            try (Writer w = Files.newBufferedWriter(tmp.toPath(), StandardCharsets.UTF_8)) {
                GSON.toJson(o, w);
            }
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            Luka.report("style presets write", e);
        }
    }

    public static List<String> list() {
        return new ArrayList<>(read().keySet());
    }

    private static HudModule first() {
        for (Module m : Modules.all()) if (m instanceof HudModule h) return h;
        return null;
    }

    private static JsonObject current() {
        JsonObject o = new JsonObject();
        HudModule h = first();
        if (h == null) return o;
        o.addProperty("background", h.background.on());
        o.addProperty("shadow", h.shadow.on());
        o.addProperty("textColor", String.format(Locale.ROOT, "%08X", h.textColor.get()));
        // luka V2: kept only when changed, so presets saved before these existed still match a look that never changed them
        if (!h.backgroundColour.get().equals(h.backgroundColour.defaultValue()))
            o.addProperty("backgroundColor", String.format(Locale.ROOT, "%08X", h.backgroundColour.get()));
        if (h.border.on()) o.addProperty("border", true);
        if (!h.borderColour.get().equals(h.borderColour.defaultValue()))
            o.addProperty("borderColor", String.format(Locale.ROOT, "%08X", h.borderColour.get()));
        return o;
    }

    /** The preset that matches the current look of the boxes, or null. */
    public static String active() {
        JsonObject now = current(), all = read();
        for (String name : all.keySet()) if (all.get(name).equals(now)) return name;
        return null;
    }

    /** Saves the current look as a new preset ("Look 1", "Look 2"...) and returns its name. */
    public static String saveCurrent() {
        JsonObject all = read();
        int n = 1;
        while (all.has("Look " + n)) n++;
        String name = "Look " + n;
        all.add(name, current());
        write(all);
        return name;
    }

    /** Uses this preset on every HUD box. */
    public static void apply(String name) {
        JsonObject p = read().getAsJsonObject(name);
        if (p == null) return;
        try {
            boolean bg = p.get("background").getAsBoolean(), sh = p.get("shadow").getAsBoolean();
            int colour = (int) Long.parseLong(p.get("textColor").getAsString(), 16);
            boolean border = p.has("border") && p.get("border").getAsBoolean();
            Integer bgColour = p.has("backgroundColor") ? (int) Long.parseLong(p.get("backgroundColor").getAsString(), 16) : null;
            Integer borderColour = p.has("borderColor") ? (int) Long.parseLong(p.get("borderColor").getAsString(), 16) : null;
            for (Module m : Modules.all()) {
                if (!(m instanceof HudModule h)) continue;
                h.background.set(bg);
                h.shadow.set(sh);
                h.textColor.set(colour);
                // missing in the preset: the default (as current() leaves defaults out)
                if (bgColour != null) h.backgroundColour.set(bgColour); else h.backgroundColour.reset();
                h.border.set(border);
                if (borderColour != null) h.borderColour.set(borderColour); else h.borderColour.reset();
            }
        } catch (Exception e) {
            Luka.report("style preset " + name, e);
        }
    }

    /** Renames a preset, keeping its place in the list; false when the new name is empty or taken. */
    public static boolean rename(String from, String to) {
        to = to == null ? "" : to.trim();
        JsonObject all = read();
        if (to.isEmpty() || !all.has(from) || (all.has(to) && !to.equals(from))) return false;
        JsonObject out = new JsonObject();
        for (String k : all.keySet()) out.add(k.equals(from) ? to : k, all.get(k));
        write(out);
        return true;
    }

    public static void delete(String name) {
        JsonObject all = read();
        if (all.remove(name) != null) write(all);
    }
}
