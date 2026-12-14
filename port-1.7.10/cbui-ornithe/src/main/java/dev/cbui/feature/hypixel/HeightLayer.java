package dev.cbui.feature.hypixel;

import net.minecraft.client.Minecraft;
import dev.luka.compat.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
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
    double cx = RenderManager.renderPosX, cy = RenderManager.renderPosY, cz = RenderManager.renderPosZ;
    int bx = (int) Math.floor(mc.thePlayer.posX), bz = (int) Math.floor(mc.thePlayer.posZ);
    double y = card.limit() - cy + 0.002;
    double x0 = bx - RADIUS - cx, x1 = bx + RADIUS + 1 - cx, z0 = bz - RADIUS - cz, z1 = bz + RADIUS + 1 - cz;
    int colour = card.layerColour.get();
    float a = (colour >>> 24) / 255f, r = (colour >> 16 & 255) / 255f, g = (colour >> 8 & 255) / 255f, b = (colour & 255) / 255f;
    boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    GlStateManager.pushMatrix();
    mc.entityRenderer.disableLightmap(0);
    try {
      GlStateManager.disableLighting();
      GlStateManager.disableTexture2D();
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
      GlStateManager.disableCull();
      GlStateManager.depthMask(false);
      Tessellator t = Tessellator.instance;
      GlStateManager.color(r, g, b, a);
      t.startDrawingQuads();
      t.addVertex(x0, y, z0);
      t.addVertex(x1, y, z0);
      t.addVertex(x1, y, z1);
      t.addVertex(x0, y, z1);
      t.draw();
      GlStateManager.color(r, g, b, Math.min(1f, a * 2.5f));
      t.startDrawing(GL11.GL_LINES);
      for (int i = 0; i <= RADIUS * 2 + 1; i++) {
        t.addVertex(x0 + i, y, z0);
        t.addVertex(x0 + i, y, z1);
        t.addVertex(x0, y, z0 + i);
        t.addVertex(x1, y, z0 + i);
      }
      t.draw();
    } finally {
      GlStateManager.depthMask(true);
      if (cull) GlStateManager.enableCull();
      GlStateManager.enableTexture2D();
      GlStateManager.color(1, 1, 1, 1);
      mc.entityRenderer.enableLightmap(0);
      GlStateManager.popMatrix();
    }
  }
}
