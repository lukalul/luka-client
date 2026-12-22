package dev.cbui.mixin;

import dev.cbui.render.WorldSaving;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells {@link WorldSaving} which thread runs the singleplayer server. */
@Mixin(MinecraftServer.class)
public abstract class WorldSavingServerMixin {
  @Inject(method = "run()V", at = @At("HEAD"), remap = false, require = 0)
  private void cbui$started(CallbackInfo ci) {
    WorldSaving.started((MinecraftServer) (Object) this);
  }
}
