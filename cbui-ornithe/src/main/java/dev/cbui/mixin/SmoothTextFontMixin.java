package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.cbui.feature.screentweaks.SmoothText;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.resources.IResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Text in a resized container or bottom HUD ({@link SmoothText}): blending around it, and new sheets after a pack change. */
@Mixin(FontRenderer.class)
public abstract class SmoothTextFontMixin {
  @WrapMethod(method = "drawString(Ljava/lang/String;FFIZ)I", require = 0)
  private int cbui$smooth(String text, float x, float y, int color, boolean shadow, Operation<Integer> original) {
    if (!SmoothText.on()) return original.call(text, x, y, color, shadow);
    boolean blend = SmoothText.beginText();
    try {
      return original.call(text, x, y, color, shadow);
    } finally {
      SmoothText.endText(blend);
    }
  }

  @Inject(method = "onResourceManagerReload", at = @At("HEAD"), require = 0)
  private void cbui$forgetSheets(IResourceManager manager, CallbackInfo ci) {
    SmoothText.clear();
  }
}
