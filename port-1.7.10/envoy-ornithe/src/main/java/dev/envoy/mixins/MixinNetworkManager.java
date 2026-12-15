package dev.envoy.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.envoy.Envoy;
import dev.envoy.net.ApolloNetwork;
import dev.envoy.net.ApolloProtocol;
import io.netty.channel.ChannelHandlerContext;
import io.netty.util.concurrent.GenericFutureListener;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S3FPacketCustomPayload;
import net.minecraft.network.play.client.C01PacketChatMessage;
import net.minecraft.network.play.client.C17PacketCustomPayload;
import dev.envoy.command.EnvoyCommand;
import dev.envoy.EnvoySettings;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Intercepts incoming packets at the Netty level to grab the Apollo traffic on the {@code lunar:apollo}
 * channel before the vanilla client handles it. In 1.7.10 custom payloads carry a plain byte array and
 * outgoing packets go through {@code scheduleOutboundPacket}.
 */
@Mixin(NetworkManager.class)
public class MixinNetworkManager {
    private static final Set<String> OBSERVED_CHANNELS =
        Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    @Inject(method = "channelInactive", at = @At("HEAD"), require = 0)
    private void envoy$clearConnection(ChannelHandlerContext context, CallbackInfo callback) {
        // a ping or other side connection closing must not wipe the server being played on
        try {
            if (ApolloNetwork.getInstance().isOtherConnection((NetworkManager) (Object) this)) return;
        } catch (Throwable failure) {
            Envoy.problem("connection end", failure);
        }
        SERVER_CHANNELS.clear();
        HELD_CHANNELS.clear();
        Envoy.onDisconnect();
        try {
            ApolloNetwork.getInstance().onClosed((NetworkManager) (Object) this);
        } catch (Throwable failure) {
            Envoy.problem("connection end", failure);
        }
    }

    @Inject(method = "scheduleOutboundPacket(Lnet/minecraft/network/Packet;[Lio/netty/util/concurrent/GenericFutureListener;)V",
        at = @At("HEAD"), cancellable = true, require = 0)
    private void envoy$filterOutgoingPacket(Packet packet, GenericFutureListener[] listeners, CallbackInfo callback) {
        try {
            if (isBlockedHandshake(packet) || executeLocalCommand(packet)) callback.cancel();
        } catch (Throwable failure) {
            Envoy.problem("client command", failure);
        }
    }

    private static boolean isBlockedHandshake(Packet packet) {
        if (!(packet instanceof C17PacketCustomPayload)) return false;
        String channel = ((C17PacketCustomPayload) packet).getChannel();
        if (EnvoySettings.blockFreelookHandshake && channel.startsWith("freelook:")) return true;
        return isUnaskedChannel(channel);
    }

    /**
     * Plugin channels the server has registered on this connection (its REGISTER messages), so luka only talks on a
     * namespaced channel the server listens on.
     */
    private static final Set<String> SERVER_CHANNELS = ConcurrentHashMap.newKeySet();
    private static final Set<String> HELD_CHANNELS = ConcurrentHashMap.newKeySet();

    /**
     * shield.wayback.gg kicked with "this client is not allowed. You are playing through a protocol
     * translator": a real 1.7/1.8 client never sends namespaced plugin messages ("name:thing") a server did not ask for;
     * newer clients do, so some servers kick a client that does as a newer client behind a translator. luka sent
     * "osl:handshake" (OSL) and "freelook:handshake" at join and "envoy:events" each time chat opened or closed. On a real
     * server, such a message goes out only once the server has registered its channel. "lunar:apollo" stays as Lunar
     * Client sends it. Singleplayer is left alone (OSL's own handshake works there).
     */
    private static boolean isUnaskedChannel(String channel) {
        if (channel.indexOf(':') < 0 || ApolloProtocol.CHANNEL.equals(channel)) return false;
        if (net.minecraft.client.Minecraft.getMinecraft().isSingleplayer() || SERVER_CHANNELS.contains(channel)) return false;
        if (SERVER_CHANNELS.contains(namespaceKey(channel)) || channel.startsWith("hypixel:")) return false;
        if (HELD_CHANNELS.add(channel)) {
            Envoy.LOGGER.info("[Channels] not sending {}: the server has not registered it", channel);
        }
        return true;
    }

    /**
     * 2026-12-05 (as 1.8.9: Loam's Bedwars overlay gone since 2.1.4): Hypixel's Mod API "hypixel:" channels are never
     * REGISTERed by the server, which opens with "hypixel:hello"; mods send "hypixel:register" to learn the game. So
     * "hypixel:" always goes out, and so does any channel whose namespace the server itself has sent on.
     */
    private static String namespaceKey(String channel) {
        int colon = channel.indexOf(':');
        return colon < 0 ? channel : "namespace " + channel.substring(0, colon + 1).toLowerCase(java.util.Locale.ROOT);
    }

    private static void rememberServerChannels(String channel, byte[] data) {
        if (channel.indexOf(':') >= 0) SERVER_CHANNELS.add(namespaceKey(channel));
        if (data == null ||(!channel.equalsIgnoreCase("REGISTER") && !channel.equalsIgnoreCase("minecraft:register"))) return;
        for (String name : new String(data, StandardCharsets.UTF_8).split("\0")) {
            if (!name.isEmpty()) SERVER_CHANNELS.add(name);
        }
    }

    private static boolean executeLocalCommand(Packet packet) {
        if (!(packet instanceof C01PacketChatMessage)) return false;
        String message = ((C01PacketChatMessage) packet).getMessage().trim();
        if (!message.equalsIgnoreCase("/envoy") && !message.toLowerCase().startsWith("/envoy ")) return false;
        String arguments = message.length() <= "/envoy".length() ? "" : message.substring("/envoy".length()).trim();
        EnvoyCommand.execute(arguments.isEmpty() ? new String[0] : arguments.split("\\s+"));
        return true;
    }

    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/Packet;)V",
        at = @At("HEAD"), cancellable = true, require = 0)
    private void envoy$routeIncomingPacket(ChannelHandlerContext context, Packet packet, CallbackInfo callback) {
        try {
            if (packet instanceof net.minecraft.network.play.server.S01PacketJoinGame) {
                Envoy.onJoinGame((NetworkManager) (Object) this);
                ApolloNetwork.getInstance().onJoinDimension(
                    ((net.minecraft.network.play.server.S01PacketJoinGame) packet).m_85613204());
            }
            if (packet instanceof net.minecraft.network.play.server.S07PacketRespawn) {
                ApolloNetwork.getInstance().onRespawn(
                    ((net.minecraft.network.play.server.S07PacketRespawn) packet).m_61351038());
            }
            if (!(packet instanceof S3FPacketCustomPayload)) return;
            S3FPacketCustomPayload payload = (S3FPacketCustomPayload) packet;
            String channel = payload.m_45175726();
            if (channel.equals("MC|Brand")) ApolloNetwork.getInstance().onServerName();
            byte[] data = payload.m_98195067();
            rememberServerChannels(channel, data);
            logFirstPayload(channel, data);
            PayloadKind kind = classify(channel);
            if (kind == PayloadKind.OTHER) return;
            boolean consumed = dispatch(kind, data.clone());
            if (consumed) callback.cancel();
        } catch (Throwable failure) {
            Envoy.problem("packet receive", failure);
        }
    }

    private static PayloadKind classify(String channel) {
        if (ApolloProtocol.CHANNEL.equals(channel)) return PayloadKind.APOLLO;
        if (channel.equalsIgnoreCase("badlion:mods") || channel.equalsIgnoreCase("badlion:modapi")) return PayloadKind.BADLION;
        if (channel.equalsIgnoreCase("apollo:json")) return PayloadKind.APOLLO_JSON;
        return PayloadKind.OTHER;
    }

    private static boolean dispatch(PayloadKind kind, byte[] bytes) {
        switch (kind) {
            case BADLION:
                dev.envoy.rules.BadlionRules.parse(bytes);
                return false;
            case APOLLO_JSON:
                for (dev.envoy.module.combat.CombatProtocol.Configurable setting : dev.envoy.rules.ApolloJson.parse(bytes)) {
                    dev.envoy.module.combat.CombatModule.apply(setting);
                }
                return false;
            case APOLLO:
                return ApolloNetwork.getInstance().handleIncomingIfOwned(bytes);
            default:
                return false;
        }
    }

    private static void logFirstPayload(String channel, byte[] data) {
        if (!OBSERVED_CHANNELS.add(channel)) return;
        int size = data.length;
        String detail;
        if (channel.equalsIgnoreCase("REGISTER") || channel.equalsIgnoreCase("minecraft:register")) {
            detail = " channels: " + preview(data, 512);
        } else if (channel.equalsIgnoreCase("MC|Brand") || channel.equalsIgnoreCase("minecraft:brand")) {
            detail = " brand: " + preview(data, 128);
        } else if (size > 0 && !ApolloProtocol.CHANNEL.equals(channel)) {
            detail = " preview: " + preview(data, 1200);
        } else {
            detail = "";
        }
        Envoy.LOGGER.info("[Channels] server sent plugin channel {} ({} bytes){}", channel, size, detail);
    }

    private static String preview(byte[] data, int limit) {
        int length = Math.min(data.length, limit);
        String text = new String(data, 0, length, StandardCharsets.UTF_8);
        StringBuilder safe = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            safe.append(character >= 32 && character < 127 ? character : ' ');
        }
        return safe.toString().trim();
    }

    private enum PayloadKind {
        APOLLO, BADLION, APOLLO_JSON, OTHER
    }
}
