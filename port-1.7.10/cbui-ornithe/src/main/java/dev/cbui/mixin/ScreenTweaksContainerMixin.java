package dev.cbui.mixin;

import dev.cbui.feature.screentweaks.ScreenTweaksModule;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Screen Tweaks on every container screen: click outside to close, and the texture opacity around the background layer
 * (the colour calls inside the layers are scaled by {@code ScreenTweaksLayersMixin}).
 */
@Mixin(GuiContainer.class)
public abstract class ScreenTweaksContainerMixin extends GuiScreen {
  @Shadow protected int xSize;
  @Shadow protected int ySize;
  @Shadow protected int guiLeft;
  @Shadow protected int guiTop;

  @Shadow private Slot getSlotAtPosition(int x, int y) { return null; }

  /**
   * A left click outside the container box, not on a slot or a button, with an empty cursor stack closes the screen the
   * way the inventory key does. With a stack on the cursor the vanilla click (dropping it) runs.
   */
  @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$clickOutToClose(int mouseX, int mouseY, int button, CallbackInfo ci) {
    if (button != 0 || !ScreenTweaksModule.clickOutToClose()) return;
    if (mc == null || mc.thePlayer == null || mc.thePlayer.inventory.getItemStack() != null) return;
    if (mouseX >= guiLeft && mouseY >= guiTop && mouseX < guiLeft + xSize && mouseY < guiTop + ySize) return;
    if (getSlotAtPosition(mouseX, mouseY) != null) return;
    for (int i = 0; i < buttonList.size(); i++) {
      if (((GuiButton) buttonList.get(i)).mousePressed(mc, mouseX, mouseY)) return;
    }
    ci.cancel();
    mc.thePlayer.closeScreen();
  }

  @Inject(method = "drawScreen", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/gui/inventory/GuiContainer;drawGuiContainerBackgroundLayer(FII)V"))
  private void cbui$textureBegin(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
    ScreenTweaksModule.beginTexture();
  }

  @Inject(method = "drawScreen", require = 0, at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/gui/inventory/GuiContainer;drawGuiContainerBackgroundLayer(FII)V", shift = At.Shift.AFTER))
  private void cbui$textureEnd(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
    ScreenTweaksModule.endTexture();
  }
}
