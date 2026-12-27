package dev.cbui.cosmetics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;

/**
 * Draws the chosen cape on the local player, the way the game draws a cape (same swing and sneak movement), with a model whose
 * texture grid is the 22 x 17 cape area, so a cape sheet of any resolution (44, 88, 176, 704 pixels wide...) maps onto it.
 */
public final class CapeLayer {
  private static final ModelBase BASE = new ModelBase() { };
  private static ModelRenderer cape;

  private CapeLayer() {}

  // The cape box (-5..5, 0..16, -1..0 in sixteenths) as plain GL quads, with the same texture layout the model box uses (22 x 17 grid).
  // Mods that capture or batch ModelRenderer drawing never see it.
  private static final float S = 0.0625F, GW = 22f, GH = 17f;

  private static void quad(float nx, float ny, float nz, float[][] v, float u1, float v1, float u2, float v2) {
    org.lwjgl.opengl.GL11.glNormal3f(nx, ny, nz);
    float[][] uv = {{u2, v1}, {u1, v1}, {u1, v2}, {u2, v2}};
    for (int i = 0; i < 4; i++) {
      org.lwjgl.opengl.GL11.glTexCoord2f(uv[i][0] / GW, uv[i][1] / GH);
      org.lwjgl.opengl.GL11.glVertex3f(v[i][0] * S, v[i][1] * S, v[i][2] * S);
    }
  }

  /** The box compiled once into a list: one call per cape instead of a few dozen. */
  private static int boxList;

  private static void drawList() {
    if (boxList == 0) {
      int id = org.lwjgl.opengl.GL11.glGenLists(1);
      if (id == 0) { drawBox(); return; }
      org.lwjgl.opengl.GL11.glNewList(id, org.lwjgl.opengl.GL11.GL_COMPILE);
      try { drawBox(); }
      finally { org.lwjgl.opengl.GL11.glEndList(); }
      boxList = id;
    }
    org.lwjgl.opengl.GL11.glCallList(boxList);
  }

  private static final java.nio.FloatBuffer matrix = org.lwjgl.BufferUtils.createFloatBuffer(16);

  /** translate(0, 0, 0.125), then turns of a about X, b about Z and c about Y (degrees), as one matrix call. */
  private static void place(float a, float b, float c) {
    double ra = Math.toRadians(a), rb = Math.toRadians(b), rc = Math.toRadians(c);
    float ca = (float) Math.cos(ra), sa = (float) Math.sin(ra), cb = (float) Math.cos(rb), sb = (float) Math.sin(rb);
    float cc = (float) Math.cos(rc), sc = (float) Math.sin(rc);
    // Rx * Rz, then * Ry
    float m00 = cb, m01 = -sb, m02 = 0;
    float m10 = ca*sb, m11 = ca*cb, m12 = -sa;
    float m20 = sa*sb, m21 = sa*cb, m22 = ca;
    float n00 = m00*cc - m02*sc, n02 = m00*sc + m02*cc;
    float n10 = m10*cc - m12*sc, n12 = m10*sc + m12*cc;
    float n20 = m20*cc - m22*sc, n22 = m20*sc + m22*cc;
    matrix.clear();
    matrix.put(n00).put(n10).put(n20).put(0)
        .put(m01).put(m11).put(m21).put(0)
        .put(n02).put(n12).put(n22).put(0)
        .put(0).put(0).put(0.125F).put(1);
    matrix.flip();
    org.lwjgl.opengl.GL11.glMultMatrix(matrix);
  }

  private static void drawBox() {
    float x = -5f, y = 0f, z = -1f, x1 = 5f, y1 = 16f, z1 = 0f;
    float[] v0 = {x, y, z}, v1 = {x1, y, z}, v2 = {x1, y1, z}, v3 = {x, y1, z}, v4 = {x, y, z1}, v5 = {x1, y, z1}, v6 = {x1, y1, z1}, v7 = {x, y1, z1};
    float dx = 10f, dy = 16f, dz = 1f;
    org.lwjgl.opengl.GL11.glBegin(org.lwjgl.opengl.GL11.GL_QUADS);
    quad(1, 0, 0, new float[][] {v5, v1, v2, v6}, dz + dx, dz, dz + dx + dz, dz + dy);
    quad(-1, 0, 0, new float[][] {v0, v4, v7, v3}, 0, dz, dz, dz + dy);
    quad(0, -1, 0, new float[][] {v5, v4, v0, v1}, dz, 0, dz + dx, dz);
    quad(0, 1, 0, new float[][] {v2, v3, v7, v6}, dz + dx, dz, dz + dx + dx, 0);
    quad(0, 0, -1, new float[][] {v1, v0, v3, v2}, dz, dz, dz + dx, dz + dy);
    quad(0, 0, 1, new float[][] {v4, v5, v6, v7}, dz + dx + dz, dz, dz + dx + dz + dx, dz + dy);
    org.lwjgl.opengl.GL11.glEnd();
  }

  /** Set while the cape screen draws its preview: the cape hangs still instead of following the player's moves in the world. */
  public static boolean still;

  /** True when the cape was drawn (the game's own cape layer is skipped). */
  public static boolean render(AbstractClientPlayer player, float partialTicks) {
    return render(player, partialTicks, null);
  }

  /** The same with the model the player was just drawn with: its pose lets the cape flow (see {@link CapeFlow}). */
  public static boolean render(AbstractClientPlayer player, float partialTicks, net.minecraft.client.model.ModelBiped model) {
    Minecraft mc = Minecraft.getMinecraft();
    if (player.isInvisible() || !player.isWearing(EnumPlayerModelParts.CAPE)) return false;
    // a cape from your own cape library (only you see it) first, then the luka cape luka's service says this player wears.
    // a luka cape now also covers a Minecraft or
    // OptiFine cape (before, those always won). Picking "No cape" in Cosmetics shows the Minecraft cape again.
    ResourceLocation texture = player == mc.thePlayer ? Capes.current() : null;
    if (texture == null) texture = dev.cbui.social.RemoteCapes.textureFor(player.getUniqueID());
    if (texture == null) texture = dev.cbui.social.OptiFineCapes.textureFor(player);
    if (texture == null) return false;
    if (CapeFlow.draw(player, partialTicks, model, texture, false)) return true;
    if (cape == null) {
      cape = new ModelRenderer(BASE, 0, 0);
      cape.setTextureSize(22, 17);
      cape.addBox(-5.0F, 0.0F, -1.0F, 10, 16, 1);
    }
    GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    mc.getTextureManager().bindTexture(texture);
    GlStateManager.pushMatrix();
    dev.cbui.feature.emotes.Emotes.attach(player);
    double d0 = player.prevChasingPosX + (player.chasingPosX - player.prevChasingPosX) * (double) partialTicks
        - (player.prevPosX + (player.posX - player.prevPosX) * (double) partialTicks);
    double d1 = player.prevChasingPosY + (player.chasingPosY - player.prevChasingPosY) * (double) partialTicks
        - (player.prevPosY + (player.posY - player.prevPosY) * (double) partialTicks);
    double d2 = player.prevChasingPosZ + (player.chasingPosZ - player.prevChasingPosZ) * (double) partialTicks
        - (player.prevPosZ + (player.posZ - player.prevPosZ) * (double) partialTicks);
    float f = player.prevRenderYawOffset + (player.renderYawOffset - player.prevRenderYawOffset) * partialTicks;
    double d3 = (double) MathHelper.sin(f * (float) Math.PI / 180.0F);
    double d4 = (double) (-MathHelper.cos(f * (float) Math.PI / 180.0F));
    float f1 = (float) d1 * 10.0F;
    f1 = MathHelper.clamp_float(f1, -6.0F, 32.0F);
    float f2 = (float) (d0 * d3 + d2 * d4) * 100.0F;
    float f3 = (float) (d0 * d4 - d2 * d3) * 100.0F;
    if (f2 < 0.0F) f2 = 0.0F;
    if (still) f1 = f2 = f3 = 0.0F;
    float f4 = still ? 0.0F : player.prevCameraYaw + (player.cameraYaw - player.prevCameraYaw) * partialTicks;
    f1 += MathHelper.sin((player.prevDistanceWalkedModified + (player.distanceWalkedModified - player.prevDistanceWalkedModified) * partialTicks) * 6.0F) * 32.0F * f4;
    if (player.isSneaking()) f1 += 25.0F;
    place(6.0F + f2 / 2.0F + f1, f3 / 2.0F, 180.0F - f3 / 2.0F);
    if (Capes.useModel) {
      cape.render(0.0625F);
    } else {
      drawList();
    }
    GlStateManager.popMatrix();
    return true;
  }
}
