package dev.cbui.mixin;

import dev.cbui.gui.onyx.GameSkin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks when a screen is being drawn, for its font ({@link GameSkin#fontFor}). */
@Mixin(EntityRenderer.class)
public abstract class SkinRendererMixin {
  @Inject(method = "updateCameraAndRender", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiScreen;drawScreen(IIF)V"), require = 0)
  private void cbui$screenBegins(CallbackInfo ci) {
    GameSkin.fontFor(Minecraft.getMinecraft().currentScreen);
  }

  @Inject(method = "updateCameraAndRender", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiScreen;drawScreen(IIF)V", shift = At.Shift.AFTER), require = 0)
  private void cbui$screenEnds(CallbackInfo ci) {
    GameSkin.font = false;
  }
}
