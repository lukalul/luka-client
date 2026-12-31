package dev.fastpacks.gui;

import dev.cbui.gui.onyx.Onyx;
import dev.fastpacks.FastPacks;
import dev.fastpacks.LiveMix;
import dev.fastpacks.mix.Drawing;
import dev.fastpacks.mix.Look;
import dev.fastpacks.mix.Original;
import dev.fastpacks.mix.OriginalListener;
import dev.fastpacks.mix.PackMaker;
import dev.fastpacks.mix.Part;
import dev.fastpacks.mix.Picture;
import dev.fastpacks.mix.Request;
import dev.fastpacks.mix.Texture;
import dev.fastpacks.mix.ThumbListener;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Draws on one texture of a part: the part's textures at the left, the picture in the middle, how it looks in the game and the
 * colours at the right. Saving keeps the drawing in the player's own folder and builds the mix with it; packs are never changed.
 * The drawing itself, its steps and tools are {@link Drawing}.
 */
public final class PaintScreen extends GuiScreen {
    private static final int PENCIL = 0, ERASER = 1, FILL = 2, PICK = 3, LINE = 4, BOX = 5;
    private static final String[] TOOLS = {"Pencil", "Eraser", "Fill", "Pick colour", "Line", "Box"};
    private static final int[] TOOL_KEYS = {Keyboard.KEY_B, Keyboard.KEY_E, Keyboard.KEY_G, Keyboard.KEY_I, Keyboard.KEY_L, Keyboard.KEY_R};
    /** What the pressed mouse button moves. */
    private static final int NOTHING = 0, STROKE = 1, PAN = 2, SHADE = 3, HUE = 4, ALPHA = 5, SLIDER = 6;
    private static final ResourceLocation WIDGETS = new ResourceLocation("textures/gui/widgets.png");
    private static final int SHADES = 96, MOST_BRUSH = 16;

    /** A picture on the graphics card that is written again when it changes. */
    private final class Canvas {
        DynamicTexture texture;
        ResourceLocation at;
        int w, h;
        long state = Long.MIN_VALUE;

        /** Whether the pixels must be written: {@code now} is not what it shows, or its size is new. */
        boolean stale(int width, int height, long now) {
            if (texture != null && w == width && h == height && state == now) return false;
            if (texture == null || w != width || h != height) {
                free();
                texture = new DynamicTexture(w = width, h = height);
                at = mc.getTextureManager().getDynamicTextureLocation("luka-painter", texture);
            }
            state = now;
            return true;
        }

        void free() {
            if (at != null) mc.getTextureManager().deleteTexture(at);
            at = null;
            texture = null;
            state = Long.MIN_VALUE;
        }
    }

    /** A drawing that was not saved when something else (a death, a lost connection) closed the screen. */
    private static Original leftOpen;
    // the colour and tool stay for the next texture
    private static int tool = PENCIL, brush = 1, alpha = 255;
    private static float hue, strength, bright = 1;
    private static boolean mirror, everywhere, full, grid = true;

    private final GuiScreen parent;
    private final Part part;
    /** Start from this look, or from what is in use when null. */
    private final Look look;
    private final Set<String> saved = new HashSet<String>();
    private final ConcurrentLinkedQueue<Runnable> handedOver = new ConcurrentLinkedQueue<Runnable>();
    private final Map<String, Picture> thumbs = new HashMap<String, Picture>();
    private final Map<String, Canvas> thumbCanvas = new HashMap<String, Canvas>();
    private final Canvas canvas = new Canvas(), checker = new Canvas(), shades = new Canvas(), preview = new Canvas(), hues = new Canvas();
    private List<PackMakerScreen.Hit> hits = new ArrayList<PackMakerScreen.Hit>();
    private PackMaker maker;
    private List<Texture> textures = Collections.emptyList();
    private Texture texture;
    private Original original;
    private Drawing d;
    private Request opening, thumbing;
    private boolean closed, leaving, bad, failed;
    private String status = "", search = "", hex;
    private boolean searching;
    /** The colour field was just opened: the first key replaces what stands in it. */
    private boolean hexAll;
    /** What to do once the question about unsaved changes is answered. */
    private Runnable pending;

    private int frame;
    /** Units a pixel, and the place in the picture that is in the middle of the canvas. */
    private float zoom, midX, midY;
    private boolean fitted = true;
    private float px, py;
    private final ScrollGrip listBar = new ScrollGrip();
    private float areaX, areaY, areaW, areaH, listX, listY, listW, listRoom = 1, listH, scroll, scrollTo, optionsH = 28;
    private float shadeX, shadeY, shadeW, shadeH, hueY, alphaY, sliderX, sliderY, sliderW;
    private int drag, slider, startX, startY, lastX, lastY;
    private float grabX, grabY;
    private boolean recolouring;
    /** Whether tools change every frame of a moving texture: with only one changed it flickers in the game. */
    private boolean allFrames = true;
    private final float[] turn = {0.5f, 0.5f, 0.5f};
    private int[] palette = new int[0];
    private long paletteState = -1, last;
    private int loads;

    PaintScreen(GuiScreen parent, Part part, Look look) {
        this.parent = parent;
        this.part = part;
        this.look = look;
    }

    @Override public void initGui() {
        Keyboard.enableRepeatEvents(true);
        optionsH = 28;
        closed = false;
        if (maker != null) return;
        maker = LiveMix.maker();
        textures = maker.textures(part);
        if (textures.isEmpty()) {
            mc.displayGuiScreen(parent);
            return;
        }
        thumbs(textures, look);
        Texture first = textures.get(0);
        // where the player drew before, else the first
        if (look == null) for (Texture t : textures) if (LiveMix.drawn().has(t)) { first = t; break; }
        if (leftOpen != null) for (Texture t : textures) if (t.id.equals(leftOpen.texture.id)) first = t;
        open(first);
    }

    @Override public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        closed = true;
        drag = NOTHING;
        if (d != null) {
            if (recolouring) recolour(false);
            d.end();
            if (!leaving && d.changed()) leftOpen = original;
        }
        if (opening != null) opening.cancel();
        if (thumbing != null) thumbing.cancel();
        for (Canvas c : new Canvas[] {canvas, checker, shades, preview, hues}) c.free();
        for (Canvas c : thumbCanvas.values()) c.free();
        thumbCanvas.clear();
    }

    @Override public boolean doesGuiPauseGame() {
        return false;
    }

    private void leave() {
        ask(new Runnable() {
            @Override public void run() {
                leaving = true;
                mc.displayGuiScreen(parent);
            }
        });
    }

    /** Runs it, after the question what to do with unsaved changes if there are any. */
    private void ask(Runnable then) {
        if (d != null && recolouring) recolour(true);
        if (d != null && d.changed()) pending = then;
        else then.run();
    }

    private void thumbs(List<Texture> of, Look from) {
        thumbing = maker.thumbs(of, from, LiveMix.recipe(), LiveMix.below(), LiveMix.drawn().on(), new ThumbListener() {
            @Override public void thumb(final Texture t, final Picture p) {
                handedOver.add(new Runnable() {
                    @Override public void run() {
                        thumbs.put(t.id, p);
                        Canvas c = thumbCanvas.remove(t.id);
                        if (c != null) c.free();
                    }
                });
            }
        });
    }

    private void open(final Texture t) {
        optionsH = 28;
        texture = t;
        original = null;
        d = null;
        failed = false;
        recolouring = false;
        drag = NOTHING;
        frame = 0;
        if (opening != null) opening.cancel();
        if (leftOpen != null && leftOpen.texture.id.equals(t.id)) {
            show(leftOpen);
            leftOpen = null;
            say("Your unsaved changes are still here.", false);
            return;
        }
        opening = maker.open(t, saved.contains(t.id) ? null : look, LiveMix.recipe(), LiveMix.below(), LiveMix.drawn().on(), new OriginalListener() {
            @Override public void opened(final Original o) {
                handedOver.add(new Runnable() { @Override public void run() { if (o.texture == texture) show(o); } });
            }
            @Override public void failed(final IOException error) {
                handedOver.add(new Runnable() { @Override public void run() { if (t == texture) { failed = true; say("This texture could not be read: " + error.getMessage(), true); } } });
            }
        });
    }

    private void show(Original o) {
        original = o;
        d = o.drawing;
        frame = 0;
        fitted = true;
        loads++;
    }

    private void say(String text, boolean bad) {
        status = text;
        this.bad = bad;
    }

    // ---- what the buttons do ----

    /** What the tools change: the frame that is shown, or all of them. */
    private int target() {
        return allFrames && d.frames() > 1 ? Drawing.ALL : frame;
    }

    private void setAllFrames(boolean on) {
        allFrames = on;
        if (!recolouring) return;
        d.cancel();
        d.begin(target());
        turned();
    }

    /** A change to the whole picture as one step. */
    private void step(int of, Runnable change) {
        if (d == null) return;
        if (recolouring) recolour(true);
        say("", false);
        d.begin(of);
        change.run();
        d.end();
        if (of == Drawing.ALL) settle();
    }

    /** After the size or the number of frames may be another one. */
    private void settle() {
        frame = Math.min(frame, d.frames() - 1);
        if (canvas.w != d.width() || canvas.h != d.height()) fitted = true;
    }

    private void undo(boolean back) {
        if (d == null) return;
        if (recolouring) {
            recolour(false);
            return;
        }
        drag = NOTHING;
        int in = back ? d.undo() : d.redo();
        if (in >= 0) frame = in;
        if (in != -2) settle();
    }

    private void recolour(boolean keep) {
        recolouring = false;
        if (keep) d.end();
        else d.cancel();
    }

    private void startRecolour() {
        turn[0] = turn[1] = turn[2] = 0.5f;
        recolouring = true;
        d.begin(target());
    }

    private void turned() {
        d.restore();
        d.recolour(turn[0] * 360 - 180, turn[1] * 2, turn[2] * 2);
    }

    private void resize(int by) {
        final List<int[]> sizes = d.sizes();
        int at = 0;
        for (int i = 0; i < sizes.size(); i++) if (sizes.get(i)[0] == d.width() && sizes.get(i)[1] == d.height()) at = i;
        final int to = at + by;
        if (to < 0 || to >= sizes.size()) return;
        step(Drawing.ALL, new Runnable() { @Override public void run() { d.resize(sizes.get(to)[0], sizes.get(to)[1]); } });
    }

    private boolean canSave() {
        boolean turning = recolouring && (turn[0] != 0.5f || turn[1] != 0.5f || turn[2] != 0.5f);
        return d != null && (d.changed() || turning || look != null && !saved.contains(texture.id) && !d.samePixels(original.plain));
    }

    /** Keeps the drawing and puts it into the mix; false when that failed. */
    private boolean save() {
        if (recolouring) recolour(true);
        d.end();
        final Texture t = texture;
        try {
            // the original again: then there is nothing to keep
            if (d.samePixels(original.plain)) LiveMix.drawn().remove(t);
            else LiveMix.drawn().save(t, d);
        } catch (IOException error) {
            say("It could not be saved: " + error.getMessage(), true);
            return false;
        }
        d.saved();
        saved.add(t.id);
        LiveMix.drawnChanged();
        thumbs(Collections.singletonList(t), null);
        say("Saved. Loading it into the game...", false);
        LiveMix.rebuild(new LiveMix.Done() {
            @Override public void done(String problem, List<String> left) {
                if (closed) return;
                if (problem != null) say("Saved, but the mix could not be built: " + problem, true);
                else if (d == null || !d.changed()) say(LiveMix.on() && LiveMix.built() ? "Saved, and on in your game." : "Saved. Your packs show as they are.", false);
            }
        });
        return true;
    }

    private static int colour() {
        return alpha << 24 | Drawing.rgb(hue, strength, bright) & 0xFFFFFF;
    }

    private void colour(int argb) {
        float[] c = new float[3];
        Drawing.hsv(argb, c);
        // grey and black have no hue of their own: the bar stays where it is
        if (c[1] > 0 && c[2] > 0) hue = c[0];
        if (c[2] > 0) strength = c[1];
        bright = c[2];
        alpha = argb >>> 24;
        hex = null;
        if (tool == ERASER || tool == PICK) tool = PENCIL;
    }

    // ---- drawing the screen ----

    private void hit(float x, float y, float w, float h, Runnable action) {
        hits.add(new PackMakerScreen.Hit(x, y, w, h, action));
    }

    private boolean over(float x, float y, float w, float h) {
        return pending == null && drag == NOTHING && Onyx.inside(px, py, x, y, w, h);
    }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        try {
            for (Runnable r; (r = handedOver.poll()) != null; ) r.run();
            // the game looks at the mouse twenty times a second, too rarely for a line that follows the hand
            if (drag != NOTHING) while (Mouse.next()) handleMouseInput();
            if (mc.currentScreen != this) return;
            if (mc.theWorld == null) drawGradientRect(0, 0, width, height, 0xFF0B0B0B, 0xFF000000);
            draw(mouseX, mouseY);
        } catch (Throwable error) {
            Onyx.recover();
            FastPacks.LOG.error("The texture painter failed", error);
            mc.displayGuiScreen(parent);
        }
    }

    private void draw(int mouseX, int mouseY) {
        long now = System.currentTimeMillis();
        float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        place(mouseX, mouseY, false);
        scrollTo = Math.max(0, Math.min(Math.max(0, listH - listRoom), scrollTo));
        scroll += (scrollTo - scroll) * Math.min(1, dt * 16);
        boolean blink = (now / 500) % 2 == 0;

        Onyx.begin();
        Onyx.Theme th = Onyx.theme();
        float sw = Onyx.width(), sh = Onyx.height();
        if (mc.theWorld != null) Onyx.rect(0, 0, sw, sh, th.dim);
        float w = Math.max(560, Math.min(1120, sw - 40)), h = Math.max(320, Math.min(660, sh - 40));
        float x = (sw - w) / 2, y = (sh - h) / 2;
        hits = new ArrayList<PackMakerScreen.Hit>();
        Onyx.panel(th, x, y, w, h, th.r);
        header(th, x + 16, y + 14, w - 32);
        float top = y + 66, room = y + h - 16 - top, left = x + 16, right = x + w - 16;
        float colours = Math.max(176, Math.min(236, w * 0.22f));
        if (textures.size() > 1) {
            float lw = Math.max(120, Math.min(190, w * 0.18f));
            list(th, left, top, lw, room, blink);
            left += lw + 16;
        }
        right -= colours;
        middle(th, left, top, right - 16 - left, room);
        side(th, right, top, colours, room, blink);
        if (pending != null) question(th, sw, sh);
        Onyx.end();
    }

    /** Where the mouse is, to the screen pixel when the game has no better place than a whole GUI unit. */
    private void place(int mouseX, int mouseY, boolean event) {
        float ux = Onyx.units(mouseX), uy = Onyx.units(mouseY), unit = Onyx.units(1), k = Onyx.scaleFor(Math.max(1, mc.displayWidth), Math.max(1, mc.displayHeight));
        float ex = (event ? Mouse.getEventX() : Mouse.getX()) / k, ey = (mc.displayHeight - (event ? Mouse.getEventY() : Mouse.getY()) - 1) / k;
        boolean same = Math.abs(ex - ux) <= unit * 1.5f && Math.abs(ey - uy) <= unit * 1.5f;
        px = same ? ex : ux;
        py = same ? ey : uy;
    }

    /** A plain button: no frame, a soft plate. */
    private void plain(Onyx.Theme th, float x, float y, float w, float h, String label, boolean on, boolean can, Runnable action) {
        boolean hover = can && over(x, y, w, h);
        Onyx.round(x, y, w, h, th.rs, on ? Onyx.alpha(th.accent, 0x38) : hover ? Onyx.mix(th.card | 0xFF000000, th.text, 0.12f) : th.card);
        Onyx.label(label, x, y, w, h, 13, on, can ? th.text : Onyx.fade(th.muted, 0.6f));
        if (can) hit(x, y, w, h, action);
    }

    private void header(Onyx.Theme th, float x, float y, float w) {
        boolean back = over(x - 4, y, 30, 34);
        Onyx.backArrow(x + 8, y + 18, back ? th.text : th.muted);
        hit(x - 4, y, 30, 34, new Runnable() { @Override public void run() { leave(); } });
        float bx = x + w - 92;
        final boolean can = canSave();
        Onyx.button(th, bx, y + 1, 92, 34, "Save", can, over(bx, y + 1, 92, 34));
        hit(bx, y + 1, 92, 34, new Runnable() { @Override public void run() { if (canSave()) save(); } });
        bx -= 8 + 76;
        plain(th, bx, y + 1, 76, 34, "Reset", false, d != null && !d.samePixels(original.plain), new Runnable() {
            @Override public void run() {
                step(Drawing.ALL, new Runnable() { @Override public void run() { d.become(original.plain); } });
                say("The original is back. Save to keep it that way.", false);
            }
        });
        bx -= 8 + 64;
        plain(th, bx, y + 1, 64, 34, "Redo", false, d != null && d.canRedo(), new Runnable() { @Override public void run() { undo(false); } });
        bx -= 6 + 64;
        plain(th, bx, y + 1, 64, 34, "Undo", false, d != null && (d.canUndo() || recolouring), new Runnable() { @Override public void run() { undo(true); } });
        float room = bx - x - 40;
        Onyx.text(Onyx.fit(texture.label, 18, true, room), x + 28, y - 2, 18, true, th.text);
        Onyx.text(Onyx.fit(about(), 12.5f, false, room), x + 28, y + 22, 12.5f, false, bad && !status.isEmpty() ? 0xFFFF8A8A : th.muted);
    }

    private String about() {
        if (!status.isEmpty()) return status;
        if (original == null) return "Opening...";
        if (original.own) return "Your drawing";
        return original.from == null ? "The game's own" : "From " + LegacyText.clean(original.from);
    }

    private void list(Onyx.Theme th, float x, float y, float w, float h, boolean blink) {
        if (textures.size() > 14) {
            Onyx.field(th, x, y, w, 32, search, "Search", searching && pending == null, blink);
            hit(x, y, w, 32, new Runnable() { @Override public void run() { searching = true; hex = null; } });
            y += 40;
            h -= 40;
        }
        listX = x;
        listY = y;
        listW = w;
        listRoom = h;
        String q = search.trim().toLowerCase(Locale.ROOT);
        Onyx.clip(x, y, w, h);
        float ry = y - scroll;
        for (final Texture t : textures) {
            if (!q.isEmpty() && !t.label.toLowerCase(Locale.ROOT).contains(q)) continue;
            if (ry + 34 >= y && ry <= y + h) {
                boolean on = t == texture, hover = over(x, ry, w, 32) && py >= y && py < y + h;
                if (on || hover) Onyx.round(x, ry, w, 32, th.rs, on ? Onyx.alpha(th.accent, 0x2E) : Onyx.fade(th.selected, 0.7f));
                // a lighter plate: many swords and tools are nearly black
                Onyx.round(x + 5, ry + 3, 26, 26, 3, Onyx.mix(th.panel | 0xFF000000, th.text, th.light ? 0.10f : 0.18f));
                Picture p = thumbs.get(t.id);
                if (p != null) {
                    Canvas c = thumbCanvas.get(t.id);
                    if (c == null) thumbCanvas.put(t.id, c = new Canvas());
                    if (c.stale(p.width, p.height, 0)) write(c, p.argb);
                    float k = Math.min(24f / p.width, 24f / p.height);
                    Onyx.image(c.at, x + 6 + (24 - p.width * k) / 2, ry + 4 + (24 - p.height * k) / 2, p.width * k, p.height * k, 0, 0, 1, 1, t.tint());
                }
                boolean mine = LiveMix.drawn().on(t);
                Onyx.text(Onyx.fit(t.label, 12.5f, on, w - 44 - (mine ? 12 : 0)), x + 36, ry + 8, 12.5f, on, on || hover ? th.text : th.muted);
                if (mine) Onyx.circle(x + w - 9, ry + 16, 3, th.accent);
                float y0 = Math.max(ry, y), y1 = Math.min(ry + 34, y + h);
                if (y1 > y0) hit(x, y0, w, y1 - y0, new Runnable() {
                    @Override public void run() {
                        if (t != texture) ask(new Runnable() { @Override public void run() { say("", false); open(t); } });
                    }
                });
            }
            ry += 34;
        }
        listH = ry + scroll - y;
        Onyx.unclip();
        float bar = Math.max(30, h * h / Math.max(1, listH)), held = listBar.place(x + w, y, 12, h, bar, scroll, listH > h + 1 ? listH - h : 0);
        if (listBar.held()) scroll = scrollTo = held;
        if (listH > h + 1) {
            boolean lit = listBar.held() || listBar.over(px, py);
            Onyx.round(x + w + (lit ? 3 : 4), y + (h - bar) * scroll / (listH - h), lit ? 6 : 4, bar, lit ? 3 : 2, Onyx.fade(th.muted, lit ? 1 : 0.6f));
        }
    }

    private static void write(Canvas c, int[] argb) {
        System.arraycopy(argb, 0, c.texture.getTextureData(), 0, c.w * c.h);
        c.texture.updateDynamicTexture();
    }

    // ---- the middle: tools, canvas, options ----

    /** Lays buttons out in rows. */
    private final class Row {
        final Onyx.Theme th;
        final float x0, right, y0;
        float x, y;

        Row(Onyx.Theme th, float x, float y, float w) {
            this.th = th;
            this.x0 = this.x = x;
            this.y0 = this.y = y;
            this.right = x + w;
        }

        private void room(float w) {
            if (x > x0 && x + w > right) {
                x = x0;
                y += 34;
            }
        }

        void button(String label, boolean on, boolean can, Runnable action) {
            float w = Onyx.width(label, 13, true) + 22;
            room(w);
            plain(th, x, y, w, 28, label, on, can, action);
            x += w + 6;
        }

        /** "-  Brush 2  +" */
        void steps(String label, String widest, boolean less, boolean more, final StepBy by) {
            float t = Math.max(Onyx.width(label, 13, false), Onyx.width(widest, 13, false)), w = t + 72;
            room(w);
            Onyx.round(x, y, w, 28, th.rs, th.card);
            end(x, "-", less, by, -1);
            end(x + w - 28, "+", more, by, 1);
            Onyx.centred(label, x + w / 2, y + 6, 13, false, th.text);
            x += w + 6;
        }

        private void end(float ex, String sign, boolean can, final StepBy by, final int step) {
            if (can && over(ex, y, 28, 28)) Onyx.round(ex, y, 28, 28, th.rs, Onyx.mix(th.card | 0xFF000000, th.text, 0.12f));
            Onyx.centred(sign, ex + 14, y + 5, 14, true, can ? th.text : Onyx.fade(th.muted, 0.5f));
            if (can) hit(ex, y, 28, 28, new Runnable() { @Override public void run() { by.step(step); } });
        }
    }

    private interface StepBy {
        void step(int by);
    }

    private void middle(Onyx.Theme th, float x, float y, float w, float h) {
        Row tools = new Row(th, x, y, w);
        for (int i = 0; i < TOOLS.length; i++) {
            final int t = i;
            tools.button(TOOLS[i], tool == i, d != null, new Runnable() { @Override public void run() { tool = t; } });
        }
        // how it is looked at, apart from the tools: at the right end
        float views = Onyx.width("Grid", 13, true) + 22 + (fitted ? 0 : Onyx.width("Fit", 13, true) + 28);
        if (tools.x + views <= tools.right) tools.x = tools.right - views;
        if (!fitted) tools.button("Fit", false, d != null, new Runnable() { @Override public void run() { fitted = true; } });
        tools.button("Grid", grid, d != null, new Runnable() { @Override public void run() { grid = !grid; } });
        areaX = x;
        areaY = tools.y + 36;
        areaW = w;
        areaH = Math.max(60, y + h - optionsH - 8 - areaY);
        Onyx.round(areaX, areaY, areaW, areaH, th.rs, Onyx.mix(th.panel | 0xFF000000, th.text, th.light ? 0.08f : 0.05f));
        if (d == null) {
            Onyx.centred(failed ? "This texture cannot be opened." : "Opening...", x + w / 2, areaY + areaH / 2 - 8, 14, false, th.muted);
            return;
        }
        canvas(th);
        options(th, x, areaY + areaH + 8, w);
    }

    private void options(Onyx.Theme th, float x, float y, float w) {
        Row r = new Row(th, x, y, w);
        if (tool == FILL) r.button("Same colour everywhere", everywhere, true, new Runnable() { @Override public void run() { everywhere = !everywhere; } });
        else if (tool != PICK) {
            r.steps("Brush " + brush, "Brush 16", brush > 1, brush < MOST_BRUSH, new StepBy() { @Override public void step(int by) { brush += by; } });
            if (tool == BOX) r.button("Filled", full, true, new Runnable() { @Override public void run() { full = !full; } });
            r.button("Mirror", mirror, true, new Runnable() { @Override public void run() { mirror = !mirror; } });
        }
        if (d.frames() > 1) r.steps("Frame " + (frame + 1) + " of " + d.frames(), "Frame 00 of " + d.frames(), true, true, new StepBy() {
            @Override public void step(int by) {
                if (recolouring) recolour(true);
                frame = (frame + by + d.frames()) % d.frames();
            }
        });
        if (d.frames() > 1) {
            r.button("Draw on all frames", allFrames, true, new Runnable() { @Override public void run() { setAllFrames(!allFrames); } });
            r.button("Copy this frame to all", false, true, new Runnable() { @Override public void run() { step(Drawing.ALL, new Runnable() { @Override public void run() { d.repeat(frame); } }); } });
        }
        List<int[]> sizes = d.sizes();
        int[] small = sizes.get(0), large = sizes.get(sizes.size() - 1);
        r.steps("Size " + d.sizeName(), "Size 128x", d.width() > small[0] || d.height() > small[1], d.width() < large[0] || d.height() < large[1], new StepBy() { @Override public void step(int by) { resize(by); } });
        r.button("Flip", false, true, new Runnable() { @Override public void run() { step(target(), new Runnable() { @Override public void run() { d.flip(target()); } }); } });
        r.button("Recolour", recolouring, true, new Runnable() { @Override public void run() { if (recolouring) recolour(true); else startRecolour(); } });
        r.button("Empty", false, true, new Runnable() { @Override public void run() { step(target(), new Runnable() { @Override public void run() { d.clear(target()); } }); } });
        // it never gets lower while a texture is open: the canvas stays where it is when another tool has fewer options
        optionsH = Math.max(optionsH, r.y - r.y0 + 28);
    }

    private float left() {
        return areaX + areaW / 2 - midX * zoom;
    }

    private float top() {
        return areaY + areaH / 2 - midY * zoom;
    }

    private int pixelX() {
        return (int) Math.floor((px - left()) / zoom);
    }

    private int pixelY() {
        return (int) Math.floor((py - top()) / zoom);
    }

    private boolean overCanvas() {
        return Onyx.inside(px, py, areaX, areaY, areaW, areaH);
    }

    private void canvas(Onyx.Theme th) {
        int w = d.width(), h = d.height();
        float fit = Math.min((areaW - 16) / w, (areaH - 16) / h);
        if (fitted) {
            zoom = fit;
            midX = w / 2f;
            midY = h / 2f;
        }
        midX = Math.max(0, Math.min(w, midX));
        midY = Math.max(0, Math.min(h, midY));
        if (canvas.stale(w, h, (long) loads << 40 | (long) d.revision() << 12 | frame)) {
            int[] to = canvas.texture.getTextureData(), from = d.argb(frame);
            // what belongs to another part of the sheet is no place to draw
            int shut = Onyx.mix(th.panel | 0xFF000000, th.text, 0.10f);
            for (int i = 0; i < from.length; i++) to[i] = d.editable(i % w, i / w) ? from[i] : shut;
            canvas.texture.updateDynamicTexture();
        }
        int cells = Math.max(w, h) <= 32 ? 2 : 1, cw = Math.min(128, w * cells), ch = Math.min(128, h * cells);
        if (checker.stale(cw, ch, 1)) {
            int[] to = checker.texture.getTextureData();
            for (int i = 0; i < cw * ch; i++) to[i] = (i % cw + i / cw) % 2 == 0 ? 0xFF6E6E6E : 0xFF5C5C5C;
            checker.texture.updateDynamicTexture();
        }
        Onyx.clip(areaX, areaY, areaW, areaH);
        float x = left(), y = top();
        Onyx.image(checker.at, x, y, w * zoom, h * zoom, 0, 0, 1, 1);
        Onyx.image(canvas.at, x, y, w * zoom, h * zoom, 0, 0, 1, 1);
        if (grid && zoom >= 6) {
            int x0 = Math.max(0, (int) ((areaX - x) / zoom)), x1 = Math.min(w, (int) ((areaX + areaW - x) / zoom) + 1);
            int y0 = Math.max(0, (int) ((areaY - y) / zoom)), y1 = Math.min(h, (int) ((areaY + areaH - y) / zoom) + 1);
            for (int i = x0; i <= x1; i++) Onyx.rect(x + i * zoom - 0.5f, y + y0 * zoom, 1, (y1 - y0) * zoom, 0x30000000);
            for (int i = y0; i <= y1; i++) Onyx.rect(x + x0 * zoom, y + i * zoom - 0.5f, (x1 - x0) * zoom, 1, 0x30000000);
        }
        if (mirror && tool != FILL && tool != PICK) Onyx.rect(x + w * zoom / 2 - 0.5f, y, 1, h * zoom, 0x90FFFFFF);
        // the pixels the next press changes
        if (pending == null && !recolouring && (drag == NOTHING || drag == STROKE) && overCanvas() && d.inside(pixelX(), pixelY())) {
            int size = tool == FILL || tool == PICK ? 1 : brush, bx = pixelX() - (size - 1) / 2, by = pixelY() - (size - 1) / 2;
            Onyx.outline(x + bx * zoom, y + by * zoom, size * zoom, size * zoom, 0, 1, 0xFF000000);
            Onyx.outline(x + bx * zoom - 1, y + by * zoom - 1, size * zoom + 2, size * zoom + 2, 0, 1, 0xFFFFFFFF);
        }
        Onyx.unclip();
    }

    /** Zooms around a place on the screen, which keeps the same pixel under it. */
    private void zoom(float by, float atX, float atY) {
        float fit = Math.min((areaW - 16) / d.width(), (areaH - 16) / d.height()), to = Math.max(Math.min(fit, 1), Math.min(48, zoom * by));
        if (to <= fit * 1.02f && by < 1) {
            fitted = true;
            return;
        }
        float ix = (atX - left()) / zoom, iy = (atY - top()) / zoom;
        zoom = to;
        midX = ix - (atX - areaX - areaW / 2) / zoom;
        midY = iy - (atY - areaY - areaH / 2) / zoom;
        fitted = false;
    }

    // ---- the right side: how it looks in the game, and the colours ----

    private void side(Onyx.Theme th, float x, float y, float w, float h, boolean blink) {
        if (d == null) return;
        float ph = Math.max(56, Math.min(132, h * 0.24f));
        preview(th, x, y, w, ph);
        y += ph + 12;
        h -= ph + 12;
        String hint = texture.tint() != 0xFFFFFFFF ? "The game colours this one green." : texture.crosshair() ? "White shows best: the game inverts it." : null;
        if (hint != null && h > 260) {
            Onyx.text(Onyx.fit(hint, 12, false, w), x, y - 4, 12, false, th.muted);
            y += 18;
            h -= 18;
        }
        if (recolouring) sliders(th, x, y, w);
        else colours(th, x, y, w, h, blink);
    }

    private void preview(Onyx.Theme th, float x, float y, float w, float h) {
        // the light of an ordinary day behind it: dark and bright pictures both show
        Onyx.round(x, y, w, h, th.rs, 0xFF7C8894);
        int now = d.frames() > 1 ? d.frameAt(System.currentTimeMillis() / 50) : 0;
        long state = (long) loads << 40 | (long) d.revision() << 12 | now;
        // a large sheet is put together again only a few times a second while it is drawn on
        if (preview.texture == null || state != preview.state && (d.width() * d.height() < 40000 || drag == NOTHING)) {
            Picture p = original.shown(d);
            int pw = p == null ? d.width() : p.width, ph = p == null ? d.height() : p.height;
            int[] argb = p == null ? d.argb(now) : p.argb;
            if (preview.stale(pw, ph, state)) {
                int[] to = preview.texture.getTextureData();
                System.arraycopy(argb, 0, to, 0, pw * ph);
                if (texture.crosshair()) for (int i = 0; i < pw * ph; i++) {
                    int c = to[i], bright = Math.max(c >> 16 & 255, Math.max(c >> 8 & 255, c & 255));
                    to[i] = (c >>> 24) * bright / 255 << 24 | 0xFFFFFF;
                }
                preview.texture.updateDynamicTexture();
            }
        }
        Onyx.clip(x, y, w, h);
        if (texture.item()) {
            // three slots of the hotbar with the item in the one that is held
            float k = Math.min((w - 20) / 62, (h - 16) / 24), sx = x + (w - 62 * k) / 2, sy = y + (h - 22 * k) / 2;
            Onyx.image(WIDGETS, sx, sy, 61 * k, 22 * k, 0, 0, 61 / 256f, 22 / 256f);
            Onyx.image(WIDGETS, sx + 61 * k, sy, k, 22 * k, 181 / 256f, 0, 182 / 256f, 22 / 256f);
            Onyx.image(WIDGETS, sx + 19 * k, sy - k, 24 * k, 24 * k, 0, 22 / 256f, 24 / 256f, 46 / 256f);
            Onyx.image(preview.at, sx + 23 * k, sy + 3 * k, 16 * k, 16 * k, 0, 0, 1, 1);
        } else if (texture.block() && (texture.fullBlock() || d.solid(now))) {
            float s = (h - 12) / 3;
            for (int i = 0; i < 9; i++) Onyx.image(preview.at, x + w / 2 - 1.5f * s + i % 3 * s, y + 6 + i / 3 * s, s, s, 0, 0, 1, 1, texture.tint());
        } else {
            float k = Math.min((w - 20) / preview.w, (h - 16) / preview.h);
            Onyx.image(preview.at, x + (w - preview.w * k) / 2, y + (h - preview.h * k) / 2, preview.w * k, preview.h * k, 0, 0, 1, 1, texture.tint());
        }
        Onyx.unclip();
    }

    private void colours(Onyx.Theme th, float x, float y, float w, float h, boolean blink) {
        long state = (long) loads << 40 | (long) d.revision() << 12 | frame;
        if (state != paletteState && !d.busy()) {
            paletteState = state;
            palette = d.palette(frame, 24);
        }
        int columns = 8;
        float cell = (w - 7 * 4) / columns, rows = h > 330 ? 3 : 2, below = 10 + 12 + 10 + 12 + 10 + 32 + 10 + rows * (cell + 4);
        shadeX = x;
        shadeY = y;
        shadeW = w;
        shadeH = Math.max(40, Math.min(w * 0.72f, h - below));
        if (shades.stale(SHADES, SHADES, (long) (hue * 4))) {
            int[] to = shades.texture.getTextureData();
            for (int i = 0; i < to.length && i < SHADES * SHADES; i++) to[i] = Drawing.rgb(hue, (i % SHADES) / (SHADES - 1f), 1 - (i / SHADES) / (SHADES - 1f));
            shades.texture.updateDynamicTexture();
        }
        Onyx.image(shades.at, x, y, w, shadeH, 0, 0, 1, 1);
        Onyx.clip(x - 6, y - 6, w + 12, shadeH + 12);
        knob(x + strength * w, y + (1 - bright) * shadeH, colour() | 0xFF000000);
        Onyx.unclip();
        y += shadeH + 10;
        hueY = y;
        if (hues.stale(180, 1, 1)) {
            int[] to = hues.texture.getTextureData();
            for (int i = 0; i < 180; i++) to[i] = Drawing.rgb(i * 2, 1, 1);
            hues.texture.updateDynamicTexture();
        }
        Onyx.image(hues.at, x, y + 1, w, 10, 0, 0, 1, 1);
        knob(x + hue / 360 * w, y + 6, Drawing.rgb(hue, 1, 1));
        y += 22;
        alphaY = y;
        for (int i = 0; i * 5 < w; i++) Onyx.rect(x + i * 5, y + 1 + (i % 2) * 5, Math.min(5, w - i * 5), 5, 0xFF8A8A8A);
        int solid = colour() | 0xFF000000;
        Onyx.gradientAcross(x, y + 1, w, 10, solid & 0xFFFFFF, solid);
        knob(x + alpha / 255f * w, y + 6, solid);
        y += 22;
        Onyx.round(x, y, 40, 32, th.rs, colour());
        Onyx.field(th, x + 48, y, w - 48, 32, hex != null ? hex : Drawing.hex(colour()), "#RRGGBB", hex != null && pending == null, blink, hexAll && hex != null);
        hit(x + 48, y, w - 48, 32, new Runnable() { @Override public void run() { hex = Drawing.hex(colour()); hexAll = true; searching = false; } });
        y += 42;
        for (int i = 0; i < palette.length && i < rows * columns; i++) {
            final int c = palette[i];
            float cx = x + i % columns * (cell + 4), cy = y + i / columns * (cell + 4);
            Onyx.round(cx, cy, cell, cell, 3, c | 0xFF000000);
            if (over(cx, cy, cell, cell) || c == colour()) Onyx.outline(cx, cy, cell, cell, 3, 2, th.text);
            hit(cx, cy, cell, cell, new Runnable() { @Override public void run() { colour(c); } });
        }
    }

    private static void knob(float x, float y, int argb) {
        Onyx.circle(x, y, 7, 0xFF1A1A1A);
        Onyx.circle(x, y, 6, 0xFFFFFFFF);
        Onyx.circle(x, y, 4, argb);
    }

    private void sliders(Onyx.Theme th, float x, float y, float w) {
        String[] names = {"Colour", "Strength", "Brightness"};
        sliderX = x + 8;
        sliderW = w - 16;
        sliderY = y;
        for (int i = 0; i < 3; i++) {
            Onyx.text(names[i], x, y, 13, false, th.text);
            Onyx.slider(th, sliderX, y + 18, sliderW, turn[i], drag == SLIDER && slider == i || over(x, y + 16, w, 26));
            y += 48;
        }
        if (d.frames() > 1) {
            Onyx.text("All frames", x, y + 2, 13, false, th.text);
            Onyx.toggle(th, x + w - 38, y, allFrames ? 1 : 0);
            hit(x, y - 4, w, 30, new Runnable() {
                @Override public void run() {
                    setAllFrames(!allFrames);
                }
            });
            y += 38;
        }
        float bw = (w - 8) / 2;
        Onyx.button(th, x, y, bw, 34, "Apply", true, over(x, y, bw, 34));
        hit(x, y, bw, 34, new Runnable() { @Override public void run() { recolour(true); } });
        plain(th, x + bw + 8, y, bw, 34, "Cancel", false, true, new Runnable() { @Override public void run() { recolour(false); } });
    }

    private void question(Onyx.Theme th, float sw, float sh) {
        Onyx.rect(0, 0, sw, sh, 0x80000000);
        hits.clear();
        float w = 420, h = 138, x = (sw - w) / 2, y = (sh - h) / 2;
        Onyx.panel(th, x, y, w, h, th.r);
        Onyx.text("Save your changes?", x + 20, y + 18, 17, true, th.text);
        Onyx.text(Onyx.fit(texture.label + " is not saved yet.", 13, false, w - 40), x + 20, y + 46, 13, false, th.muted);
        float by = y + h - 52, bx = x + w - 20 - 90;
        Onyx.button(th, bx, by, 90, 34, "Save", true, Onyx.inside(px, py, bx, by, 90, 34));
        hit(bx, by, 90, 34, new Runnable() {
            @Override public void run() {
                Runnable then = pending;
                pending = null;
                if (save()) then.run();
            }
        });
        float dw = 108;
        bx -= 8 + dw;
        choice(th, bx, by, dw, "Don't save", new Runnable() {
            @Override public void run() {
                Runnable then = pending;
                pending = null;
                d.saved(); // nothing left to ask about
                then.run();
            }
        });
        choice(th, x + 20, by, 120, "Keep drawing", new Runnable() { @Override public void run() { pending = null; } });
    }

    private void choice(Onyx.Theme th, float x, float y, float w, String label, Runnable action) {
        Onyx.round(x, y, w, 34, th.rs, Onyx.inside(px, py, x, y, w, 34) ? Onyx.mix(th.card | 0xFF000000, th.text, 0.12f) : th.card);
        Onyx.label(label, x, y, w, 34, 13, false, th.text);
        hit(x, y, w, 34, action);
    }

    // ---- input ----

    @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
        place(mouseX, mouseY, true);
        if (drag != NOTHING) return; // a second button during a stroke
        if (button == 0) {
            searching = false;
            hex = null;
            if (pending == null && listBar.press(px, py)) return;
            for (int i = hits.size() - 1; i >= 0; i--) {
                PackMakerScreen.Hit h = hits.get(i);
                if (!Onyx.inside(px, py, h.x, h.y, h.w, h.h)) continue;
                h.action.run();
                LiveMix.clickSound();
                return;
            }
        }
        if (pending != null || d == null) return;
        if (button == 0 && !recolouring) {
            drag = Onyx.inside(px, py, shadeX - 6, shadeY - 6, shadeW + 12, shadeH + 10) ? SHADE : Onyx.inside(px, py, shadeX - 6, hueY - 4, shadeW + 12, 20) ? HUE
                : Onyx.inside(px, py, shadeX - 6, alphaY - 4, shadeW + 12, 20) ? ALPHA : NOTHING;
        } else if (button == 0) for (int i = 0; i < 3; i++) if (Onyx.inside(px, py, sliderX - 8, sliderY + i * 48 + 14, sliderW + 16, 28)) {
            drag = SLIDER;
            slider = i;
        }
        if (drag != NOTHING) {
            moved();
            return;
        }
        if (!overCanvas()) return;
        if (button == 2 || button == 0 && Keyboard.isKeyDown(Keyboard.KEY_SPACE)) {
            drag = PAN;
            grabX = px;
            grabY = py;
            return;
        }
        if (recolouring) return;
        int x = pixelX(), y = pixelY();
        if (button == 1 || button == 0 && tool == PICK) {
            // a pixel that is not there: more of that is what the eraser draws
            if (d.editable(x, y) && d.pixel(frame, x, y) >>> 24 == 0) tool = ERASER;
            else if (d.editable(x, y)) colour(d.pixel(frame, x, y));
            return;
        }
        if (button != 0) return;
        say("", false);
        if (tool == FILL) {
            d.begin(target());
            d.fill(target(), x, y, colour(), everywhere || isShiftKeyDown());
            d.end();
            return;
        }
        d.begin(target());
        drag = STROKE;
        startX = lastX = x;
        startY = lastY = y;
        stroke(x, y);
    }

    private void stroke(int x, int y) {
        if (tool == LINE) {
            d.restore();
            d.line(target(), startX, startY, x, y, brush, colour(), mirror);
        } else if (tool == BOX) {
            d.restore();
            d.box(target(), startX, startY, x, y, brush, colour(), mirror, full || isShiftKeyDown());
        } else d.line(target(), lastX, lastY, x, y, brush, tool == ERASER ? 0 : colour(), mirror);
        lastX = x;
        lastY = y;
    }

    /** The mouse moved with a button down. */
    private void moved() {
        float f = Math.max(0, Math.min(1, (px - shadeX) / Math.max(1, shadeW)));
        switch (drag) {
            case STROKE:
                if (pixelX() != lastX || pixelY() != lastY) stroke(pixelX(), pixelY());
                break;
            case PAN:
                fitted = false;
                midX -= (px - grabX) / zoom;
                midY -= (py - grabY) / zoom;
                grabX = px;
                grabY = py;
                break;
            case SHADE:
                strength = f;
                bright = 1 - Math.max(0, Math.min(1, (py - shadeY) / Math.max(1, shadeH)));
                break;
            case HUE:
                hue = Math.min(359.9f, f * 360);
                break;
            case ALPHA:
                alpha = Math.round(f * 255);
                break;
            case SLIDER:
                float at = Math.max(0, Math.min(1, (px - sliderX) / Math.max(1, sliderW)));
                turn[slider] = Math.abs(at - 0.5f) < 0.015f ? 0.5f : at;
                turned();
                break;
            default:
        }
    }

    @Override protected void mouseClickMove(int mouseX, int mouseY, int button, long time) {
        if (listBar.held()) {
            listBar.drag(Onyx.units(mouseY));
            return;
        }
        if (drag == NOTHING) return;
        place(mouseX, mouseY, true);
        moved();
    }

    @Override protected void mouseReleased(int mouseX, int mouseY, int button) {
        if (button >= 0) listBar.release();
        if (drag == NOTHING || button < 0) return;
        if (drag == STROKE && button != 0) return;
        if (drag == STROKE && d != null) d.end();
        drag = NOTHING;
    }

    @Override public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0 || pending != null || drag != NOTHING) return;
        if (Onyx.inside(px, py, listX, listY, listW, listRoom)) scrollTo -= Math.signum(wheel) * 68;
        else if (d != null && overCanvas()) zoom(wheel > 0 ? 1.25f : 0.8f, px, py);
    }

    @Override protected void keyTyped(char c, int key) {
        if (pending != null) {
            if (key == Keyboard.KEY_ESCAPE) pending = null;
            return;
        }
        if (key == Keyboard.KEY_ESCAPE) {
            if (hex != null) hex = null;
            else if (searching && !search.isEmpty()) search = "";
            else if (recolouring) recolour(false);
            else if (drag == STROKE) {
                d.cancel();
                drag = NOTHING;
            } else leave();
            return;
        }
        if (isCtrlKeyDown()) {
            if (d == null) return;
            if (key == Keyboard.KEY_V && hex != null) typed(getClipboardString());
            else if (key == Keyboard.KEY_Z) undo(!isShiftKeyDown());
            else if (key == Keyboard.KEY_Y) undo(false);
            else if (key == Keyboard.KEY_S && canSave()) save();
            return;
        }
        if (hex != null) {
            if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) hex = null;
            else if (key == Keyboard.KEY_BACK) { if (!hex.isEmpty()) typed(hexAll ? "" : hex.substring(0, hex.length() - 1)); }
            else if ("#0123456789abcdefABCDEF".indexOf(c) >= 0 && (hexAll || hex.length() < 9)) typed(hexAll ? "" + c : hex + c);
            return;
        }
        if (searching) {
            if (key == Keyboard.KEY_BACK) { if (!search.isEmpty()) search = search.substring(0, search.length() - 1); }
            else if (c >= 32 && c != 127 && search.length() < 40) search += c;
            scrollTo = 0;
            return;
        }
        if (d == null || drag == STROKE) return;
        for (int i = 0; i < TOOL_KEYS.length; i++) if (key == TOOL_KEYS[i]) tool = i;
        if (key == Keyboard.KEY_M) mirror = !mirror;
        else if (c == '[' || c == '-') brush = Math.max(1, brush - 1);
        else if (c == ']' || c == '+') brush = Math.min(MOST_BRUSH, brush + 1);
        else {
            final int dx = key == Keyboard.KEY_LEFT ? -1 : key == Keyboard.KEY_RIGHT ? 1 : 0, dy = key == Keyboard.KEY_UP ? -1 : key == Keyboard.KEY_DOWN ? 1 : 0;
            if (dx != 0 || dy != 0) step(target(), new Runnable() { @Override public void run() { d.shift(target(), dx, dy); } });
        }
    }

    /** What stands in the colour field; it counts as soon as it is a whole colour. */
    private void typed(String text) {
        String t = text.trim();
        if (t.length() > 9) t = t.substring(0, 9);
        Integer c = Drawing.hex(t);
        if (c != null) colour(c);
        hex = t;
        hexAll = false;
    }
}
