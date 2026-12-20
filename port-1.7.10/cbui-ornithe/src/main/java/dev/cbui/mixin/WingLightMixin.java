package dev.cbui.mixin;

import dev.cbui.cosmetics.WingLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(net.minecraft.client.renderer.OpenGlHelper.class)
public abstract class WingLightMixin {
  @ModifyVariable(method = "setLightmapTextureCoords(IFF)V", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
  private static float cbui$lightX(float x) {
    WingLayer.lightX = x;
    return x;
  }

  @ModifyVariable(method = "setLightmapTextureCoords(IFF)V", at = @At("HEAD"), argsOnly = true, ordinal = 1, require = 0)
  private static float cbui$lightY(float y) {
    WingLayer.lightY = y;
    return y;
  }
}
