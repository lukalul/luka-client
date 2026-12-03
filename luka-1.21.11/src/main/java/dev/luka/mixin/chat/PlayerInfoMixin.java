package dev.luka.mixin.chat;

import dev.luka.module.chat.NickHiderModule;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Nick Hider: the default skin instead of a player's own (tab list faces and the player models both read it here). */
@Mixin(PlayerInfo.class)
public abstract class PlayerInfoMixin {
    @Shadow public abstract com.mojang.authlib.GameProfile getProfile();

    @Inject(method = "getSkin", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$skin(CallbackInfoReturnable<PlayerSkin> cir) {
        try {
            com.mojang.authlib.GameProfile profile = getProfile();
            if (profile != null && NickHiderModule.hideSkin(profile.id())) cir.setReturnValue(DefaultPlayerSkin.get(profile));
        } catch (Throwable ignored) {
            // keep the real skin
        }
    }
}
