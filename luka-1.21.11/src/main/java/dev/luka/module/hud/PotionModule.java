package dev.luka.module.hud;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.effect.MobEffectInstance;

/** Active potion effects with level and time left. */
public final class PotionModule extends HudModule {
    private final Setting.Toggle level = add(new Setting.Toggle("Show level", true, "Speed II instead of Speed"));
    private final Setting.Toggle icons = add(new Setting.Toggle("Show icons", true, ""));
    private final Setting.Color timeColor = add(new Setting.Color("Time colour", 0xFFAAAAAA, ""));
    private final Setting.Color lowColor = add(new Setting.Color("Running out colour", 0xFFFF5555, "Time colour in the last 10 seconds"));

    private static final String[] ROMAN = {"", " II", " III", " IV", " V", " VI", " VII", " VIII", " IX", " X"};

    public PotionModule() { super("Potion status", "Your active effects and their time", true, 0.005f, 0.80f); }

    @Override
    protected boolean visible(boolean editor) {
        return editor || (mc.player != null && !mc.player.getActiveEffects().isEmpty());
    }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        List<String[]> rows = new ArrayList<>();
        List<net.minecraft.resources.Identifier> sprites = new ArrayList<>();
        if (mc.player != null) {
            for (MobEffectInstance e : mc.player.getActiveEffects()) {
                sprites.add(net.minecraft.client.gui.Gui.getMobEffectSprite(e.getEffect()));
                String name = e.getEffect().value().getDisplayName().getString();
                int amp = e.getAmplifier();
                if (level.on() && amp > 0) name += amp < ROMAN.length ? ROMAN[amp] : " " + (amp + 1);
                String time;
                if (e.isInfiniteDuration()) time = "\u221E"; // vanilla's effect.duration.infinite
                else {
                    int s = e.getDuration() / 20;
                    time = (s / 60) + ":" + String.format("%02d", s % 60);
                }
                rows.add(new String[]{name, time, e.isInfiniteDuration() || e.getDuration() > 200 ? "" : "low"});
            }
        }
        if (rows.isEmpty() && editor) {
            rows.add(new String[]{"Speed II", "1:30", ""});
            sprites.add(net.minecraft.client.gui.Gui.getMobEffectSprite(net.minecraft.world.effect.MobEffects.SPEED));
        }
        // more effects than fit on screen as two-line rows: one line each (name and time side by side, a small icon)
        if (rows.size() * 22 - 3 > g.guiHeight() - 4) {
            int tx = icons.on() ? 11 : 0;
            int w = 0, y = 0;
            for (int i = 0; i < rows.size(); i++) {
                String[] r = rows.get(i);
                if (icons.on()) g.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, sprites.get(i), 0, y, 9, 9);
                text(g, r[0], tx, y, color());
                int nx = tx + textWidth(r[0]) + 4;
                text(g, r[1], nx, y, r[2].isEmpty() ? timeColor.get() : lowColor.get());
                w = Math.max(w, nx + textWidth(r[1]));
                y += 10;
            }
            size(Math.max(w, 1), Math.max(9, y - 1));
            return;
        }
        // icon: the effect's 18x18 sprite left of its two lines, like vanilla's inventory list
        int tx = icons.on() ? 21 : 0;
        int w = 0, y = 0;
        for (int i = 0; i < rows.size(); i++) {
            String[] r = rows.get(i);
            if (icons.on()) g.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, sprites.get(i), 0, y, 18, 18);
            text(g, r[0], tx, y, color());
            text(g, r[1], tx, y + 10, r[2].isEmpty() ? timeColor.get() : lowColor.get());
            w = Math.max(w, tx + Math.max(textWidth(r[0]), textWidth(r[1])));
            y += 22;
        }
        size(Math.max(w, 1), Math.max(9, y - 3));
    }
}
