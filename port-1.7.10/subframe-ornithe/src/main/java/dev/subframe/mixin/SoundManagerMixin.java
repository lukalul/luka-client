package dev.subframe.mixin;

import dev.subframe.SubFrameMod;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every sound the game starts, for the sound track of a replay render (SoundTrack). */
@Mixin(SoundManager.class)
abstract class SoundManagerMixin {
    @Inject(method = "playSound", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$sound(ISound sound, CallbackInfo ci) {
        if (SubFrameMod.soundsHeld()) {
            ci.cancel();
            return;
        }
        SubFrameMod.onSoundStarted(sound);
    }
}
