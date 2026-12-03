package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.feature.fogcontrol.FogControlModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fog Control's distance fog colour: put in place where updateFogColor hands the colour to the screen clear, so the clear
 * colour, the GL fog colour that setupFog later sets from these fields, and the Vulkan renderer (which reads that fog colour)
 * all agree.
 */
@Mixin(EntityRenderer.class)
public abstract class FogControlColourMixin {
  @Shadow private float fogColorRed;
  @Shadow private float fogColorGreen;
  @Shadow private float fogColorBlue;
  @Shadow private boolean cloudFog;

  @Unique private float cbui$fogPartialTicks;

  @Inject(method = "updateFogColor", at = @At("HEAD"), require = 0)
  private void cbui$fogTicks(float partialTicks, CallbackInfo callback) {
    cbui$fogPartialTicks = partialTicks;
  }

  @WrapOperation(method = "updateFogColor", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/GlStateManager;clearColor(FFFF)V"), require = 0)
  private void cbui$fogColour(float red, float green, float blue, float alpha, Operation<Void> original) {
    Minecraft mc = Minecraft.getMinecraft();
    float[] rgb = FogControlModule.fogColour(mc.theWorld, mc.getRenderViewEntity(), cbui$fogPartialTicks, cloudFog);
    if (rgb != null) {
      fogColorRed = red = rgb[0];
      fogColorGreen = green = rgb[1];
      fogColorBlue = blue = rgb[2];
    }
    original.call(red, green, blue, alpha);
  }
}
