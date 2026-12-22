package dev.hcfopt;

import java.util.HashMap;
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
 */
public final class ItemShapes {
    public static boolean enabled = !"false".equalsIgnoreCase(System.getProperty("luka.itemshapes"));
    /** Leave out the slices of the shine that lie on no slice of the item. */
    public static boolean thinShine = true;

    /** About 50 MB of vertices: every item of a 128 pixel pack. Past it everything is built again. */
    private static final int MOST_QUADS = 400_000;

    private static final Map<Shape, Shape> SHAPES = new HashMap<Shape, Shape>();
    private static final Shape WANTED = new Shape();
    private static int quads;
    /** Size in pixels of the item drawn last: the shine always follows its item. */
    private static int itemWidth, itemHeight;

    private ItemShapes() { }

    /** Draws the shape as ItemRenderer.renderItemIn2D would. */
    public static boolean draw(Tessellator t, float u1, float v1, float u2, float v2, int width, int height, float thick) {
        if (!enabled || width <= 0 || height <= 0) return false;
        int stepX = 1, stepY = 1;
        if (u1 == 0.0F && v1 == 0.0F && u2 == 1.0F && v2 == 1.0F && width == 256 && height == 256) {
            if (thinShine && itemWidth > 0 && width % itemWidth == 0) stepX = width / itemWidth;
            if (thinShine && itemHeight > 0 && height % itemHeight == 0) stepY = height / itemHeight;
        } else {
            itemWidth = width;
            itemHeight = height;
        }
        Shape shape = SHAPES.get(WANTED.set(u1, v1, u2, v2, width, height, thick, stepX, stepY));
        if (shape == null) shape = build(t, WANTED);
        GL11.glCallList(shape.list);
        return true;
    }

    /** Forgets every shape (the items moved in the texture). */
    public static void clear() {
        for (Shape shape : SHAPES.keySet()) GLAllocation.deleteDisplayLists(shape.list);
        SHAPES.clear();
        quads = 0;
    }

    private static Shape build(Tessellator t, Shape wanted) {
        int count = 2 + 2 * (wanted.width / wanted.stepX) + 2 * (wanted.height / wanted.stepY);
        if (quads + count > MOST_QUADS) clear();
        Shape shape = new Shape().set(wanted.u1, wanted.v1, wanted.u2, wanted.v2, wanted.width, wanted.height,
            wanted.thick, wanted.stepX, wanted.stepY);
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

        Shape set(float u1, float v1, float u2, float v2, int width, int height, float thick, int stepX, int stepY) {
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
            this.hash = ((h * 31 + width) * 31 + height) * 31 + stepX * 1024 + stepY;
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

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Shape)) return false;
            Shape o = (Shape) other;
            return u1 == o.u1 && v1 == o.v1 && u2 == o.u2 && v2 == o.v2 && thick == o.thick && width == o.width
                && height == o.height && stepX == o.stepX && stepY == o.stepY;
        }
    }
}
