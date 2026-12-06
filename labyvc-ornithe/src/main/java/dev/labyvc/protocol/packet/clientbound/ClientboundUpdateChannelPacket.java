package dev.labyvc.protocol.packet.clientbound;

import dev.labyvc.channel.VoiceChatController;
import dev.labyvc.channel.model.Channel;
import dev.labyvc.client.VoiceChatClient;
import dev.labyvc.client.session.VoiceSessionHandler;
import dev.labyvc.protocol.packet.ClientboundVoicePacket;
import dev.labyvc.protocol.packet.VoicePacket;
import dev.labyvc.protocol.packet.VoicePacketListener;
import dev.labyvc.protocol.property.ChannelProperties;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.UUID;

public final class ClientboundUpdateChannelPacket extends ClientboundVoicePacket {
    public UUID channelId;
    public ChannelProperties properties;

    @Override public void handle(VoicePacketListener listener) {
        VoiceChatClient client = (VoiceChatClient) listener;
        if (!(client.listener instanceof VoiceSessionHandler)) return;
        VoiceSessionHandler handler = (VoiceSessionHandler) client.listener;
        VoiceChatController controller = handler.controller;
        Channel channel = controller.getChannelRegistry().channels.get(channelId);
        if (channel == null) {
            controller.reportError(true, "Can't update channel with id " + channelId + " because it doesn't exist");
            return;
        }
        channel.properties = properties;
        channel.getUsers();
        boolean proximity = controller.isCurrentChannelProximity();
        if (proximity != controller.currentChannelProximity) {
            controller.currentChannelProximity = proximity;
            dev.labyvc.VoiceChatModule.INSTANCE
                    .getAudioStreamManager().clear();
        }
    }

    @Override public void read(ByteArrayInputStream in, int version) throws IOException {
        channelId = VoicePacket.readUUID(in);
        ChannelProperties decoded = new ChannelProperties();
        decoded.read(in);
        properties = decoded;
    }
}
