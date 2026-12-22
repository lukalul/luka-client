package dev.cbui.mixin;

import dev.cbui.render.WorldSaving;
import net.minecraft.world.chunk.storage.AnvilSaveConverter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Deleting and renaming a world close its files first: a server that is still saving finishes before that. */
@Mixin(AnvilSaveConverter.class)
public abstract class WorldSavingFilesMixin {
  @Inject(method = "flushCache()V", at = @At("HEAD"), require = 0)
  private void cbui$finishSaving(CallbackInfo ci) {
    WorldSaving.await();
  }
}
