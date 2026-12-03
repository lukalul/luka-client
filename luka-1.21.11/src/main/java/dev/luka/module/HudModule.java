package dev.luka.module;

import dev.luka.setting.Setting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * A module with a box on the HUD. Its place is kept as a share of the screen (0..1 from the top left corner) so it stays put
 * when the window or GUI scale changes; the HUD editor drags it. Subclasses draw at (0, 0) in their own scaled space and
 * report their size with {@link #size}.
 */
public abstract class HudModule extends Module {
    public final Setting.Slider scale = add(new Setting.Slider("Scale", 1f, 0.5f, 3f, 0.05f, ""));
    /** As in 1.8.9: while this key is held (no screen open) a hidden box shows and a shown box hides; never saved. */
    public final Setting.Key holdKey = add(new Setting.Key("Hold to show", 0, "While held (no screen open), a hidden box shows and a shown one hides"));
    public final Setting.Toggle background = add(Setting.advanced(Setting.grouped("Background", new Setting.Toggle("Background", true, ""))));
    // luka V2 (as on 1.8.9, 2026-12-03): the backdrop's colour and an outline, also set for every box at once on the menu's
    // STYLE tab, where they tint luka's menu panel too. The defaults are the look from before (no outline).
    public final Setting.Color backgroundColour = add(Setting.advanced(Setting.grouped("Background", new Setting.Color("Background colour", 0x70000000, ""))));
    public final Setting.Toggle border = add(Setting.advanced(Setting.grouped("Border", new Setting.Toggle("Border", false, ""))));
    public final Setting.Color borderColour = add(Setting.advanced(Setting.grouped("Border", new Setting.Color("Border colour", 0x9F8641D5, ""))));
    public final Setting.Toggle shadow = add(Setting.advanced(Setting.grouped("Text", new Setting.Toggle("Text shadow", true, ""))));
    public final Setting.Color textColor = add(Setting.advanced(Setting.grouped("Text", new Setting.Color("Text colour", 0xFFFFFFFF, ""))));

    /**
     * Position: the box's anchor point as a share of the screen size. The anchor ({@link #ax}, {@link #ay}: 0 left/top,
     * 0.5 centre, 1 right/bottom) is the point of the box that stays put when its size changes, so a box near the right edge
     * grows to the left and one at the bottom grows upwards. The HUD editor picks the anchor from where a box is dropped.
     */
    private boolean held;

    /** On, or flipped while the hold key is down. */
    @Override
    public boolean enabled() { return super.enabled() != held; }

    /** The HUD's per-frame check of the hold key (false whenever a screen is open). */
    public void hold(boolean down) { held = down; }

    /** As in 1.8.9's eye button: the module stays on (its settings, its work) but its box is not drawn on the HUD. Saved. */
    public boolean hidden;

    /** Drawn on the HUD right now: switched on and not hidden, flipped while the hold key is down. */
    public boolean shownOnHud() { return (switchedOn() && !hidden) != held; }

    public float x, y;
    public float ax, ay;
    /** False until the anchor is known: a config from before anchors, or a module's default spot, gets one on first draw. */
    public boolean anchored;
    private int width = 40, height = 10;
    private boolean sized;

    protected HudModule(String name, String description, boolean enabledByDefault, float x, float y) {
        super(name, "HUD", description, enabledByDefault);
        this.x = x;
        this.y = y;
    }

    /** Draws the box contents in local units (before scaling). {@code editor} is true in the HUD editor (show sample values). */
    protected abstract void draw(GuiGraphics g, boolean editor);

    protected void size(int w, int h) {
        width = Math.max(1, w);
        height = Math.max(1, h);
        sized = true;
    }

    /** A fixed anchor for this module's default spot (x, y are then that anchor point, not the top left corner). */
    protected void anchor(float ax, float ay) {
        this.ax = ax;
        this.ay = ay;
        anchored = true;
    }

    /** The anchor for a box whose centre is at this share of the screen: the nearest third. */
    public static float anchorFor(double centreShare) {
        return centreShare < 1 / 3.0 ? 0f : centreShare > 2 / 3.0 ? 1f : 0.5f;
    }

    /** Places the box with its top left corner at (left, top) and picks the anchor from where its centre is. */
    public void placeAt(double left, double top, int screenW, int screenH) {
        ax = anchorFor((left + width() / 2.0) / screenW);
        ay = anchorFor((top + height() / 2.0) / screenH);
        x = (float) ((left + ax * width()) / screenW);
        y = (float) ((top + ay * height()) / screenH);
        anchored = true;
    }

    public int width() { return Math.round(width * scale.get()); }
    public int height() { return Math.round(height * scale.get()); }

    /** Left edge in GUI pixels for a screen this wide, kept on screen. */
    public int left(int screenW) { return Math.max(0, Math.min(screenW - width(), Math.round(x * screenW - ax * width()))); }
    public int top(int screenH) { return Math.max(0, Math.min(screenH - height(), Math.round(y * screenH - ay * height()))); }

    /** False when there is nothing to show right now (no effects, no armour); the editor always shows a sample. */
    protected boolean visible(boolean editor) { return true; }

    public void render(GuiGraphics g, int screenW, int screenH, boolean editor) {
        if (!visible(editor)) return;
        int px = left(screenW), py = top(screenH);
        g.pose().pushMatrix();
        g.pose().translate(px, py);
        g.pose().scale(scale.get(), scale.get());
        backdrop(g, -2, -2, width + 2, height + 1);
        draw(g, editor);
        g.pose().popMatrix();
        // first real size of a box without an anchor (old config, default spot): keep it where it is, now anchored
        if (!anchored && sized && !editor) placeAt(px, py, screenW, screenH);
    }

    /**
     * Draws the box (sample values) with its top left corner at (x, y) at {@code size} times its own scale: the live
     * preview on the menu's cards. False when it has nothing to show.
     */
    public boolean renderAt(GuiGraphics g, float x, float y, float size) {
        if (!visible(true)) return false;
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(size, size);
        backdrop(g, -2, -2, width + 2, height + 1);
        draw(g, true);
        g.pose().popMatrix();
        return true;
    }

    private float defX, defY, defAx, defAy, defScale = 1f;
    private boolean defAnchored, defsKept;

    /** Keeps the module's own default spot (called once every module is built, before the config is read). */
    public void rememberDefaults() {
        defX = x; defY = y; defAx = ax; defAy = ay; defAnchored = anchored; defScale = scale.get();
        defsKept = true;
    }

    /** Back to the module's default spot and size (the HUD editor's RESET). */
    public void resetLayout() {
        if (!defsKept) return;
        x = defX; y = defY; ax = defAx; ay = defAy; anchored = defAnchored;
        scale.set(defScale);
    }

    /** The box's size before its Scale (what {@link #renderAt} draws at size 1). */
    public int baseWidth() { return width; }
    public int baseHeight() { return height; }

    // ---- drawing helpers for subclasses ----

    /** The box's backdrop (when Background is on, in Background colour) and outline (when Border is on), in box units. */
    protected void backdrop(GuiGraphics g, int x1, int y1, int x2, int y2) {
        if (background.on() && (backgroundColour.get() >>> 24) != 0) g.fill(x1, y1, x2, y2, backgroundColour.get());
        borderOutline(g, x1, y1, x2, y2);
    }

    /** The Border outline alone (boxes that draw their own backdrop), 1 unit wide just inside the rectangle. */
    protected void borderOutline(GuiGraphics g, int x1, int y1, int x2, int y2) {
        if (!border.on()) return;
        int c = borderColour.get();
        if ((c >>> 24) == 0 || x2 - x1 < 2 || y2 - y1 < 2) return;
        g.fill(x1, y1, x2, y1 + 1, c);
        g.fill(x1, y2 - 1, x2, y2, c);
        g.fill(x1, y1 + 1, x1 + 1, y2 - 1, c);
        g.fill(x2 - 1, y1 + 1, x2, y2 - 1, c);
    }

    protected Font font() { return mc.font; }

    protected int textWidth(String s) { return dev.luka.gui.Txt.width(s); }

    protected void text(GuiGraphics g, String s, int x, int y, int color) {
        dev.luka.gui.Txt.draw(g, mc.font, s, x, y, color | 0xFF000000, shadow.on());
    }

    protected int color() { return textColor.get() | 0xFF000000; }
}
