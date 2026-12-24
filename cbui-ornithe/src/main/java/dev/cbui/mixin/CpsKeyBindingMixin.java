package dev.cbui.mixin;

import net.minecraft.client.settings.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Right-click CPS: vanilla calls {@code KeyBinding.onTick} once for every key or mouse button press, so each press of the
 * use-item key is counted once, however fast (holding the button repeats the use but is not a new click).
 */
@Mixin(KeyBinding.class)
public abstract class CpsKeyBindingMixin {
  @Inject(method = "onTick", at = @At("HEAD"), require = 0)
  private static void cbui$countRightClick(int keyCode, CallbackInfo ci) {
    try {
      dev.cbui.hud.module.CpsModule.press(keyCode);
    } catch (Throwable ignored) {
      // a click count is never worth breaking key input
    }
    try {
      dev.cbui.feature.ToggleKey.press(dev.cbui.input.Keys.code(keyCode)); // the Chat / Scoreboard hide keys
    } catch (Throwable ignored) {
      // a hide key is never worth breaking key input
    }
    try {
      dev.cbui.gui.onyx.OnyxFriends.keyDown(keyCode); // Shift+Tab opens the friends panel
    } catch (Throwable ignored) {
      // the friends panel is never worth breaking key input
    }
  }
}
