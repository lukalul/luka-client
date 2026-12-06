package dev.labyvc.protocol.packet.clientbound;

import dev.labyvc.client.VoiceChatClient;
import dev.labyvc.protocol.packet.ClientboundVoicePacket;
import dev.labyvc.protocol.packet.VoicePacket;
import dev.labyvc.protocol.packet.VoicePacketListener;
import dev.labyvc.protocol.type.ConnectionState;
import dev.labyvc.protocol.type.VoiceLoginStatus;
import dev.labyvc.protocol.type.VoiceProtocolEnumB;
import java.io.ByteArrayInputStream;
import java.io.IOException;

public final class ClientboundLoginResultPacket extends ClientboundVoicePacket {
    public ClientboundLoginResultPacket() {
        phase = VoiceProtocolEnumB.HANDSHAKE;
    }

    public VoiceLoginStatus status;
    public int value;
    public boolean flag;

    @Override public void handle(VoicePacketListener listener) {
        VoiceChatClient client = (VoiceChatClient) listener;
        if (status == VoiceLoginStatus.SUCCESS) {
            client.udpClient.phase = VoiceProtocolEnumB.CONNECTED;
            client.listener.onAuthenticated(flag);
            return;
        }
        if (status == null) {
            client.udpClient.setState(ConnectionState.DISCONNECT);
            return;
        }
        switch (status) {
            case AUTHENTICATION_FAILED:
                client.udpClient.setState(ConnectionState.AUTHENTICATION_FAILED);
                break;
            case ALREADY_CONNECTED:
                client.udpClient.setState(ConnectionState.ALREADY_CONNECTED);
                break;
            default:
                client.udpClient.setState(ConnectionState.DISCONNECT);
                break;
        }
    }

    @Override public void read(ByteArrayInputStream in, int version) throws IOException {
        value = VoicePacket.readInt(in);
        int code = in.read();
        if (code == -1) status = null;
        else {
            if (code >= 3) throw new IllegalStateException("No Enum found");
            status = VoiceLoginStatus.values()[code];
        }
        int flagValue = in.read();
        flag = flagValue != -1 && flagValue != 0;
    }
}
