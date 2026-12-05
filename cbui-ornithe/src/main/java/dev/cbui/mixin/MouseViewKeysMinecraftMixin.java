package dev.cbui.mixin;

import dev.cbui.Cbui;
import dev.cbui.feature.lookaround.LookAroundModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mouse-bound view keys (BUG-7, 2026-12-05): vanilla checks the perspective and smooth camera keys only while it reads
 * keyboard events, so a press of a mouse button bound to them waited for the next keyboard key. At the end of each tick
 * this runs the press the way vanilla's keyboard code would. Keys bound to the keyboard are left to vanilla.
 */
@Mixin(Minecraft.class)
public abstract class MouseViewKeysMinecraftMixin {
  @Inject(method = "runTick", at = @At("RETURN"), require = 0)
  private void cbui$mouseViewKeys(CallbackInfo ci) {
    try {
      Minecraft mc = (Minecraft) (Object) this;
      GameSettings settings = mc.gameSettings;
      if (settings == null) return;
      boolean playing = mc.currentScreen == null;
      KeyBinding view = settings.keyBindTogglePerspective;
      while (view != null && view.getKeyCode() < 0 && view.isPressed()) {
        if (!playing) continue;
        int write = settings.thirdPersonView + 1;
        LookAroundModule look = LookAroundModule.instance();
        if (look != null) write = look.viewKeyWrite(write);
        if (write >= 0) settings.thirdPersonView = write;
        if (settings.thirdPersonView > 2) settings.thirdPersonView = 0;
        if (settings.thirdPersonView == 0) mc.entityRenderer.loadEntityShader(mc.getRenderViewEntity());
        else if (settings.thirdPersonView == 1) mc.entityRenderer.loadEntityShader(null);
        mc.renderGlobal.setDisplayListEntitiesDirty();
      }
      KeyBinding smooth = settings.keyBindSmoothCamera;
      while (smooth != null && smooth.getKeyCode() < 0 && smooth.isPressed()) {
        if (playing) settings.smoothCamera = !settings.smoothCamera;
      }
    } catch (Throwable error) {
      Cbui.reportOnce("mouse view keys", error);
    }
  }
}
