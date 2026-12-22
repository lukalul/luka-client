package dev.subframe.mixin;

import dev.subframe.SubFrameMod;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The hit sound every few ticks while mining: client only, so it is recorded as a sound packet (2026-11-30). */
@Mixin(PlayerControllerMP.class)
abstract class PlayerControllerMPMixin {
    @Redirect(method = "onPlayerDamageBlock", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/audio/SoundHandler;playSound(Lnet/minecraft/client/audio/ISound;)V"), require = 0)
    private void subframe$digSound(SoundHandler handler, ISound sound) {
        handler.playSound(sound);
        if (sound != null) {
            SubFrameMod.onOwnSound(sound.getSoundLocation().toString(), sound.getXPosF(), sound.getYPosF(), sound.getZPosF(),
                sound.getVolume(), sound.getPitch());
        }
    }
}
