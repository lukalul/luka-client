package dev.cbui.mixin;

import dev.cbui.hud.module.MouseMovementModule;
import net.minecraft.util.MouseHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Mouse Movement: the mouse counts the game reads each frame while playing (one call per frame, in game only). */
@Mixin(MouseHelper.class)
public abstract class MouseMovementMouseHelperMixin {
  @Shadow public int deltaX;
  @Shadow public int deltaY;

  @Inject(method = "mouseXYChange", at = @At("TAIL"), require = 0)
  private void cbui$mouseMoved(CallbackInfo ci) {
    // through InputTrack: recorded for replays, and kept away from the HUD while a replay plays
    dev.cbui.input.InputTrack.mouse(deltaX, deltaY);
  }
}
