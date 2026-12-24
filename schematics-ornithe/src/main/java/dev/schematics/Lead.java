package dev.schematics;

import java.util.Arrays;
import java.util.Locale;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.vertex.VertexBuffer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import org.lwjgl.opengl.GL11;

/** What the guide shows: the next few blocks as they will look, numbered and framed, the place to stand, and what the box on the screen says. */
final class Lead {
    private static final int NOW = 0x4DFF7C, THEN = 0xFFFFFF, FILLER = 0xFFC83D, OUT = 0xFF5A5A, FEET = 0x5AB8FF;
    private static final double REACH = 4.6;
    private static final Minecraft mc = Minecraft.getMinecraft();
    private static final int[] steps = new int[Guide.SHOWN], made = new int[Guide.SHOWN];
    private static int count;
    private static Guide of;
    private static VertexBuffer blocks, frames;
    private static AxisAlignedBB first;
    /** How far the first one is, in three steps: beside the player a thick frame would hide the block. */
    private static int near;
    private static final double[] WIDE = {0.03, 0.05, 0.09};

    private Lead() { }

    static void forget() {
        of = null;
    }

    // ---- in the world

    static void draw(Building b, Guide g, double camX, double camY, double camZ, float partialTicks) {
        int[] now = new int[Guide.SHOWN];
        int n = g.next(now);
        for (int i = n; i < now.length; i++) now[i] = -1;
        int close = 2;
        if (n > 0) {
            int[] p = g.at(now[0]);
            double dx = b.x + p[0] + 0.5 - camX, dy = b.y + p[1] + 0.5 - camY - mc.thePlayer.getEyeHeight(), dz = b.z + p[2] + 0.5 - camZ, away = dx * dx + dy * dy + dz * dz;
            close = away < 2.2 * 2.2 ? 0 : away < 4 * 4 ? 1 : 2;
        }
        if (g != of || close != near || !Arrays.equals(now, made)) {
            of = g;
            near = close;
            System.arraycopy(now, 0, made, 0, now.length);
            mesh(b, g, now, n);
        }
        if (n == 0) return;
        double ox = b.x - camX, oy = b.y - camY, oz = b.z - camZ;
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.disableLighting();
        GlStateManager.disableFog();
        GlStateManager.enableCull();
        GlStateManager.enableAlpha();
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.05f);
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.disableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.enableTexture2D();
        mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.pushMatrix();
        GlStateManager.translate(ox, oy, oz);
        GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
        GL11.glEnableClientState(GL11.GL_COLOR_ARRAY);
        OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
        if (blocks != null) {
            GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
            // over the faint blocks, which wrote their depth at the same place
            GlStateManager.enablePolygonOffset();
            GlStateManager.doPolygonOffset(-1, -1);
            arrays(blocks, 28);
            GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        }
        GlStateManager.disableTexture2D();
        GlStateManager.depthMask(false);
        if (frames != null) {
            // and the frames over those, also looking along a side
            GlStateManager.enablePolygonOffset();
            GlStateManager.doPolygonOffset(-3, -3);
            arrays(frames, 16);
        }
        GlStateManager.doPolygonOffset(0, 0);
        GlStateManager.disablePolygonOffset();
        GL11.glDisableClientState(GL11.GL_COLOR_ARRAY);
        GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY);
        OpenGlHelper.glBindBuffer(OpenGlHelper.GL_ARRAY_BUFFER, 0);
        GlStateManager.popMatrix();
        GlStateManager.depthMask(true);
        GlStateManager.enableTexture2D();
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f);
        GlStateManager.disableBlend();
        GlStateManager.resetColor();
        GlStateManager.color(1, 1, 1, 1);

        // the one to do now is seen through walls
        GlStateManager.disableDepth();
        Building.lines(first.offset(b.x, b.y, b.z), colour(g.what(now[0]), 0), camX, camY, camZ);
        numbers(b, g, now, n, camX, camY, camZ);
        GlStateManager.enableDepth();
    }

    private static void arrays(VertexBuffer mesh, int stride) {
        mesh.bindBuffer();
        GL11.glVertexPointer(3, GL11.GL_FLOAT, stride, 0L);
        GL11.glColorPointer(4, GL11.GL_UNSIGNED_BYTE, stride, 12L);
        if (stride == 28) GL11.glTexCoordPointer(2, GL11.GL_FLOAT, stride, 16L);
        mesh.drawArrays(GL11.GL_QUADS);
        mesh.unbindBuffer();
    }

    private static BlockPos pos(Building b, int[] p) {
        return new BlockPos(b.x + p[0], b.y + p[1], b.z + p[2]);
    }

    private static int colour(int what, int turn) {
        return what == Order.BREAK ? OUT : what == Order.FILL ? FILLER : turn == 0 ? NOW : THEN;
    }

    private static void mesh(Building b, Guide g, int[] now, int n) {
        if (Building.buffer == null) Building.buffer = new WorldRenderer(0x20000);
        WorldRenderer buffer = Building.buffer;
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.BLOCK);
        try {
            buffer.setTranslation(-b.x, -b.y, -b.z);
            for (int i = 0; i < n; i++) if (g.what(now[i]) != Order.BREAK) b.alone(States.state(g.id(now[i])), pos(b, g.at(now[i])));
        } finally {
            buffer.setTranslation(0, 0, 0);
            buffer.finishDrawing();
        }
        Building.tint(buffer.getByteBuffer(), buffer.getVertexCount());
        blocks = Building.keep(blocks, buffer.getVertexCount(), DefaultVertexFormats.BLOCK);

        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < n; i++) {
            int[] p = g.at(now[i]);
            double[] box = {p[0], p[1], p[2], p[0] + 1, p[1] + 1, p[2] + 1};
            if (g.what(now[i]) == Order.PLACE) {
                IBlockState s = States.state(g.id(now[i]));
                Block block = s.getBlock();
                block.setBlockBoundsBasedOnState(b.view(), pos(b, p));
                double[] in = {block.getBlockBoundsMinX(), block.getBlockBoundsMinY(), block.getBlockBoundsMinZ(), block.getBlockBoundsMaxX(), block.getBlockBoundsMaxY(), block.getBlockBoundsMaxZ()};
                for (int k = 0; k < 6; k++) box[k] = p[k % 3] + in[k];
            }
            if (i == 0) first = new AxisAlignedBB(box[0], box[1], box[2], box[3], box[4], box[5]);
            for (EnumFacing f : EnumFacing.values()) Building.frame(f, box, colour(g.what(now[i]), i), i == 0 ? 255 : 170 - i * 28, i == 0 ? WIDE[near] : WIDE[near] / 2);
        }
        // where to stand for the first: a square on the ground
        if (n > 0) {
            int[] feet = g.stand(now[0]), p = g.at(now[0]);
            if (feet[0] != p[0] || feet[2] != p[2]) Building.frame(EnumFacing.UP, new double[] {feet[0] + 0.12, feet[1], feet[2] + 0.12, feet[0] + 0.88, feet[1] + 0.02, feet[2] + 0.88}, FEET, 230, 0.1);
        }
        buffer.finishDrawing();
        frames = Building.keep(frames, buffer.getVertexCount(), DefaultVertexFormats.POSITION_COLOR);
    }

    private static void numbers(Building b, Guide g, int[] now, int n, double camX, double camY, double camZ) {
        RenderManager r = mc.getRenderManager();
        FontRenderer font = mc.fontRendererObj;
        for (int i = n - 1; i >= 0; i--) {
            int[] p = g.at(now[i]);
            double dx = b.x + p[0] + 0.5 - camX, dy = b.y + p[1] + 0.5 - camY, dz = b.z + p[2] + 0.5 - camZ, away = Math.sqrt(dx * dx + dy * dy + dz * dz);
            // the first is green: beside the player its number would only stand under the crosshair
            if (away > 48 || away < 0.8 || i == 0 && (n == 1 || away < 3.2)) continue;
            float size = (float) (0.028 * Math.max(0.15, away / 9));
            GlStateManager.pushMatrix();
            GlStateManager.translate(dx, dy, dz);
            GlStateManager.rotate(-r.playerViewY, 0, 1, 0);
            GlStateManager.rotate(mc.gameSettings.thirdPersonView == 2 ? -r.playerViewX : r.playerViewX, 1, 0, 0);
            GlStateManager.scale(-size, -size, size);
            GlStateManager.disableLighting();
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            String s = String.valueOf(i + 1);
            int alpha = i == 0 ? 255 : 220 - i * 30;
            font.drawString(s, -font.getStringWidth(s) / 2f + 0.5f, -4, alpha << 24 | colour(g.what(now[i]), i), true);
            GlStateManager.popMatrix();
        }
        GlStateManager.disableBlend();
        GlStateManager.color(1, 1, 1, 1);
    }

    // ---- what the box says

    private static String number(int n) {
        return String.format(Locale.ROOT, "%,d", n);
    }

    static Object[] says(Building b, Guide g) {
        if (g.state == Guide.FAILED) return new Object[] {Guide.filler(), "No guide", g.problem, 0f, true};
        if (!g.ready()) return new Object[] {null, "Working out the best order", Math.round(g.progress() * 100) + "%", g.progress(), false};
        count = g.next(steps);
        float done = g.all() == 0 ? 1 : g.finished() / (float) g.all();
        if (count == 0) {
            int left = g.left(Order.PLACE);
            if (g.floating()) return new Object[] {Guide.filler(), "Your layers come later", "The ones below are not there yet", done, false};
            if (left == 0 && g.wrong > 0) return new Object[] {null, number(g.wrong) + (g.wrong == 1 ? " block is not right" : " blocks are not right"), Settings.wrong ? "Marked in red, turned ones in orange" : "Switch on \"Mark wrong blocks\" to see them", done, true};
            return new Object[] {null, left == 0 ? "Everything stands" : "Your layers stand", left == 0 ? b.shape.name : number(left) + " blocks left in the others", done, false};
        }
        int step = steps[0], what = g.what(step);
        int[] p = g.at(step), feet = g.stand(step);
        ItemStack item = what == Order.PLACE ? Needs.stack(g.id(step)) : Guide.filler();
        EntityPlayerSP me = mc.thePlayer;
        double dx = b.x + p[0] + 0.5 - me.posX, dy = b.y + p[1] + 0.5 - me.posY - me.getEyeHeight(), dz = b.z + p[2] + 0.5 - me.posZ, away = Math.sqrt(dx * dx + dy * dy + dz * dz);
        String name = item == null ? "the block" : item.getDisplayName();
        String title = what == Order.PLACE ? "Place " + name : what == Order.FILL ? "Filler: place " + name : "Break the filler block";
        String sub;
        // stairs, doors and chests turn with the player
        EnumFacing face = what == Order.PLACE && Kinds.look(g.id(step)) >= 0 ? EnumFacing.getFront(Kinds.look(g.id(step))) : null;
        if (face == me.getHorizontalFacing()) face = null;
        // and some depend on where they are clicked on
        int on = what == Order.PLACE ? Kinds.on(g.id(step)) : Order.ANY;
        boolean lacks = what != Order.BREAK && !me.capabilities.isCreativeMode && item != null && !has(me, item);
        if (away > REACH + 0.5) sub = Math.round(away) + " blocks away" + (dy > 6 ? ", up there" : dy < -8 ? ", down there" : "");
        else if (lacks) sub = "You have none with you";
        else if (what != Order.BREAK && feet[0] == p[0] && feet[2] == p[2] && feet[1] == p[1] + 1) sub = "Jump and place it under you";
        else if (face != null) sub = "Look " + face.getName() + (on == Order.UPPER ? ", click an upper half" : " to place it") + (feet[1] > p[1] ? ", sneak to the edge" : "");
        else if (on == Order.UPPER) sub = "Click the upper half of a block beside it";
        else if (on == Order.LOWER && me.worldObj.isAirBlock(new BlockPos(b.x + p[0], b.y + p[1] - 1, b.z + p[2]))) sub = "Click the lower half of a block beside it";
        else if (on == 48) sub = "Click a block at its end, east or west";
        else if (on == 12) sub = "Click a block at its end, north or south";
        else if (what != Order.BREAK && feet[1] > p[1] && Math.abs(feet[0] - p[0]) + Math.abs(feet[2] - p[2]) == 1) sub = "Sneak to the edge for it";
        else if (what == Order.BREAK) sub = number(g.left(Order.BREAK)) + " to break";
        else {
            int left = g.left(Order.PLACE);
            sub = "Layer " + Math.max(1, Math.min(b.shape.height, p[1] + 1)) + " of " + b.shape.height + "  ·  " + number(left) + (left == 1 ? " block" : " blocks") + " left";
        }
        // out of reach: the way to turn, in degrees from straight ahead
        Float turn = away <= REACH + 0.5 ? null : (float) MathHelper.wrapAngleTo180_double(Math.toDegrees(Math.atan2(-dx, dz)) - me.rotationYaw);
        if (turn == null && !lacks && face != null) turn = MathHelper.wrapAngleTo180_float(face.getHorizontalIndex() * 90 - me.rotationYaw);
        return new Object[] {item, title, sub, done, lacks, turn};
    }

    private static boolean has(EntityPlayerSP me, ItemStack item) {
        for (ItemStack s : me.inventory.mainInventory) if (s != null && Needs.key(s) == Needs.key(item)) return true;
        return false;
    }
}
