package dev.hcfopt;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.opengl.GL11;

/**
 * The thick shape of a held or dropped item, kept on the graphics card.
 *
 * Vanilla builds it again for every item in every frame, one slice per pixel row and column: 66 quads for a 16 pixel
 * item, and twice 1026 for the shine, which is always cut into 256 slices to fit any item. With 40 armed players that
 * was two thirds of the frame. The shape only depends on where the item is in the texture, its size in pixels and the
 * thickness, so it is made once.
 *
 * The shine is drawn only where its depth equals the item's, so of its 256 slices only those lying on a slice of the item
 * can show. The others are left out.
 *
 * Where the item's pixels are known ({@link ItemOutline}), only the rims are drawn: a side of a pixel that has another
 * solid pixel next to it is hidden inside the item. A 256 pixel sword then takes a few hundred small quads in place of 1026
 * as long as the whole sword. The shine is drawn on the same quads, so its depth is equal by itself.
 */
public final class ItemShapes {
    public static boolean enabled = !"false".equalsIgnoreCase(System.getProperty("luka.itemshapes"));
    /** Leave out the slices of the shine that lie on no slice of the item. */
    public static boolean thinShine = true;

    /**
     * No slits between the picture and the rims. The picture's place on the sheet is 0.01 pixel smaller on each side, so its
     * pixels end up to that much before or behind the rims, and with the slices inside left out one sees through there.
     * A rim stands INSIDE its pixel, under the picture, and ends where the next rim starts: further on in an inner corner,
     * short of the end at an outer one. Its colours are read EDGE inside its own pixels.
     */
    private static boolean stitched = !"false".equalsIgnoreCase(System.getProperty("luka.itemStitching"));
    private static final float INSIDE = 0.02F, EDGE = 0.015F;

    public static void stitched(boolean on) {
        if (stitched == on) return;
        stitched = on;
        clear();
    }

    /** Draw the rims only. */
    public static boolean outline = !"false".equalsIgnoreCase(System.getProperty("luka.itemoutline"));

    /** About 50 MB of vertices: every item of a 128 pixel pack. Past it everything is built again. */
    private static final int MOST_QUADS = 400_000;

    private static final Map<Shape, Shape> SHAPES = new HashMap<Shape, Shape>();
    private static final Shape WANTED = new Shape();
    private static int quads;
    /** Size in pixels of the item drawn last: the shine always follows its item. */
    private static int itemWidth, itemHeight;
    /** The rims of the item drawn last, or null when they are not known. */
    private static ItemOutline lastOutline;
    /** The rims of the pictures of each sheet (0 blocks, 1 items), by their place on it. */
    @SuppressWarnings("unchecked")
    private static final Map<Shape, ItemOutline>[] OUTLINES = new Map[] {new HashMap<Shape, ItemOutline>(), new HashMap<Shape, ItemOutline>()};
    private static int sheet;

    private ItemShapes() { }

    /** A picture of a sheet, while its pixels are there. */
    public interface Picture {
        void hcfopt$outline();
    }

    /** Draws the shape as ItemRenderer.renderItemIn2D would. */
    public static boolean draw(Tessellator t, float u1, float v1, float u2, float v2, int width, int height, float thick) {
        if (!enabled || width <= 0 || height <= 0) return false;
        int stepX = 1, stepY = 1;
        ItemOutline rims;
        boolean whole = u1 == 0.0F && v1 == 0.0F && u2 == 1.0F && v2 == 1.0F && width == height;
        if (whole && (width == 256 || width == 255) && outline && lastOutline != null) {
            rims = lastOutline;
        } else if (whole && width == 256) {
            rims = null;
            if (thinShine && itemWidth > 0 && width % itemWidth == 0) stepX = width / itemWidth;
            if (thinShine && itemHeight > 0 && height % itemHeight == 0) stepY = height / itemHeight;
        } else {
            itemWidth = width;
            itemHeight = height;
            lastOutline = rims = outline ? outlineOf(u1, v1, u2, v2, width, height) : null;
        }
        Shape shape = SHAPES.get(WANTED.set(u1, v1, u2, v2, width, height, thick, stepX, stepY, rims));
        if (shape == null) shape = build(t, WANTED);
        GL11.glCallList(shape.list);
        return true;
    }

    private static ItemOutline outlineOf(float u1, float v1, float u2, float v2, int width, int height) {
        WANTED.set(u1, v1, u2, v2, width, height, 0.0F, 1, 1, null);
        ItemOutline items = OUTLINES[1].get(WANTED), blocks = OUTLINES[0].get(WANTED);
        // the same place on both sheets: which one is meant is not known here
        return items == null ? blocks : blocks == null ? items : null;
    }

    /** A sheet is about to be read: its pictures move. */
    public static void beginSheet(int type) {
        clear();
        sheet = type == 0 ? 0 : 1;
        OUTLINES[sheet].clear();
        lastOutline = null;
    }

    /** A picture was put on the sheet; frames are its pixels (int[mip level][pixel] each), still there. */
    public static void picture(float minU, float minV, float maxU, float maxV, int width, int height, List<?> frames) {
        if (sheet == 0 && frames.size() != 1) return;
        ItemOutline rims = ItemOutline.of(frames, width, height, sheet == 0);
        if (rims != null) OUTLINES[sheet].put(new Shape().set(maxU, minV, minU, maxV, width, height, 0.0F, 1, 1, null), rims);
    }

    /** Forgets every shape (the items moved in the texture). */
    public static void clear() {
        for (Shape shape : SHAPES.keySet()) GLAllocation.deleteDisplayLists(shape.list);
        SHAPES.clear();
        quads = 0;
    }

    private static Shape build(Tessellator t, Shape wanted) {
        int count = wanted.rims != null ? 2 + wanted.rims.runs.length : 2 + 2 * (wanted.width / wanted.stepX) + 2 * (wanted.height / wanted.stepY);
        if (quads + count > MOST_QUADS) clear();
        Shape shape = new Shape().set(wanted.u1, wanted.v1, wanted.u2, wanted.v2, wanted.width, wanted.height,
            wanted.thick, wanted.stepX, wanted.stepY, wanted.rims);
        shape.list = GLAllocation.generateDisplayLists(1);
        GL11.glNewList(shape.list, GL11.GL_COMPILE);
        shape.build(t);
        GL11.glEndList();
        SHAPES.put(shape, shape);
        quads += count;
        return shape;
    }

    /** The numbers a shape is made from; compared bit by bit. */
    private static final class Shape {
        private float u1, v1, u2, v2, thick;
        private int width, height, stepX, stepY, hash, list;
        private ItemOutline rims;

        Shape set(float u1, float v1, float u2, float v2, int width, int height, float thick, int stepX, int stepY, ItemOutline rims) {
            this.rims = rims;
            this.u1 = u1;
            this.v1 = v1;
            this.u2 = u2;
            this.v2 = v2;
            this.width = width;
            this.height = height;
            this.thick = thick;
            this.stepX = stepX;
            this.stepY = stepY;
            int h = Float.floatToRawIntBits(u1);
            h = h * 31 + Float.floatToRawIntBits(v1);
            h = h * 31 + Float.floatToRawIntBits(u2);
            h = h * 31 + Float.floatToRawIntBits(v2);
            h = h * 31 + Float.floatToRawIntBits(thick);
            this.hash = ((h * 31 + width) * 31 + height) * 31 + stepX * 1024 + stepY + System.identityHashCode(rims);
            return this;
        }

        /** The same corners as vanilla's six draws, worked out the same way, in one. */
        void build(Tessellator t) {
            float back = 0.0F - thick;
            t.startDrawingQuads();
            t.setNormal(0.0F, 0.0F, 1.0F);
            t.addVertexWithUV(0.0D, 0.0D, 0.0D, u1, v2);
            t.addVertexWithUV(1.0D, 0.0D, 0.0D, u2, v2);
            t.addVertexWithUV(1.0D, 1.0D, 0.0D, u2, v1);
            t.addVertexWithUV(0.0D, 1.0D, 0.0D, u1, v1);
            t.setNormal(0.0F, 0.0F, -1.0F);
            t.addVertexWithUV(0.0D, 1.0D, back, u1, v1);
            t.addVertexWithUV(1.0D, 1.0D, back, u2, v1);
            t.addVertexWithUV(1.0D, 0.0D, back, u2, v2);
            t.addVertexWithUV(0.0D, 0.0D, back, u1, v2);
            float halfU = 0.5F * (u1 - u2) / width, halfV = 0.5F * (v2 - v1) / height;
            if (rims != null) {
                buildRims(t, back, halfU, halfV);
                t.draw();
                return;
            }
            t.setNormal(-1.0F, 0.0F, 0.0F);
            for (int i = 0; i < width; i += stepX) {
                float x = (float) i / width, u = u1 + (u2 - u1) * x - halfU;
                t.addVertexWithUV(x, 0.0D, back, u, v2);
                t.addVertexWithUV(x, 0.0D, 0.0D, u, v2);
                t.addVertexWithUV(x, 1.0D, 0.0D, u, v1);
                t.addVertexWithUV(x, 1.0D, back, u, v1);
            }
            t.setNormal(1.0F, 0.0F, 0.0F);
            for (int i = stepX - 1; i < width; i += stepX) {
                float at = (float) i / width, u = u1 + (u2 - u1) * at - halfU, x = at + 1.0F / width;
                t.addVertexWithUV(x, 1.0D, back, u, v1);
                t.addVertexWithUV(x, 1.0D, 0.0D, u, v1);
                t.addVertexWithUV(x, 0.0D, 0.0D, u, v2);
                t.addVertexWithUV(x, 0.0D, back, u, v2);
            }
            t.setNormal(0.0F, 1.0F, 0.0F);
            for (int i = stepY - 1; i < height; i += stepY) {
                float at = (float) i / height, v = v2 + (v1 - v2) * at - halfV, y = at + 1.0F / height;
                t.addVertexWithUV(0.0D, y, 0.0D, u1, v);
                t.addVertexWithUV(1.0D, y, 0.0D, u2, v);
                t.addVertexWithUV(1.0D, y, back, u2, v);
                t.addVertexWithUV(0.0D, y, back, u1, v);
            }
            t.setNormal(0.0F, -1.0F, 0.0F);
            for (int i = 0; i < height; i += stepY) {
                float y = (float) i / height, v = v2 + (v1 - v2) * y - halfV;
                t.addVertexWithUV(1.0D, y, 0.0D, u2, v);
                t.addVertexWithUV(0.0D, y, 0.0D, u1, v);
                t.addVertexWithUV(0.0D, y, back, u1, v);
                t.addVertexWithUV(1.0D, y, back, u2, v);
            }
            t.draw();
        }

        /** The slices of build, each only as long as the row of pixels whose side shows. */
        private void buildRims(Tessellator t, float back, float halfU, float halfV) {
            float across = rims.width, up = rims.height, inside = stitched ? INSIDE : 0.0F, edge = stitched ? EDGE : 0.0F;
            for (int k = 0; k < rims.runs.length; k++) {
                int run = rims.runs[k];
                boolean innerLow = (rims.inner[k] & 1) != 0, innerHigh = (rims.inner[k] & 2) != 0;
                int side = run >>> 30, slice = run >>> 20 & 1023;
                float first = run >>> 10 & 1023, end = (run & 1023) + 1;
                float from = innerLow ? first - inside : first + inside, to = innerHigh ? end + inside : end - inside;
                float colourFrom = innerLow ? first + edge : from, colourTo = innerHigh ? end - edge : to;
                if (side < 2) {
                    float at = slice / across, u = u1 + (u2 - u1) * at - halfU, x = (slice + side + (side == 0 ? inside : -inside)) / across;
                    float low = from / up, high = to / up, vLow = v2 + (v1 - v2) * (colourFrom / up), vHigh = v2 + (v1 - v2) * (colourTo / up);
                    if (side == 0) {
                        t.setNormal(-1.0F, 0.0F, 0.0F);
                        t.addVertexWithUV(x, low, back, u, vLow);
                        t.addVertexWithUV(x, low, 0.0D, u, vLow);
                        t.addVertexWithUV(x, high, 0.0D, u, vHigh);
                        t.addVertexWithUV(x, high, back, u, vHigh);
                    } else {
                        t.setNormal(1.0F, 0.0F, 0.0F);
                        t.addVertexWithUV(x, high, back, u, vHigh);
                        t.addVertexWithUV(x, high, 0.0D, u, vHigh);
                        t.addVertexWithUV(x, low, 0.0D, u, vLow);
                        t.addVertexWithUV(x, low, back, u, vLow);
                    }
                } else {
                    float at = slice / up, v = v2 + (v1 - v2) * at - halfV, y = (slice + side - 2 + (side == 2 ? inside : -inside)) / up;
                    float left = from / across, right = to / across, uLeft = u1 + (u2 - u1) * (colourFrom / across), uRight = u1 + (u2 - u1) * (colourTo / across);
                    if (side == 3) {
                        t.setNormal(0.0F, 1.0F, 0.0F);
                        t.addVertexWithUV(left, y, 0.0D, uLeft, v);
                        t.addVertexWithUV(right, y, 0.0D, uRight, v);
                        t.addVertexWithUV(right, y, back, uRight, v);
                        t.addVertexWithUV(left, y, back, uLeft, v);
                    } else {
                        t.setNormal(0.0F, -1.0F, 0.0F);
                        t.addVertexWithUV(right, y, 0.0D, uRight, v);
                        t.addVertexWithUV(left, y, 0.0D, uLeft, v);
                        t.addVertexWithUV(left, y, back, uLeft, v);
                        t.addVertexWithUV(right, y, back, uRight, v);
                    }
                }
            }
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Shape)) return false;
            Shape o = (Shape) other;
            return u1 == o.u1 && v1 == o.v1 && u2 == o.u2 && v2 == o.v2 && thick == o.thick && width == o.width
                && height == o.height && stepX == o.stepX && stepY == o.stepY && rims == o.rims;
        }
    }
}
