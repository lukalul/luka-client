package dev.cbui.feature.buildguides;

import dev.cbui.Cbui;
import dev.cbui.feature.Features;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.BlockPos;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

/** Draws {@link BuildGuidesModule}. The light on the ground is read a few rows a tick, not all at once, and kept for drawing. */
public final class GuidePass {
  private static final int DARK = 0, NIGHT = 1, SAFE = 2, MOST = 4000;
  /** Which of the seven lines of a digit are on: top, top left, top right, middle, bottom left, bottom right, bottom. */
  private static final int[] DIGITS = {0b1110111, 0b0100100, 0b1011101, 0b1101101, 0b0101110, 0b1101011, 0b1111011, 0b0100101, 0b1111111, 0b1101111};
  private static final float[][] SEGMENTS = {{0, 0, 1, 0}, {0, 0, 0, 1}, {1, 0, 1, 1}, {0, 1, 1, 1}, {0, 1, 0, 2}, {1, 1, 1, 2}, {0, 2, 1, 2}};

  private static final BlockPos.MutableBlockPos AT = new BlockPos.MutableBlockPos();
  private static final Minecraft mc = Minecraft.getMinecraft();
  private static boolean broken;
  // spots found: x, y, z and light with the kind above it; one set is drawn while the other is filled
  private static int[] shown = new int[MOST * 4], filling = new int[MOST * 4];
  private static int shownCount, fillingCount;
  private static int row, centreX, centreY, centreZ, reach;
  private static World scanned;
  // the eye and how it is moved; lines sit a little nearer than they are, so that they do not flicker in the blocks they touch
  private static double eyeX, eyeY, eyeZ, eyeUp;
  /** The numbers as a display list, made again only when the ground, the light, the look or your direction changed. */
  private static int list, version, builtVersion = -1, builtLook;
  private static int baseX, baseY, baseZ;
  private static boolean compiling;

  private GuidePass() {}

  /** Every client tick: reads some more rows of the ground. */
  public static void tick() {
    BuildGuidesModule m = Features.get(BuildGuidesModule.class);
    if (broken || m == null || !m.enabled() || !m.light.get() || mc.thePlayer == null || mc.theWorld == null) {
      shownCount = 0;
      scanned = null;
      return;
    }
    try {
      World world = mc.theWorld;
      if (scanned != world) {
        scanned = world;
        shownCount = 0;
        start(m);
      }
      int rows = Math.max(3, (reach * 2 + 1) / 5);
      for (int i = 0; i < rows && row <= reach; i++, row++) scanRow(world, centreX + row, m.safe.get());
      if (row > reach) {
        if (changed()) {
          int[] old = shown;
          shown = filling;
          shownCount = fillingCount;
          filling = old;
          version++;
        }
        start(m);
      }
    } catch (Throwable error) {
      fail(error);
    }
  }

  private static boolean changed() {
    if (shownCount != fillingCount) return true;
    for (int i = fillingCount * 4 - 1; i >= 0; i--) if (shown[i] != filling[i]) return true;
    return false;
  }

  private static void start(BuildGuidesModule m) {
    reach = Math.round(m.range.get());
    centreX = floor(mc.thePlayer.posX);
    centreY = floor(mc.thePlayer.posY);
    centreZ = floor(mc.thePlayer.posZ);
    row = -reach;
    fillingCount = 0;
  }

  private static void scanRow(World world, int x, boolean safe) {
    int low = Math.max(1, centreY - 8), high = Math.min(254, centreY + 5);
    for (int z = centreZ - reach; z <= centreZ + reach; z++) {
      int dx = x - centreX, dz = z - centreZ;
      if (dx * dx + dz * dz > reach * reach + reach) continue;
      if (!world.isBlockLoaded(AT.set(x, centreY, z))) continue;
      for (int y = low; y <= high; y++) {
        Block here = world.getBlockState(AT.set(x, y, z)).getBlock();
        if (here.isNormalCube() || here.getMaterial().isLiquid() || here.getMaterial().blocksMovement() && here.isFullBlock()) continue;
        AT.set(x, y - 1, z);
        Block under = world.getBlockState(AT).getBlock();
        if (under == Blocks.air || under == Blocks.bedrock || under == Blocks.barrier || !World.doesBlockHaveSolidTopSurface(world, AT)) continue;
        if (world.getBlockState(AT.set(x, y + 1, z)).getBlock().isNormalCube()) continue;
        AT.set(x, y, z);
        found(x, y, z, world.getLightFor(EnumSkyBlock.BLOCK, AT), world.getLightFor(EnumSkyBlock.SKY, AT), safe);
      }
    }
  }

  private static void found(int x, int y, int z, int block, int sky, boolean safe) {
    int kind = block > 7 ? SAFE : sky > 7 ? NIGHT : DARK;
    if (kind == SAFE && !safe || fillingCount >= MOST) return;
    int i = fillingCount++ * 4;
    filling[i] = x;
    filling[i + 1] = y;
    filling[i + 2] = z;
    filling[i + 3] = block | kind << 8;
  }

  /** Once per frame, after the entities. */
  public static void run(float partialTicks) {
    if (broken) return;
    BuildGuidesModule m = Features.get(BuildGuidesModule.class);
    if (m == null || !m.enabled()) return;
    boolean borders = m.borders.get() && !mc.thePlayer.hasReducedDebug(), light = m.light.get() && shownCount > 0;
    Entity view = mc.getRenderViewEntity();
    if (!borders && !light || view == null || mc.theWorld == null) return;
    try {
      eyeX = mc.getRenderManager().viewerPosX;
      eyeY = mc.getRenderManager().viewerPosY;
      eyeZ = mc.getRenderManager().viewerPosZ;
      eyeUp = view.getEyeHeight();
      boolean fog = GL11.glIsEnabled(GL11.GL_FOG), blend = GL11.glIsEnabled(GL11.GL_BLEND), alpha = GL11.glIsEnabled(GL11.GL_ALPHA_TEST), lit = GL11.glIsEnabled(GL11.GL_LIGHTING);
      OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240f, 240f);
      GlStateManager.disableTexture2D();
      GlStateManager.disableLighting();
      GlStateManager.disableFog();
      GlStateManager.disableAlpha();
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
      GlStateManager.depthMask(false);
      if (borders) borders(m, floor(view.posX) >> 4, floor(view.posZ) >> 4);
      if (light) light(m, view.rotationYaw);
      GL11.glLineWidth(1f);
      GlStateManager.depthMask(true);
      if (!blend) GlStateManager.disableBlend();
      if (alpha) GlStateManager.enableAlpha();
      if (fog) GlStateManager.enableFog();
      if (lit) GlStateManager.enableLighting();
      GlStateManager.enableTexture2D();
      GL11.glColor4f(1f, 1f, 1f, 1f);
      GlStateManager.color(1f, 1f, 1f, 1f);
    } catch (Throwable error) {
      fail(error);
    }
  }

  private static void borders(BuildGuidesModule m, int chunkX, int chunkZ) {
    int c = m.borderColor.get(), soft = (c & 0xFFFFFF) | (c >>> 24) * 2 / 5 << 24;
    int x = chunkX << 4, z = chunkZ << 4;
    begin(1.5f);
    int bottom = Math.max(0, (floor(eyeY) >> 3) * 8 - 32), top = Math.min(256, bottom + 72);
    for (int y = bottom; y <= top; y += 8) {
      line(x, y, z, x + 16, y, z, soft);
      line(x, y, z + 16, x + 16, y, z + 16, soft);
      line(x, y, z, x, y, z + 16, soft);
      line(x + 16, y, z, x + 16, y, z + 16, soft);
    }
    for (int i = 4; i < 16; i += 4) {
      line(x + i, 0, z, x + i, 256, z, soft);
      line(x + i, 0, z + 16, x + i, 256, z + 16, soft);
      line(x, 0, z + i, x, 256, z + i, soft);
      line(x + 16, 0, z + i, x + 16, 256, z + i, soft);
    }
    if (m.around.get())
      for (int i = -1; i <= 2; i++)
        for (int j = -1; j <= 2; j++)
          if (i < 0 || i > 1 || j < 0 || j > 1) line(x + i * 16, 0, z + j * 16, x + i * 16, 256, z + j * 16, soft);
    end();
    begin(3f);
    for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) line(x + i * 16, 0, z + j * 16, x + i * 16, 256, z + j * 16, c);
    end();
  }

  private static void light(BuildGuidesModule m, float yaw) {
    boolean crosses = BuildGuidesModule.CROSSES.equals(m.look.get());
    int[] colors = {m.dark.get(), m.night.get(), m.bright.get()};
    // numbers stand upright for where you look: right and down on the ground
    int turn = Math.round(yaw / 90f) & 3;
    int wanted = ((((crosses ? 4 : turn) * 31 + colors[DARK]) * 31 + colors[NIGHT]) * 31 + colors[SAFE]) * 31 + (scanned == null ? 0 : System.identityHashCode(scanned));
    if (list == 0 || version != builtVersion || wanted != builtLook) {
      if (list == 0) list = GLAllocation.generateDisplayLists(1);
      baseX = shown[0];
      baseY = shown[1];
      baseZ = shown[2];
      compiling = true;
      GL11.glNewList(list, GL11.GL_COMPILE);
      try {
        spots(crosses, turn, colors);
      } finally {
        GL11.glEndList();
        compiling = false;
      }
      builtVersion = version;
      builtLook = wanted;
    }
    GL11.glLineWidth(2f);
    GlStateManager.pushMatrix();
    GlStateManager.translate(0f, (float) eyeUp, 0f);
    GlStateManager.scale(0.998f, 0.998f, 0.998f);
    GlStateManager.translate((float) (baseX - eyeX), (float) (baseY - eyeY - eyeUp), (float) (baseZ - eyeZ));
    GL11.glCallList(list);
    GlStateManager.popMatrix();
  }

  private static void spots(boolean crosses, int turn, int[] colors) {
    int rx = turn == 0 ? -1 : turn == 2 ? 1 : 0, rz = turn == 1 ? -1 : turn == 3 ? 1 : 0, dx = -rz, dz = rx;
    begin(2f);
    for (int i = 0; i < shownCount; i++) {
      int x = shown[i * 4], z = shown[i * 4 + 2], what = shown[i * 4 + 3], c = colors[what >> 8];
      double y = shown[i * 4 + 1] + 0.01;
      if (crosses) {
        line(x + 0.2, y, z + 0.2, x + 0.8, y, z + 0.8, c);
        line(x + 0.8, y, z + 0.2, x + 0.2, y, z + 0.8, c);
        continue;
      }
      int number = what & 255;
      if (number > 9) {
        digit(1, x + 0.5, y, z + 0.5, -0.32, rx, rz, dx, dz, c);
        digit(number - 10, x + 0.5, y, z + 0.5, 0.06, rx, rz, dx, dz, c);
      } else {
        digit(number, x + 0.5, y, z + 0.5, -0.13, rx, rz, dx, dz, c);
      }
    }
    end();
  }

  /** A digit 0.26 wide and 0.52 high on the ground, its left side this far right of the middle. */
  private static void digit(int n, double x, double y, double z, double left, int rx, int rz, int dx, int dz, int c) {
    for (int s = 0; s < 7; s++) {
      if ((DIGITS[n] >> s & 1) == 0) continue;
      float[] l = SEGMENTS[s];
      double a = left + l[0] * 0.26, b = (l[1] - 1) * 0.26, a2 = left + l[2] * 0.26, b2 = (l[3] - 1) * 0.26;
      line(x + rx * a + dx * b, y, z + rz * a + dz * b, x + rx * a2 + dx * b2, y, z + rz * a2 + dz * b2, c);
    }
  }

  private static void begin(float width) {
    GL11.glLineWidth(width);
    Tessellator.getInstance().getWorldRenderer().begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
  }

  private static void end() {
    Tessellator.getInstance().draw();
  }

  private static void line(double x1, double y1, double z1, double x2, double y2, double z2, int c) {
    point(x1, y1, z1, c);
    point(x2, y2, z2, c);
  }

  private static void point(double x, double y, double z, int c) {
    if (compiling) {
      Tessellator.getInstance().getWorldRenderer().pos(x - baseX, y - baseY, z - baseZ).color(c >> 16 & 255, c >> 8 & 255, c & 255, c >>> 24).endVertex();
      return;
    }
    Tessellator.getInstance().getWorldRenderer().pos((x - eyeX) * 0.998, (y - eyeY - eyeUp) * 0.998 + eyeUp, (z - eyeZ) * 0.998)
        .color(c >> 16 & 255, c >> 8 & 255, c & 255, c >>> 24).endVertex();
  }

  private static int floor(double v) {
    return (int) Math.floor(v);
  }

  private static void fail(Throwable error) {
    broken = true;
    Cbui.reportOnce("build guides", error);
  }
}
