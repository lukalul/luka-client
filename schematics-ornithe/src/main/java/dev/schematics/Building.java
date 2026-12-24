package dev.schematics;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.vertex.VertexBuffer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

/**
 * A building standing in the world. Each cube of 16 is kept as one mesh of the blocks still to place, and one of marks on blocks that
 * are wrong; a cube is made again only when a block in it changes, a few milliseconds of them per frame, the nearest first. A third
 * pair shows where the item in the player's hand goes, while the rest fades; it comes from the list of missing blocks, so another item
 * is cheap.
 */
public final class Building {
    public static final int ALL = 0, UP_TO = 1, ONE = 2;
    private static final long BUDGET = 2_500_000L;
    private static final int FARTHEST = 160, RED = 0xF04040, ORANGE = 0xFFA020, PINK = 0xD050FF, GREEN = 0x40FF70;
    private static final long HELD_BUDGET = 1_000_000L;
    private static final EnumFacing[] SIDES = EnumFacing.values();
    /** How solid the other blocks look while an item is shown, of 255. */
    private static final int FADED = 50;
    private static final int[] NONE = new int[0];
    static WorldRenderer buffer;

    private static final class Cube {
        VertexBuffer blocks, faint, marks, held, frames;
        boolean made, dirty = true, heldStale = true;
        /** The missing blocks: the place in the cube and the state above it. */
        int[] missing = NONE;
        /** Those of them the held item makes and that touch a block already standing. */
        int[] ready = NONE;
        int heldFor;
        int at, cx, cy, cz;
    }

    final World world;
    /** The file as it is, and as it stands: mirrored east-west first when {@code mirrored}, then turned {@code turns} times. */
    final Schematic original;
    public final Schematic shape;
    final boolean mirrored;
    final int turns;
    /** Where the file came from, for the next start. */
    final String file;
    public int x, y, z;
    public int layerMode, layer;
    private final View view = new View(this);
    private Cube[] cubes;
    private final List<Cube> live = new ArrayList<Cube>();
    private int frame, next;
    private AxisAlignedBB nearest;
    /** Whether the faint meshes are kept too: from the first time an item of this building is held. */
    private boolean faint;

    Building(World world, Schematic original, Schematic shape, boolean mirrored, int turns, String file) {
        this.world = world;
        this.original = original;
        this.shape = shape;
        this.mirrored = mirrored;
        this.turns = turns;
        this.file = file;
        cubes = new Cube[shape.cubes.length];
    }

    /** The layers the player builds, or null for every one; the others are only shown. */
    boolean[] only;

    boolean layer(int y) {
        return (layerMode == ALL || (layerMode == ONE ? y == layer : y <= layer));
    }

    /** Whether the player works on this layer; filler above and below the building belongs to its first and last one. */
    boolean mine(int y) {
        int in = Math.max(0, Math.min(shape.height - 1, y));
        return layer(in) && (only == null || in < only.length && only[in]);
    }

    /** Whether the layers are given out among several players. */
    boolean shared() {
        return only != null;
    }

    boolean has(BlockPos p) {
        return p.getX() >= x && p.getY() >= y && p.getZ() >= z && p.getX() < x + shape.width && p.getY() < y + shape.height && p.getZ() < z + shape.length;
    }

    AxisAlignedBB box() {
        return new AxisAlignedBB(x, y, z, x + shape.width, y + shape.height, z + shape.length);
    }

    // ---- what changed

    void changed(int bx, int by, int bz) {
        int lx = bx - x, ly = by - y, lz = bz - z;
        // the blocks beside it may have become ready to place, or no longer be
        for (EnumFacing f : SIDES) {
            Cube beside = cube(lx + f.getFrontOffsetX(), ly + f.getFrontOffsetY(), lz + f.getFrontOffsetZ());
            if (beside != null) beside.heldStale = true;
        }
        if (lx < 0 || ly < 0 || lz < 0 || lx >= shape.width || ly >= shape.height || lz >= shape.length) return;
        Cube c = cubes[((ly >> 4) * shape.cubesZ + (lz >> 4)) * shape.cubesX + (lx >> 4)];
        if (c != null) c.dirty = true;
    }

    private Cube cube(int lx, int ly, int lz) {
        if (lx < 0 || ly < 0 || lz < 0 || lx >= shape.width || ly >= shape.height || lz >= shape.length) return null;
        return cubes[((ly >> 4) * shape.cubesZ + (lz >> 4)) * shape.cubesX + (lx >> 4)];
    }

    void changed(int x0, int y0, int z0, int x1, int y1, int z1) {
        for (Cube c : live) {
            int wx = x + (c.cx << 4), wy = y + (c.cy << 4), wz = z + (c.cz << 4);
            if (wx <= x1 && wx + 15 >= x0 && wy <= y1 && wy + 15 >= y0 && wz <= z1 && wz + 15 >= z0) c.dirty = true;
            else if (wx <= x1 + 1 && wx + 16 >= x0 && wy <= y1 + 1 && wy + 16 >= y0 && wz <= z1 + 1 && wz + 16 >= z0) c.heldStale = true;
        }
    }

    /** After a move, another layer or another look: everything again, the old meshes staying until the new ones are there. */
    void all() {
        for (Cube c : live) c.dirty = true;
    }

    /** After a move the old meshes would stand in the wrong place. */
    void moved() {
        free();
        cubes = new Cube[shape.cubes.length];
    }

    void free() {
        for (Cube c : live) free(c);
        live.clear();
    }

    private static void free(Cube c) {
        if (c.blocks != null) c.blocks.deleteGlBuffers();
        if (c.marks != null) c.marks.deleteGlBuffers();
        if (c.held != null) c.held.deleteGlBuffers();
        if (c.frames != null) c.frames.deleteGlBuffers();
        if (c.faint != null) c.faint.deleteGlBuffers();
        c.blocks = c.faint = c.marks = c.held = c.frames = null;
        c.missing = c.ready = NONE;
        c.heldFor = 0;
        c.heldStale = true;
        c.made = false;
        c.dirty = true;
    }

    // ---- drawing

    void draw(double camX, double camY, double camZ) {
        int far = Math.min(FARTHEST, Minecraft.getMinecraft().gameSettings.renderDistanceChunks * 16);
        double lx = camX - x, ly = camY - y, lz = camZ - z;
        int x0 = low(lx, far), x1 = high(lx, far, shape.cubesX), y0 = low(ly, far), y1 = high(ly, far, shape.cubesY), z0 = low(lz, far), z1 = high(lz, far, shape.cubesZ);
        Frustum frustum = new Frustum();
        frustum.setPosition(camX, camY, camZ);
        List<Cube> seen = new ArrayList<Cube>(), make = new ArrayList<Cube>();
        for (int cy = y0; cy <= y1; cy++) for (int cz = z0; cz <= z1; cz++) for (int cx = x0; cx <= x1; cx++) {
            int at = (cy * shape.cubesZ + cz) * shape.cubesX + cx;
            if (shape.cubes[at] == null && !Settings.extra) continue;
            double wx = x + (cx << 4), wy = y + (cy << 4), wz = z + (cz << 4);
            if (!frustum.isBoxInFrustum(wx, wy, wz, wx + 16, wy + 16, wz + 16)) continue;
            Cube c = cubes[at];
            if (c == null) {
                c = cubes[at] = new Cube();
                c.at = at;
                c.cx = cx;
                c.cy = cy;
                c.cz = cz;
            }
            if (c.dirty) make.add(c);
            if (c.made) seen.add(c);
        }
        long end = System.nanoTime() + BUDGET;
        while (!make.isEmpty()) {
            Cube next = null;
            double best = 0;
            for (Cube c : make) {
                double dx = (c.cx << 4) + 8 - lx, dy = (c.cy << 4) + 8 - ly, dz = (c.cz << 4) + 8 - lz, d = dx * dx + dy * dy + dz * dz;
                if (next == null || d < best) {
                    next = c;
                    best = d;
                }
            }
            make.remove(next);
            boolean fresh = !next.made;
            make(next);
            if (fresh) {
                live.add(next);
                seen.add(next);
            }
            if (System.nanoTime() > end) break;
        }
        forget(lx, ly, lz, far + 48);
        if (seen.isEmpty()) return;
        if (Schematics.guide() != null && Schematics.guide().ready()) {
            // the guide shows its own few blocks; the rest is only a hint of what will be
            if (!faint) {
                faint = true;
                all();
            }
            draw(seen, -1, camX, camY, camZ);
            return;
        }
        int held = Settings.held && Minecraft.getMinecraft().thePlayer != null ? Needs.key(Minecraft.getMinecraft().thePlayer.getHeldItem()) : 0;
        boolean some = held != 0 && light(seen, held, lx, ly, lz);
        if (some && !faint) {
            faint = true;
            all();
        }
        draw(seen, some ? held : 0, camX, camY, camZ);
        if (some && nearest != null) {
            GlStateManager.disableDepth();
            lines(nearest, GREEN, camX, camY, camZ);
            GlStateManager.enableDepth();
        }
    }

    /** Brings what the held item shows up to date, finds the nearest place in view it can go to now; false when it goes nowhere. */
    private boolean light(List<Cube> seen, int held, double lx, double ly, double lz) {
        long end = System.nanoTime() + HELD_BUDGET;
        boolean fresh = false;
        // goes on where the last frame stopped, so that no cube waits for ever
        for (int i = 0, n = live.size(); i < n; i++) {
            Cube c = live.get((next + i) % n);
            if (c.heldFor == held && !c.heldStale) continue;
            light(c, held);
            fresh = true;
            if (System.nanoTime() > end) {
                next = (next + i + 1) % n;
                break;
            }
        }
        boolean some = false;
        for (Cube c : live) some |= c.heldFor == held && c.held != null;
        if (!some || !fresh && ++frame % 10 != 0) return some;
        nearest = null;
        BlockPos spot = null;
        double best = Double.MAX_VALUE;
        for (Cube c : seen) {
            if (c.heldFor != held) continue;
            for (int i : c.ready) {
                int bx = (c.cx << 4) + (i & 15), by = (c.cy << 4) + (i >> 8), bz = (c.cz << 4) + (i >> 4 & 15);
                double dx = bx + 0.5 - lx, dy = by + 0.5 - ly, dz = bz + 0.5 - lz, d = dx * dx + dy * dy + dz * dz;
                if (d >= best) continue;
                best = d;
                spot = new BlockPos(x + bx, y + by, z + bz);
            }
        }
        if (spot != null) {
            Block block = view.getBlockState(spot).getBlock();
            block.setBlockBoundsBasedOnState(view, spot);
            nearest = new AxisAlignedBB(spot.getX() + block.getBlockBoundsMinX(), spot.getY() + block.getBlockBoundsMinY(), spot.getZ() + block.getBlockBoundsMinZ(),
                spot.getX() + block.getBlockBoundsMaxX(), spot.getY() + block.getBlockBoundsMaxY(), spot.getZ() + block.getBlockBoundsMaxZ());
        }
        return true;
    }

    private void light(Cube c, int held) {
        c.heldFor = held;
        c.heldStale = false;
        c.ready = NONE;
        int[] mine = new int[c.missing.length];
        int n = 0;
        for (int m : c.missing) if (Needs.key(m >>> 12) == held) mine[n++] = m;
        if (n == 0) {
            if (c.held != null) c.held.deleteGlBuffers();
            if (c.frames != null) c.frames.deleteGlBuffers();
            c.held = c.frames = null;
            return;
        }
        int wx = x + (c.cx << 4), wy = y + (c.cy << 4), wz = z + (c.cz << 4), count = 0;
        BlockPos[] at = new BlockPos[n];
        // the blocks as they are, with the sides that the faded ones beside them would hide
        view.only = held;
        try {
            buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.BLOCK);
            buffer.setTranslation(-wx, -wy, -wz);
            for (int k = 0; k < n; k++) {
                int i = mine[k] & 4095;
                at[k] = new BlockPos(wx + (i & 15), wy + (i >> 8), wz + (i >> 4 & 15));
                block(States.state(mine[k] >>> 12), at[k]);
            }
        } finally {
            view.only = 0;
            buffer.setTranslation(0, 0, 0);
            buffer.finishDrawing();
        }
        tint(buffer.getByteBuffer(), buffer.getVertexCount());
        c.held = keep(c.held, buffer.getVertexCount(), DefaultVertexFormats.BLOCK);
        int[] ready = new int[n];
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int k = 0; k < n; k++) {
            if (!touches(at[k])) continue;
            int i = mine[k] & 4095;
            ready[count++] = i;
            Block block = States.state(mine[k] >>> 12).getBlock();
            block.setBlockBoundsBasedOnState(view, at[k]);
            double[] box = {(i & 15) + block.getBlockBoundsMinX(), (i >> 8) + block.getBlockBoundsMinY(), (i >> 4 & 15) + block.getBlockBoundsMinZ(),
                (i & 15) + block.getBlockBoundsMaxX(), (i >> 8) + block.getBlockBoundsMaxY(), (i >> 4 & 15) + block.getBlockBoundsMaxZ()};
            for (EnumFacing f : SIDES) frame(f, box, GREEN, 255, 0.09);
        }
        buffer.finishDrawing();
        c.frames = keep(c.frames, buffer.getVertexCount(), DefaultVertexFormats.POSITION_COLOR);
        c.ready = java.util.Arrays.copyOf(ready, count);
    }

    /** Whether something stands beside it that a block can be placed against. */
    private boolean touches(BlockPos pos) {
        for (EnumFacing f : SIDES) {
            Material m = world.getBlockState(pos.offset(f)).getBlock().getMaterial();
            if (m != Material.air && !m.isReplaceable()) return true;
        }
        return false;
    }

    /** The bright frame on one side of a block that can be placed now. */
    static void frame(EnumFacing f, double[] box, int rgb, int alpha, double wide) {
        int axis = f.getAxis() == EnumFacing.Axis.X ? 0 : f.getAxis() == EnumFacing.Axis.Y ? 1 : 2, u = (axis + 1) % 3, v = (axis + 2) % 3;
        boolean plus = f.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE;
        double e = 0.006, on = plus ? box[3 + axis] + e : box[axis] - e;
        double u0 = box[u] - e, u1 = box[3 + u] + e, v0 = box[v] - e, v1 = box[3 + v] + e, w = Math.min(wide, Math.min(u1 - u0, v1 - v0) / 3);
        int c = alpha << 24 | rgb;
        flat(axis, plus, on, u0, v0, u1, v0 + w, c);
        flat(axis, plus, on, u0, v1 - w, u1, v1, c);
        flat(axis, plus, on, u0, v0 + w, u0 + w, v1 - w, c);
        flat(axis, plus, on, u1 - w, v0 + w, u1, v1 - w, c);
    }

    private static void flat(int axis, boolean plus, double on, double u0, double v0, double u1, double v1, int argb) {
        for (int i = 0; i < 4; i++) {
            int k = plus ? i : 3 - i;
            double a = k == 0 || k == 3 ? u0 : u1, b = k < 2 ? v0 : v1;
            buffer.pos(axis == 0 ? on : axis == 1 ? b : a, axis == 1 ? on : axis == 2 ? b : a, axis == 2 ? on : axis == 0 ? b : a)
                .color(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24).endVertex();
        }
    }

    private static int low(double at, int far) {
        return Math.max(0, (int) Math.floor(at - far) >> 4);
    }

    private static int high(double at, int far, int count) {
        return Math.min(count - 1, (int) Math.floor(at + far) >> 4);
    }

    private void forget(double lx, double ly, double lz, int far) {
        for (Iterator<Cube> it = live.iterator(); it.hasNext(); ) {
            Cube c = it.next();
            if (Math.abs((c.cx << 4) + 8 - lx) <= far && Math.abs((c.cy << 4) + 8 - ly) <= far && Math.abs((c.cz << 4) + 8 - lz) <= far) continue;
            free(c);
            cubes[c.at] = null;
            it.remove();
        }
    }

    private void draw(List<Cube> seen, int held, double camX, double camY, double camZ) {
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.disableLighting();
        GlStateManager.disableFog();
        GlStateManager.enableDepth();
        GlStateManager.depthMask(true);
        GlStateManager.depthFunc(GL11.GL_LEQUAL);
        GlStateManager.enableCull();
        GlStateManager.enableAlpha();
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.05f);
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.disableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.enableTexture2D();
        Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        GlStateManager.color(1, 1, 1, 1);
        GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
        GL11.glEnableClientState(GL11.GL_COLOR_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        if (held != 0) {
            // before the others, which then lie over them like thin glass
            GlStateManager.colorMask(false, false, false, false);
            for (Cube c : seen) if (c.held != null && c.heldFor == held) mesh(c, c.held, 28, camX, camY, camZ);
            GlStateManager.colorMask(true, true, true, true);
            for (Cube c : seen) if (c.held != null && c.heldFor == held) mesh(c, c.held, 28, camX, camY, camZ);
            GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
            GlStateManager.disableTexture2D();
            for (Cube c : seen) if (c.frames != null && c.heldFor == held) mesh(c, c.frames, 16, camX, camY, camZ);
            GlStateManager.enableTexture2D();
            GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        }
        // the depth first, then the colours: of the see-through blocks only the nearest shows, whatever the order they are drawn in
        GlStateManager.colorMask(false, false, false, false);
        for (Cube c : seen) if (c.blocks != null) mesh(c, c.blocks, 28, camX, camY, camZ);
        GlStateManager.colorMask(true, true, true, true);
        for (Cube c : seen) if (c.blocks != null) mesh(c, held != 0 && c.faint != null ? c.faint : c.blocks, 28, camX, camY, camZ);
        GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        GlStateManager.disableTexture2D();
        GlStateManager.depthMask(false);
        for (Cube c : seen) if (c.marks != null) mesh(c, c.marks, 16, camX, camY, camZ);
        GL11.glDisableClientState(GL11.GL_COLOR_ARRAY);
        GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY);
        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);
        GlStateManager.depthMask(true);
        GlStateManager.enableTexture2D();
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f);
        GlStateManager.disableBlend();
        GlStateManager.resetColor();
        GlStateManager.color(1, 1, 1, 1);
    }

    private void mesh(Cube c, VertexBuffer mesh, int stride, double camX, double camY, double camZ) {
        GlStateManager.pushMatrix();
        GlStateManager.translate(x + (c.cx << 4) - camX, y + (c.cy << 4) - camY, z + (c.cz << 4) - camZ);
        mesh.bindBuffer();
        GL11.glVertexPointer(3, GL11.GL_FLOAT, stride, 0L);
        GL11.glColorPointer(4, GL11.GL_UNSIGNED_BYTE, stride, 12L);
        if (stride == 28) GL11.glTexCoordPointer(2, GL11.GL_FLOAT, stride, 16L);
        mesh.drawArrays(GL11.GL_QUADS);
        mesh.unbindBuffer();
        GlStateManager.popMatrix();
    }

    // ---- making a cube

    private void make(Cube c) {
        c.dirty = false;
        c.made = true;
        if (buffer == null) buffer = new WorldRenderer(0x20000);
        int wx = x + (c.cx << 4), wy = y + (c.cy << 4), wz = z + (c.cz << 4);
        char[] cube = shape.cubes[c.at];
        // the corners of the marks, found on the way: the block's place in the cube and its colour
        int[] marks = new int[64];
        int marked = 0, lacking = 0;
        int[] missing = new int[64];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.BLOCK);
        buffer.setTranslation(-wx, -wy, -wz);
        for (int i = 0; i < 4096; i++) {
            int bx = i & 15, by = i >> 8, bz = i >> 4 & 15, id = cube == null ? 0 : cube[i];
            if (id == 0 && !Settings.extra || !layer((c.cy << 4) + by)) continue;
            if ((c.cx << 4) + bx >= shape.width || (c.cy << 4) + by >= shape.height || (c.cz << 4) + bz >= shape.length) continue;
            pos.set(wx + bx, wy + by, wz + bz);
            int how = compare(id, pos);
            if (how == MISSING) {
                block(States.state(id), new BlockPos(pos));
                if (lacking == missing.length) missing = java.util.Arrays.copyOf(missing, lacking * 2);
                missing[lacking++] = i | id << 12;
            } else if (how != DONE && (how == EXTRA || Settings.wrong)) {
                if (marked == marks.length) marks = java.util.Arrays.copyOf(marks, marked * 2);
                marks[marked++] = i | how << 12;
            }
        }
        c.missing = java.util.Arrays.copyOf(missing, lacking);
        c.heldStale = true;
        buffer.setTranslation(0, 0, 0);
        buffer.finishDrawing();
        int count = buffer.getVertexCount();
        ByteBuffer bytes = buffer.getByteBuffer();
        int alpha = tint(bytes, count);
        c.blocks = keep(c.blocks, count, DefaultVertexFormats.BLOCK);
        if (faint) {
            for (int i = 0; i < count; i++) bytes.put(i * 28 + 15, (byte) Math.min(alpha, FADED));
            c.faint = keep(c.faint, count, DefaultVertexFormats.BLOCK);
        }
        if (marked == 0) {
            if (c.marks != null) c.marks.deleteGlBuffers();
            c.marks = null;
            return;
        }
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < marked; i++) {
            int how = marks[i] >> 12, rgb = how == TURNED ? ORANGE : how == EXTRA ? PINK : RED;
            mark(marks[i] & 15, marks[i] >> 8 & 15, marks[i] >> 4 & 15, rgb);
        }
        buffer.finishDrawing();
        c.marks = keep(c.marks, buffer.getVertexCount(), DefaultVertexFormats.POSITION_COLOR);
    }

    /** A little blue, and see-through, so that nobody takes them for blocks that stand; how solid, of 255. */
    static int tint(ByteBuffer bytes, int count) {
        int alpha = Math.round(Settings.solid * 255);
        for (int i = 0; i < count; i++) {
            int at = i * 28 + 12;
            bytes.put(at, (byte) ((bytes.get(at) & 255) * 200 >> 8));
            bytes.put(at + 1, (byte) ((bytes.get(at + 1) & 255) * 230 >> 8));
            bytes.put(at + 3, (byte) alpha);
        }
        return alpha;
    }

    /** Hands what is in the buffer to the graphics card. */
    static VertexBuffer keep(VertexBuffer old, int count, net.minecraft.client.renderer.vertex.VertexFormat format) {
        ByteBuffer bytes = buffer.getByteBuffer();
        buffer.reset();
        if (count == 0) {
            if (old != null) old.deleteGlBuffers();
            return null;
        }
        VertexBuffer mesh = old == null ? new VertexBuffer(format) : old;
        bytes.position(0);
        bytes.limit(count * format.getNextOffset());
        mesh.bufferData(bytes);
        return mesh;
    }

    void block(IBlockState state, BlockPos pos) {
        Block block = state.getBlock();
        try {
            int type = block.getRenderType();
            if (type == 1 || type == 3) Minecraft.getMinecraft().getBlockRendererDispatcher().renderBlock(state, pos, view, buffer);
            else plain(block, state, pos);
        } catch (RuntimeException odd) {
            Schematics.once("drawing " + Block.blockRegistry.getNameForObject(block), odd);
        }
    }

    /** One block with all its sides, whatever is beside it in the building. */
    void alone(IBlockState state, BlockPos pos) {
        view.alone = pos;
        view.what = state;
        try {
            block(state, pos);
        } finally {
            view.alone = null;
        }
    }

    View view() {
        return view;
    }

    /** Chests, signs, heads and the like are not drawn from block models: a box of their size, in their texture. */
    private void plain(Block block, IBlockState state, BlockPos pos) {
        if (block.getMaterial() == Material.air) return;
        TextureAtlasSprite t = Minecraft.getMinecraft().getBlockRendererDispatcher().getBlockModelShapes().getTexture(state);
        block.setBlockBoundsBasedOnState(view, pos);
        double x0 = pos.getX() + block.getBlockBoundsMinX(), y0 = pos.getY() + block.getBlockBoundsMinY(), z0 = pos.getZ() + block.getBlockBoundsMinZ();
        double x1 = pos.getX() + block.getBlockBoundsMaxX(), y1 = pos.getY() + block.getBlockBoundsMaxY(), z1 = pos.getZ() + block.getBlockBoundsMaxZ();
        side(t, 1f, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
        side(t, 0.5f, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1);
        side(t, 0.8f, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0);
        side(t, 0.8f, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1);
        side(t, 0.6f, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1);
        side(t, 0.6f, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0);
    }

    private static void side(TextureAtlasSprite t, float shade, double... p) {
        for (int i = 0; i < 4; i++) {
            float u = i == 0 || i == 1 ? t.getMinU() : t.getMaxU(), v = i == 0 || i == 3 ? t.getMinV() : t.getMaxV();
            buffer.pos(p[i * 3], p[i * 3 + 1], p[i * 3 + 2]).color(shade, shade, shade, 1f).tex(u, v).lightmap(240, 240).endVertex();
        }
    }

    private static void mark(int bx, int by, int bz, int rgb) {
        double e = 0.004, x0 = bx - e, y0 = by - e, z0 = bz - e, x1 = bx + 1 + e, y1 = by + 1 + e, z1 = bz + 1 + e;
        quad(rgb, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
        quad(rgb, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1);
        quad(rgb, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0);
        quad(rgb, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1);
        quad(rgb, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1);
        quad(rgb, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0);
    }

    private static void quad(int rgb, double... p) {
        for (int i = 0; i < 4; i++) buffer.pos(p[i * 3], p[i * 3 + 1], p[i * 3 + 2]).color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, 110).endVertex();
    }

    // ---- comparing

    static final int DONE = 0, MISSING = 1, WRONG = 2, TURNED = 3, EXTRA = 4;

    /** What there is to do at a place where the building has this state. */
    int compare(int id, BlockPos pos) {
        IBlockState there = world.getBlockState(pos);
        int now = States.id(there);
        if (now == id) return DONE;
        if (there.getBlock().getMaterial() == Material.air) return MISSING;
        if (id == 0) return EXTRA;
        int a = States.alike(now), b = States.alike(id);
        if (a == b) return DONE;
        if (there.getBlock().getMaterial().isReplaceable()) return MISSING;
        return (a & 4095) == (b & 4095) ? TURNED : WRONG;
    }

    // ---- lines

    static void lines(AxisAlignedBB box, int rgb, double camX, double camY, double camZ) {
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.disableFog();
        GlStateManager.depthMask(false);
        GL11.glLineWidth(2);
        RenderGlobal.drawOutlinedBoundingBox(box.expand(0.003, 0.003, 0.003).offset(-camX, -camY, -camZ), rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, 255);
        GlStateManager.depthMask(true);
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
        GlStateManager.color(1, 1, 1, 1);
    }
}
