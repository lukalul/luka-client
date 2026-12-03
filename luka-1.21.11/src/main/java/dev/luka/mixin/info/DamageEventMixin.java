package dev.luka.mixin.info;

import dev.luka.module.info.InfoHooks;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The server's damage events (who got hurt and by whom). TAIL: the handler first hops to the main thread (the network
 * thread call throws out before the end), so this only runs on the main thread, once, when the entity is known.
 */
@Mixin(ClientPacketListener.class)
public abstract class DamageEventMixin {
    @Inject(method = "handleDamageEvent", at = @At("TAIL"), require = 0)
    private void luka$damage(ClientboundDamageEventPacket packet, CallbackInfo ci) {
        InfoHooks.damage(packet.entityId(), packet.sourceCauseId(), packet.sourceDirectId());
    }
}
