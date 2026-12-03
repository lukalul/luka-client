package dev.luka.mixin.render;

import dev.luka.module.render.ParticlesModule;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Particles: hits on you, for the "Always" stars when damaged. TAIL: the handler first hops to the main thread (the network
 * thread's call throws out before the end), so this runs once, on the main thread, before the server's crit burst arrives.
 */
@Mixin(ClientPacketListener.class)
public abstract class ParticlesDamageMixin {
    @Inject(method = "handleDamageEvent", at = @At("TAIL"), require = 0)
    private void luka$particlesHurt(ClientboundDamageEventPacket packet, CallbackInfo ci) {
        if (packet != null) ParticlesModule.onDamage(packet.entityId(), packet.sourceCauseId(), packet.sourceDirectId());
    }
}
