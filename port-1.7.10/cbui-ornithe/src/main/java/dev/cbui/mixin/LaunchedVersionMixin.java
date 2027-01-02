package dev.cbui.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The launcher starts the game under its own profile name. Programs that attach to the game (stats overlays) read that
 * name to learn the Minecraft version and give up when it is not one, so the game carries its real version here.
 */
@Mixin(Minecraft.class)
public abstract class LaunchedVersionMixin {
  @Shadow @Final @Mutable private String launchedVersion;

  @Inject(method = "<init>", at = @At("RETURN"), require = 0)
  private void cbui$realVersion(CallbackInfo callback) {
    if ("luka".equals(launchedVersion)) launchedVersion = "1.7.10";
  }
}
