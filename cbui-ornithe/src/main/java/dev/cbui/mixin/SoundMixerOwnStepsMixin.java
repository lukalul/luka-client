package dev.cbui.mixin;

import dev.cbui.feature.soundmixer.SoundMixerModule;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * SoundTweaks, "Mute your own footsteps": the client plays the step sounds of every entity it moves, your own included,
 * from Entity.playStepSound; skipped only for you. The server never sends you your own steps, so this is all of them.
 */
@Mixin(Entity.class)
public abstract class SoundMixerOwnStepsMixin {
  @Inject(method = "playStepSound", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$muteOwnSteps(CallbackInfo info) {
    if ((Object) this == Minecraft.getMinecraft().thePlayer && SoundMixerModule.muteOwnSteps()) {
      SoundMixerModule.ownStepsMuted++;
      info.cancel();
    }
  }
}
