package dev.cbui.mixin;

import dev.cbui.config.GlobalOptions;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.potion.Potion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Clears distance fog and the fog inside water and lava, moves distance fog (Fog start / Fog end rows) and applies Fog Control's
 * density sliders on top. Blindness is a game mechanic, so its fog is left alone.
 */
@Mixin(EntityRenderer.class)
public abstract class AnimationsFogMixin {
  @Shadow private float farPlaneDistance;

  @Inject(method = "setupFog", at = @At("RETURN"), require = 0)
  private void cbui$clearFog(int startCoords, float partialTicks, CallbackInfo callback) {
    boolean terrain = GlobalOptions.animationEnabled("terrain_fog"), liquid = GlobalOptions.animationEnabled("fluid_fog");
    boolean adjusted = GlobalOptions.fogStart != 75 || GlobalOptions.fogEnd != 100;
    // Fog Control: distance fog start/end times this factor, water fog density times that one (1 = untouched)
    float distanceFactor = dev.cbui.feature.fogcontrol.FogControlModule.distanceFactor();
    float waterFactor = dev.cbui.feature.fogcontrol.FogControlModule.waterFactor();
    // Fog Control's Custom fog distance (blocks, 0 = off): replaces the distance fog of both renderers
    float custom = dev.cbui.feature.fogcontrol.FogControlModule.customDistance();
    dev.cbui.config.AnimationOptions.distanceFogCleared = false;
    dev.cbui.config.AnimationOptions.fogAdjusted = false;
    if (terrain && liquid && !adjusted && distanceFactor == 1F && waterFactor == 1F && custom == 0F) return;
    Minecraft mc = Minecraft.getMinecraft();
    Entity viewer = mc.getRenderViewEntity();
    if (viewer == null || mc.theWorld == null) return;
    if (viewer instanceof EntityLivingBase && ((EntityLivingBase) viewer).isPotionActive(Potion.blindness)) return;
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
    } else if (startCoords != -1 && ((adjusted && !netherFog) || distanceFactor != 1F || custom > 0F)) {
      float start, end;
      if (custom > 0F) { // thickest at the chosen distance, starting at three quarters of it (the game's own shape)
        start = custom * 0.75F;
        end = custom;
      } else if (netherFog) { // the game's own close fog (Fog start / Fog end leave it alone)
        start = farPlaneDistance * 0.05F;
        end = Math.min(farPlaneDistance, 192.0F) * 0.5F;
      } else if (adjusted) {
        start = farPlaneDistance * GlobalOptions.fogStart / 100F;
        end = Math.max(start + 1F, farPlaneDistance * GlobalOptions.fogEnd / 100F);
      } else {
        start = farPlaneDistance * 0.75F;
        end = farPlaneDistance;
      }
      if (custom == 0F) {
        start *= distanceFactor;
        end *= distanceFactor;
      }
      GlStateManager.setFogStart(start);
      GlStateManager.setFogEnd(end);
      dev.cbui.config.AnimationOptions.fogStartNow = start;
      dev.cbui.config.AnimationOptions.fogEndNow = end;
      dev.cbui.config.AnimationOptions.fogAdjusted = true;
    }
  }
}
