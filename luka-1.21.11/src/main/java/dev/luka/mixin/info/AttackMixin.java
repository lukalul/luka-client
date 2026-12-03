package dev.luka.mixin.info;

import dev.luka.module.info.InfoHooks;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Your melee attacks (Combo, Reach, Cooldowns' combat tag). */
@Mixin(MultiPlayerGameMode.class)
public abstract class AttackMixin {
    @Inject(method = "attack", at = @At("HEAD"), require = 0)
    private void luka$attack(Player player, Entity target, CallbackInfo ci) {
        InfoHooks.attack(player, target);
    }
}
