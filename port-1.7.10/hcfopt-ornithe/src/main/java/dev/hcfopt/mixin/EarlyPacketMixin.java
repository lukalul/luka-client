package dev.hcfopt.mixin;

import net.minecraft.client.network.NetHandlerLoginClient;
import net.minecraft.network.INetHandler;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.login.server.S00PacketDisconnect;
import net.minecraft.network.login.server.S02PacketLoginSuccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * No "Internal Exception: ClassCastException" when joining a fast server. 1.7.10 handles keep-alives and kicks on the
 * network thread at once, but goes from the login handler to the game's handler only in the next client tick: one that
 * comes right behind the login ended the connection. Until the change it waits in the queue like every other packet.
 */
@Mixin(NetworkManager.class)
public abstract class EarlyPacketMixin {
  @Shadow private INetHandler packetListener;

  @Redirect(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/Packet;)V",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/network/Packet;hasPriority()Z"), require = 0)
  private boolean hcfopt$waitForGameHandler(Packet packet) {
    if (packetListener instanceof NetHandlerLoginClient
        && !(packet instanceof S02PacketLoginSuccess) && !(packet instanceof S00PacketDisconnect)) return false;
    return packet.hasPriority();
  }
}
