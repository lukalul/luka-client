package dev.cbui.feature.hypixel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;

/** The see-through layer at the Bed Wars build limit (Build Height card), drawn around you while you are close to it. */
public final class HeightLayer {
  private static final int RADIUS = 6;
  private HeightLayer() {}

  /** Called after the world's entities are drawn. */
  public static void render(float partialTicks) {
    BuildHeightModule card = BuildHeightModule.active();
    if (card == null || !card.layerWanted()) return;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.thePlayer == null) return;
    RenderManager rm = mc.getRenderManager();
    double cx = rm.viewerPosX, cy = rm.viewerPosY, cz = rm.viewerPosZ;
    int bx = (int) Math.floor(mc.thePlayer.posX), bz = (int) Math.floor(mc.thePlayer.posZ);
    double y = card.limit() - cy + 0.002;
    double x0 = bx - RADIUS - cx, x1 = bx + RADIUS + 1 - cx, z0 = bz - RADIUS - cz, z1 = bz + RADIUS + 1 - cz;
    int colour = card.layerColour.get();
    float a = (colour >>> 24) / 255f, r = (colour >> 16 & 255) / 255f, g = (colour >> 8 & 255) / 255f, b = (colour & 255) / 255f;
    boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    GlStateManager.pushMatrix();
    mc.entityRenderer.disableLightmap();
    try {
      GlStateManager.disableLighting();
      GlStateManager.disableTexture2D();
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
      GlStateManager.disableCull();
      GlStateManager.depthMask(false);
      Tessellator t = Tessellator.getInstance();
      WorldRenderer wr = t.getWorldRenderer();
      GlStateManager.color(r, g, b, a);
      wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION);
      wr.pos(x0, y, z0).endVertex();
      wr.pos(x1, y, z0).endVertex();
      wr.pos(x1, y, z1).endVertex();
      wr.pos(x0, y, z1).endVertex();
      t.draw();
      GlStateManager.color(r, g, b, Math.min(1f, a * 2.5f));
      wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION);
      for (int i = 0; i <= RADIUS * 2 + 1; i++) {
        wr.pos(x0 + i, y, z0).endVertex();
        wr.pos(x0 + i, y, z1).endVertex();
        wr.pos(x0, y, z0 + i).endVertex();
        wr.pos(x1, y, z0 + i).endVertex();
      }
      t.draw();
    } finally {
      GlStateManager.depthMask(true);
      if (cull) GlStateManager.enableCull();
      GlStateManager.enableTexture2D();
      GlStateManager.color(1, 1, 1, 1);
      mc.entityRenderer.enableLightmap();
      GlStateManager.popMatrix();
    }
  }
}
