package dev.luka.module.combat;

import com.mojang.blaze3d.platform.InputConstants;
import dev.luka.Luka;
import dev.luka.gui.Txt;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Paints the crosshair canvas pixel by pixel (1.8.9's canvas editor): left click paints, right click erases, dragging paints
 * a continuous line and shift-click draws a straight line from the last cell. Size 11/15/21, Clear, Centre dot, mirrors,
 * Undo (also Ctrl+Z), 8 colour swatches and a real-size preview over a light and a dark backdrop. Nothing is kept until
 * Done (or Enter); Cancel and Esc drop the changes.
 */
final class CrosshairCanvasScreen extends Screen {
    private static final int TEXT = 0xFFFFFFFF;
    private static final int MUTED = 0xFF8E98A8;
    private static final int ACCENT = 0xFF8942DA;
    /** Colours offered next to the grid; picking one sets the crosshair colour (its alpha is kept). */
    private static final int[] PALETTE = {0xFFFFFF, 0x000000, 0xFF3C3C, 0x3CFF5A, 0x3CC8FF, 0xFFE03C, 0xFF5AE6, 0x8942DA};
    /** Backgrounds of the two real-size previews: daylight sky and a dark cave. */
    private static final int[] PREVIEW_BACKS = {0xFF8DB7FF, 0xFF1C1F24};
    private static final int COLUMN = 150;
    private static final int UNDO_LIMIT = 60;

    private final Screen parent;
    private final CrosshairModule module;
    private CrosshairCanvas canvas;
    private int colour;
    private final Deque<CrosshairCanvas> undo = new ArrayDeque<>();

    // layout, in GUI pixels; rebuilt by init (which also runs when the window is resized)
    private int px, py, pw, ph;
    private int gridX, gridY, cellPx;
    private int previewY;
    private final List<Button> buttons = new ArrayList<>();

    // the stroke being painted
    private boolean stroking;
    private int strokeButton;
    private int lastX = -1, lastY = -1;

    /** A clickable label with what it does. */
    private record Button(String label, int x, int y, int w, int h, Runnable action, BooleanSupplier active) { }

    CrosshairCanvasScreen(Screen parent, CrosshairModule module) {
        super(Component.literal("Crosshair canvas"));
        this.parent = parent;
        this.module = module;
        this.canvas = module.canvas().copy();
        this.colour = module.canvasColour();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        pw = Math.min(width - 16, 420);
        ph = Math.min(height - 16, 280);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        layoutGrid();
        buttons.clear();

        int cx = px + pw - 12 - COLUMN;
        int y = py + 38;
        int third = (COLUMN - 8) / 3;
        for (int i = 0; i < CrosshairCanvas.SIZES.length; i++) {
            final int size = CrosshairCanvas.SIZES[i];
            buttons.add(new Button(size + " x " + size, cx + i * (third + 4), y, third, 16, () -> resize(size), () -> canvas.size == size));
        }
        y += 34;
        int half = (COLUMN - 4) / 2;
        buttons.add(new Button("Clear", cx, y, half, 16, () -> edit(() -> canvas.clear()), null));
        buttons.add(new Button("Centre dot", cx + half + 4, y, half, 16, () -> edit(() -> canvas.set(canvas.middle(), canvas.middle(), true)), null));
        y += 20;
        buttons.add(new Button("Mirror L/R", cx, y, half, 16, () -> edit(() -> canvas.mirrorLeftRight()), null));
        buttons.add(new Button("Mirror U/D", cx + half + 4, y, half, 16, () -> edit(() -> canvas.mirrorUpDown()), null));
        y += 20;
        buttons.add(new Button("Mirror both", cx, y, half, 16, () -> edit(() -> {
            canvas.mirrorLeftRight();
            canvas.mirrorUpDown();
        }), null));
        buttons.add(new Button("Undo", cx + half + 4, y, half, 16, this::undo, null));
        // y + 34 is the colour row (drawn by hand), then the previews
        previewY = y + 34 + 14 + 18;

        int by = py + ph - 24;
        buttons.add(new Button("Cancel", px + pw - 12 - 2 * 64 - 6, by, 64, 18, this::cancel, null));
        buttons.add(new Button("Done", px + pw - 12 - 64, by, 64, 18, this::done, () -> true));
    }

    /** The grid takes the room left of the side column, in whole pixels per cell. */
    private void layoutGrid() {
        int room = Math.min(ph - 30 - 28, pw - 12 - 12 - 14 - COLUMN);
        cellPx = Math.max(2, room / canvas.size);
        int side = cellPx * canvas.size;
        gridX = px + 12 + (room - side) / 2;
        gridY = py + 30 + (room - side) / 2;
    }

    // ---- editing ----

    private void remember() {
        undo.push(canvas.copy());
        while (undo.size() > UNDO_LIMIT) undo.removeLast();
    }

    private void edit(Runnable change) {
        remember();
        change.run();
    }

    private void undo() {
        if (undo.isEmpty()) return;
        canvas = undo.pop();
        lastX = lastY = -1;
        layoutGrid();
    }

    private void resize(int size) {
        if (canvas.size == size) return;
        remember();
        canvas = canvas.resized(size);
        lastX = lastY = -1;
        layoutGrid();
    }

    private void done() {
        module.saveCanvas(canvas, colour);
        minecraft.setScreen(parent);
    }

    private void cancel() {
        minecraft.setScreen(parent);
    }

    @Override
    public void onClose() {
        cancel();
    }

    /** The cell under a point, or -1 when it is outside the grid. */
    private int cellX(double mx) {
        int x = Math.floorDiv((int) Math.floor(mx) - gridX, cellPx);
        return x >= 0 && x < canvas.size ? x : -1;
    }

    private int cellY(double my) {
        int y = Math.floorDiv((int) Math.floor(my) - gridY, cellPx);
        return y >= 0 && y < canvas.size ? y : -1;
    }

    /** Sets every cell on the straight line between two cells (Bresenham). */
    private void line(int x0, int y0, int x1, int y1, boolean on) {
        int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1;
        int err = dx + dy;
        while (true) {
            canvas.set(x0, y0, on);
            if (x0 == x1 && y0 == y1) return;
            int e2 = 2 * err;
            if (e2 >= dy) {
                err += dy;
                x0 += sx;
            }
            if (e2 <= dx) {
                err += dx;
                y0 += sy;
            }
        }
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        try {
            int button = e.button();
            double mx = e.x(), my = e.y();
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                for (Button b : buttons) {
                    if (inside(mx, my, b.x(), b.y(), b.w(), b.h())) {
                        b.action().run();
                        return true;
                    }
                }
                int swatch = swatchAt(mx, my);
                if (swatch >= 0) {
                    int alpha = colour >>> 24 == 0 ? 0xFF000000 : colour & 0xFF000000;
                    colour = alpha | PALETTE[swatch];
                    return true;
                }
            }
            if (button != InputConstants.MOUSE_BUTTON_LEFT && button != InputConstants.MOUSE_BUTTON_RIGHT) return false;
            int x = cellX(mx), y = cellY(my);
            if (x < 0 || y < 0) return false;
            remember();
            boolean on = button == InputConstants.MOUSE_BUTTON_LEFT;
            if (e.hasShiftDown() && lastX >= 0 && lastX < canvas.size && lastY >= 0 && lastY < canvas.size) line(lastX, lastY, x, y, on);
            else canvas.set(x, y, on);
            lastX = x;
            lastY = y;
            stroking = true;
            strokeButton = button;
            return true;
        } catch (Throwable t) {
            Luka.report("crosshair canvas click", t);
            return false;
        }
    }

    /** Carries the stroke on to the cell under the mouse while the button is held. */
    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (!stroking || e.button() != strokeButton) return false;
        int x = cellX(e.x()), y = cellY(e.y());
        if (x < 0 || y < 0 || x == lastX && y == lastY) return true;
        boolean on = strokeButton == InputConstants.MOUSE_BUTTON_LEFT;
        if (lastX >= 0) line(lastX, lastY, x, y, on);
        else canvas.set(x, y, on);
        lastX = x;
        lastY = y;
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (stroking && e.button() == strokeButton) stroking = false;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (e.isEscape()) {
            cancel();
            return true;
        }
        if (e.key() == InputConstants.KEY_RETURN || e.key() == InputConstants.KEY_NUMPADENTER) {
            done();
            return true;
        }
        if (e.hasControlDown() && e.key() == InputConstants.KEY_Z) {
            undo();
            return true;
        }
        return super.keyPressed(e);
    }

    // ---- colour row ----

    private int swatchX(int i) {
        return px + pw - 12 - COLUMN + i * 18;
    }

    private int swatchY() {
        return previewY - 18 - 14;
    }

    private int swatchAt(double mx, double my) {
        for (int i = 0; i < PALETTE.length; i++) {
            if (inside(mx, my, swatchX(i), swatchY(), 14, 14)) return i;
        }
        return -1;
    }

    // ---- drawing ----

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        if (minecraft.level == null) g.fillGradient(0, 0, width, height, 0xFF100C13, 0xFF1A1522);
        else g.fillGradient(0, 0, width, height, 0x90000000, 0xC0000000);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        try {
            super.render(g, mx, my, delta);
            panel(g, px, py, px + pw, py + ph);
            text(g, "§lCROSSHAIR CANVAS", px + 12, py + 10, TEXT);
            String which = "Crosshair";
            text(g, which, px + pw - 12 - Txt.width(font, which), py + 10, MUTED);

            drawGrid(g, mx, my);

            int cx = px + pw - 12 - COLUMN;
            text(g, "Size", cx, py + 28, MUTED);
            text(g, "Tools", cx, py + 62, MUTED);
            text(g, "Colour", cx, swatchY() - 10, MUTED);
            text(g, "Real size", cx, previewY - 10, MUTED);
            for (Button b : buttons) {
                boolean active = b.active() != null && b.active().getAsBoolean();
                button(g, b, inside(mx, my, b.x(), b.y(), b.w(), b.h()), active);
            }
            drawSwatches(g, mx, my);
            drawPreviews(g, cx);

            text(g, "Left paint   Right erase   Shift line   Ctrl+Z undo", px + 12, py + ph - 20, 0xFF6C7380);
        } catch (Throwable t) {
            Luka.report("crosshair canvas screen", t);
            minecraft.setScreen(parent);
        }
    }

    private void text(GuiGraphics g, String s, int x, int y, int colour) {
        g.drawString(font, Txt.seq(s), x, y, colour, true);
    }

    /** The dark glass panel the editor sits on. */
    private static void panel(GuiGraphics g, int x1, int y1, int x2, int y2) {
        g.fill(x1 + 1, y1, x2 - 1, y2, 0xF0080709);
        g.fill(x1, y1 + 1, x1 + 1, y2 - 1, 0xF0080709);
        g.fill(x2 - 1, y1 + 1, x2, y2 - 1, 0xF0080709);
        g.fill(x1 + 1, y1, x2 - 1, y1 + 1, 0x5CFFFFFF);
        g.fill(x1 + 1, y2 - 1, x2 - 1, y2, 0x24FFFFFF);
    }

    private void button(GuiGraphics g, Button b, boolean hover, boolean active) {
        int fill = active ? 0xE0412A63 : hover ? 0xC02A2532 : 0xA01A171F;
        g.fill(b.x(), b.y(), b.x() + b.w(), b.y() + b.h(), fill);
        outline(g, b.x(), b.y(), b.x() + b.w(), b.y() + b.h(), active ? ACCENT : hover ? 0x60FFFFFF : 0x30FFFFFF);
        int tw = Txt.width(font, b.label());
        g.drawString(font, Txt.seq(b.label()), b.x() + (b.w() - tw) / 2, b.y() + (b.h() - 8) / 2, active || hover ? TEXT : 0xFFC8CED8, false);
    }

    private static void outline(GuiGraphics g, int x1, int y1, int x2, int y2, int c) {
        g.fill(x1, y1, x2, y1 + 1, c);
        g.fill(x1, y2 - 1, x2, y2, c);
        g.fill(x1, y1 + 1, x1 + 1, y2 - 1, c);
        g.fill(x2 - 1, y1 + 1, x2, y2 - 1, c);
    }

    private void drawGrid(GuiGraphics g, int mx, int my) {
        int size = canvas.size, mid = canvas.middle();
        int side = size * cellPx;
        int gap = cellPx >= 6 ? 1 : 0;
        int ink = colour | 0xFF000000;
        g.fill(gridX - 1, gridY - 1, gridX + side + 1, gridY + side + 1, 0xFF3A3442);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int fill;
                if (canvas.get(x, y)) fill = ink;
                else if (x == mid || y == mid) fill = 0xFF2C2634; // the centre lines, to aim by
                else fill = (x + y & 1) == 0 ? 0xFF1B1720 : 0xFF201C26;
                int l = gridX + x * cellPx, t = gridY + y * cellPx;
                g.fill(l, t, l + cellPx - gap, t + cellPx - gap, fill);
            }
        }
        int ml = gridX + mid * cellPx, mt = gridY + mid * cellPx;
        outline(g, ml - 1, mt - 1, ml + cellPx + 1 - gap, mt + cellPx + 1 - gap, ACCENT);
        int hx = cellX(mx), hy = cellY(my);
        if (hx >= 0 && hy >= 0) {
            int l = gridX + hx * cellPx, t = gridY + hy * cellPx;
            outline(g, l, t, l + cellPx - gap, t + cellPx - gap, 0xC0FFFFFF);
        }
    }

    private void drawSwatches(GuiGraphics g, int mx, int my) {
        int y = swatchY();
        for (int i = 0; i < PALETTE.length; i++) {
            int x = swatchX(i);
            boolean picked = (colour & 0xFFFFFF) == PALETTE[i];
            boolean hover = inside(mx, my, x, y, 14, 14);
            g.fill(x - 1, y - 1, x + 15, y + 15, picked ? 0xFFFFFFFF : hover ? 0xFF8E98A8 : 0xFF3A3442);
            g.fill(x, y, x + 14, y + 14, 0xFF000000 | PALETTE[i]);
        }
    }

    /**
     * The canvas at its in-game size (the module's Scale, one cell per GUI pixel at 1) over a light and a dark backdrop. With
     * "Invert background" on, each pixel shows what the game's inverting draw makes of that backdrop.
     */
    private void drawPreviews(GuiGraphics g, int cx) {
        float s = Math.max(0.5f, module.cellScale());
        int side = (int) Math.ceil(canvas.size * s);
        int box = Math.max(side + 10, 36);
        boolean invert = module.canvasInverted();
        int x0 = cx;
        for (int i = 0; i < PREVIEW_BACKS.length; i++) {
            int back = PREVIEW_BACKS[i];
            int bx = x0 + i * (box + 8), by = previewY;
            if (bx + box > px + pw - 4) break; // a huge scale: show what fits
            g.fill(bx, by, bx + box, by + box, back);
            int pixel = invert ? 0xFF000000 | (~back & 0xFFFFFF) : colour;
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(bx + (box - side) / 2f, by + (box - side) / 2f);
            pose.scale(s, s);
            for (int y = 0; y < canvas.size; y++) {
                int x = 0;
                while (x < canvas.size) {
                    if (!canvas.get(x, y)) { x++; continue; }
                    int start = x;
                    while (x < canvas.size && canvas.get(x, y)) x++;
                    g.fill(start, y, x, y + 1, pixel);
                }
            }
            pose.popMatrix();
        }
        if (invert) text(g, "Inverted", x0 + 2 * (box + 8), previewY + box / 2 - 4, MUTED);
    }
}
