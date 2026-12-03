package dev.luka.mixin.render;

import dev.luka.module.render.SoundTweaks;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * SoundTweaks: every finished volume gets the sound's factor. play works out a starting sound's volume with
 * calculateVolume(float, SoundSource) (the sound being started is remembered at the head of play); ticking sounds and
 * category changes use calculateVolume(SoundInstance). A factor of 0 makes play skip the sound as silent.
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
    @Unique
    private SoundInstance luka$starting;

    @Shadow
    private float calculateVolume(float volume, SoundSource source) { return volume; }

    @Inject(method = "play", at = @At("HEAD"), require = 0)
    private void luka$remember(SoundInstance sound, CallbackInfoReturnable<?> cir) {
        luka$starting = sound;
    }

    @Redirect(method = "play", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"), require = 0)
    private float luka$startVolume(SoundEngine self, float volume, SoundSource source) {
        float vanilla = calculateVolume(volume, source);
        return SoundTweaks.adjust(vanilla, luka$starting);
    }

    @Inject(method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F", at = @At("RETURN"),
            cancellable = true, require = 0)
    private void luka$tickVolume(SoundInstance sound, CallbackInfoReturnable<Float> cir) {
        float vanilla = cir.getReturnValueF();
        float wanted = SoundTweaks.adjust(vanilla, sound);
        if (wanted != vanilla) cir.setReturnValue(wanted);
    }
}
