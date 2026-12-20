package dev.cbui.mixin;

import dev.cbui.feature.containers.ContainersModule;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Containers card: clicks in Bed Wars shop menus go out as middle clicks (ContainersModule.shopClick). */
@Mixin(GuiContainer.class)
public abstract class ContainersShopClickMixin {
  @Inject(method = "handleMouseClick", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$shopClick(Slot slot, int slotId, int button, int mode, CallbackInfo ci) {
    try {
      if (ContainersModule.shopClick((GuiContainer) (Object) this, slot, button, mode)) ci.cancel();
    } catch (Throwable ignored) {
      // a failed check leaves the game's own click
    }
  }
}
