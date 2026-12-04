package dev.labyvc.mixin;

import dev.labyvc.LabyVcMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "runTick", at = @At("RETURN"), require = 0)
    private void labyvc$tick(CallbackInfo ci) {
        LabyVcMod.onClientTick();
    }

    @Inject(method = "loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;Ljava/lang/String;)V", at = @At("HEAD"), require = 0)
    private void labyvc$worldChange(WorldClient world, String loadingMessage, CallbackInfo ci) {
        LabyVcMod.onWorldChange();
    }
}
