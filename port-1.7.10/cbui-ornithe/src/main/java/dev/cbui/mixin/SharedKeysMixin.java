package dev.cbui.mixin;

import dev.cbui.input.Keys;
import java.util.List;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.IntHashMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One key can work for several controls: the game itself tells only the one that was listed last. */
@Mixin(KeyBinding.class)
public abstract class SharedKeysMixin implements Keys.Control {
  @Shadow @Final private static List keybindArray;
  @Shadow @Final private static IntHashMap hash;
  @Shadow private int keyCode;
  @Shadow private boolean pressed;
  @Shadow private int pressTime;

  @Override public int cbui$code() { return keyCode; }

  @Override public void cbui$press() { pressTime++; }

  @Override public void cbui$down(boolean down) { pressed = down; }

  @SuppressWarnings("unchecked")
  @Inject(method = "onTick", at = @At("HEAD"), require = 0)
  private static void cbui$press(int code, CallbackInfo ci) {
    try {
      Keys.settle(code, keybindArray);
      Keys.pressed(code, (KeyBinding) hash.lookup(code), keybindArray);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("shared keys", error);
    }
  }

  @SuppressWarnings("unchecked")
  @Inject(method = "setKeyBindState", at = @At("HEAD"), require = 0)
  private static void cbui$state(int code, boolean down, CallbackInfo ci) {
    try {
      if (down) Keys.settle(code, keybindArray);
      Keys.state(code, down, (KeyBinding) hash.lookup(code), keybindArray);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("shared keys", error);
    }
  }
}
