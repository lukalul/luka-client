package dev.subframe;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import dev.luka.compat.GlStateManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * What the replay screens are drawn with: luka's menu look (its colours, font, sizes and shapes, found by class name so
 * SubFrame runs without it) and the few parts every screen is made of. A screen draws itself new each frame between
 * {@link #begin} and {@link #end}; every part that can be clicked notes where it is and what it does.
 *
 * <p>Without luka the same parts are drawn with the game's font and the look's default colours.
 */
final class Ui {
    interface Act {
        void run();
    }

    interface Pick {
        void run(int i);
    }

    interface Take {
        void run(String s);
    }

    interface Slide {
        void run(float v);
    }

    static final int PLAIN = 0, MAIN = 1, QUIET = 2, BAD = 3, LIT = 4;
    /** What deletes something, what went well, a kill. */
    static final int RED = 0xFFF96C7E, GREEN = 0xFF5FCB7F;
    /** The height of a window's top line, of a row, of buttons and other controls. */
    static final float TOP = 44, ROW = 44, H = 30;

    // ---- luka's menu look, found by name ----

    private static boolean looked, broken;
    private static MethodHandle hBegin, hEnd, hScale, hText, hWidth, hTheme, hRound, hOutline, hSoft, hGlyph, hMiddle, hImage, hMcFont;
    private static Object themeSeen;

    // the colours in use
    static boolean light;
    static int dim = 0x8F040507, panel = 0xFF0D0D10, line = 0xFF202023, text = 0xFFEFEEF4, muted = 0xFFAFADBB, faint = 0xFF9795A2,
            accent = 0xFF9881EE, button = 0xFF202023, primary = 0xFF9881EE, primaryText = 0xFFFFFFFF, selected = 0xFF2E2E31,
            off = 0xFF3C3C3F, field = 0xFF121215, card = 0xFF18181B;
    static float r = 10, rs = 8;

    private static boolean luka() {
        if (!looked) {
            looked = true;
            try {
                Class<?> o = Class.forName("dev.cbui.gui.onyx.Onyx");
                MethodHandles.Lookup l = MethodHandles.publicLookup();
                Class<?> f = float.class, s = String.class, i = int.class, v = void.class;
                hBegin = l.findStatic(o, "begin", MethodType.methodType(v, i));
                hEnd = l.findStatic(o, "end", MethodType.methodType(v));
                hScale = l.findStatic(o, "scaleFor", MethodType.methodType(f, i, i, i));
                hText = l.findStatic(o, "text", MethodType.methodType(f, s, f, f, f, boolean.class, i));
                hWidth = l.findStatic(o, "width", MethodType.methodType(f, s, f, boolean.class));
                hMiddle = l.findStatic(o, "middle", MethodType.methodType(f, f, f));
                hRound = l.findStatic(o, "round", MethodType.methodType(v, f, f, f, f, f, i));
                hOutline = l.findStatic(o, "outline", MethodType.methodType(v, f, f, f, f, f, f, i));
                hSoft = l.findStatic(o, "softLine", MethodType.methodType(v, f, i, float[].class)).asFixedArity();
                hGlyph = l.findStatic(o, "glyph", MethodType.methodType(v, s, f, f, f, i));
                hMcFont = l.findStatic(o, "minecraftFont", MethodType.methodType(boolean.class));
                hImage = l.findStatic(o, "imageRound", MethodType.methodType(v, ResourceLocation.class, f, f, f, f, f, f, f, f, f));
                Class<?> t = Class.forName("dev.cbui.gui.onyx.Onyx$Theme");
                hTheme = l.findStatic(o, "theme", MethodType.methodType(t)).asType(MethodType.methodType(Object.class));
            } catch (Throwable notThere) {
                broken = true;
            }
        }
        return !broken;
    }

    private static void failed(Throwable t) {
        if (!broken) {
            broken = true;
            SubFrameMod.LOG.warn("Replay screens: luka's look failed, a plain one is used instead: " + t);
        }
    }

    private static void colours() {
        try {
            Object t = (Object) hTheme.invokeExact();
            if (t == themeSeen || t == null) {
                return;
            }
            Class<?> c = t.getClass();
            light = c.getField("light").getBoolean(t);
            dim = c.getField("dim").getInt(t);
            panel = c.getField("panel").getInt(t);
            line = c.getField("line").getInt(t);
            text = c.getField("text").getInt(t);
            muted = c.getField("muted").getInt(t);
            faint = c.getField("faint").getInt(t);
            accent = c.getField("accent").getInt(t);
            button = c.getField("button").getInt(t);
            primary = c.getField("primary").getInt(t);
            primaryText = c.getField("primaryText").getInt(t);
            selected = c.getField("selected").getInt(t);
            off = c.getField("off").getInt(t);
            field = c.getField("field").getInt(t);
            card = c.getField("card").getInt(t);
            r = c.getField("r").getFloat(t);
            rs = c.getField("rs").getFloat(t);
            themeSeen = t;
        } catch (Throwable e) {
            failed(e);
        }
    }

    static int edge() {
        return alpha(text, 0x16);
    }

    static int soft() {
        return alpha(accent, 0x2A);
    }

    /** The accent as a letter or line colour. */
    static int ink() {
        return 0xFF000000 | mix(accent, light ? 0xFF000000 : 0xFFFFFFFF, 0.25f);
    }

    // ---- a frame ----

    private static final Minecraft mc = Minecraft.getMinecraft();
    /** Window pixels a unit, the window in units, the pointer in units. */
    float k = 1, sw = 1280, sh = 720, mx = -1, my = -1;
    /** Everything drawn is faded by this. */
    float fade = 1;
    private int gui = 1, dw = 1, dh = 1;
    private boolean onyx;
    private FontRenderer font;

    private static final class Hit {
        final float x, y, w, h;
        final Act act;

        Hit(float x, float y, float w, float h, Act act) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.act = act;
        }
    }

    private List<Hit> hits = new ArrayList<Hit>(), drawing = new ArrayList<Hit>();
    /** Parts under an open list or question do not light up. */
    private boolean blocked;
    private final java.util.ArrayDeque<float[]> clips = new java.util.ArrayDeque<float[]>();

    static int guiScale() {
        return Math.max(1, new ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor());
    }

    void layout() {
        dw = Math.max(1, mc.displayWidth);
        dh = Math.max(1, mc.displayHeight);
        gui = guiScale();
        k = 0;
        if (luka()) {
            try {
                k = (float) hScale.invokeExact(dw, dh, 0);
            } catch (Throwable t) {
                failed(t);
            }
        }
        if (k <= 0) {
            float fits = Math.min(dw / 860f, dh / 520f);
            k = Math.max(0.4f, Math.min(Math.max(Math.min(dw / 1546f, dh / 870f), Math.min(1.24f, fits)), Math.min(dw / 640f, dh / 400f)));
        }
        sw = dw / k;
        sh = dh / k;
    }

    /**
     * A pointer place the game handed over, in units. The game scaled the window pixels by the screen's own size, which is
     * stale when the window or the GUI scale changed while the screen was open: undone with that same size.
     */
    void pointer(GuiScreen screen, int guiX, int guiY) {
        if (screen == null) {
            mx = my = -1; // drawn over the game, nothing to point at
            return;
        }
        mx = guiX * (Math.max(1, mc.displayWidth) / (float) Math.max(1, screen.width)) / k;
        my = guiY * (Math.max(1, mc.displayHeight) / (float) Math.max(1, screen.height)) / k;
    }

    void begin(GuiScreen screen, int guiX, int guiY) {
        layout();
        pointer(screen, guiX, guiY);
        font = mc.fontRendererObj;
        fade = 1;
        onyx = false;
        blocked = open != null;
        list = null;
        tip = null;
        clips.clear();
        drawing = new ArrayList<Hit>();
        if (luka()) {
            colours();
            try {
                hBegin.invokeExact(0);
                onyx = true;
            } catch (Throwable t) {
                failed(t);
            }
        }
        if (!onyx) {
            GlStateManager.pushMatrix();
            GlStateManager.scale(k / gui, k / gui, 1);
            GlStateManager.disableDepth();
            GlStateManager.enableBlend();
        }
    }

    /** Draws an open list and the hint over everything, and gives the matrix back. */
    void end() {
        try {
            fade = 1;
            blocked = false;
            if (open != null) {
                if (list == null) {
                    open = null;
                } else {
                    list.run();
                }
            } else {
                hint();
            }
        } finally {
            hits = drawing;
            while (!clips.isEmpty()) {
                unclip();
            }
            if (onyx) {
                try {
                    hEnd.invokeExact();
                } catch (Throwable t) {
                    failed(t);
                    GlStateManager.popMatrix();
                }
            } else {
                GlStateManager.popMatrix();
            }
            onyx = false;
            GlStateManager.enableAlpha();
            GlStateManager.color(0, 0, 0, 0);
            GlStateManager.color(1, 1, 1, 1);
        }
    }

    /** Nothing can be clicked (the bar is hidden). */
    void nothing() {
        hits = new ArrayList<Hit>();
    }

    /** What was drawn so far is under a question: it takes no clicks and does not light up any more. */
    void over(Act outside) {
        drawing.clear();
        blocked = open != null;
        hit(0, 0, sw, sh, outside == null ? NOTHING : outside);
    }

    /** What is drawn from now on is under a question that comes later ({@link #over}). */
    void under(boolean question) {
        if (question) {
            blocked = true;
        }
    }

    private static final Act NOTHING = new Act() {
        @Override
        public void run() {
        }
    };

    static boolean inside(float px, float py, float x, float y, float w, float h) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }

    boolean hover(float x, float y, float w, float h) {
        return !blocked && drag == null && inside(mx, my, x, y, w, h) && (clips.isEmpty() || inClip(mx, my));
    }

    private boolean inClip(float px, float py) {
        float[] c = clips.peek();
        return c == null || inside(px, py, c[0], c[1], c[2] - c[0], c[3] - c[1]);
    }

    void hit(float x, float y, float w, float h, Act act) {
        float[] c = clips.peek();
        if (c != null) {
            float x1 = Math.min(x + w, c[2]), y1 = Math.min(y + h, c[3]);
            x = Math.max(x, c[0]);
            y = Math.max(y, c[1]);
            w = x1 - x;
            h = y1 - y;
        }
        if (w > 0 && h > 0) {
            drawing.add(new Hit(x, y, w, h, act));
        }
    }

    /** A press at the pointer: true when a part took it. A click beside the box being typed in takes what was typed. */
    boolean click() {
        Hit target = null;
        for (int i = hits.size() - 1; i >= 0 && target == null; i--) {
            Hit h = hits.get(i);
            if (inside(mx, my, h.x, h.y, h.w, h.h)) {
                target = h;
            }
        }
        if (focus != null && !inside(mx, my, focusBox[0], focusBox[1], focusBox[2], focusBox[3])) {
            commit();
        }
        if (target == null) {
            return false;
        }
        target.act.run();
        return true;
    }

    /** Whether a part that can be clicked is under the pointer. */
    boolean onSomething() {
        for (Hit h : hits) {
            if (inside(mx, my, h.x, h.y, h.w, h.h)) {
                return true;
            }
        }
        return false;
    }

    // ---- shapes ----

    void round(float x, float y, float w, float h, float rad, int argb) {
        argb = fade(argb, fade);
        if ((argb >>> 24) == 0 || w <= 0 || h <= 0) {
            return;
        }
        if (onyx && !broken) {
            try {
                hRound.invokeExact(x, y, w, h, rad, argb);
                return;
            } catch (Throwable t) {
                failed(t);
            }
        }
        rad = Math.max(0, Math.min(rad, Math.min(w, h) / 2));
        float px = 1 / k;
        int n = steps(rad);
        float[] in = contour(x, y, w, h, rad, -px / 2, n), out = contour(x, y, w, h, rad, px / 2, n);
        shapes(true);
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        vertex(x + w / 2, y + h / 2, argb);
        for (int i = 0; i < in.length; i += 2) {
            vertex(in[i], in[i + 1], argb);
        }
        vertex(in[0], in[1], argb);
        GL11.glEnd();
        strip(in, out, argb, argb & 0xFFFFFF);
        shapes(false);
    }

    void outline(float x, float y, float w, float h, float rad, float t, int argb) {
        argb = fade(argb, fade);
        if ((argb >>> 24) == 0 || w <= 0 || h <= 0) {
            return;
        }
        if (onyx && !broken) {
            try {
                hOutline.invokeExact(x, y, w, h, rad, t, argb);
                return;
            } catch (Throwable e) {
                failed(e);
            }
        }
        t = Math.max(t, 1 / k);
        rad = Math.max(0, Math.min(rad, Math.min(w, h) / 2));
        int n = steps(rad);
        shapes(true);
        strip(contour(x, y, w, h, rad, 0, n), contour(x, y, w, h, rad, -t, n), argb, argb);
        shapes(false);
    }

    void rect(float x, float y, float w, float h, int argb) {
        argb = fade(argb, fade);
        if ((argb >>> 24) == 0 || w <= 0 || h <= 0) {
            return;
        }
        shapes(true);
        GL11.glBegin(GL11.GL_QUADS);
        vertex(x, y, argb);
        vertex(x, y + h, argb);
        vertex(x + w, y + h, argb);
        vertex(x + w, y, argb);
        GL11.glEnd();
        shapes(false);
    }

    /** A line one screen pixel thin, across. */
    void hair(float x, float y, float w) {
        rect(x, Math.round(y * k) / k, w, Math.max(1, Math.round(k)) / k, line);
    }

    void hairDown(float x, float y, float h) {
        rect(Math.round(x * k) / k, y, Math.max(1, Math.round(k)) / k, h, line);
    }

    void circle(float cx, float cy, float rad, int argb) {
        round(cx - rad, cy - rad, 2 * rad, 2 * rad, rad, argb);
    }

    void triangle(float ax, float ay, float bx, float by, float cx, float cy, int argb) {
        argb = fade(argb, fade);
        if ((argb >>> 24) == 0) {
            return;
        }
        shapes(true);
        GL11.glBegin(GL11.GL_TRIANGLES);
        vertex(ax, ay, argb);
        vertex(bx, by, argb);
        vertex(cx, cy, argb);
        GL11.glEnd();
        shapes(false);
    }

    /** Strokes through the points (x, y pairs). */
    void stroke(float t, int argb, float... p) {
        argb = fade(argb, fade);
        if (onyx && !broken) {
            try {
                hSoft.invokeExact(t, argb, p);
                return;
            } catch (Throwable e) {
                failed(e);
            }
        }
        shapes(true);
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i + 3 < p.length; i += 2) {
            float dx = p[i + 2] - p[i], dy = p[i + 3] - p[i + 1], len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len < 1e-4f) {
                continue;
            }
            float nx = -dy / len * t / 2, ny = dx / len * t / 2;
            vertex(p[i] + nx, p[i + 1] + ny, argb);
            vertex(p[i + 2] + nx, p[i + 3] + ny, argb);
            vertex(p[i + 2] - nx, p[i + 3] - ny, argb);
            vertex(p[i] - nx, p[i + 1] - ny, argb);
        }
        GL11.glEnd();
        shapes(false);
    }

    void clip(float x, float y, float w, float h) {
        float[] outer = clips.peek();
        float x1 = x + w, y1 = y + h;
        if (outer != null) {
            x = Math.max(x, outer[0]);
            y = Math.max(y, outer[1]);
            x1 = Math.min(x1, outer[2]);
            y1 = Math.min(y1, outer[3]);
        }
        clips.push(new float[] {x, y, Math.max(x, x1), Math.max(y, y1)});
        scissor();
    }

    void unclip() {
        if (!clips.isEmpty()) {
            clips.pop();
        }
        scissor();
    }

    private void scissor() {
        float[] c = clips.peek();
        if (c == null) {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            return;
        }
        int x0 = (int) Math.floor(c[0] * k), y0 = (int) Math.floor(c[1] * k), x1 = (int) Math.ceil(c[2] * k), y1 = (int) Math.ceil(c[3] * k);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(Math.max(0, x0), Math.max(0, dh - y1), Math.max(0, x1 - Math.max(0, x0)), Math.max(0, y1 - y0));
    }

    /** A picture with round corners. */
    void image(ResourceLocation tex, float x, float y, float w, float h, float u0, float v0, float u1, float v1, float rad) {
        if (onyx && !broken) {
            try {
                hImage.invokeExact(tex, x, y, w, h, u0, v0, u1, v1, rad);
                return;
            } catch (Throwable e) {
                failed(e);
            }
        }
        StudioThumbs.blit(tex, x, y, x + w, y + h, u0, v0, u1, v1, 255);
    }

    private boolean cullWas;

    private void shapes(boolean on) {
        if (on) {
            cullWas = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            GlStateManager.disableCull();
            GlStateManager.disableTexture2D();
            GlStateManager.enableBlend();
            GlStateManager.disableAlpha();
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            GlStateManager.shadeModel(GL11.GL_SMOOTH);
        } else {
            GlStateManager.shadeModel(GL11.GL_FLAT);
            if (cullWas) {
                GlStateManager.enableCull();
            }
            GlStateManager.enableAlpha();
            GlStateManager.enableTexture2D();
            // the vertex colours changed the GL colour behind GlStateManager's back
            GlStateManager.color(0, 0, 0, 0);
            GlStateManager.color(1, 1, 1, 1);
        }
    }

    private static void vertex(float x, float y, int argb) {
        GL11.glColor4ub((byte) (argb >> 16), (byte) (argb >> 8), (byte) argb, (byte) (argb >>> 24));
        GL11.glVertex2f(x, y);
    }

    private int steps(float rad) {
        return Math.max(1, Math.min(16, (int) Math.ceil(rad * k / 1.5f)));
    }

    /** The outline of a rounded box grown by {@code grow} units, clockwise from the top of its right top corner. */
    private static float[] contour(float x, float y, float w, float h, float rad, float grow, int steps) {
        float[][] corners = {{x + w - rad, y + rad, -90}, {x + w - rad, y + h - rad, 0}, {x + rad, y + h - rad, 90}, {x + rad, y + rad, 180}};
        float[] out = new float[4 * (steps + 1) * 2];
        int i = 0;
        for (float[] c : corners) {
            for (int s = 0; s <= steps; s++) {
                double a = Math.toRadians(c[2] + 90.0 * s / steps);
                out[i++] = c[0] + (float) Math.cos(a) * (rad + grow);
                out[i++] = c[1] + (float) Math.sin(a) * (rad + grow);
            }
        }
        return out;
    }

    private static void strip(float[] a, float[] b, int ca, int cb) {
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i = 0; i <= a.length; i += 2) {
            int j = i % a.length;
            vertex(a[j], a[j + 1], ca);
            vertex(b[j], b[j + 1], cb);
        }
        GL11.glEnd();
    }

    // ---- line pictures ----

    /** A small line picture in a square of {@code size} units: luka's own where it has one, else drawn on the same grid of 24. */
    void icon(String what, float x, float y, float size, int argb) {
        float u = size / 24, t = 2 * u;
        switch (what) {
            case "play!":
                triangle(x + 7 * u, y + 4.5f * u, x + 7 * u, y + 19.5f * u, x + 19.5f * u, y + 12 * u, argb);
                break;
            case "pause!":
                round(x + 6.5f * u, y + 5 * u, 4 * u, 14 * u, u, argb);
                round(x + 13.5f * u, y + 5 * u, 4 * u, 14 * u, u, argb);
                break;
            case "stop!":
                round(x + 6 * u, y + 6 * u, 12 * u, 12 * u, 2 * u, argb);
                break;
            case "camera":
                grid(x, y, u, t, argb, 3.5f, 7, 15.5f, 7, 15.5f, 17.5f, 3.5f, 17.5f, 3.5f, 7);
                grid(x, y, u, t, argb, 15.5f, 10.8f, 20.5f, 8, 20.5f, 16.5f, 15.5f, 13.7f);
                break;
            case "clip":
                arc(x + 6.5f * u, y + 6.5f * u, 2.8f * u, 0, 360, t, argb);
                arc(x + 6.5f * u, y + 17.5f * u, 2.8f * u, 0, 360, t, argb);
                grid(x, y, u, t, argb, 8.8f, 8.2f, 20, 17.5f);
                grid(x, y, u, t, argb, 8.8f, 15.8f, 20, 6.5f);
                break;
            case "loop":
                grid(x, y, u, t, argb, 4.5f, 11, 4.5f, 7.5f, 19, 7.5f);
                grid(x, y, u, t, argb, 16, 4.5f, 19, 7.5f, 16, 10.5f);
                grid(x, y, u, t, argb, 19.5f, 13, 19.5f, 16.5f, 5, 16.5f);
                grid(x, y, u, t, argb, 8, 13.5f, 5, 16.5f, 8, 19.5f);
                break;
            case "folder":
                grid(x, y, u, t, argb, 3.5f, 5.5f, 9.5f, 5.5f, 11.5f, 8, 20.5f, 8, 20.5f, 18.5f, 3.5f, 18.5f, 3.5f, 5.5f);
                break;
            case "film":
                grid(x, y, u, t, argb, 3.5f, 5, 20.5f, 5, 20.5f, 19, 3.5f, 19, 3.5f, 5);
                grid(x, y, u, t, argb, 10, 9, 15, 12, 10, 15, 10, 9);
                break;
            case "trash":
                grid(x, y, u, t, argb, 4.5f, 7, 19.5f, 7);
                grid(x, y, u, t, argb, 9, 7, 9, 4.5f, 15, 4.5f, 15, 7);
                grid(x, y, u, t, argb, 6.5f, 7, 7.5f, 20, 16.5f, 20, 17.5f, 7);
                break;
            case "undo":
                grid(x, y, u, t, argb, 8.5f, 5, 4.5f, 9, 8.5f, 13);
                grid(x, y, u, t, argb, 4.5f, 9, 14.5f, 9);
                arc(x + 14.5f * u, y + 13.8f * u, 4.8f * u, -90, 90, t, argb);
                grid(x, y, u, t, argb, 14.5f, 18.6f, 9, 18.6f);
                break;
            case "redo":
                grid(x, y, u, t, argb, 15.5f, 5, 19.5f, 9, 15.5f, 13);
                grid(x, y, u, t, argb, 19.5f, 9, 9.5f, 9);
                arc(x + 9.5f * u, y + 13.8f * u, 4.8f * u, 90, 270, t, argb);
                grid(x, y, u, t, argb, 9.5f, 18.6f, 15, 18.6f);
                break;
            case "sound":
                grid(x, y, u, t, argb, 4, 9.5f, 7.5f, 9.5f, 12, 5.5f, 12, 18.5f, 7.5f, 14.5f, 4, 14.5f, 4, 9.5f);
                arc(x + 12.5f * u, y + 12 * u, 4 * u, -50, 50, t, argb);
                arc(x + 12.5f * u, y + 12 * u, 7.5f * u, -50, 50, t, argb);
                break;
            case "keys":
                grid(x, y, u, t, argb, 3, 6.5f, 21, 6.5f, 21, 17.5f, 3, 17.5f, 3, 6.5f);
                grid(x, y, u, t, argb, 8, 14, 16, 14);
                for (int i = 0; i < 4; i++) {
                    circle(x + (6.8f + i * 3.5f) * u, y + 10.2f * u, 1.1f * u, argb);
                }
                break;
            case "help":
                arc(x + 12 * u, y + 12 * u, 8.5f * u, 0, 360, t, argb);
                arc(x + 12 * u, y + 9.8f * u, 2.6f * u, 180, 405, t, argb);
                grid(x, y, u, t, argb, 12.6f, 12.8f, 12, 14);
                circle(x + 12 * u, y + 16.8f * u, 1.2f * u, argb);
                break;
            case "menu":
                grid(x, y, u, t, argb, 4.5f, 7, 19.5f, 7);
                grid(x, y, u, t, argb, 4.5f, 12, 19.5f, 12);
                grid(x, y, u, t, argb, 4.5f, 17, 19.5f, 17);
                break;
            case "split":
                grid(x, y, u, t, argb, 12, 3.5f, 12, 20.5f);
                grid(x, y, u, t, argb, 8, 7, 3.5f, 7, 3.5f, 17, 8, 17);
                grid(x, y, u, t, argb, 16, 7, 20.5f, 7, 20.5f, 17, 16, 17);
                break;
            case "fit":
                grid(x, y, u, t, argb, 3.5f, 5, 3.5f, 19);
                grid(x, y, u, t, argb, 20.5f, 5, 20.5f, 19);
                grid(x, y, u, t, argb, 7, 12, 17, 12);
                grid(x, y, u, t, argb, 9.5f, 9.5f, 7, 12, 9.5f, 14.5f);
                grid(x, y, u, t, argb, 14.5f, 9.5f, 17, 12, 14.5f, 14.5f);
                break;
            case "check":
                grid(x, y, u, t, argb, 5, 12.5f, 10, 17.5f, 19.5f, 7);
                break;
            case "prev":
                grid(x, y, u, t, argb, 14.5f, 6, 8.5f, 12, 14.5f, 18);
                break;
            case "next":
                grid(x, y, u, t, argb, 9.5f, 6, 15.5f, 12, 9.5f, 18);
                break;
            case "down":
                grid(x, y, u, t, argb, 7, 10, 12, 15, 17, 10);
                break;
            case "up":
                grid(x, y, u, t, argb, 7, 14, 12, 9, 17, 14);
                break;
            case "close":
            case "back":
            case "plus":
            case "pencil":
            case "share":
            case "search":
                plainIcon(what, x, y, u, t, argb);
                break;
            default:
                if (onyx && !broken) {
                    try {
                        hGlyph.invokeExact(what, x, y, size, fade(argb, fade));
                        return;
                    } catch (Throwable e) {
                        failed(e);
                    }
                }
                plainIcon(what, x, y, u, t, argb);
        }
    }

    /** The few pictures luka's kit has too; the rest of them stand in for it in a game without it. */
    private void plainIcon(String what, float x, float y, float u, float t, int argb) {
        switch (what) {
            case "close":
                grid(x, y, u, t, argb, 6, 6, 18, 18);
                grid(x, y, u, t, argb, 18, 6, 6, 18);
                break;
            case "back":
                grid(x, y, u, t, argb, 20, 12, 4.5f, 12);
                grid(x, y, u, t, argb, 11, 5.5f, 4.5f, 12, 11, 18.5f);
                break;
            case "plus":
                grid(x, y, u, t, argb, 12, 5, 12, 19);
                grid(x, y, u, t, argb, 5, 12, 19, 12);
                break;
            case "play":
                grid(x, y, u, t, argb, 7, 4.5f, 19, 12, 7, 19.5f, 7, 4.5f);
                break;
            case "pencil":
                grid(x, y, u, t, argb, 4, 20, 5.2f, 15.4f, 16, 4.6f, 19.4f, 8, 8.6f, 18.8f, 4, 20);
                break;
            case "share":
                grid(x, y, u, t, argb, 12, 15, 12, 3.5f);
                grid(x, y, u, t, argb, 7.5f, 8, 12, 3.5f, 16.5f, 8);
                grid(x, y, u, t, argb, 5, 13, 5, 20, 19, 20, 19, 13);
                break;
            case "gear":
                arc(x + 12 * u, y + 12 * u, 3 * u, 0, 360, t, argb);
                arc(x + 12 * u, y + 12 * u, 7.5f * u, 0, 360, t * 1.5f, argb);
                break;
            case "search":
                arc(x + 10.5f * u, y + 10.5f * u, 6.5f * u, 0, 360, t, argb);
                grid(x, y, u, t, argb, 15.4f, 15.4f, 20.5f, 20.5f);
                break;
            case "people":
            case "person":
                arc(x + 12 * u, y + 8 * u, 3.8f * u, 0, 360, t, argb);
                arc(x + 12 * u, y + 20.5f * u, 7 * u, 180, 360, t, argb);
                break;
            default:
                grid(x, y, u, t, argb, 5, 12, 19, 12);
        }
    }

    private void grid(float x, float y, float u, float t, int argb, float... p) {
        float[] q = new float[p.length];
        for (int i = 0; i < p.length; i += 2) {
            q[i] = x + p[i] * u;
            q[i + 1] = y + p[i + 1] * u;
        }
        stroke(t, argb, q);
        for (int i = 0; i < q.length; i += 2) {
            stroke(t, argb, q[i] - t * 0.3f, q[i + 1], q[i] + t * 0.3f, q[i + 1]); // a soft joint
        }
    }

    /** Part of a circle; degrees run clockwise from the right. */
    private void arc(float cx, float cy, float rad, float from, float to, float t, int argb) {
        int n = Math.max(6, Math.round((to - from) / 15));
        float[] q = new float[(n + 1) * 2];
        for (int i = 0; i <= n; i++) {
            double a = Math.toRadians(from + (to - from) * i / n);
            q[i * 2] = cx + (float) Math.cos(a) * rad;
            q[i * 2 + 1] = cy + (float) Math.sin(a) * rad;
        }
        stroke(t, argb, q);
    }

    // ---- text ----

    float text(String s, float x, float y, float size, boolean bold, int argb) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        argb = fade(argb, fade);
        if ((argb >>> 24) < 4) {
            return width(s, size, bold);
        }
        if (onyx && !broken) {
            try {
                return (float) hText.invokeExact(s, x, y, size, bold, argb);
            } catch (Throwable t) {
                failed(t);
            }
        }
        float f = pixelScale(size);
        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y + size * 0.1f, 0);
        GlStateManager.scale(f, f, 1);
        font.drawString(bold ? "\u00a7l" + s : s, 0, 0, argb);
        GlStateManager.popMatrix();
        GlStateManager.enableBlend();
        return width(s, size, bold);
    }

    float width(String s, float size, boolean bold) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        if (onyx && !broken) {
            try {
                return (float) hWidth.invokeExact(s, size, bold);
            } catch (Throwable t) {
                failed(t);
            }
        }
        FontRenderer f = font == null ? mc.fontRendererObj : font;
        return f.getStringWidth(bold ? "\u00a7l" + s : s) * pixelScale(size);
    }

    /** The game's 9-pixel font scaled to {@code size} units, on whole screen pixels. */
    private float pixelScale(float size) {
        return Math.max(1, Math.round(size / 11 * k)) / k;
    }

    /** The top of a line whose capitals stand in the middle of {@code cy}. */
    float middle(float cy, float size) {
        if (onyx && !broken) {
            try {
                return (float) hMiddle.invokeExact(cy, size);
            } catch (Throwable t) {
                failed(t);
            }
        }
        return cy - 3.5f * pixelScale(size) - size * 0.1f;
    }

    /** Whether the Minecraft font is used (it is wider and boxes need a margin). */
    private boolean wide() {
        if (onyx && !broken) {
            try {
                return (boolean) hMcFont.invokeExact();
            } catch (Throwable t) {
                failed(t);
            }
        }
        return true;
    }

    /** Text whose middle is at {@code cy}; returns its width. */
    float mid(String s, float x, float cy, float size, boolean bold, int argb) {
        return text(s, x, middle(cy, size), size, bold, argb);
    }

    void right(String s, float rx, float cy, float size, boolean bold, int argb) {
        mid(s, rx - width(s, size, bold), cy, size, bold, argb);
    }

    void centred(String s, float cx, float cy, float size, boolean bold, int argb) {
        mid(s, cx - width(s, size, bold) / 2, cy, size, bold, argb);
    }

    /** {@code s} cut with "..." to fit {@code max} units. */
    String fit(String s, float size, boolean bold, float max) {
        if (s == null || width(s, size, bold) <= max) {
            return s;
        }
        int lo = 0, hi = s.length() - 1;
        while (lo < hi) {
            int m = (lo + hi + 1) / 2;
            if (width(s.substring(0, m) + "...", size, bold) <= max) {
                lo = m;
            } else {
                hi = m - 1;
            }
        }
        return lo == 0 ? "" : s.substring(0, lo) + "...";
    }

    /** The end of {@code s} with "..." before it: for folders, whose end says which one it is. */
    String fitEnd(String s, float size, boolean bold, float max) {
        if (s == null || width(s, size, bold) <= max) {
            return s;
        }
        int cut = 1;
        while (cut < s.length() && width("..." + s.substring(cut), size, bold) > max) {
            cut++;
        }
        return cut >= s.length() ? "" : "..." + s.substring(cut);
    }

    List<String> wrap(String s, float size, float max) {
        List<String> lines = new ArrayList<String>();
        StringBuilder l = new StringBuilder();
        for (String word : s.split(" ")) {
            String longer = l.length() == 0 ? word : l + " " + word;
            if (l.length() > 0 && width(longer, size, false) > max) {
                lines.add(l.toString());
                l = new StringBuilder(word);
            } else {
                l.setLength(0);
                l.append(longer);
            }
        }
        if (l.length() > 0) {
            lines.add(l.toString());
        }
        return lines;
    }

    // ---- parts ----

    /** What is behind a menu: a plain dark in the main menu, the look's shade over a world. */
    void backdrop() {
        rect(0, 0, sw, sh, mc.theWorld == null ? light ? 0xFFDADAD6 : 0xFF050609 : dim);
    }

    /** One solid panel with a thin edge; what is behind it must not show through (the hotbar, the chat). */
    void panel(float x, float y, float w, float h) {
        round(x, y, w, h, r, 0xFF000000 | panel);
        outline(x, y, w, h, r, 1, alpha(text, 0x24));
    }

    /** A small card over the rest: lists, hints, messages. */
    void popup(float x, float y, float w, float h) {
        round(x - 3, y, w + 6, h + 6, r + 3, 0x24000000);
        round(x, y, w, h, r, mix(panel | 0xFF000000, text, 0.04f));
        outline(x, y, w, h, r, 1, alpha(text, 0x24));
    }

    /** A window's top line: what it is, a quiet word beside it, a cross at the right. Returns where the free room at its right ends. */
    float topBar(float x, float y, float w, String icon, String title, String note, Act back, Act close) {
        float tx = x + 16;
        if (back != null) {
            iconButton(x + 8, y + 8, 28, "back", false, "Back (Esc)", back);
            tx = x + 44;
        } else if (icon != null) {
            icon(icon, x + 16, y + 13, 18, ink());
            tx = x + 43;
        }
        float end = x + w - (close == null ? 12 : 48);
        float tw = mid(fit(title, 14, true, end - tx), tx, y + TOP / 2, 14, true, text);
        if (note != null && end - tx - tw > 60) {
            mid(fit(note, 12.5f, false, end - tx - tw - 10), tx + tw + 10, y + TOP / 2, 12.5f, false, faint);
        }
        if (close != null) {
            iconButton(x + w - 40, y + 8, 28, "close", false, "Close (Esc)", close);
        }
        hair(x, y + TOP, w);
        return end;
    }

    /** For the checks: where each part was drawn last, by its words or picture (window pixels); null: not noted. */
    static java.util.Map<String, float[]> marks;

    void mark(String name, float x, float y, float w, float h) {
        if (marks != null && name != null) {
            marks.put(name, new float[] {(x + w / 2) * k, (y + h / 2) * k, x * k, y * k, w * k, h * k});
        }
    }

    void iconButton(float x, float y, float size, String icon, boolean on, String hint, Act act) {
        mark(icon, x, y, size, size);
        boolean hv = hover(x, y, size, size);
        if (on || hv) {
            round(x, y, size, size, rs, on ? soft() : selected);
        }
        float is = size >= 28 ? 16 : 14;
        icon(icon, x + (size - is) / 2, y + (size - is) / 2, is, on ? ink() : hv ? text : muted);
        hit(x, y, size, size, act);
        if (hv && hint != null) {
            tip(hint);
        }
    }

    /** As wide as a button with this picture and these words wants to be. */
    float buttonWidth(String icon, String label) {
        return width(label, 13.5f, true) + (icon == null ? 28 : 28 + 22);
    }

    void button(float x, float y, float w, float h, String icon, String label, int kind, Act act) {
        button(x, y, w, h, icon, label, kind, true, act);
    }

    void button(float x, float y, float w, float h, String icon, String label, int kind, boolean enabled, Act act) {
        boolean hv = enabled && hover(x, y, w, h);
        mark(label == null || label.isEmpty() ? icon : label, x, y, w, h);
        int ink;
        if (kind == MAIN) {
            round(x, y, w, h, rs, !enabled ? fade(primary, 0.35f) : hv ? mix(primary, 0xFFFFFFFF, 0.14f) : primary);
            ink = enabled ? primaryText : fade(primaryText, 0.7f);
        } else if (kind == QUIET) {
            if (hv) {
                round(x, y, w, h, rs, selected);
            }
            ink = hv ? text : muted;
        } else if (kind == LIT) {
            round(x, y, w, h, rs, hv ? alpha(accent, 0x3C) : soft());
            ink = ink();
        } else {
            boolean bad = kind == BAD;
            round(x, y, w, h, rs, hv ? bad ? alpha(RED, 0x30) : selected : button);
            outline(x, y, w, h, rs, 1, edge());
            ink = bad ? RED : text;
        }
        if (!enabled && kind != MAIN) {
            ink = fade(ink, 0.4f);
        }
        float size = 13.5f, is = 16, gap = 7, room = w - (wide() ? 12 : 10);
        boolean bold = kind != QUIET;
        if (label == null || label.isEmpty()) {
            icon(icon, x + (w - is) / 2, y + (h - is) / 2, is, ink);
        } else {
            float tw = width(label, size, bold);
            if (icon != null && tw + is + gap > room) {
                icon = null;
            }
            while (tw > room && size > 10.5f) {
                size -= 0.5f;
                tw = width(label, size, bold);
            }
            if (tw > room) {
                label = fit(label, size, bold, room);
                tw = width(label, size, bold);
            }
            float at = x + (w - tw - (icon == null ? 0 : is + gap)) / 2;
            if (icon != null) {
                icon(icon, at, y + (h - is) / 2, is, ink);
                at += is + gap;
            }
            mid(label, at, y + h / 2, size, bold, ink);
        }
        if (enabled) {
            hit(x, y, w, h, act);
        }
    }

    /** A line of a menu: a picture, its words and a quiet word (its key) at the right. */
    void row(float x, float y, float w, float h, String icon, String label, String key, boolean on, int ink, Act act) {
        boolean hv = hover(x, y, w, h);
        mark(label, x, y, w, h);
        if (on || hv) {
            round(x, y, w, h, rs, on ? selected : card);
        }
        if (icon != null) {
            icon(icon, x + 10, y + h / 2 - 8, 16, ink != 0 ? ink : on || hv ? text : muted);
        }
        float at = x + (icon == null ? 10 : 37), kw = key == null ? 0 : width(key, 12, false) + 12;
        mid(fit(label, 14, false, x + w - at - 8 - kw), at, y + h / 2, 14, false, ink != 0 ? ink : text);
        if (key != null) {
            right(key, x + w - 12, y + h / 2, 12, false, faint);
        }
        hit(x, y, w, h, act);
    }

    /** A setting's words at the left of its line: the name and, below it, a short quiet one. */
    void label(float x, float y, float w, float h, String name, String small) {
        if (small == null || small.isEmpty()) {
            mid(fit(name, 14, false, w), x, y + h / 2, 14, false, text);
        } else {
            mid(fit(name, 14, false, w), x, y + h / 2 - 8, 14, false, text);
            mid(fit(small, 12, false, w), x, y + h / 2 + 9, 12, false, faint);
        }
    }

    float segmentsWidth(String[] labels) {
        float w = 4;
        for (String s : labels) {
            w += width(s, 13, false) + 22;
        }
        return w;
    }

    /**
     * One choice out of a few, its right end at {@code rx}: side by side where they fit into {@code maxW}, else as a list
     * to open. {@code selected} -1: none of them ({@code other} is shown then, when it is a list). Returns its left end.
     */
    float choice(String id, float rx, float y, float maxW, String[] labels, int selected, String other, boolean enabled, final Pick pick) {
        return choice(id, rx, y, maxW, labels, selected, other, enabled, -1, null, pick);
    }

    /** The same with one choice that cannot be taken now: number {@code off} (-1: all can), {@code why} shows when it is pointed at. */
    float choice(String id, float rx, float y, float maxW, String[] labels, int selected, String other, boolean enabled, int off, String why, final Pick pick) {
        float w = segmentsWidth(labels);
        if (w > maxW) {
            String shown = selected >= 0 ? labels[selected] : other == null ? "Other" : other;
            float dw = Math.min(maxW, Math.max(96, widest(labels, shown) + 44));
            drop(id, rx - dw, y, dw, H, shown, labels, selected, enabled, off, why, pick);
            return rx - dw;
        }
        float x = rx - w;
        round(x, y, w, H, rs, enabled ? button : fade(button, 0.5f));
        float at = x + 2;
        for (int i = 0; i < labels.length; i++) {
            float sw = width(labels[i], 13, false) + 22;
            boolean can = enabled && i != off, on = i == selected, hv = can && hover(at, y, sw, H);
            mark(id + ":" + labels[i], at, y, sw, H);
            if (on) {
                float rad = Math.max(0, rs - 2);
                round(at, y + 2, sw, H - 4, rad, light ? 0xFFFFFFFF : 0xFF000000 | panel);
                outline(at, y + 2, sw, H - 4, rad, 1, edge());
            }
            int ink = on ? ink() : hv ? text : muted;
            centred(labels[i], at + sw / 2, y + H / 2, 13, false, can ? ink : fade(ink, 0.4f));
            final int n = i;
            if (can) {
                hit(at, y, sw, H, () -> pick.run(n));
            } else if (enabled && hover(at, y, sw, H)) {
                tip(why);
            }
            at += sw;
        }
        return x;
    }

    private float widest(String[] labels, String shown) {
        float w = width(shown, 13.5f, false);
        for (String s : labels) {
            w = Math.max(w, width(s, 13.5f, false));
        }
        return w;
    }

    // ---- a list that opens ----

    /** The list that is open, or null. */
    private String open;
    private Act list;
    private float listScroll;

    boolean listOpen() {
        return open != null;
    }

    /** A value that opens a list of its choices. */
    void drop(final String id, final float x, final float y, final float w, final float h, String shown, final String[] options, final int selected,
            boolean enabled, final Pick pick) {
        drop(id, x, y, w, h, shown, options, selected, enabled, -1, null, pick);
    }

    private void drop(final String id, final float x, final float y, final float w, final float h, String shown, final String[] options, final int selected,
            boolean enabled, final int off, final String why, final Pick pick) {
        mark(id, x, y, w, h);
        boolean isOpen = id.equals(open), hv = enabled && (hover(x, y, w, h) || isOpen);
        round(x, y, w, h, rs, hv ? this.selected : button);
        int ink = enabled ? text : fade(text, 0.4f);
        mid(fit(shown, 13.5f, false, w - 36), x + 11, y + h / 2, 13.5f, false, ink);
        icon(isOpen ? "up" : "down", x + w - 24, y + h / 2 - 8, 16, fade(muted, enabled ? 1 : 0.4f));
        if (enabled) {
            hit(x, y, w, h, () -> {
                open = id;
                listScroll = 0;
            });
        }
        if (isOpen) {
            list = () -> list(x, y, w, h, options, selected, off, why, pick);
        }
    }

    private void list(float x, float y, float w, float h, String[] options, int selected, int off, String why, final Pick pick) {
        float rowH = 30, lw = w;
        for (String s : options) {
            lw = Math.max(lw, width(s, 13.5f, false) + 48);
        }
        lw = Math.min(lw, sw - 16);
        float full = options.length * rowH + 8, lh = Math.min(full, sh - 16);
        float lx = Math.max(8, Math.min(sw - lw - 8, x + w - lw)), ly = y + h + 4;
        if (ly + lh > sh - 8) {
            ly = y - 4 - lh >= 8 ? y - 4 - lh : Math.max(8, sh - 8 - lh);
        }
        listScroll = Math.max(0, Math.min(full - lh, listScroll));
        drawing.clear();
        hit(0, 0, sw, sh, () -> open = null);
        popup(lx, ly, lw, lh);
        clip(lx, ly + 4, lw, lh - 8);
        for (int i = 0; i < options.length; i++) {
            float ry = ly + 4 + i * rowH - listScroll;
            boolean can = i != off, over = hover(lx + 4, ry, lw - 8, rowH), hv = can && over;
            mark("list:" + options[i], lx + 4, ry, lw - 8, rowH);
            if (hv) {
                round(lx + 4, ry, lw - 8, rowH, rs, this.selected);
            }
            mid(fit(options[i], 13.5f, false, lw - 44), lx + 14, ry + rowH / 2, 13.5f, false, i == selected ? ink() : hv ? text : can ? muted : fade(muted, 0.4f));
            if (i == selected) {
                icon("check", lx + lw - 28, ry + rowH / 2 - 7, 14, ink());
            }
            if (!can) {
                if (over) {
                    tip(why);
                }
                hit(lx + 4, ry, lw - 8, rowH, () -> { });
                continue;
            }
            final int n = i;
            hit(lx + 4, ry, lw - 8, rowH, () -> {
                open = null;
                pick.run(n);
            });
        }
        unclip();
    }

    // ---- switches and sliders ----

    void toggle(float x, float y, boolean on, Act act) {
        round(x + 1, y + 1, 36, 20, 10, on ? accent : off);
        circle(x + (on ? 27 : 11), y + 11, 8, on || light ? 0xFFFFFFFF : 0xFFCBCAD1);
        hit(x - 4, y - 4, 46, 30, act);
    }

    /** The slider the pointer holds, or null. */
    private String drag;
    private Act dragDone;

    boolean dragging() {
        return drag != null;
    }

    /** A slider from 0 to 1; {@code done} runs when it is let go. */
    void slider(final String id, final float x, float y, final float w, float value, final Slide slide, final Act done) {
        if (id.equals(drag)) {
            if (Mouse.isButtonDown(0)) {
                value = Math.max(0, Math.min(1, (mx - x) / w));
                slide.run(value);
            } else {
                drag = null;
                if (done != null) {
                    done.run();
                }
            }
        }
        boolean hv = id.equals(drag) || hover(x - 8, y, w + 16, 22);
        round(x, y + 9, w, 4, 2, off);
        round(x, y + 9, w * value, 4, 2, accent);
        float t = hv ? 1 : 0;
        round(x + w * value - 6 - t / 2, y + 3 - t / 2, 12 + t, 16 + t, 5, light ? accent : 0xFFFFFFFF);
        hit(x - 8, y, w + 16, 22, () -> {
            drag = id;
            slide.run(Math.max(0, Math.min(1, (mx - x) / w)));
        });
    }

    // ---- a box to type in ----

    /** The box being typed in, or null; its text, where the caret is, whether all of it is marked. */
    private String focus;
    private String typed = "";
    private int caret, longest;
    private boolean all;
    private float[] focusBox = {0, 0, 0, 0};
    private Take commit, live;
    private long blink;

    boolean typing() {
        return focus != null;
    }

    void focus(String id, String value, Take commit, Take live, int longest) {
        focus = id;
        typed = value == null ? "" : value;
        caret = typed.length();
        all = !typed.isEmpty();
        this.commit = commit;
        this.live = live;
        this.longest = longest;
        blink = System.currentTimeMillis();
        Keyboard.enableRepeatEvents(true);
    }

    /** Stops typing without taking it. */
    void forget() {
        focus = null;
        Keyboard.enableRepeatEvents(false);
    }

    /** Takes what was typed. */
    void commit() {
        if (focus == null) {
            return;
        }
        Take c = commit;
        String s = typed;
        forget();
        if (c != null) {
            c.run(s);
        }
    }

    /**
     * A box to type a value in. {@code commit} takes the text (Enter, or a click elsewhere), {@code live} every change;
     * Esc leaves it as it was.
     */
    void field(final String id, float x, float y, float w, float h, final String value, String hint, final Take commit, final Take live, final int longest) {
        boolean on = id.equals(focus);
        mark(id, x, y, w, h);
        round(x, y, w, h, rs, field);
        outline(x, y, w, h, rs, 1, on ? accent : hover(x, y, w, h) ? alpha(text, 0x3A) : edge());
        String s = on ? typed : value == null ? "" : value;
        float size = 13.5f, room = w - 20, ty = middle(y + h / 2, size);
        if (s.isEmpty() && !on) {
            text(fit(hint, size, false, room), x + 10, ty, size, false, faint);
        } else if (!on) {
            text(fit(s, size, false, room), x + 10, ty, size, false, text);
        } else {
            focusBox = new float[] {x, y, w, h};
            float before = width(s.substring(0, Math.min(caret, s.length())), size, false), tw = width(s, size, false);
            float shift = tw <= room ? 0 : Math.max(0, Math.min(tw - room, before - room * 0.8f));
            clip(x + 6, y, w - 12, h);
            if (all && !s.isEmpty()) {
                rect(x + 9 - shift, y + h / 2 - 9, tw + 2, 18, alpha(accent, 0x66));
            }
            text(s, x + 10 - shift, ty, size, false, text);
            if (!all && (System.currentTimeMillis() - blink) / 500 % 2 == 0) {
                rect(x + 10 - shift + before, y + h / 2 - 8, Math.max(1, Math.round(k)) / k, 16, text);
            }
            unclip();
        }
        hit(x, y, w, h, () -> {
            if (!id.equals(focus)) {
                focus(id, value, commit, live, longest);
            } else {
                all = false;
                caret = typed.length();
            }
        });
    }

    /** A key: an open list and the box being typed in take it first. True when one did. */
    boolean key(char c, int key) {
        if (open != null) {
            if (key == Keyboard.KEY_ESCAPE) {
                open = null;
            }
            return true;
        }
        if (focus == null) {
            return false;
        }
        blink = System.currentTimeMillis();
        boolean ctrl = Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL);
        String was = typed;
        caret = Math.max(0, Math.min(typed.length(), caret));
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
            commit();
            return true;
        } else if (key == Keyboard.KEY_ESCAPE) {
            forget();
            return true;
        } else if (ctrl && key == Keyboard.KEY_A) {
            all = !typed.isEmpty();
        } else if (ctrl && key == Keyboard.KEY_C || ctrl && key == Keyboard.KEY_X) {
            GuiScreen.setClipboardString(typed);
            if (key == Keyboard.KEY_X) {
                typed = "";
                caret = 0;
                all = false;
            }
        } else if (ctrl && key == Keyboard.KEY_V) {
            insert(GuiScreen.getClipboardString());
        } else if (key == Keyboard.KEY_BACK || key == Keyboard.KEY_DELETE) {
            if (all) {
                typed = "";
                caret = 0;
            } else if (key == Keyboard.KEY_BACK && caret > 0) {
                typed = typed.substring(0, caret - 1) + typed.substring(caret);
                caret--;
            } else if (key == Keyboard.KEY_DELETE && caret < typed.length()) {
                typed = typed.substring(0, caret) + typed.substring(caret + 1);
            }
            all = false;
        } else if (key == Keyboard.KEY_LEFT || key == Keyboard.KEY_RIGHT || key == Keyboard.KEY_HOME || key == Keyboard.KEY_END) {
            caret = key == Keyboard.KEY_HOME ? 0 : key == Keyboard.KEY_END ? typed.length()
                    : all ? key == Keyboard.KEY_LEFT ? 0 : typed.length() : Math.max(0, Math.min(typed.length(), caret + (key == Keyboard.KEY_LEFT ? -1 : 1)));
            all = false;
        } else if (!ctrl) {
            char ch = c == 0 ? charFor(key) : c;
            if (ch >= 32 && ch != 127 && ch != '\u00a7') {
                insert(String.valueOf(ch));
            }
        }
        if (live != null && !typed.equals(was)) {
            live.run(typed);
        }
        return true;
    }

    private void insert(String s) {
        if (s == null) {
            return;
        }
        s = s.replaceAll("[\\r\\n\\t\u00a7]", "");
        if (all) {
            typed = "";
            caret = 0;
            all = false;
        }
        s = s.substring(0, Math.min(s.length(), Math.max(0, longest - typed.length())));
        typed = typed.substring(0, caret) + s + typed.substring(caret);
        caret += s.length();
    }

    /** Some games deliver key presses without the typed character; it is worked out from the key (plain US layout). */
    static char charFor(int key) {
        boolean shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
        String n = Keyboard.getKeyName(key);
        if (n != null && n.length() == 1) {
            char ch = n.charAt(0);
            return Character.isLetter(ch) ? shift ? Character.toUpperCase(ch) : Character.toLowerCase(ch) : ch;
        }
        switch (key) {
            case Keyboard.KEY_SPACE: return ' ';
            case Keyboard.KEY_MINUS: return shift ? '_' : '-';
            case Keyboard.KEY_PERIOD: return '.';
            default: return 0;
        }
    }

    // ---- scrolling ----

    /** A part that scrolls: where it is and how far. */
    static final class Scroll {
        float at, to, max;
        private float x, y, w, h, grab = -1;
        private long last;

        void by(float units) {
            to = Math.max(0, Math.min(max, to + units));
        }

        void jump(float units) {
            at = to = Math.max(0, Math.min(max, units));
        }
    }

    private final List<Scroll> scrolls = new ArrayList<Scroll>();

    /** Clips to the box; what is drawn next starts at {@code y - s.at}. */
    void scroll(Scroll s, float x, float y, float w, float h, float content) {
        s.x = x;
        s.y = y;
        s.w = w;
        s.h = h;
        s.max = Math.max(0, content - h);
        s.to = Math.max(0, Math.min(s.max, s.to));
        long now = System.nanoTime();
        float passed = Math.min(0.1f, (now - s.last) / 1e9f);
        s.last = now;
        s.at += (s.to - s.at) * (1 - (float) Math.exp(-passed * 22));
        if (Math.abs(s.to - s.at) < 0.4f) {
            s.at = s.to;
        }
        if (!scrolls.contains(s)) {
            scrolls.add(s);
        }
        clip(x, y, w, h);
    }

    /** Ends that part and draws its bar at the right when there is more than fits. */
    void scrollEnd(final Scroll s) {
        unclip();
        if (s.max <= 0) {
            s.grab = -1;
            return;
        }
        final float bh = Math.max(24, s.h * s.h / (s.max + s.h)), way = s.h - bh, bx = s.x + s.w - 4;
        if (s.grab >= 0) {
            if (Mouse.isButtonDown(0)) {
                s.at = s.to = Math.max(0, Math.min(s.max, (my - s.y - s.grab) / Math.max(1, way) * s.max));
            } else {
                s.grab = -1;
            }
        }
        final float by = s.y + way * s.at / s.max;
        boolean hv = s.grab >= 0 || hover(bx - 5, s.y, 12, s.h);
        round(bx, by, 4, bh, 2, alpha(text, hv ? 0x70 : 0x38));
        hit(bx - 5, s.y, 12, s.h, () -> s.grab = my >= by && my < by + bh ? my - by : bh / 2);
    }

    /** The wheel over a part that scrolls (or an open list). True when one took it. */
    boolean wheel(int amount) {
        if (open != null) {
            listScroll += amount > 0 ? -30 : 30;
            return true;
        }
        for (int i = scrolls.size() - 1; i >= 0; i--) {
            Scroll s = scrolls.get(i);
            if (inside(mx, my, s.x, s.y, s.w, s.h) && s.max > 0) {
                s.by(amount > 0 ? -56 : 56);
                return true;
            }
        }
        return false;
    }

    // ---- hints ----

    private String tip, tipWas;
    private long tipSince;

    /** The part under the pointer explains itself in one short line, after a moment. */
    void tip(String s) {
        tip = s;
    }

    private void hint() {
        if (tip == null || !tip.equals(tipWas)) {
            tipWas = tip;
            tipSince = System.currentTimeMillis();
            return;
        }
        if (System.currentTimeMillis() - tipSince < 450) {
            return;
        }
        String s = fit(tip, 12.5f, false, sw - 36);
        float w = width(s, 12.5f, false) + 20, h = 28;
        float x = Math.max(8, Math.min(sw - w - 8, mx - w / 2)), y = my + 22;
        if (y + h > sh - 6) {
            y = my - h - 10;
        }
        popup(x, y, w, h);
        mid(s, x + 10, y + h / 2, 12.5f, false, text);
    }

    // ---- colours ----

    static int fade(int argb, float f) {
        int a = Math.round((argb >>> 24) * Math.max(0, Math.min(1, f)));
        return a << 24 | (argb & 0xFFFFFF);
    }

    static int mix(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int out = 0;
        for (int sh = 0; sh < 32; sh += 8) {
            int x = (a >>> sh) & 255, y = (b >>> sh) & 255;
            out |= (Math.round(x + (y - x) * t) & 255) << sh;
        }
        return out;
    }

    static int alpha(int argb, int a) {
        return (a & 255) << 24 | (argb & 0xFFFFFF);
    }

    static String seconds(double s) {
        return String.format(Locale.ROOT, "%.1f s", s);
    }
}
