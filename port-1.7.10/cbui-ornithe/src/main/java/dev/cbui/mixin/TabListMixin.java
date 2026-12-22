package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.feature.tablist.TabListModule;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;

/**
 * Tab List options. 1.7.10 draws the tab list at the end of the in-game overlay; each hook only hands a value to
 * {@link TabListModule}, which leaves every box that is not the list's own unchanged.
 */
@Mixin(GuiIngame.class)
public abstract class TabListMixin {
  @ModifyArg(
      method = "renderGameOverlay",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;drawRect(IIIII)V"),
      index = 4,
      require = 0)
  private int cbui$box(int left, int top, int right, int bottom, int color) {
    dev.cbui.hud.TabCache.mark(left, top, right, bottom);
    TabListModule.rowBox(right, color);
    return TabListModule.box(color);
  }

  /** The list's fixed width, 300, shared by its columns. */
  @org.spongepowered.asm.mixin.injection.ModifyConstant(method = "renderGameOverlay",
      constant = @org.spongepowered.asm.mixin.injection.Constant(intValue = 300), require = 0)
  private int cbui$width(int width) {
    return TabListModule.width(width);
  }

  /** The player-list key check: steered by the cached picture (TabCache), which draws the list at the HUD refresh rate. */
  @org.spongepowered.asm.mixin.injection.Redirect(
      method = "renderGameOverlay",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/settings/KeyBinding;getIsKeyPressed()Z"),
      require = 0)
  private boolean cbui$listKey(net.minecraft.client.settings.KeyBinding key) {
    return dev.cbui.hud.TabCache.steer(key.getIsKeyPressed());
  }

  /** Right after the list's block (the 5th glColor4f is the first call after it), before luka's HUD, like vanilla's order. */
  @org.spongepowered.asm.mixin.injection.Inject(method = "renderGameOverlay",
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glColor4f(FFFF)V", ordinal = 4), require = 0)
  private void cbui$listPasteInPlace(float partialTicks, boolean screen, int mouseX, int mouseY,
      org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
    dev.cbui.hud.TabCache.tail();
  }

  /** Fallback if the call above moved: does nothing once the list was pasted. */
  @org.spongepowered.asm.mixin.injection.Inject(method = "renderGameOverlay", at = @At("TAIL"), require = 0)
  private void cbui$listPaste(float partialTicks, boolean screen, int mouseX, int mouseY,
      org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
    dev.cbui.hud.TabCache.tail();
  }

  /** The only icon drawn after the list reads a player's ping is that player's ping bars. */
  @ModifyArg(
      method = "renderGameOverlay",
      slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/GuiPlayerInfo;responseTime:I")),
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiIngame;drawTexturedModalRect(IIIIII)V"),
      index = 4,
      require = 0)
  private int cbui$ping(int x, int y, int u, int v, int width, int height) {
    return TabListModule.ping(x, y, width);
  }

  /** Names and scores (the only text after the "playerList" profiler section starts): no drop shadow when Text shadow is off. */
  @WrapOperation(
      method = "renderGameOverlay",
      slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=playerList")),
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/FontRenderer;drawStringWithShadow(Ljava/lang/String;III)I"),
      require = 0)
  private int cbui$shadow(FontRenderer font, String text, int x, int y, int color, Operation<Integer> original) {
    int start = TabListModule.beginName(font, text, x, y);
    int end = TabListModule.shadow() ? original.call(font, text, start, y, color) : font.drawString(text, start, y, color, false);
    TabListModule.endName();
    return end;
  }
}
