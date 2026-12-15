package dev.cbui.mixin;

import dev.cbui.gui.TooltipScroll;
import java.util.List;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Scrolling tooltips, see {@link TooltipScroll}. */
@Mixin(GuiScreen.class)
public abstract class TooltipScrollMixin {
  @Unique private boolean cbui$moved;

  @Inject(method = "drawHoveringText(Ljava/util/List;II)V", at = @At("HEAD"), require = 0)
  private void cbui$tooltipStart(List<String> lines, int x, int y, CallbackInfo ci) {
    GuiScreen self = (GuiScreen) (Object) this;
    int[] off = TooltipScroll.begin(lines, x, y, self.width, self.height);
    cbui$moved = off[0] != 0 || off[1] != 0;
    if (cbui$moved) {
      GlStateManager.pushMatrix();
      GlStateManager.translate(off[0], off[1], 0);
    }
  }

  @Inject(method = "drawHoveringText(Ljava/util/List;II)V", at = @At("RETURN"), require = 0)
  private void cbui$tooltipEnd(List<String> lines, int x, int y, CallbackInfo ci) {
    if (cbui$moved) {
      cbui$moved = false;
      GlStateManager.popMatrix();
    }
  }

  @Redirect(method = "handleInput", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiScreen;handleMouseInput()V"), require = 0)
  private void cbui$tooltipWheel(GuiScreen self) throws java.io.IOException {
    if (!TooltipScroll.wheel()) self.handleMouseInput();
  }
}
