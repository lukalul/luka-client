package dev.cbui.mixin;

import dev.cbui.config.GlobalOptions;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.EntityRenderer;
import dev.luka.compat.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.potion.Potion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Clears or moves distance fog (Fog start / Fog end rows), clears the fog inside water and lava, and applies Fog Control's
 * density sliders on top. Blindness is a game mechanic, so its fog is left alone. The 999 pass (black fog) is not distance fog.
 */
@Mixin(EntityRenderer.class)
public abstract class AnimationsFogMixin {
  @Shadow private float farPlaneDistance;

  @Inject(method = "setupFog", at = @At("RETURN"), require = 0)
  private void cbui$clearFog(int startCoords, float partialTicks, CallbackInfo callback) {
    boolean terrain = GlobalOptions.animationEnabled("terrain_fog"), liquid = GlobalOptions.animationEnabled("fluid_fog");
    dev.cbui.config.AnimationOptions.distanceFogCleared = false;
    boolean adjusted = GlobalOptions.fogStart != 75 || GlobalOptions.fogEnd != 100;
    // Fog Control: distance fog start/end times this factor, water fog density times that one (1 = untouched)
    float distanceFactor = dev.cbui.feature.fogcontrol.FogControlModule.distanceFactor();
    float waterFactor = dev.cbui.feature.fogcontrol.FogControlModule.waterFactor();
    // Fog Control's Custom fog distance (blocks, 0 = off): replaces the distance fog of both renderers
    float custom = dev.cbui.feature.fogcontrol.FogControlModule.customDistance();
    if (terrain && liquid && !adjusted && distanceFactor == 1F && waterFactor == 1F && custom == 0F) return;
    Minecraft mc = Minecraft.getMinecraft();
    EntityLivingBase viewer = mc.renderViewEntity;
    if (viewer == null || mc.theWorld == null) return;
    if (viewer.isPotionActive(Potion.blindness)) return;
    Block block = dev.cbui.feature.viewoverlays.ViewOverlaysModule.fogBlock(ActiveRenderInfo.getBlockAtEntityViewpoint(mc.theWorld, viewer, partialTicks));
    Material material = block.getMaterial();
    boolean netherFog = mc.theWorld.provider.doesXZShowFog((int) viewer.posX, (int) viewer.posZ);
    if (material == Material.water || material == Material.lava) {
      if (!liquid) GlStateManager.setFogDensity(0.0F);
      else if (material == Material.water && waterFactor != 1F)
        GlStateManager.setFogDensity(dev.cbui.feature.fogcontrol.FogControlModule.vanillaWaterDensity(viewer) * waterFactor);
    } else if (!terrain && startCoords != -1 && custom == 0F) {
      dev.cbui.config.AnimationOptions.distanceFogCleared = true;
      GlStateManager.setFogStart(100000.0F);
      GlStateManager.setFogEnd(100001.0F);
    } else if (startCoords >= 0 && startCoords != 999 && ((adjusted && !netherFog) || distanceFactor != 1F || custom > 0F)) {
      float far = cbui$fogDistance(mc, viewer, partialTicks);
      float start, end;
      if (custom > 0F) { // thickest at the chosen distance (closer when void fog pulls it in), starting at three quarters
        end = far < farPlaneDistance ? Math.min(custom, far) : custom;
        start = end * 0.75F;
        distanceFactor = 1F;
      } else if (netherFog) { // the game's own close fog (Fog start / Fog end leave it alone)
        start = far * 0.05F;
        end = Math.min(far, 192.0F) * 0.5F;
      } else if (adjusted) {
        start = far * GlobalOptions.fogStart / 100F;
        end = Math.max(start + 1F, far * GlobalOptions.fogEnd / 100F);
      } else {
        start = far * 0.75F;
        end = far;
      }
      GlStateManager.setFogStart(start * distanceFactor);
      GlStateManager.setFogEnd(end * distanceFactor);
    }
  }

  /** The distance the game fogs to: the far plane, pulled in by void fog when the player is deep down in survival. */
  private float cbui$fogDistance(Minecraft mc, EntityLivingBase viewer, float partialTicks) {
    float far = farPlaneDistance;
    boolean creative = viewer instanceof EntityPlayer && ((EntityPlayer) viewer).capabilities.isCreativeMode;
    if (creative || !mc.theWorld.provider.getWorldHasVoidParticles()) return far;
    double depth = ((viewer.getBrightnessForRender(partialTicks) & 0xF00000) >> 20) / 16.0
        + (viewer.lastTickPosY + (viewer.posY - viewer.lastTickPosY) * partialTicks + 4.0) / 32.0;
    if (depth >= 1.0) return far;
    if (depth < 0.0) depth = 0.0;
    return Math.min(far, Math.max(5.0F, 100.0F * (float) (depth * depth)));
  }
}
