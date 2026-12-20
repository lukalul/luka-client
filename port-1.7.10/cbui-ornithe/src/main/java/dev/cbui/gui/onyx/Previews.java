package dev.cbui.gui.onyx;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import dev.luka.compat.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderManager;

/** The local player drawn in a menu (the inventory's way), standing still and turned by {@code spin}. */
final class Previews {
  private Previews() {}

  /** Feet at ({@code x}, {@code feet}) in GUI units, {@code size} GUI units a block. */
  static void player(Minecraft mc, float x, float feet, float size, float spin) {
    EntityPlayer ent = mc.thePlayer;
    GlStateManager.enableColorMaterial();
    GlStateManager.pushMatrix();
    GlStateManager.enableDepth();
    GlStateManager.translate(x, feet, 50.0F);
    GlStateManager.scale(-size, size, size);
    GlStateManager.rotate(180.0F, 0.0F, 0.0F, 1.0F);
    float bodyYaw = ent.renderYawOffset, yaw = ent.rotationYaw, pitch = ent.rotationPitch, prevHead = ent.prevRotationYawHead, head = ent.rotationYawHead;
    float prevBody = ent.prevRenderYawOffset, prevYaw = ent.prevRotationYaw, prevPitch = ent.prevRotationPitch;
    float swing = ent.limbSwingAmount, prevSwing = ent.prevLimbSwingAmount;
    GlStateManager.rotate(135.0F, 0.0F, 1.0F, 0.0F);
    RenderHelper.enableStandardItemLighting();
    GlStateManager.rotate(-135.0F, 0.0F, 1.0F, 0.0F);
    GlStateManager.rotate(-8.0F, 1.0F, 0.0F, 0.0F);
    ent.renderYawOffset = ent.prevRenderYawOffset = spin;
    ent.rotationYaw = ent.prevRotationYaw = spin;
    ent.rotationPitch = ent.prevRotationPitch = 0.0F;
    ent.rotationYawHead = ent.prevRotationYawHead = spin;
    ent.limbSwingAmount = ent.prevLimbSwingAmount = 0.0F; // legs still, as in a stand
    // the local player's position is at eye height on this version (the inventory picture lifts it the same way)
    float lift = ent.boundingBox == null ? 1.62F : (float) (ent.posY - ent.boundingBox.minY);
    GlStateManager.translate(0.0F, lift, 0.0F);
    RenderManager rm = RenderManager.instance;
    rm.playerViewY = 180.0F;
    dev.cbui.cosmetics.CapeLayer.still = true; // no sway from walking or turning in the world
    try {
      rm.renderEntityWithPosYaw(ent, 0.0D, 0.0D, 0.0D, 0.0F, 1.0F);
    } finally {
      dev.cbui.cosmetics.CapeLayer.still = false;
      ent.limbSwingAmount = swing;
      ent.prevLimbSwingAmount = prevSwing;
      ent.renderYawOffset = bodyYaw;
      ent.prevRenderYawOffset = prevBody;
      ent.rotationYaw = yaw;
      ent.prevRotationYaw = prevYaw;
      ent.rotationPitch = pitch;
      ent.prevRotationPitch = prevPitch;
      ent.prevRotationYawHead = prevHead;
      ent.rotationYawHead = head;
      GlStateManager.popMatrix();
      RenderHelper.disableStandardItemLighting();
      GlStateManager.disableRescaleNormal();
      GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
      GlStateManager.disableTexture2D();
      GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
      GlStateManager.disableDepth();
      GlStateManager.color(1, 1, 1, 1);
    }
  }
}
