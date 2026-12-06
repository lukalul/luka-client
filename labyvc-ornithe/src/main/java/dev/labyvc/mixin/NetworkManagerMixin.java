package dev.labyvc.mixin;

import dev.labyvc.LabyVcMod;
import dev.labyvc.command.LabyVcCommand;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C01PacketChatMessage;
import net.minecraft.network.play.server.S01PacketJoinGame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NetworkManager.class)
public abstract class NetworkManagerMixin {
    @Inject(method = "channelInactive", at = @At("HEAD"), require = 0)
    private void labyvc$onDisconnect(ChannelHandlerContext context, CallbackInfo ci) {
        LabyVcMod.onDisconnect();
    }

    @Inject(method = "sendPacket(Lnet/minecraft/network/Packet;)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void labyvc$onOutgoingPacket(Packet<?> packet, CallbackInfo ci) {
        if (packet instanceof C01PacketChatMessage) {
            if (LabyVcCommand.handleOutgoingChat(((C01PacketChatMessage) packet).getMessage())) {
                ci.cancel();
            }
        }
    }

    @Inject(method = "channelRead0", at = @At("HEAD"), require = 0)
    private void labyvc$onPacketRead(ChannelHandlerContext context, Packet<?> packet, CallbackInfo ci) {
        if (packet instanceof S01PacketJoinGame) {
            LabyVcMod.onJoinGame();
        }
    }
}
