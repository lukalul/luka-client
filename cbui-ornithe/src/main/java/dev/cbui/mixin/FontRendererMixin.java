package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.config.GlobalOptions;
import java.awt.image.BufferedImage;
import net.minecraft.client.gui.FontRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The vanilla font: one switch for its drop shadow, and letter widths that go by what can be seen. */
@Mixin(FontRenderer.class)
public abstract class FontRendererMixin {
  @ModifyVariable(method = "drawString(Ljava/lang/String;FFIZ)I", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
  private boolean cbui$noShadow(boolean dropShadow) {
    return dropShadow && GlobalOptions.textShadow;
  }

  /**
   * The game measures a letter up to its last pixel that is not fully transparent. Some packs leave a haze nobody can see
   * (alpha 3 of 255) over the whole sheet, and every letter came out eight pixels wide. Only the measured copy changes.
   */
  @WrapOperation(method = "readFontTexture", at = @At(value = "INVOKE", target = "Ljava/awt/image/BufferedImage;getRGB(IIII[III)[I", remap = false), require = 0)
  private int[] cbui$onlyVisible(BufferedImage image, int x, int y, int w, int h, int[] pixels, int offset, int scan, Operation<int[]> original) {
    int[] seen = original.call(image, x, y, w, h, pixels, offset, scan);
    for (int i = 0; i < seen.length; i++) if (seen[i] >>> 24 <= 16) seen[i] = 0;
    return seen;
  }
}
