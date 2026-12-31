package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.render.WorldSaving;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.world.storage.ISaveFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leaving a singleplayer world keeps every chunk, also when the next world opens or the game quits right after. */
@Mixin(Minecraft.class)
public abstract class WorldSavingMinecraftMixin {
  /** The server closes the files itself when it is done, so leaving does not have to wait. */
  @WrapWithCondition(method = "loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;Ljava/lang/String;)V",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/world/storage/ISaveFormat;flushCache()V"), require = 0)
  private boolean cbui$leaveFilesOpen(ISaveFormat saves) {
    return !WorldSaving.active();
  }

  @Inject(method = "launchIntegratedServer", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/Minecraft;loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;)V", shift = At.Shift.AFTER), require = 0)
  private void cbui$beforeNextWorld(CallbackInfo ci) {
    WorldSaving.await();
  }

  /**
   * Quitting inside a world: loadWorld tells the server to stop and is then left by an error of the loading screen (the
   * game swallows it), and the process ended before the server had saved anything since the last autosave.
   */
  @WrapOperation(method = "shutdownMinecraftApplet", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/Minecraft;loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;)V"), require = 0)
  private void cbui$beforeExit(Minecraft mc, WorldClient none, Operation<Void> leave) {
    try {
      leave.call(mc, none);
    } finally {
      WorldSaving.await();
    }
  }

  /**
   * Leaving the world can still draw or free something after the last picture was shown. The Vulkan renderer then has a
   * frame that is begun and never sent, and waited for it when the window closed (30 seconds, seen when quitting inside a
   * replay). Showing one more picture sends it.
   */
  @Inject(method = "shutdownMinecraftApplet", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;destroy()V", remap = false), require = 0)
  private void cbui$lastPicture(CallbackInfo ci) {
    try {
      org.lwjgl.opengl.Display.update();
    } catch (Throwable closing) {
      // the window goes away either way
    }
  }
}
