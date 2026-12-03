package dev.luka.module;

import dev.luka.module.hud.ArmourModule;
import dev.luka.module.hud.CoordinatesModule;
import dev.luka.module.hud.CpsModule;
import dev.luka.module.hud.FpsModule;
import dev.luka.module.hud.KeystrokesModule;
import dev.luka.module.hud.PotionModule;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Every luka module, in menu order. */
public final class Modules {
    private static final List<Module> ALL = new ArrayList<>();

    private Modules() { }

    public static synchronized void init() {
        if (!ALL.isEmpty()) return;
        ALL.add(new FpsModule());
        ALL.add(new CpsModule());
        ALL.add(new KeystrokesModule());
        ALL.add(new CoordinatesModule());
        ALL.add(new ArmourModule());
        ALL.add(new PotionModule());
        ALL.add(new dev.luka.discord.DiscordStatusModule());
        // further modules come in batches (dev.luka.module.<batch>.Batch.register), found by name so a batch can be
        // built and tested on its own
        for (String batch : BATCHES) {
            try {
                Class.forName("dev.luka.module." + batch + ".Batch").getMethod("register", List.class).invoke(null, ALL);
            } catch (ClassNotFoundException missing) {
                // not written yet
            } catch (Throwable t) {
                dev.luka.Luka.report("batch " + batch, t);
            }
        }
        dev.luka.setting.Groups189.apply(ALL); // 1.8.9's setting headings
        for (Module m : ALL) if (m instanceof HudModule h) h.rememberDefaults();
    }

    private static final String[] BATCHES = {"info", "move", "combat", "chat", "render", "blur", "online"};

    public static List<Module> all() { return Collections.unmodifiableList(ALL); }

    public static Module get(String name) {
        for (Module m : ALL) if (m.name().equalsIgnoreCase(name)) return m;
        return null;
    }

    @SuppressWarnings("unchecked")
    public static <T extends Module> T get(Class<T> type) {
        for (Module m : ALL) if (type.isInstance(m)) return (T) m;
        return null;
    }
}
