package dev.cbui.mixin;

import dev.cbui.cosmetics.WingLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(net.minecraft.client.renderer.texture.TextureUtil.class)
public abstract class WingTextureMixin {
  @ModifyVariable(method = "bindTexture(I)V", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
  private static int cbui$binding(int id) {
    WingLayer.bound = id;
    return id;
  }
}
