package dev.luka.mixin.combat;

import dev.luka.module.combat.DamageTintModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** DamageTint: which hits were critical or blocked (only reached on the main thread; the network-thread pass throws first). */
@Mixin(ClientPacketListener.class)
public abstract class DamageTintPacketMixin {
    @Inject(method = "handleDamageEvent", at = @At("RETURN"), require = 0)
    private void luka$damage(ClientboundDamageEventPacket packet, CallbackInfo ci) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.isSameThread()) DamageTintModule.damaged(mc.level.getEntity(packet.entityId()));
        } catch (Throwable t) {
            dev.luka.Luka.report("damage tint damage", t);
        }
    }

    @Inject(method = "handleAnimate", at = @At("RETURN"), require = 0)
    private void luka$animate(ClientboundAnimatePacket packet, CallbackInfo ci) {
        try {
            if (packet.getAction() != ClientboundAnimatePacket.CRITICAL_HIT) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.isSameThread()) DamageTintModule.critical(mc.level.getEntity(packet.getId()));
        } catch (Throwable t) {
            dev.luka.Luka.report("damage tint crit", t);
        }
    }
}
