package dev.fastpacks.mixin;

import dev.fastpacks.LiveSwap;
import net.minecraft.client.audio.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The list of sounds can be read again without starting the whole sound engine anew. */
@Mixin(SoundManager.class)
public abstract class SoundManagerMixin {
    @Inject(method = "reloadSoundSystem", at = @At("HEAD"), cancellable = true, require = 0)
    private void fastpacks$keepRunning(CallbackInfo ci) {
        if (LiveSwap.onlySoundList) ci.cancel();
    }
}
