package dev.cbui.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

public final class Draw {
    public static void rect(float left, float top, float right, float bottom, int color) {
        if (batching) { batchRect((int)left, (int)top, (int)Math.ceil(right), (int)Math.ceil(bottom), color); return; }
        Gui.drawRect((int)left, (int)top, (int)Math.ceil(right), (int)Math.ceil(bottom), color);
    }

    public static void rounded(float left, float top, float right, float bottom, float radius, int color) {
        float r = Math.max(0, Math.min(radius, Math.min((right-left)/2, (bottom-top)/2)));
        if (r < .75f) { rect(left, top, right, bottom, color); return; }
        // luka (scaled-up HUD boxes had blurry/jagged corners): the corner's points and its smooth edge
        // follow the size on screen (GUI units x GUI scale x the HUD module's own scale), read from the matrix
        float px = screenPixel();
        int seg = segments(r / px);
        // a little under a pixel: a whole one ends exactly on pixel centres for a box on whole pixels, and there the
        // smallest rounding difference between two frames switches the row on and off
        float feather = smoothEdges ? px * 0.9f : 0f;
        if (batching) { batchRounded(left, top, right, bottom, r, seg, feather, color); return; }
        // one convex triangle fan around the box centre: a single draw call, no per-vertex trigonometry
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color((color>>>16&255)/255f, (color>>>8&255)/255f, (color&255)/255f, (color>>>24&255)/255f);
        boolean drawn = false;
        if (listsOk) {
            try {
                // the shape depends only on size, radius, points and edge width: compiled once into a display list, replayed at (left, top)
                float w = right - left, h = bottom - top;
                PROBE.set(w, h, r, seg, feather);
                Integer id = LISTS.get(PROBE);
                if (id == null) {
                    int fresh = GL11.glGenLists(1);
                    GL11.glNewList(fresh, GL11.GL_COMPILE);
                    try { geometry(0, 0, w, h, r, seg, feather); } finally { GL11.glEndList(); }
                    id = fresh;
                    if (LISTS.size() >= 256) {
                        for (Integer stale : LISTS.values()) GL11.glDeleteLists(stale, 1);
                        LISTS.clear();
                    }
                    LISTS.put(new ShapeKey(w, h, r, seg, feather), id);
                }
                GlStateManager.pushMatrix();
                GlStateManager.translate(left, top, 0);
                GL11.glCallList(id);
                GlStateManager.popMatrix();
                drawn = true;
            } catch (Throwable error) {
                listsOk = false;
                dev.cbui.Cbui.reportOnce("shape display lists (switched to immediate drawing)", error);
            }
        }
        if (!drawn) geometry(left, top, right, bottom, r, seg, feather);
        if (feather > 0) edge(left, top, right, bottom, r, seg, feather, color);
        GlStateManager.enableTexture2D();
        GlStateManager.color(1,1,1,1);
    }

    /** Rig switch: the one-screen-pixel smooth edge around rounded boxes (false = the old hard edge). */
    public static volatile boolean smoothEdges = true;

    private static boolean listsOk = true;
    private static final ShapeKey PROBE = new ShapeKey(0, 0, 0, 0, 0);
    private static final java.util.HashMap<ShapeKey, Integer> LISTS = new java.util.HashMap<ShapeKey, Integer>();

    private static final class ShapeKey {
        float w, h, r, f; int s;
        ShapeKey(float w, float h, float r, int s, float f) { set(w, h, r, s, f); }
        void set(float w, float h, float r, int s, float f) { this.w = w; this.h = h; this.r = r; this.s = s; this.f = f; }
        @Override public int hashCode() { return ((Float.floatToIntBits(w) * 0x6B303B43 + Float.floatToIntBits(h)) * 31 + Float.floatToIntBits(r)) * 31 + s * 17 + Float.floatToIntBits(f); }
        @Override public boolean equals(Object o) {
            if (!(o instanceof ShapeKey)) return false;
            ShapeKey k = (ShapeKey) o;
            return k.w == w && k.h == h && k.r == r && k.s == s && k.f == f;
        }
    }

    // ---- screen size of a GUI unit: the GUI scale (cached per window size and setting) times the matrix's own scale ----
    private static int pxW = -1, pxH = -1, pxGui = -1, pxFactor = 1;
    private static final java.nio.FloatBuffer MATRIX = org.lwjgl.BufferUtils.createFloatBuffer(16);

    /** One screen pixel in the current drawing units (GUI units, divided by any scale the matrix holds). */
    static float screenPixel() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.displayWidth != pxW || mc.displayHeight != pxH || mc.gameSettings.guiScale != pxGui) {
            pxW = mc.displayWidth; pxH = mc.displayHeight; pxGui = mc.gameSettings.guiScale;
            pxFactor = Math.max(1, new net.minecraft.client.gui.ScaledResolution(mc).getScaleFactor());
        }
        float scale = 1f;
        try {
            MATRIX.clear();
            GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX);
            float sx = Math.abs(MATRIX.get(0)), sy = Math.abs(MATRIX.get(5));
            if (sx > 1e-4f && sy > 1e-4f) scale = Math.min(sx, sy);
        } catch (Throwable ignored) { /* no matrix to read: GUI scale only */ }
        return 1f / (pxFactor * scale);
    }

    /** Points per quarter circle for a corner of {@code screenRadius} pixels: straight pieces stay within ~0.2 pixel of the arc. */
    static int segments(float screenRadius) {
        if (screenRadius <= 1.5f) return 2;
        double step = 2 * Math.acos(Math.max(-1, 1 - 0.2 / screenRadius));
        return Math.max(2, Math.min(MAX_SEG, (int) Math.ceil(Math.PI / 2 / step)));
    }

    private static final int MAX_SEG = 16;
    private static final float[][] COS = new float[MAX_SEG + 1][], SIN = new float[MAX_SEG + 1][];
    static {
        for (int s = 1; s <= MAX_SEG; s++) {
            COS[s] = new float[s + 1]; SIN[s] = new float[s + 1];
            for (int k = 0; k <= s; k++) { COS[s][k] = (float) Math.cos(Math.PI / 2 * k / s); SIN[s][k] = (float) Math.sin(Math.PI / 2 * k / s); }
        }
    }
    private static final float[] RING = new float[8 * (MAX_SEG + 1)], NRM = new float[8 * (MAX_SEG + 1)];

    /** The corner points (moved {@code inset} inwards) and their outward directions into RING / NRM; returns the float count. */
    private static int ring(float left, float top, float right, float bottom, float r, int seg, float inset) {
        float cxl = left + r, cxr = right - r, cyt = top + r, cyb = bottom - r, q = r - inset;
        float[] c = COS[seg], sn = SIN[seg];
        int n = 0;
        for (int k = 0; k <= seg; k++) { NRM[n] = -c[k]; NRM[n+1] = -sn[k]; RING[n++] = cxl - c[k]*q; RING[n++] = cyt - sn[k]*q; }
        for (int k = 0; k <= seg; k++) { NRM[n] = sn[k]; NRM[n+1] = -c[k]; RING[n++] = cxr + sn[k]*q; RING[n++] = cyt - c[k]*q; }
        for (int k = 0; k <= seg; k++) { NRM[n] = c[k]; NRM[n+1] = sn[k]; RING[n++] = cxr + c[k]*q; RING[n++] = cyb + sn[k]*q; }
        for (int k = 0; k <= seg; k++) { NRM[n] = -sn[k]; NRM[n+1] = c[k]; RING[n++] = cxl - sn[k]*q; RING[n++] = cyb + c[k]*q; }
        return n;
    }

    /** Emits and draws the fan for a rounded box (positions only; colour and blend state are set by the caller). */
    private static void geometry(float left, float top, float right, float bottom, float r, int seg, float feather) {
        int n = ring(left, top, right, bottom, r, seg, feather / 2);
        float cx = (left+right)/2, cy = (top+bottom)/2;
        WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION);
        for (int i = 0; i < n; i += 2) {
            int j = (i + 2) % n;
            wr.pos(cx, cy, 0).endVertex();
            wr.pos(RING[j], RING[j+1], 0).endVertex();
            wr.pos(RING[i], RING[i+1], 0).endVertex();
            wr.pos(RING[i], RING[i+1], 0).endVertex();
        }
        Tessellator.getInstance().draw();
    }

    /**
     * The smooth edge: a band one screen pixel wide around the fan (half inside, half outside the box's own edge), its
     * colour fading from the box's to clear, so a corner shows no pixel steps at any size. One small draw of its own,
     * with the colour on every vertex (the fan's display list stays colour-free).
     */
    private static void edge(float left, float top, float right, float bottom, float r, int seg, float feather, int color) {
        int n = ring(left, top, right, bottom, r, seg, feather / 2);
        int a = color >>> 24, cr = color >>> 16 & 255, cg = color >>> 8 & 255, cb = color & 255;
        WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < n; i += 2) {
            int j = (i + 2) % n;
            wr.pos(RING[i], RING[i+1], 0).color(cr, cg, cb, a).endVertex();
            wr.pos(RING[j], RING[j+1], 0).color(cr, cg, cb, a).endVertex();
            wr.pos(RING[j] + NRM[j]*feather, RING[j+1] + NRM[j+1]*feather, 0).color(cr, cg, cb, 0).endVertex();
            wr.pos(RING[i] + NRM[i]*feather, RING[i+1] + NRM[i+1]*feather, 0).color(cr, cg, cb, 0).endVertex();
        }
        Tessellator.getInstance().draw();
    }

    /** A whole texture drawn into the box at sub-pixel position, tinted with alpha (smooth, nothing snapped to whole pixels). */
    public static void texture(ResourceLocation texture, float x, float y, float w, float h, float alpha) {
        Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color(1, 1, 1, alpha);
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(7, DefaultVertexFormats.POSITION_TEX);
        wr.pos(x, y + h, 0).tex(0, 1).endVertex();
        wr.pos(x + w, y + h, 0).tex(1, 1).endVertex();
        wr.pos(x + w, y, 0).tex(1, 0).endVertex();
        wr.pos(x, y, 0).tex(0, 0).endVertex();
        tessellator.draw();
        GlStateManager.color(1, 1, 1, 1);
    }

    /** A box filled with a horizontal gradient from {@code left} to {@code right} (ARGB). */
    public static void gradientH(float x1, float y1, float x2, float y2, int left, int right) {
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.disableAlpha();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.shadeModel(7425);
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(7, DefaultVertexFormats.POSITION_COLOR);
        wr.pos(x2, y1, 0).color(right >>> 16 & 255, right >>> 8 & 255, right & 255, right >>> 24 & 255).endVertex();
        wr.pos(x1, y1, 0).color(left >>> 16 & 255, left >>> 8 & 255, left & 255, left >>> 24 & 255).endVertex();
        wr.pos(x1, y2, 0).color(left >>> 16 & 255, left >>> 8 & 255, left & 255, left >>> 24 & 255).endVertex();
        wr.pos(x2, y2, 0).color(right >>> 16 & 255, right >>> 8 & 255, right & 255, right >>> 24 & 255).endVertex();
        tessellator.draw();
        GlStateManager.shadeModel(7424);
        GlStateManager.disableBlend();
        GlStateManager.enableAlpha();
        GlStateManager.enableTexture2D();
    }

    public static int lerpColor(int from, int to, float t) {
        t = Math.max(0, Math.min(1, t));
        int a = (int)((from >>> 24 & 255) + ((to >>> 24 & 255) - (from >>> 24 & 255)) * t);
        int r = (int)((from >>> 16 & 255) + ((to >>> 16 & 255) - (from >>> 16 & 255)) * t);
        int g = (int)((from >>> 8 & 255) + ((to >>> 8 & 255) - (from >>> 8 & 255)) * t);
        int b = (int)((from & 255) + ((to & 255) - (from & 255)) * t);
        return a << 24 | r << 16 | g << 8 | b;
    }

    // ---- shape batch (2026-12-02, a settings-menu profile: the cards' glass panels and buttons were a fifth of the
    // frame, each one five or six separate draws of a rectangle). Between beginBatch and endBatch, rect and rounded add
    // their corners (with their colour) to one buffer that is drawn once at the end, in the same order, with the state
    // Gui.drawRect uses. Only around code that draws nothing else in between (UiWidgets.glass, glassButton). ----

    private static boolean batching;
    private static float[] batchXy = new float[2 * 4 * 128];
    private static int[] batchArgb = new int[4 * 128];
    private static int batchVerts, batchLastColor;
    private static boolean batchLastWasRect;

    /** Starts collecting shapes (nested calls join the open batch). */
    public static boolean beginBatch() {
        if (batching) return false;
        batching = true;
        batchVerts = 0;
        return true;
    }

    /** Draws the collected shapes; pass what beginBatch returned. */
    public static void endBatch(boolean opened) {
        if (!opened) return;
        batching = false;
        if (batchVerts == 0) return;
        GlStateManager.enableBlend();
        GlStateManager.disableTexture2D();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
        wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int v = 0; v < batchVerts; v++) {
            int c = batchArgb[v];
            wr.pos(batchXy[v * 2], batchXy[v * 2 + 1], 0).color(c >>> 16 & 255, c >>> 8 & 255, c & 255, c >>> 24 & 255).endVertex();
        }
        Tessellator.getInstance().draw();
        GlStateManager.enableTexture2D();
        // the state the last shape drawn on its own would have left
        if (batchLastWasRect) {
            GlStateManager.disableBlend();
            int c = batchLastColor;
            GlStateManager.color((c >>> 16 & 255) / 255f, (c >>> 8 & 255) / 255f, (c & 255) / 255f, (c >>> 24 & 255) / 255f);
        } else {
            GlStateManager.color(1, 1, 1, 1);
        }
        batchVerts = 0;
    }

    private static void batchVertex(float x, float y, int argb) {
        if (batchVerts * 2 + 2 > batchXy.length) {
            batchXy = java.util.Arrays.copyOf(batchXy, batchXy.length * 2);
            batchArgb = java.util.Arrays.copyOf(batchArgb, batchArgb.length * 2);
        }
        batchXy[batchVerts * 2] = x;
        batchXy[batchVerts * 2 + 1] = y;
        batchArgb[batchVerts++] = argb;
    }

    /** As Gui.drawRect: whole pixels, corners put in order, the same four vertices. */
    private static void batchRect(int left, int top, int right, int bottom, int color) {
        if (left < right) { int i = left; left = right; right = i; }
        if (top < bottom) { int j = top; top = bottom; bottom = j; }
        batchVertex(left, bottom, color);
        batchVertex(right, bottom, color);
        batchVertex(right, top, color);
        batchVertex(left, top, color);
        batchLastWasRect = true;
        batchLastColor = color;
    }

    /** The same fan as geometry() and the same smooth edge as edge(), with the colour on every vertex. */
    private static void batchRounded(float left, float top, float right, float bottom, float r, int seg, float feather, int color) {
        int n = ring(left, top, right, bottom, r, seg, feather / 2);
        float cx = (left+right)/2, cy = (top+bottom)/2;
        for (int i = 0; i < n; i += 2) {
            int j = (i + 2) % n;
            batchVertex(cx, cy, color);
            batchVertex(RING[j], RING[j+1], color);
            batchVertex(RING[i], RING[i+1], color);
            batchVertex(RING[i], RING[i+1], color);
        }
        if (feather > 0) {
            int clear = color & 0x00FFFFFF;
            for (int i = 0; i < n; i += 2) {
                int j = (i + 2) % n;
                batchVertex(RING[i], RING[i+1], color);
                batchVertex(RING[j], RING[j+1], color);
                batchVertex(RING[j] + NRM[j]*feather, RING[j+1] + NRM[j+1]*feather, clear);
                batchVertex(RING[i] + NRM[i]*feather, RING[i+1] + NRM[i+1]*feather, clear);
            }
        }
        batchLastWasRect = false;
    }

    public static boolean inside(int mx,int my,float x,float y,float w,float h) { return mx>=x&&mx<x+w&&my>=y&&my<y+h; }
    private Draw() { }
}
