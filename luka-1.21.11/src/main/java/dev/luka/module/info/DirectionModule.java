package dev.luka.module.info;

import dev.luka.module.HudModule;
import net.minecraft.client.gui.GuiGraphics;

/** Compass strip: the way you face in the middle, the neighbouring directions dimmed on each side. */
public final class DirectionModule extends HudModule {
    // Minecraft yaw 0 faces south (+Z), 90 west, 180 north, 270 east
    private static final String[] DIRECTIONS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

    public DirectionModule() { super("Direction", "A compass strip of where you face", false, 0.90f, 0.11f); }

    private int index() {
        if (mc.player == null) return 0;
        double yaw = Math.floorMod((long) Math.floor((mc.player.getYRot() + 180 + 22.5) * 1000), 360_000L) / 1000.0;
        return (int) (yaw / 45) % 8;
    }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        int i = editor && mc.player == null ? 0 : index();
        int w = Math.max(60, textWidth("SW") * 3 + 24);
        size(w, 9);
        String left = DIRECTIONS[(i + 7) % 8], mid = DIRECTIONS[i], right = DIRECTIONS[(i + 1) % 8];
        int c = color();
        int dim = (c & 0xFFFFFF) | (((c >>> 24) * 9 / 16) << 24);
        g.drawString(mc.font, dev.luka.gui.Txt.seq(left), 0, 0, dim, shadow.on());
        text(g, mid, (w - textWidth(mid)) / 2, 0, c);
        g.drawString(mc.font, dev.luka.gui.Txt.seq(right), w - textWidth(right), 0, dim, shadow.on());
    }
}
