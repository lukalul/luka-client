package dev.cbui.mixin;

import dev.cbui.feature.screentweaks.SmoothText;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While text of a resized container or bottom HUD draws, font sheets are bound in their smooth form ({@link SmoothText}). */
@Mixin(TextureManager.class)
public abstract class SmoothTextTextureMixin {
  @Inject(method = "bindTexture(Lnet/minecraft/util/ResourceLocation;)V", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$smoothSheet(ResourceLocation sheet, CallbackInfo ci) {
    if (SmoothText.drawing() && SmoothText.bind(sheet)) ci.cancel();
  }
}
