package dev.luka.module.info;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import net.minecraft.client.gui.GuiGraphics;

/** Counts down the server's ender pearl cooldown from the moment your pearl appears (for servers that show none themselves). */
public final class PearlCooldownModule extends HudModule {
    private final Setting.Slider seconds = add(new Setting.Slider("Cooldown", 16, 1, 60, 1, "How long the server makes you wait between pearls, in seconds"));
    private final Setting.Toggle hideWhenReady = add(new Setting.Toggle("Hide when ready", true, "Show nothing while you can throw"));

    private final OwnPearls pearls = new OwnPearls();
    private long readyAt;

    public PearlCooldownModule() { super("Pearl cooldown", "Time until you can throw a pearl again", false, 0.90f, 0.215f); }

    @Override
    public void tick() {
        if (!enabled()) { readyAt = 0; return; }
        if (mc.level == null || mc.player == null) { readyAt = 0; pearls.poll(); return; }
        if (pearls.poll() > 0) readyAt = System.currentTimeMillis() + (long) (seconds.get() * 1000L);
    }

    private boolean active() { return readyAt > System.currentTimeMillis(); }

    @Override
    protected boolean visible(boolean editor) { return editor || !hideWhenReady.on() || active(); }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        long left = readyAt - System.currentTimeMillis();
        boolean on = left > 0;
        String s = editor && !on ? "Pearl: 12.3s" : on ? "Pearl: " + (left / 100) / 10.0 + "s" : "Pearl: ready";
        size(Math.max(textWidth(s), textWidth("Pearl: 16.0s")), 9);
        text(g, s, 0, 0, on || editor ? 0xFFFFAA00 : 0xFF55FF55);
    }
}
