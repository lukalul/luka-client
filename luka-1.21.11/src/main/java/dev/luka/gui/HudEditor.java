package dev.luka.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.luka.Luka;
import dev.luka.config.Config;
import dev.luka.module.HudModule;
import dev.luka.module.Module;
import dev.luka.module.Modules;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The HUD editor, laid out like 1.8.9's (the menu's HUD button): RESET / ADD / DONE / "?" in one bar under the screen centre
 * (RESET puts every box back to its default spot, ADD opens the library of switched-off HUD modules under the bar, DONE goes
 * back), the HUD LAYOUT instructions in the bottom left corner until the editor was left once (then on "?"), lines at the thirds of the
 * screen, every switched-on box with an outline and three buttons (settings cog, eye to hide it, red X to switch it
 * off). Click a box to select it (white outline and four corner handles: drag one to resize), drag to move it (it snaps to
 * the screen edges and centre and to other boxes, with guide lines), arrows nudge the selected box (Shift: 5), Delete
 * switches it off, the wheel over a box resizes it, Ctrl+Z / Ctrl+Y undo and redo, hold right click to peek at the HUD
 * without the editor's lines and buttons. Escape or DONE goes back and saves.
 */
public final class HudEditor extends Screen {
    private static final int ACCENT = LukaMenu.ACCENT, GUIDE = 0xCCB26FFF;
    private static final int LEFT = InputConstants.MOUSE_BUTTON_LEFT, RIGHT = InputConstants.MOUSE_BUTTON_RIGHT;
    private static final String HINT = "DRAG TO MOVE  -  CORNERS RESIZE  -  ARROWS NUDGE  -  CTRL+Z UNDO  -  EYE HIDES  -  RED X TURNS OFF  -  HOLD RIGHT CLICK TO PEEK";

    private final Screen parent;
    private HudModule selected, dragging, resizing;
    private double grabX, grabY;
    private float resizeS0, resizeD0, resizeFx, resizeFy;
    private boolean resizeLeft, resizeTop, moved, peek, peekHeld, libraryOpen;
    private List<Object[]> pending;
    private final ArrayDeque<List<Object[]>> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();

    public HudEditor(Screen parent) {
        super(Component.literal("luka HUD"));
        this.parent = parent;
    }

    // ---- clickable areas, registered while drawing (as in the menu; the bot's menuhits reads them) ----

    private record Hit(String label, int x, int y, int w, int h, IntConsumer action) { }

    private final List<Hit> hits = new ArrayList<>(), drawing = new ArrayList<>();

    private void hit(String label, float x, float y, float w, float h, IntConsumer action) {
        drawing.add(new Hit(label, (int) Math.floor(x), (int) Math.floor(y), Math.max(1, Math.round(w)), Math.max(1, Math.round(h)), action));
    }

    public String hitList() {
        StringBuilder sb = new StringBuilder();
        for (Hit h : hits) sb.append(h.label).append('@').append(h.x).append(',').append(h.y).append(',').append(h.w).append(',').append(h.h).append(" | ");
        return sb.toString();
    }

    private static boolean in(double mx, double my, float x, float y, float w, float h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    private static List<HudModule> boxes() {
        List<HudModule> out = new ArrayList<>();
        for (Module m : Modules.all()) if (m instanceof HudModule h && h.switchedOn()) out.add(h);
        return out;
    }

    private HudModule boxAt(double mx, double my) {
        List<HudModule> list = boxes();
        for (int i = list.size() - 1; i >= 0; i--) {
            HudModule h = list.get(i);
            if (in(mx, my, h.left(width), h.top(height), h.width(), h.height())) return h;
        }
        return null;
    }

    // ---- undo: every box's place, size, switch and eye ----

    private static List<Object[]> snapshot() {
        List<Object[]> out = new ArrayList<>();
        for (Module m : Modules.all()) {
            if (m instanceof HudModule h) out.add(new Object[]{h, h.x, h.y, h.ax, h.ay, h.anchored, h.scale.get(), h.switchedOn(), h.hidden});
        }
        return out;
    }

    private static void restore(List<Object[]> snap) {
        for (Object[] s : snap) {
            HudModule h = (HudModule) s[0];
            h.x = (float) s[1];
            h.y = (float) s[2];
            h.ax = (float) s[3];
            h.ay = (float) s[4];
            h.anchored = (boolean) s[5];
            h.scale.set((float) s[6]);
            if (h.switchedOn() != (boolean) s[7]) h.setEnabled((boolean) s[7]);
            h.hidden = (boolean) s[8];
        }
    }

    private void push(List<Object[]> snap) {
        undo.addLast(snap);
        while (undo.size() > 50) undo.removeFirst();
        redo.clear();
    }

    private void remember() { push(snapshot()); }

    // ---- drawing ----

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        if (minecraft.level == null) super.renderBackground(g, mx, my, delta);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        drawing.clear();
        peek = peekHeld || minecraft.mouseHandler.isRightPressed();
        g.fillGradient(0, 0, width, height, peek ? 0x18000000 : 0x38000000, peek ? 0x28000000 : 0x58000000);
        int tw = width / 3, th = height / 3;
        if (!peek) {
            g.fill(tw, 0, tw + 1, height, 0x3FFFFFFF);
            g.fill(tw * 2, 0, tw * 2 + 1, height, 0x3FFFFFFF);
            g.fill(0, th, width, th + 1, 0x3FFFFFFF);
            g.fill(0, th * 2, width, th * 2 + 1, 0x3FFFFFFF);
        }
        List<HudModule> list = boxes();
        for (HudModule h : list) {
            try {
                h.render(g, width, height, true);
            } catch (Throwable t) {
                Luka.report("HUD editor " + h.name(), t);
            }
        }
        if (!peek) drawEditor(g, list, mx, my);
        hits.clear();
        hits.addAll(drawing);
    }

    private void drawEditor(GuiGraphics g, List<HudModule> list, int mx, int my) {
        HudModule hover = dragging != null ? dragging : resizing != null ? resizing : boxAt(mx, my);
        float gs = (float) minecraft.getWindow().getGuiScale();
        float u = Math.max(1f, Math.min(2f, minecraft.getWindow().getHeight() / 600f));
        int line = gs >= 3 ? 2 : 1;
        int pmx = Math.round(mx * gs), pmy = Math.round(my * gs);
        String tag = null;
        float tagX = 0, tagY = 0, tagBottom = 0;
        g.nextStratum();
        g.pose().pushMatrix();
        g.pose().scale(1f / gs, 1f / gs);
        // boxes: outline (purple, grey while hidden), the hovered one tinted, the selected one with corner handles
        for (HudModule h : list) {
            float x = h.left(width) * gs, y = h.top(height) * gs, w = h.width() * gs, bh = h.height() * gs;
            boolean hot = h == hover;
            if (h.hidden) fill(g, x, y, x + w, y + bh, 0xA0080709);
            if (hot) fill(g, x, y, x + w, y + bh, 0x308942DA);
            int c = h.hidden ? 0xFF5C6370 : ACCENT;
            fill(g, x, y, x + w, y + line, c);
            fill(g, x, y + bh - line, x + w, y + bh, c);
            fill(g, x, y, x + line, y + bh, c);
            fill(g, x + w - line, y, x + w, y + bh, c);
            if (h == selected) {
                fill(g, x - 1, y - 1, x + w + 1, y, 0xFFFFFFFF);
                fill(g, x - 1, y + bh, x + w + 1, y + bh + 1, 0xFFFFFFFF);
                fill(g, x - 1, y, x, y + bh, 0xFFFFFFFF);
                fill(g, x + w, y, x + w + 1, y + bh, 0xFFFFFFFF);
                for (int corner = 0; corner < 4; corner++) {
                    float cx = (corner & 1) == 0 ? x : x + w, cy = corner < 2 ? y : y + bh;
                    float[] r = {cx - 4 * u, cy - 4 * u, 8 * u, 8 * u};
                    fill(g, r[0], r[1], r[0] + r[2], r[1] + r[3], 0xFFFFFFFF);
                    fill(g, r[0] + 1, r[1] + 1, r[0] + r[2] - 1, r[1] + r[3] - 1, ACCENT);
                    final int which = corner;
                    hit("corner:" + h.name() + ":" + corner, r[0] / gs, r[1] / gs, r[2] / gs, r[3] / gs, b -> startResize(h, which, b));
                }
            }
            String action = null;
            for (int i = 0; i < 3; i++) {
                // the three stay on screen for a box at the left or right edge
                float rowX = Math.max(0, Math.min(width * gs - 43 * u, x + w - 43 * u));
                float bx = rowX + i * 15 * u, by = LukaMenu.buttonRowY(h, list, rowX, y, bh, u, gs, width, height), bw = 13 * u, bht = 12 * u;
                boolean over = in(pmx, pmy, bx, by, bw, bht) && dragging == null && resizing == null;
                LukaMenu.round(g, Math.round(bx), Math.round(by), Math.round(bx + bw), Math.round(by + bht), 2, over ? (i == 2 ? 0xFFC42B2B : ACCENT) : 0xF00E0C10);
                if (i == 0) Tex.draw(g, "icons/cog-64.png", Math.round(bx + 2 * u), Math.round(by + u), Math.round(9 * u), Math.round(9 * u), 0xFFFFFFFF);
                else if (i == 1) Tex.draw(g, h.hidden ? "icons/eye-off-64.png" : "icons/eye-64.png", Math.round(bx + 2 * u), Math.round(by + 1.5f * u), Math.round(9 * u), Math.round(9 * u), h.hidden ? 0xB3FFFFFF : 0xFFFFFFFF);
                else {
                    g.pose().pushMatrix();
                    g.pose().translate(bx + bw / 2f, by);
                    g.pose().scale(u, u);
                    LukaMenu.textIn(g, font, Txt.seq("§lX"), 0, 0, 12, over ? 0xFFFFFFFF : 0xFFFF4A4A, true, true);
                    g.pose().popMatrix();
                }
                if (over) action = i == 0 ? "  -  SETTINGS" : i == 1 ? (h.hidden ? "  -  SHOW ON HUD" : "  -  HIDE FROM HUD") : "  -  TURN OFF";
                final int which = i;
                hit("box:" + h.name() + ":" + (i == 0 ? "settings" : i == 1 ? "eye" : "off"), bx / gs, by / gs, bw / gs, bht / gs, b -> {
                    if (b != LEFT) return;
                    if (which == 0) {
                        Config.save();
                        minecraft.setScreen(new LukaMenu(this, h));
                        return;
                    }
                    remember();
                    if (which == 1) h.hidden = !h.hidden;
                    else {
                        h.setEnabled(false);
                        if (selected == h) selected = null;
                    }
                    Config.save();
                });
            }
            if (hot || action != null) {
                tag = h.name() + (action != null ? action : (h.hidden ? "  (HIDDEN)" : "") + String.format(Locale.ROOT, "  %.2fx", h.scale.get()));
                tagX = x;
                tagY = y;
                tagBottom = y + bh;
            }
        }
        if (dragging != null) drawGuides(g, dragging, list, gs);
        if (tag != null) {
            int tw = font.width(Txt.seq(tag));
            float ty = tagY >= 30 * u ? tagY - 30 * u : tagBottom + 17 * u;
            g.pose().pushMatrix();
            g.pose().translate(tagX, ty);
            g.pose().scale(u, u);
            LukaMenu.round(g, 0, 0, tw + 8, 12, 2, 0xE00E0C10);
            LukaMenu.textIn(g, font, Txt.seq(tag), 4, 0, 12, 0xFFFFFFFF, false, false);
            g.pose().popMatrix();
        }
        // the bar, in "ui space" (screen pixels / u) so it reads the same on any GUI scale
        g.pose().scale(u, u);
        float uw = minecraft.getWindow().getWidth() / u, uh = minecraft.getWindow().getHeight() / u;
        float umx = pmx / u, umy = pmy / u;
        // luka V2 (players: "as other clients do it"): the instructions sit in the bottom left corner on a plate, left-aligned,
        // out of the way of the top-centre HUD boxes (boss bar, direction bar). The capitals of the title sit 6 units below
        // the plate's top and those of the last row 6 above its bottom (rows 11 apart, capitals 7 tall in both fonts).
        // UI review 2026-12-03 (as on 1.8.9): RESET / ADD sat on the default FPS box and DONE on CPS. The buttons are one
        // bar under the screen centre (where no HUD box sits by default); the library and the RESET tip open under it
        float k = u / gs; // ui units to GUI units
        float bx = Math.round(uw / 2f - BAR_W / 2f), by = Math.round(uh / 2f + 22);
        LukaMenu.round(g, Math.round(bx - 4), Math.round(by - 4), Math.round(bx + BAR_W + 4), Math.round(by + 24), 4, 0xC00E0C10);
        hit("bar", (bx - 4) * k, (by - 4) * k, (BAR_W + 8) * k, 28 * k, b -> { }); // the plate itself: no box drag starts there
        boolean onReset = in(umx, umy, bx, by, 50, 20);
        bar(g, "RESET", bx, by, 50, 20, umx, umy, false);
        hit("reset", bx * k, by * k, 50 * k, 20 * k, b -> {
            if (b != LEFT) return;
            remember();
            for (HudModule h : boxes()) h.resetLayout();
            Config.save();
        });
        bar(g, libraryOpen ? "CLOSE" : "ADD", bx + 54, by, 50, 20, umx, umy, libraryOpen);
        hit("add", (bx + 54) * k, by * k, 50 * k, 20 * k, b -> { if (b == LEFT) libraryOpen = !libraryOpen; });
        bar(g, "DONE", bx + 108, by, 48, 20, umx, umy, false);
        hit("done", (bx + 108) * k, by * k, 48 * k, 20 * k, b -> { if (b == LEFT) onClose(); });
        boolean onHelp = in(umx, umy, bx + 160, by, 20, 20);
        bar(g, "?", bx + 160, by, 20, 20, umx, umy, false);
        hit("help", (bx + 160) * k, by * k, 20 * k, 20 * k, b -> { });
        // the instructions (bottom left, like other clients): by themselves until the player has left the editor once, then
        // only while the mouse is on "?"
        if (!helpSeen || onHelp) {
            List<String> rows = hintLines(HINT, Math.min(uw - 24, 230));
            int hintW = font.width(Txt.seq("§lHUD LAYOUT"));
            for (String r : rows) hintW = Math.max(hintW, font.width(Txt.seq(r)));
            int plateBottom = Math.round(uh - 6), plateTop = plateBottom - (21 + 11 * rows.size());
            LukaMenu.round(g, 6, plateTop, 6 + hintW + 20, plateBottom, 3, 0xEE0E0C10);
            g.drawString(font, Txt.seq("§lHUD LAYOUT"), 16, plateTop + 6, 0xFFFFFFFF, true);
            int ry = plateTop + 19;
            for (String r : rows) {
                g.drawString(font, Txt.seq(r), 16, ry, 0xFFB2BAC7, true);
                ry += 11;
            }
        }
        if (libraryOpen) drawLibrary(g, umx, umy, k, bx + BAR_W / 2f - 75, by + 26, by - 4, uh);
        else if (onReset) {
            String tip = "EVERY BOX BACK TO ITS DEFAULT PLACE  -  CTRL+Z UNDOES IT";
            int tw = font.width(Txt.seq(tip));
            int tx = Math.round(Math.max(6, bx + BAR_W / 2f - (tw + 10) / 2f)), ty = Math.round(by + 26);
            LukaMenu.round(g, tx, ty, tx + tw + 10, ty + 14, 3, 0xEE0E0C10);
            LukaMenu.textIn(g, font, Txt.seq(tip), tx + 5, ty, 14, 0xFFFFFFFF, false, false);
        }
        g.pose().popMatrix();
    }

    /** Width of the button bar: RESET, ADD, DONE, "?" (ui space). */
    private static final int BAR_W = 50 + 4 + 50 + 4 + 48 + 4 + 20;

    /**
     * UI review 2026-12-03: the HUD LAYOUT help plate shows by itself until the player has left the editor once (saved in
     * luka.json's options by Config), then only while the mouse is on the bar's "?".
     */
    public static volatile boolean helpSeen;

    private void bar(GuiGraphics g, String label, float x, float y, float w, float h, float mx, float my, boolean active) {
        boolean hover = in(mx, my, x, y, w, h);
        int x1 = Math.round(x), y1 = Math.round(y), x2 = Math.round(x + w), y2 = Math.round(y + h);
        LukaMenu.round(g, x1, y1, x2, y2, 2, active ? (hover ? 0x8C7A45B8 : 0x736C36A9) : hover ? 0x33FFFFFF : 0x14FFFFFF);
        LukaMenu.outline(g, x1, y1, x2, y2, hover ? 0x80FFFFFF : 0x4DFFFFFF);
        LukaMenu.textIn(g, font, Txt.seq("§l" + label), (x1 + x2) / 2, y1, y2 - y1, 0xFFFFFFFF, true, true);
    }

    private static List<HudModule> library() {
        List<HudModule> out = new ArrayList<>();
        for (Module m : Modules.all()) if (m instanceof HudModule h && !h.switchedOn()) out.add(h);
        return out;
    }

    /** HUD LIBRARY: the switched-off HUD modules; a click switches one on and puts it on the HUD. */
    private void drawLibrary(GuiGraphics g, float mx, float my, float k, float atX, float below, float barTop, float uh) {
        List<HudModule> mods = library();
        int rows = Math.max(1, mods.size());
        int pw = 150, ph = 24 + rows * 14;
        // under the bar; above it when it does not fit there; at the top when it fits neither way
        int px = Math.round(atX), py = Math.round(below);
        if (py + ph > uh - 4) py = Math.round(barTop - 4 - ph);
        if (py < 4) py = 4;
        LukaMenu.round(g, px, py, px + pw, py + ph, 3, 0xEE0E0C10);
        g.drawString(font, Txt.seq("§lHUD LIBRARY"), px + 6, py + 6, 0xFFFFFFFF, false);
        hit("library", px * k, py * k, pw * k, ph * k, b -> { });
        if (mods.isEmpty()) {
            g.drawString(font, Txt.seq("ALL MODULES ARE ON"), px + 6, py + 22, LukaMenu.MUTED, false);
            return;
        }
        for (int i = 0; i < mods.size(); i++) {
            int ry = py + 20 + i * 14;
            if (in(mx, my, px + 2, ry, pw - 4, 14)) g.fill(px + 2, ry, px + pw - 2, ry + 14, 0xFF322343);
            LukaMenu.textIn(g, font, Txt.seq("§l+"), px + 6, ry, 14, ACCENT, false, false);
            LukaMenu.textIn(g, font, Txt.seq(mods.get(i).name()), px + 18, ry, 14, LukaMenu.LABEL, false, false);
            HudModule h = mods.get(i);
            hit("library:" + h.name(), (px + 2) * k, ry * k, (pw - 4) * k, 14 * k, b -> {
                if (b != LEFT) return;
                remember();
                h.setEnabled(true);
                h.hidden = false;
                Config.save();
            });
        }
    }

    /** Lines where the dragged box lines up with the screen centre or with another box's edges or centre. */
    private void drawGuides(GuiGraphics g, HudModule d, List<HudModule> list, float gs) {
        float x = d.left(width) * gs, y = d.top(height) * gs, w = d.width() * gs, h = d.height() * gs;
        float sw = width * gs, sh = height * gs;
        float[] xs = {x, x + w / 2, x + w}, ys = {y, y + h / 2, y + h};
        for (float v : xs) if (Math.abs(v - sw / 2) < 1.5f * gs) fill(g, sw / 2, 0, sw / 2 + 1, sh, GUIDE);
        for (float v : ys) if (Math.abs(v - sh / 2) < 1.5f * gs) fill(g, 0, sh / 2, sw, sh / 2 + 1, GUIDE);
        for (HudModule o : list) {
            if (o == d) continue;
            float ox = o.left(width) * gs, oy = o.top(height) * gs, ow = o.width() * gs, oh = o.height() * gs;
            float[] oxs = {ox, ox + ow / 2, ox + ow}, oys = {oy, oy + oh / 2, oy + oh};
            for (float a : xs) for (float b : oxs) if (Math.abs(a - b) < 1.5f * gs) fill(g, b, Math.min(y, oy), b + 1, Math.max(y + h, oy + oh), GUIDE);
            for (float a : ys) for (float b : oys) if (Math.abs(a - b) < 1.5f * gs) fill(g, Math.min(x, ox), b, Math.max(x + w, ox + ow), b + 1, GUIDE);
        }
    }

    private static void fill(GuiGraphics g, float x1, float y1, float x2, float y2, int c) {
        g.fill(Math.round(x1), Math.round(y1), Math.round(x2), Math.round(y2), c);
    }

    private List<String> hintLines(String text, float maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String part : text.split(" {2}- {2}")) {
            String next = line.length() == 0 ? part : line + "  -  " + part;
            if (line.length() > 0 && font.width(Txt.seq(next)) > maxWidth) {
                lines.add(line.toString());
                line = new StringBuilder(part);
            } else line = new StringBuilder(next);
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }

    // ---- input ----

    private void startResize(HudModule h, int corner, int button) {
        if (button != LEFT) return;
        resizing = h;
        resizeS0 = h.scale.get();
        int opposite = 3 - corner;
        float x = h.left(width), y = h.top(height);
        resizeFx = (opposite & 1) == 0 ? x : x + h.width();
        resizeFy = opposite < 2 ? y : y + h.height();
        resizeLeft = (corner & 1) == 0;
        resizeTop = corner < 2;
        resizeD0 = Math.max(4f, (float) Math.hypot(lastX - resizeFx, lastY - resizeFy));
        pending = snapshot();
        moved = false;
    }

    private double lastX, lastY;

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        double mx = e.x(), my = e.y();
        lastX = mx;
        lastY = my;
        int b = e.button();
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!in(mx, my, h.x, h.y, h.w, h.h)) continue;
            h.action.accept(b);
            return true;
        }
        if (b == RIGHT) {
            peekHeld = true; // hold right click: the HUD without the editor's lines and buttons
            return true;
        }
        if (b != LEFT) return super.mouseClicked(e, doubleClick);
        HudModule box = boxAt(mx, my);
        selected = box;
        if (box == null) return true;
        dragging = box;
        grabX = mx - box.left(width);
        grabY = my - box.top(height);
        pending = snapshot();
        moved = false;
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        lastX = e.x();
        lastY = e.y();
        if (resizing != null) {
            float d = (float) Math.hypot(e.x() - resizeFx, e.y() - resizeFy);
            float scale = Math.round(resizeS0 * d / resizeD0 / 0.05f) * 0.05f;
            resizing.scale.set(Math.max(0.5f, Math.min(3f, scale)));
            float w = resizing.width(), h = resizing.height();
            resizing.placeAt(resizeLeft ? resizeFx - w : resizeFx, resizeTop ? resizeFy - h : resizeFy, width, height);
            moved = true;
            return true;
        }
        if (dragging != null) {
            float[] box = {(float) (e.x() - grabX), (float) (e.y() - grabY), dragging.width(), dragging.height()};
            List<float[]> others = new ArrayList<>();
            for (HudModule o : boxes()) if (o != dragging) others.add(new float[]{o.left(width), o.top(height), o.width(), o.height()});
            float[] d = snap(box, others, width, height, 3, 4);
            double nx = Math.max(0, Math.min(width - box[2], box[0] + d[0]));
            double ny = Math.max(0, Math.min(height - box[3], box[1] + d[1]));
            dragging.placeAt(nx, ny, width, height);
            moved = true;
            return true;
        }
        return super.mouseDragged(e, dx, dy);
    }

    /** 1.8.9's LayoutMath.snap: the shift that lines the box up with the screen margins/centre or another box (within threshold). */
    static float[] snap(float[] box, List<float[]> others, float sw, float sh, float margin, float threshold) {
        List<float[]> xs = new ArrayList<>(), ys = new ArrayList<>();
        xs.add(new float[]{margin, 0}); xs.add(new float[]{sw / 2, 0}); xs.add(new float[]{sw - margin, 0});
        ys.add(new float[]{margin, 0}); ys.add(new float[]{sh / 2, 0}); ys.add(new float[]{sh - margin, 0});
        for (float[] o : others) {
            xs.add(new float[]{o[0], 0}); xs.add(new float[]{o[0] + o[2] / 2, 0}); xs.add(new float[]{o[0] + o[2], 0});
            xs.add(new float[]{o[0] + o[2], 1}); xs.add(new float[]{o[0], 2});
            ys.add(new float[]{o[1], 0}); ys.add(new float[]{o[1] + o[3] / 2, 0}); ys.add(new float[]{o[1] + o[3], 0});
            ys.add(new float[]{o[1] + o[3], 1}); ys.add(new float[]{o[1], 2});
        }
        float dx = best(box[0], box[2], xs, threshold), dy = best(box[1], box[3], ys, threshold);
        float x = box[0] + dx, y = box[1] + dy;
        if (x < margin) dx += margin - x; else if (x + box[2] > sw - margin) dx += sw - margin - x - box[2];
        if (y < margin) dy += margin - y; else if (y + box[3] > sh - margin) dy += sh - margin - y - box[3];
        return new float[]{dx, dy};
    }

    private static float best(float start, float size, List<float[]> lines, float threshold) {
        float best = 0, bestAbs = threshold + 0.0001f;
        for (float[] line : lines) {
            int kind = (int) line[1];
            float[] own = kind == 0 ? new float[]{start, start + size / 2, start + size} : kind == 1 ? new float[]{start} : new float[]{start + size};
            for (float v : own) {
                float d = line[0] - v;
                if (Math.abs(d) < bestAbs) {
                    bestAbs = Math.abs(d);
                    best = d;
                }
            }
        }
        return best;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (e.button() == RIGHT) peekHeld = false;
        if (dragging != null || resizing != null) {
            if (moved && pending != null) push(pending);
            dragging = null;
            resizing = null;
            pending = null;
            moved = false;
            Config.save();
        }
        return super.mouseReleased(e);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        HudModule box = dragging == null ? boxAt(mx, my) : null;
        if (box == null || sy == 0) return false;
        remember();
        box.scale.set(Math.max(0.5f, Math.min(3f, box.scale.get() + (sy > 0 ? 0.05f : -0.05f))));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (e.hasControlDown() && (e.key() == InputConstants.KEY_Z || e.key() == InputConstants.KEY_Y)) {
            boolean redoing = e.key() == InputConstants.KEY_Y || e.hasShiftDown();
            ArrayDeque<List<Object[]>> from = redoing ? redo : undo, to = redoing ? undo : redo;
            if (!from.isEmpty()) {
                to.addLast(snapshot());
                restore(from.removeLast());
                if (selected != null && !selected.switchedOn()) selected = null;
            }
            return true;
        }
        HudModule h = selected;
        if (h != null) {
            int step = e.hasShiftDown() ? 5 : 1, dx = 0, dy = 0;
            if (e.key() == InputConstants.KEY_LEFT) dx = -step;
            else if (e.key() == InputConstants.KEY_RIGHT) dx = step;
            else if (e.key() == InputConstants.KEY_UP) dy = -step;
            else if (e.key() == InputConstants.KEY_DOWN) dy = step;
            else if (e.key() == InputConstants.KEY_DELETE) {
                remember();
                h.setEnabled(false);
                selected = null;
                return true;
            }
            if (dx != 0 || dy != 0) {
                remember();
                double nx = Math.max(0, Math.min(width - h.width(), h.left(width) + dx));
                double ny = Math.max(0, Math.min(height - h.height(), h.top(height) + dy));
                h.placeAt(nx, ny, width, height);
                return true;
            }
        }
        return super.keyPressed(e);
    }

    @Override
    public void onClose() {
        helpSeen = true;
        Config.save();
        minecraft.setScreen(parent);
    }

    /** Any other way out (a server kick replacing this screen, the game shutting down with it open) saves too. */
    @Override
    public void removed() {
        helpSeen = true;
        Config.save();
        super.removed();
    }
}
