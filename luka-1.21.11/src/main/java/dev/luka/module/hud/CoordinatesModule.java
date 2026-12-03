package dev.luka.module.hud;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;

/** X, Y, Z and the direction you face. */
public final class CoordinatesModule extends HudModule {
    private final Setting.Choice layout = add(new Setting.Choice("Layout", "Vertical", "Three stacked lines, or one line (x, y, z)", "Vertical", "Horizontal"));
    private final Setting.Toggle direction = add(new Setting.Toggle("Show direction", true, "The way you face (e.g. NE): under the coordinates, or at the end of the one line"));
    private final Setting.Toggle trend = add(new Setting.Toggle("Show +/- trend", true, "A + or - after each number: does it go up or down if you walk the way you are facing (Y: as you look up or down)"));

    private static final int UP = 0xFF55FF55, DOWN = 0xFFFF6666;

    private static final String[] DIRS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};

    // as on 1.8.9 (5, 27 GUI units at 270 high): a little below the top, clear of the HUD editor's RESET and ADD
    public CoordinatesModule() { super("Coordinates", "Where you are", true, 0.005f, 0.10f); }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        LocalPlayer p = mc.player;
        int x = p == null ? -1200 : (int) Math.floor(p.getX());
        int y = p == null ? 64 : (int) Math.floor(p.getY());
        int z = p == null ? 1200 : (int) Math.floor(p.getZ());
        // which way each number goes when you walk (or look, for Y) the way you face; as in 1.8.9, small parts count as 0
        float yaw = p == null ? 0 : p.getYRot(), pitch = p == null ? 0 : p.getXRot();
        double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch);
        if ("Horizontal".equals(layout.get())) {
            line(g, x, y, z, sign(-Math.sin(ry) * Math.cos(rp)), sign(-Math.sin(rp)), sign(Math.cos(ry) * Math.cos(rp)), yaw);
            return;
        }
        int[] dirs = {sign(-Math.sin(ry) * Math.cos(rp)), sign(-Math.sin(rp)), sign(Math.cos(ry) * Math.cos(rp))};
        String[] lines = {"X: " + x, "Y: " + y, "Z: " + z};
        int w = 0;
        for (int i = 0; i < lines.length; i++) {
            text(g, lines[i], 0, i * 10, color());
            int lw = textWidth(lines[i]);
            if (trend.on()) {
                // room for the sign is kept even when there is none, so the box does not twitch as you turn
                int tx = lw + textWidth(" ");
                if (dirs[i] != 0) text(g, dirs[i] > 0 ? "+" : "-", tx, i * 10, dirs[i] > 0 ? UP : DOWN);
                lw = tx + textWidth("+");
            }
            w = Math.max(w, lw);
        }
        int h = 30;
        if (direction.on()) {
            String d = DIRS[Math.floorMod(Math.round(yaw / 45f), 8)];
            text(g, d, 0, 30, color());
            w = Math.max(w, textWidth(d));
            h = 40;
        }
        size(w, h - 1);
    }

    // the one line's pieces "(x", ", y", ", z" and the whole line, rebuilt only when a number changes
    private String partX, partY, partZ, whole;
    private int builtX, builtY, builtZ;

    /**
     * One line: "(x, y, z)", a coloured + or - right after each number and the direction at the end. The text stays
     * compact; the box keeps room for all three signs and the widest direction, so it does not change size as you turn.
     */
    private void line(GuiGraphics g, int x, int y, int z, int dx, int dy, int dz, float yaw) {
        if (whole == null || x != builtX || y != builtY || z != builtZ) {
            builtX = x; builtY = y; builtZ = z;
            partX = "(" + x;
            partY = ", " + y;
            partZ = ", " + z;
            whole = partX + partY + partZ + ")";
        }
        int w, box; // where the text ends, and the box width (room for all three signs, so it keeps its size as you turn)
        if (trend.on()) {
            w = piece(g, partX, 0, dx);
            w = piece(g, partY, w, dy);
            w = piece(g, partZ, w, dz);
            text(g, ")", w, 0, color());
            w += textWidth(")");
            box = textWidth(whole) + 3 * Math.max(textWidth("+"), textWidth("-"));
        } else {
            text(g, whole, 0, 0, color());
            w = box = textWidth(whole);
        }
        if (direction.on()) {
            int at = w + textWidth(" ");
            text(g, DIRS[Math.floorMod(Math.round(yaw / 45f), 8)], at, 0, color());
            box += textWidth(" ") + Math.max(Math.max(textWidth("NW"), textWidth("SW")), Math.max(textWidth("NE"), textWidth("SE")));
        }
        size(box, 8);
    }

    /** One number, then its coloured + or - right after it (none when you face across that axis); returns where the next starts. */
    private int piece(GuiGraphics g, String s, int at, int dir) {
        text(g, s, at, 0, color());
        at += textWidth(s);
        if (dir == 0) return at;
        String sign = dir > 0 ? "+" : "-";
        text(g, sign, at, 0, dir > 0 ? UP : DOWN);
        return at + textWidth(sign);
    }

    private static int sign(double v) { return v > 0.35 ? 1 : v < -0.35 ? -1 : 0; }
}
