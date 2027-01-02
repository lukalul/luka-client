package dev.cbui.feature.blockoverlay;

import dev.cbui.Cbui;
import dev.cbui.feature.Features;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovingObjectPosition;
import org.lwjgl.opengl.GL11;

/** Draws the Block Overlay where vanilla would draw its selection box. */
public final class BlockOverlayRenderer {
  private static boolean failed;

  private BlockOverlayRenderer() {}

  /** True when the overlay replaces vanilla's box (it is drawn here). */
  public static boolean draw(EntityPlayer player, MovingObjectPosition hit, int mode, float partialTicks) {
    if (failed || mode != 0 || hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return false;
    BlockOverlayModule m = Features.get(BlockOverlayModule.class);
    if (m == null || !m.enabled()) return false;
    Minecraft mc = Minecraft.getMinecraft();
    if (m.none.get() || m.hideHud.get() && mc.gameSettings.hideGUI) return true;
    try {
      BlockPos pos = hit.getBlockPos();
      Block block = mc.theWorld.getBlockState(pos).getBlock();
      if (block.getMaterial() == net.minecraft.block.material.Material.air || !mc.theWorld.getWorldBorder().contains(pos)) return true;
      block.setBlockBoundsBasedOnState(mc.theWorld, pos);
      double dx = player.lastTickPosX + (player.posX - player.lastTickPosX) * partialTicks;
      double dy = player.lastTickPosY + (player.posY - player.lastTickPosY) * partialTicks;
      double dz = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partialTicks;
      AxisAlignedBB box = block.getSelectedBoundingBox(mc.theWorld, pos).expand(0.002, 0.002, 0.002).offset(-dx, -dy, -dz);
      paint(m, box);
    } catch (Throwable error) {
      failed = true;
      Cbui.reportOnce("block overlay", error);
      return false;
    }
    return true;
  }

  private static void paint(BlockOverlayModule m, AxisAlignedBB b) {
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.disableTexture2D();
    GlStateManager.disableLighting();
    GlStateManager.disableCull();
    GlStateManager.depthMask(false);
    boolean through = m.throughWalls.get();
    if (through) GlStateManager.disableDepth();
    if (m.fill.get()) {
      int c = m.fillColor.get();
      if ((c >>> 24) > 0) {
        start(m, c, b);
        GL11.glBegin(GL11.GL_QUADS);
        quad(b.minX, b.minY, b.minZ, b.maxX, b.minY, b.minZ, b.maxX, b.minY, b.maxZ, b.minX, b.minY, b.maxZ);
        quad(b.minX, b.maxY, b.minZ, b.minX, b.maxY, b.maxZ, b.maxX, b.maxY, b.maxZ, b.maxX, b.maxY, b.minZ);
        quad(b.minX, b.minY, b.minZ, b.minX, b.maxY, b.minZ, b.maxX, b.maxY, b.minZ, b.maxX, b.minY, b.minZ);
        quad(b.minX, b.minY, b.maxZ, b.maxX, b.minY, b.maxZ, b.maxX, b.maxY, b.maxZ, b.minX, b.maxY, b.maxZ);
        quad(b.minX, b.minY, b.minZ, b.minX, b.minY, b.maxZ, b.minX, b.maxY, b.maxZ, b.minX, b.maxY, b.minZ);
        quad(b.maxX, b.minY, b.minZ, b.maxX, b.maxY, b.minZ, b.maxX, b.maxY, b.maxZ, b.maxX, b.minY, b.maxZ);
        GL11.glEnd();
        GL11.glShadeModel(GL11.GL_FLAT);
      }
    }
    if (m.outline.get()) {
      int c = m.outlineColor.get();
      if ((c >>> 24) > 0) {
        start(m, c, b);
        GL11.glLineWidth(m.width.get());
        GL11.glBegin(GL11.GL_LINES);
        double[] x = {b.minX, b.maxX}, y = {b.minY, b.maxY}, z = {b.minZ, b.maxZ};
        for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) {
          line(x[0], y[i], z[j], x[1], y[i], z[j]);
          line(x[i], y[0], z[j], x[i], y[1], z[j]);
          line(x[i], y[j], z[0], x[i], y[j], z[1]);
        }
        GL11.glEnd();
        GL11.glShadeModel(GL11.GL_FLAT);
        GL11.glLineWidth(1f);
      }
    }
    if (through) GlStateManager.enableDepth();
    GlStateManager.depthMask(true);
    GlStateManager.enableCull();
    GlStateManager.enableTexture2D();
    GlStateManager.disableBlend();
    GL11.glColor4f(1f, 1f, 1f, 1f); // corners were coloured past the state manager
    GlStateManager.color(1f, 1f, 1f, 1f);
  }

  private static BlockOverlayModule module;
  private static AxisAlignedBB box;
  private static int argb;

  private static void start(BlockOverlayModule m, int c, AxisAlignedBB b) {
    module = m;
    argb = c;
    box = b;
    GL11.glShadeModel(GL11.GL_SMOOTH);
  }

  private static void corner(double x, double y, double z) {
    int c = module.resolve(argb, x - box.minX + z - box.minZ, box.maxY - y);
    GL11.glColor4f((c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, (c >>> 24) / 255f);
    GL11.glVertex3d(x, y, z);
  }

  private static void quad(double x1, double y1, double z1, double x2, double y2, double z2, double x3, double y3, double z3, double x4, double y4, double z4) {
    corner(x1, y1, z1);
    corner(x2, y2, z2);
    corner(x3, y3, z3);
    corner(x4, y4, z4);
  }

  private static void line(double x1, double y1, double z1, double x2, double y2, double z2) {
    corner(x1, y1, z1);
    corner(x2, y2, z2);
  }
}
