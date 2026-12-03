package dev.luka.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.luka.Luka;
import dev.luka.module.HudModule;
import dev.luka.module.Module;
import dev.luka.module.Modules;
import dev.luka.setting.Setting;
import java.io.File;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** luka's settings in {@code config/luka.json}: each module's switch, place on the HUD and settings, by name. */
public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private Config() { }

    public static File file() {
        return new File(net.minecraft.client.Minecraft.getInstance().gameDirectory, "config/luka.json");
    }

    public static void load() {
        File f = file();
        if (!f.isFile()) return;
        JsonObject modules;
        try (Reader r = Files.newBufferedReader(f.toPath(), StandardCharsets.UTF_8)) {
            JsonObject root = GSON.fromJson(r, JsonObject.class);
            modules = root == null ? null : root.getAsJsonObject("modules");
            readOptions(root);
        } catch (Exception e) {
            // unreadable (a cut-off write, a typo by hand): keep it beside, since the next save replaces luka.json
            Luka.LOG.warn("Could not read " + f + ": " + e);
            keepBroken(f);
            return;
        }
        if (modules == null) return;
        for (Module m : Modules.all()) {
            // one module at a time: a bad value in one must not cost the settings of every module after it
            try {
                JsonElement entry = modules.get(m.name());
                if (entry == null || !entry.isJsonObject()) continue;
                JsonObject o = entry.getAsJsonObject();
                if (o.has("enabled")) m.setEnabled(o.get("enabled").getAsBoolean());
                if (m instanceof HudModule h) {
                    if (o.has("x")) h.x = o.get("x").getAsFloat();
                    if (o.has("y")) h.y = o.get("y").getAsFloat();
                    h.hidden = o.has("hidden") && o.get("hidden").getAsBoolean();
                    if (o.has("ax") && o.has("ay")) {
                        h.ax = o.get("ax").getAsFloat();
                        h.ay = o.get("ay").getAsFloat();
                        h.anchored = true;
                    } else if (o.has("x") || o.has("y")) {
                        h.ax = h.ay = 0;          // saved before anchors: x, y are the top left corner
                        h.anchored = false;       // the first draw picks the anchor from where the box is
                    }
                }
                JsonElement se = o.get("settings");
                if (se != null && se.isJsonObject()) for (Setting<?> setting : m.settings()) read(setting, se.getAsJsonObject().get(setting.name()));
                if (se != null && se.isJsonObject()) m.migrate(se.getAsJsonObject());
            } catch (Exception e) {
                Luka.LOG.warn("luka: settings of " + m.name() + " in " + f.getName() + " could not be read, defaults kept: " + e);
            }
        }
    }

    /**
     * Client-wide options beside the modules ("options"). The font choice is the player's, not a profile's: a profile
     * loaded later (Profiles) does not change it, only the first read at start does.
     */
    private static void readOptions(JsonObject root) {
        try {
            JsonObject options = root == null ? null : root.getAsJsonObject("options");
            if (options != null && options.has("uiFont") && dev.luka.gui.UiFont.choice < 0) {
                int font = options.get("uiFont").getAsInt();
                if (font == 0 || font == 1) dev.luka.gui.UiFont.choose(font);
            }
            // luka V2: the menu's fades and opening animation (the player's, like the font: read at start only)
            if (options != null && options.has("menuAnimations") && !optionsRead) dev.luka.gui.LukaMenu.animations = options.get("menuAnimations").getAsBoolean();
            // UI review 2026-12-03: the hub's and the HUD editor's help plates were seen once (then only behind "?")
            if (options != null && !optionsRead) {
                if (options.has("hubHelpSeen")) dev.luka.gui.LukaMenu.hubHelpSeen = options.get("hubHelpSeen").getAsBoolean();
                if (options.has("hudHelpSeen")) dev.luka.gui.HudEditor.helpSeen = options.get("hudHelpSeen").getAsBoolean();
            }
        } catch (Exception e) {
            Luka.LOG.warn("luka: options in luka.json could not be read, defaults kept: " + e);
        }
        optionsRead = true;
    }

    /** The client-wide options were read once (at start); a profile loaded later keeps the player's. */
    private static boolean optionsRead;

    private static void keepBroken(File f) {
        try {
            File copy = new File(f.getParentFile(), f.getName() + ".broken-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date()));
            Files.copy(f.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            Luka.LOG.warn("luka: kept the unreadable settings file as " + copy.getName());
        } catch (Exception e) {
            Luka.LOG.warn("luka: could not keep a copy of " + f + ": " + e);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void read(Setting setting, JsonElement v) {
        if (v == null || !v.isJsonPrimitive()) return;
        try {
            if (setting instanceof Setting.Toggle) setting.set(v.getAsBoolean());
            else if (setting instanceof Setting.Key) setting.set(v.getAsInt());
            else if (setting instanceof Setting.Slider) setting.set(v.getAsFloat());
            else if (setting instanceof Setting.Color) setting.set((int) Long.parseLong(v.getAsString().replace("#", ""), 16));
            else setting.set(v.getAsString());
        } catch (Exception ignored) {
            // a value from another version: keep the default
        }
    }

    public static void save() {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        JsonObject options = new JsonObject();
        options.addProperty("uiFont", dev.luka.gui.UiFont.choice);
        options.addProperty("menuAnimations", dev.luka.gui.LukaMenu.animations);
        options.addProperty("hubHelpSeen", dev.luka.gui.LukaMenu.hubHelpSeen);
        options.addProperty("hudHelpSeen", dev.luka.gui.HudEditor.helpSeen);
        root.add("options", options);
        JsonObject modules = new JsonObject();
        for (Module m : Modules.all()) {
            JsonObject o = new JsonObject();
            o.addProperty("enabled", m.switchedOn());
            if (m instanceof HudModule h) {
                o.addProperty("x", h.x);
                o.addProperty("y", h.y);
                if (h.hidden) o.addProperty("hidden", true);
                if (h.anchored) {
                    o.addProperty("ax", h.ax);
                    o.addProperty("ay", h.ay);
                }
            }
            JsonObject s = new JsonObject();
            for (Setting<?> setting : m.settings()) {
                Object v = setting.get();
                if (setting instanceof Setting.Color) s.addProperty(setting.name(), String.format("%08X", (Integer) v));
                else if (v instanceof Boolean b) s.addProperty(setting.name(), b);
                else if (v instanceof Number n) s.addProperty(setting.name(), n);
                else s.addProperty(setting.name(), String.valueOf(v));
            }
            o.add("settings", s);
            modules.add(m.name(), o);
        }
        root.add("modules", modules);
        File f = file();
        try {
            f.getParentFile().mkdirs();
            File tmp = new File(f.getPath() + ".tmp");
            try (Writer w = Files.newBufferedWriter(tmp.toPath(), StandardCharsets.UTF_8)) {
                GSON.toJson(root, w);
            }
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            Luka.LOG.warn("Could not save " + f + ": " + e);
        }
    }
}
