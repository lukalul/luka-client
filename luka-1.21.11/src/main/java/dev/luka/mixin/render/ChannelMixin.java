package dev.luka.mixin.render;

import com.mojang.blaze3d.audio.Channel;
import dev.luka.module.render.SoundTweaks;
import org.lwjgl.openal.AL10;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * SoundTweaks "Allow above 100 %": OpenAL holds a source's gain to its maximum gain (1 by default), so a volume above 1 also
 * raises that source's ceiling (up to SoundTweaks.CEILING). Volumes only go above 1 when that switch is on.
 */
@Mixin(Channel.class)
public abstract class ChannelMixin {
    @Shadow
    @Final
    private int source;

    @Inject(method = "setVolume", at = @At("HEAD"), require = 0)
    private void luka$ceiling(float volume, CallbackInfo ci) {
        if (volume > 1f) {
            try {
                AL10.alSourcef(source, AL10.AL_MAX_GAIN, Math.min(SoundTweaks.CEILING, volume));
            } catch (Throwable t) {
                dev.luka.Luka.report("SoundTweaks loud sound", t);
            }
        }
    }
}
