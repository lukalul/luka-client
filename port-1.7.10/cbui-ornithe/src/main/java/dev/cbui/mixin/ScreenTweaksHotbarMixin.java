package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.feature.pings.TeamBar;
import dev.cbui.feature.screentweaks.ScreenSizes;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Screen Tweaks sizes: 1.7.10 draws most of the bottom HUD inline in renderGameOverlay, so each of its draw calls runs
 * under a matrix scaled about the bottom centre. The calls are picked by the profiler sections around them: the hotbar
 * frame and selection (22 high, before "bossHealth"; the 16x16 crosshair in the same stretch is left alone), the icon
 * rows (renderIcons), the hotbar items (renderInventorySlot), the jump and XP bars ("jumpBar" to "expLevel"), the level
 * number ("expLevel" to "toolHighlight") and the held item name ("toolHighlight" to the demo check).
 */
@Mixin(GuiIngame.class)
public abstract class ScreenTweaksHotbarMixin {
  private static final String START = "Lnet/minecraft/profiler/Profiler;startSection(Ljava/lang/String;)V";
  private static final String RECT = "Lnet/minecraft/client/gui/GuiIngame;drawTexturedModalRect(IIIIII)V";
  private static final int HOTBAR_HEIGHT = 22;

  @WrapOperation(method = "renderGameOverlay(FZII)V", require = 0,
      at = @At(value = "INVOKE", target = RECT),
      slice = @Slice(to = @At(value = "INVOKE_STRING", target = START, args = "ldc=bossHealth")))
  private void cbui$hotbarFrame(GuiIngame self, int x, int y, int u, int v, int width, int height, Operation<Void> original) {
    boolean sized = height == HOTBAR_HEIGHT && ScreenSizes.beginHud();
    try {
      original.call(self, x, y, u, v, width, height);
    } finally {
      if (sized) ScreenSizes.endHud();
    }
  }

  @WrapOperation(method = "renderGameOverlay(FZII)V", require = 0,
      at = @At(value = "INVOKE", target = RECT),
      slice = @Slice(from = @At(value = "INVOKE_STRING", target = START, args = "ldc=jumpBar"),
          to = @At(value = "INVOKE_STRING", target = START, args = "ldc=expLevel")))
  private void cbui$bar(GuiIngame self, int x, int y, int u, int v, int width, int height, Operation<Void> original) {
    boolean sized = ScreenSizes.beginHud();
    try {
      original.call(self, x, y, u, v, width, height);
    } finally {
      if (sized) ScreenSizes.endHud();
    }
  }

  /** Teammates go over the XP bar and under the level number. */
  @Inject(method = "renderGameOverlay(FZII)V", require = 0, at = @At(value = "INVOKE_STRING", target = START, args = "ldc=expLevel"))
  private void cbui$teammates(float partialTicks, boolean hasScreen, int mouseX, int mouseY, CallbackInfo ci) {
    TeamBar.overBar();
  }

  @WrapOperation(method = "renderGameOverlay(FZII)V", require = 0,
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderIcons(II)V"))
  private void cbui$icons(GuiIngame self, int width, int height, Operation<Void> original) {
    boolean sized = ScreenSizes.beginHud();
    try {
      original.call(self, width, height);
    } finally {
      if (sized) ScreenSizes.endHud();
    }
  }

  @WrapOperation(method = "renderGameOverlay(FZII)V", require = 0,
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;renderInventorySlot(IIIF)V"))
  private void cbui$slot(GuiIngame self, int slot, int x, int y, float partialTicks, Operation<Void> original) {
    boolean sized = ScreenSizes.beginHud();
    try {
      original.call(self, slot, x, y, partialTicks);
    } finally {
      if (sized) ScreenSizes.endHud();
    }
  }

  @WrapOperation(method = "renderGameOverlay(FZII)V", require = 0,
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/FontRenderer;drawString(Ljava/lang/String;III)I"),
      slice = @Slice(from = @At(value = "INVOKE_STRING", target = START, args = "ldc=expLevel"),
          to = @At(value = "INVOKE_STRING", target = START, args = "ldc=toolHighlight")))
  private int cbui$level(FontRenderer font, String text, int x, int y, int colour, Operation<Integer> original) {
    boolean sized = ScreenSizes.beginHud();
    try {
      return original.call(font, text, x, y, colour);
    } finally {
      if (sized) ScreenSizes.endHud();
    }
  }

  @WrapOperation(method = "renderGameOverlay(FZII)V", require = 0,
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/FontRenderer;drawStringWithShadow(Ljava/lang/String;III)I"),
      slice = @Slice(from = @At(value = "INVOKE_STRING", target = START, args = "ldc=toolHighlight"),
          to = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;isDemo()Z")))
  private int cbui$heldName(FontRenderer font, String text, int x, int y, int colour, Operation<Integer> original) {
    boolean sized = ScreenSizes.beginHud();
    try {
      return original.call(font, text, x, y, colour);
    } finally {
      if (sized) ScreenSizes.endHud();
    }
  }
}
