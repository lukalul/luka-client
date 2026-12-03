package dev.luka.module.chat;

import dev.luka.module.Module;
import java.util.List;

/** The chat batch: chat, server and screen tweaks, scoreboard, tab list and boss bar. Menu order. */
public final class Batch {
    private Batch() { }

    public static void register(List<Module> out) {
        out.add(new ChatModule());
        out.add(new ChatMacrosModule());
        out.add(new NickHiderModule());
        out.add(new ScreenshotModule());
        out.add(new NumericalEnchantmentsModule());
        out.add(new ScrollTweaksModule());
        out.add(new ConfirmDisconnectModule());
        out.add(new AutoReconnectModule());
        out.add(new TabListModule());
        out.add(new ScoreboardModule());
        out.add(new BossBarModule());
    }
}
