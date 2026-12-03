package dev.luka.module;

import dev.luka.setting.Setting;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.Minecraft;

/** A luka mod: a card in the luka menu with an on/off switch and its settings. */
public abstract class Module {
    protected final Minecraft mc = Minecraft.getInstance();
    private final String name;
    private final String category;
    private final String description;
    private final boolean enabledByDefault;
    private boolean enabled;
    private final List<Setting<?>> settings = new ArrayList<>();

    protected Module(String name, String category, String description, boolean enabledByDefault) {
        this.name = name;
        this.category = category;
        this.description = description;
        this.enabledByDefault = enabledByDefault;
        this.enabled = enabledByDefault;
    }

    public String name() { return name; }
    public String category() { return category; }
    public String description() { return description; }
    public boolean enabled() { return enabled; }
    /** The on/off switch itself, as saved (a HUD box's hold key can flip {@link #enabled()} for a moment). */
    public final boolean switchedOn() { return enabled; }
    public boolean enabledByDefault() { return enabledByDefault; }
    public List<Setting<?>> settings() { return Collections.unmodifiableList(settings); }

    public void setEnabled(boolean on) {
        if (on == enabled) return;
        enabled = on;
        if (on) onEnable(); else onDisable();
    }

    protected <S extends Setting<?>> S add(S setting) {
        settings.add(setting);
        return setting;
    }

    public Setting<?> setting(String name) {
        for (Setting<?> s : settings) if (s.name().equalsIgnoreCase(name)) return s;
        return null;
    }

    /** A key or mouse button went down outside menus (codes as in Setting.Key). Return true to keep it from the game. */
    public boolean onKey(int code) { return false; }

    protected void onEnable() { }
    protected void onDisable() { }

    /** Every client tick (20 per second), also while off; check {@link #enabled()} where it matters. */
    public void tick() { }

    /**
     * After the config is read: settings saved under older names (a renamed or split setting) can be carried over here.
     * {@code saved} is this module's "settings" object from luka.json.
     */
    public void migrate(com.google.gson.JsonObject saved) { }

    /**
     * Puts the settings of one group next to each other (where the group's first one is), keeping their order otherwise, so
     * the menu draws one heading per group. Settings are found by name, so the order is only what the menu shows.
     */
    public void groupSettings() {
        List<Setting<?>> out = new ArrayList<>(settings.size());
        for (int i = 0; i < settings.size(); i++) {
            Setting<?> s = settings.get(i);
            if (out.contains(s)) continue;
            out.add(s);
            if (s.group().isEmpty()) continue;
            for (int j = i + 1; j < settings.size(); j++) {
                Setting<?> t = settings.get(j);
                if (t.group().equals(s.group()) && t.advanced() == s.advanced() && !out.contains(t)) out.add(t);
            }
        }
        settings.clear();
        settings.addAll(out);
    }
}
