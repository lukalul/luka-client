package dev.luka.module.combat;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * Replaces the crosshair with a built-in shape drawn on a grid of cells: cross, diagonal cross, dot, circle or box, or a
 * canvas painted by hand in {@link CrosshairCanvasScreen} ("Custom (canvas)", opened by "Edit canvas"), with size,
 * line width, middle gap, border, colour or background inversion, a colour for aimed-at targets and a low-health tint.
 * "Dynamic" opens it while you move, sprint, jump or fall and right after an attack, closing again over ~150 ms. The
 * game's own rules for when a crosshair shows (first person, spectator, F3) still apply; the attack indicator is untouched.
 */
public final class CrosshairModule extends Module {
    private static final String CROSS = "Cross", DIAGONAL = "Diagonal cross", DOT = "Dot", CIRCLE = "Circle", BOX = "Box";
    static final String CUSTOM = "Custom (canvas)";

    private final Setting.Choice shape = add(new Setting.Choice("Shape", CROSS, "The crosshair's shape: a built-in one, or your own painted canvas",
            CROSS, DIAGONAL, DOT, CIRCLE, BOX, CUSTOM));
    /** Works as a button: switching it on opens the canvas editor and it turns itself back off (tick). */
    private final Setting.Toggle editCanvas = add(new Setting.Toggle("Edit canvas", false,
            "Click to open the canvas editor and paint the crosshair pixel by pixel (shape Custom (canvas))"));
    private final Setting.Color colour = add(new Setting.Color("Colour", 0xFFFFFFFF, "Colour of the crosshair (when it is not inverted)"));
    private final Setting.Toggle invert = add(new Setting.Toggle("Invert background", true,
            "The inverse of what is behind it, like vanilla (ignores the colour)"));
    private final Setting.Slider reach = add(new Setting.Slider("Size", 4F, 1F, 15F, 1F, "Distance from the centre, in cells"));
    private final Setting.Slider lineWidth = add(new Setting.Slider("Line width", 1F, 1F, 7F, 1F, "In cells; even values draw like the next odd one"));
    private final Setting.Slider gap = add(new Setting.Slider("Middle gap", 0F, 0F, 10F, 1F, "Empty cells around the centre (crosses only)"));
    private final Setting.Toggle keepMiddle = add(new Setting.Toggle("Keep middle pixel", false, "Fill the centre even with a gap (crosses only)"));
    private final Setting.Toggle border = add(new Setting.Toggle("Border", false, ""));
    private final Setting.Color borderColour = add(new Setting.Color("Border colour", 0xFF000000, ""));
    private final Setting.Slider scale = add(new Setting.Slider("Scale", 1F, .5F, 4F, .5F, "Size of one cell in GUI pixels"));
    private final Setting.Toggle dynamic = add(new Setting.Toggle("Dynamic", false,
            "Opens while you move, jump or fall and after an attack"));
    private final Setting.Slider dynamicSpread = add(new Setting.Slider("Dynamic spread", 3F, 1F, 10F, .5F,
            "How far it opens at most, in cells"));
    private final Setting.Toggle targetTint = add(new Setting.Toggle("Colour on targets", false,
            "Use the target colour while aiming at a mob or player"));
    private final Setting.Color targetColour = add(new Setting.Color("Target colour", 0xFFFF5555, ""));
    private final Setting.Toggle lowHealth = add(new Setting.Toggle("Low health tint", false, "Recolour the crosshair when health is low"));
    private final Setting.Slider lowHealthAt = add(new Setting.Slider("Low health at", 6F, 1F, 20F, 1F, "Health points at or below which the tint applies"));
    private final Setting.Color lowHealthColour = add(new Setting.Color("Low health colour", 0xFFFF3C3C, ""));
    private final Setting.Toggle thirdPerson = add(new Setting.Toggle("Third person", true, ""));
    /** The painted canvas as text (see CrosshairCanvas); behind MORE OPTIONS, where it can also be copied or pasted. */
    private final Setting.Text drawing = add(Setting.advanced(new Setting.Text("Canvas drawing", CrosshairCanvas.DEFAULT, 1000,
            "The painted canvas as text (size:hex), written by Edit canvas. Paste one here to use someone else's")));

    private String drawnText;
    private CrosshairCanvas drawn;

    private static CrosshairModule instance;
    private static volatile boolean broken;

    // ---- Dynamic: how far open (0 closed .. 1 fully open), eased toward a target from what the player does
    private static final float OPEN_SECONDS = 0.08f, CLOSE_SECONDS = 0.15f, SPRINT_SPEED = 0.28f, DIAGONAL_STEP = 0.70710677f;
    private float open;
    private long lastFrame;
    private static volatile long attackNanos;
    private long seenAttack;
    /** Cells the shape was opened by in the last drawn frame (rig: staticfield ...CrosshairModule|rigSpread). */
    public static volatile float rigSpread;

    /** Your melee attack (InfoHooks.attack): the dynamic crosshair snaps open, then closes. */
    public static void attacked() { attackNanos = System.nanoTime(); }

    public CrosshairModule() {
        super("Crosshair", "VISUALS", "Custom crosshair shapes, sizes and colours", false);
        instance = this;
    }

    /** Runs every tick even while the module is off, so "Edit canvas" always opens the editor. */
    @Override
    public void tick() {
        if (!editCanvas.on()) return;
        editCanvas.set(false);
        try {
            mc.setScreen(new CrosshairCanvasScreen(mc.screen, this));
        } catch (Throwable t) {
            Luka.report("crosshair canvas editor", t);
        }
    }

    // ---- what the canvas editor reads and writes ----

    CrosshairCanvas canvas() {
        String text = drawing.get();
        if (drawn == null || !text.equals(drawnText)) {
            drawn = CrosshairCanvas.decode(text);
            drawnText = text;
        }
        return drawn;
    }

    int canvasColour() { return colour.get(); }
    boolean canvasInverted() { return invert.on(); }
    float cellScale() { return scale.get(); }

    /** The editor's Done: keeps the drawing and colour and switches the shape to the canvas. */
    void saveCanvas(CrosshairCanvas canvas, int colour) {
        drawing.set(canvas.encode());
        this.colour.set(colour);
        shape.set(CUSTOM);
        try {
            dev.luka.config.Config.save();
        } catch (Throwable t) {
            Luka.report("crosshair canvas save", t);
        }
    }

    /** Hud.extractCrosshair, in place of vanilla's crosshair sprite. True when luka drew it. */
    public static boolean drawInstead(GuiGraphics g) {
        CrosshairModule m = instance;
        if (broken || m == null || !m.enabled()) return false;
        try {
            m.draw(g);
            return true;
        } catch (Throwable t) {
            broken = true;
            Luka.report("crosshair", t);
            return false;
        }
    }

    /** Hud.extractCrosshair HEAD: vanilla draws nothing in third person; luka can. */
    public static void thirdPerson(GuiGraphics g) {
        CrosshairModule m = instance;
        if (broken || m == null || !m.enabled() || !m.thirdPerson.on()) return;
        if (m.mc.options == null || m.mc.player == null || m.mc.options.getCameraType().isFirstPerson()) return;
        if (m.mc.player.isSpectator()) return;
        drawInstead(g);
    }

    private void draw(GuiGraphics g) {
        int tint = 0;
        if (lowHealth.on() && mc.player != null && mc.player.getHealth() <= lowHealthAt.get()) tint = lowHealthColour.get();
        else if (targetTint.on()) {
            Entity target = mc.crosshairPickEntity;
            if (target instanceof LivingEntity && !target.isInvisible()) tint = targetColour.get();
        }
        boolean inverted = invert.on() && tint == 0;
        int fillColour = inverted ? 0xFFFFFFFF : tint != 0 ? tint : colour.get();

        // Dynamic: crosses push their arms out (sub-cell, so it moves by screen pixels), box and circle grow by whole cells
        // (their outline stays closed and keeps its width), the dot and the canvas scale about the middle
        String kind = shape.get();
        float spread = dynamic.on() ? openness() * dynamicSpread.get() : 0f;
        if (!dynamic.on()) open = 0;
        rigSpread = spread;
        boolean arms = spread > 0 && (CROSS.equals(kind) || DIAGONAL.equals(kind));
        float grow = 1f;

        int pad = border.on() ? 1 : 0;
        int mid, cells, half = 0;
        boolean[] on;
        if (CUSTOM.equals(kind)) {
            // the painted canvas, one canvas cell per cell, with room for the border around it
            CrosshairCanvas c = canvas();
            mid = c.middle() + pad;
            cells = c.size + 2 * pad;
            on = new boolean[cells * cells];
            for (int y = 0; y < c.size; y++) {
                for (int x = 0; x < c.size; x++) on[(y + pad) * cells + x + pad] = c.get(x, y);
            }
            if (spread > 0) grow = (c.middle() + 0.5f + spread) / (c.middle() + 0.5f);
        } else {
            boolean grows = CIRCLE.equals(kind) || BOX.equals(kind);
            int r = Math.round(reach.get() + (grows ? spread : 0f));
            int width = Math.max(1, Math.round(lineWidth.get()));
            half = width / 2;
            mid = Math.max(r, half) + pad;
            cells = mid * 2 + 1;
            on = grid(cells, mid, r, half);
            if (spread > 0 && DOT.equals(kind)) grow = (half + 0.5f + spread * 0.5f) / (half + 0.5f);
        }
        // per cell: which way it moves when the arms open (-1, 0, 1 on each axis)
        byte[] dir = arms ? directions(on, cells, mid, half, DIAGONAL.equals(kind)) : null;
        float step = spread * (DIAGONAL.equals(kind) ? DIAGONAL_STEP : 1f);

        var pose = g.pose();
        pose.pushMatrix();
        try {
            // the middle cell sits on vanilla's middle crosshair pixel
            float s = scale.get() * grow;
            int cx = (g.guiWidth() - 15) / 2 + 7, cy = (g.guiHeight() - 15) / 2 + 7;
            pose.translate(cx + 0.5f - s * (mid + 0.5f), cy + 0.5f - s * (mid + 0.5f));
            pose.scale(s, s);
            // the border first, under the shape
            if (pad > 0 && (borderColour.get() >>> 24) != 0) {
                for (int y = 0; y < cells; y++) {
                    for (int x = 0; x < cells; x++) {
                        if (on[y * cells + x] || !touches(on, cells, x, y)) continue;
                        int d = dir == null ? STAY : dir[y * cells + x];
                        fill(g, x, y, x + 1, borderColour.get(), false, d, step);
                    }
                }
            }
            for (int y = 0; y < cells; y++) {
                int x = 0;
                while (x < cells) {
                    if (!on[y * cells + x]) { x++; continue; }
                    int start = x;
                    int d = dir == null ? STAY : dir[y * cells + x];
                    // a run ends where the cells move another way (the middle row of a cross holds both side arms)
                    while (x < cells && on[y * cells + x] && (dir == null || dir[y * cells + x] == d)) x++;
                    fill(g, start, y, x, fillColour, inverted, d, step);
                }
            }
        } finally {
            pose.popMatrix();
        }
    }

    /** Cells x0..x1 of row y, moved by {@code step} cells along the packed direction {@code d}. */
    private static void fill(GuiGraphics g, int x0, int y, int x1, int colour, boolean inverted, int d, float step) {
        float ox = (d % 3 - 1) * step, oy = (d / 3 - 1) * step;
        boolean moved = d != STAY && (ox != 0 || oy != 0);
        if (moved) {
            g.pose().pushMatrix();
            g.pose().translate(ox, oy);
        }
        if (inverted) g.fill(RenderPipelines.GUI_INVERT, x0, y, x1, y + 1, colour);
        else g.fill(x0, y, x1, y + 1, colour);
        if (moved) g.pose().popMatrix();
    }

    private static final byte STAY = 4; // packed (dx + 1) + 3 * (dy + 1); 4 = (0, 0)

    /**
     * Which way each cell of a cross moves as it opens: side arms sideways, top/bottom arms up/down, diagonal arms along
     * their diagonal, the middle (within the line width) not at all. Border cells follow the shape cell they touch.
     */
    private static byte[] directions(boolean[] on, int cells, int mid, int half, boolean diagonal) {
        byte[] dir = new byte[cells * cells];
        for (int y = 0; y < cells; y++) {
            for (int x = 0; x < cells; x++) {
                int dx = x - mid, dy = y - mid, ax = Math.abs(dx), ay = Math.abs(dy);
                int mx, my;
                if (Math.max(ax, ay) <= half) { mx = 0; my = 0; }
                else if (diagonal) {
                    if (Math.abs(dx - dy) <= half) { mx = Integer.signum(dx + dy); my = mx; }
                    else { mx = Integer.signum(dx - dy); my = -mx; }
                } else if (ay <= half) { mx = Integer.signum(dx); my = 0; }
                else { mx = 0; my = Integer.signum(dy); }
                dir[y * cells + x] = (byte) ((mx + 1) + 3 * (my + 1));
            }
        }
        // border cells: the direction of a touching shape cell (one that moves, if any)
        for (int y = 0; y < cells; y++) {
            for (int x = 0; x < cells; x++) {
                int i = y * cells + x;
                if (on[i]) continue;
                byte pick = STAY;
                for (int j = -1; j <= 1 && pick == STAY; j++) {
                    for (int k = -1; k <= 1; k++) {
                        int nx = x + k, ny = y + j;
                        if (nx < 0 || ny < 0 || nx >= cells || ny >= cells || !on[ny * cells + nx]) continue;
                        if (dir[ny * cells + nx] != STAY) { pick = dir[ny * cells + nx]; break; }
                    }
                }
                dir[i] = pick;
            }
        }
        return dir;
    }

    /** Dynamic: 0..1, opening over ~80 ms toward what the player does now, closing over ~150 ms. */
    private float openness() {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        long hit = attackNanos;
        if (hit != seenAttack) {
            seenAttack = hit;
            if (now - hit < 100_000_000L) open = 1f; // an attack: fully open at once
        }
        float target = target();
        if (open < target) open = Math.min(target, open + dt / OPEN_SECONDS);
        else if (open > target) open = Math.max(target, open - dt / CLOSE_SECONDS);
        return open;
    }

    /** How open the player's movement asks for: in the air fully, sprinting 0.7, walking by speed (about 0.45). */
    private float target() {
        var p = mc.player;
        if (p == null) return 0f;
        if (!p.onGround() && !p.getAbilities().flying && !p.isPassenger() && !p.isInWater() && !p.onClimbable()) return 1f;
        double dx = p.getX() - p.xo, dz = p.getZ() - p.zo;
        float speed = (float) Math.min(1.0, Math.sqrt(dx * dx + dz * dz) / SPRINT_SPEED);
        if (speed < 0.02f) return 0f;
        return p.isSprinting() ? Math.max(0.7f, speed * 0.7f) : speed * 0.6f;
    }

    private boolean[] grid(int cells, int mid, int reach, int half) {
        boolean[] grid = new boolean[cells * cells];
        String s = shape.get();
        int g = Math.round(gap.get());
        int hole = g > 0 ? half + g - 1 : -1;
        for (int y = 0; y < cells; y++) {
            for (int x = 0; x < cells; x++) {
                int dx = x - mid, dy = y - mid;
                int ax = Math.abs(dx), ay = Math.abs(dy);
                int ring = Math.max(ax, ay);
                boolean on;
                if (CROSS.equals(s) || DIAGONAL.equals(s)) {
                    if (CROSS.equals(s)) on = ay <= half && ax <= reach || ax <= half && ay <= reach;
                    else on = (Math.abs(dx - dy) <= half || Math.abs(dx + dy) <= half) && ring <= reach;
                    if (on && ring <= hole) on = false;
                    if (keepMiddle.on() && ax <= half && ay <= half) on = true;
                } else if (DOT.equals(s)) {
                    double radius = half + 0.5;
                    on = dx * dx + dy * dy <= radius * radius;
                } else if (CIRCLE.equals(s)) {
                    on = Math.abs(Math.sqrt(dx * dx + dy * dy) - reach) <= half + 0.5;
                } else {
                    on = Math.abs(ring - reach) <= half;
                }
                grid[y * cells + x] = on;
            }
        }
        return grid;
    }

    private static boolean touches(boolean[] on, int cells, int x, int y) {
        for (int j = -1; j <= 1; j++) {
            for (int i = -1; i <= 1; i++) {
                int nx = x + i, ny = y + j;
                if (nx >= 0 && ny >= 0 && nx < cells && ny < cells && on[ny * cells + nx]) return true;
            }
        }
        return false;
    }
}
