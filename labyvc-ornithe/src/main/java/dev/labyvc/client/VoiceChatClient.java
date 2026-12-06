package dev.labyvc.client;

import dev.labyvc.client.session.NoOpVoiceSessionListener;
import dev.labyvc.client.session.VoiceSessionListener;
import dev.labyvc.protocol.packet.ServerboundVoicePacket;
import dev.labyvc.protocol.packet.VoicePacketListener;
import dev.labyvc.protocol.packet.serverbound.ServerboundDisconnectPacket;
import dev.labyvc.protocol.packet.serverbound.ServerboundPropertiesPacket;
import dev.labyvc.protocol.packet.serverbound.ServerboundStringPacket;
import dev.labyvc.protocol.packet.serverbound.ServerboundUserInfoRequestPacket;
import dev.labyvc.protocol.property.PropertyContainer;
import dev.labyvc.protocol.transport.VoiceUdpClient;
import dev.labyvc.protocol.type.ConnectionState;
import dev.labyvc.protocol.type.VoiceServer;
import dev.labyvc.util.LogLevel;
import dev.labyvc.util.ModLog;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.EnumMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public final class VoiceChatClient implements VoicePacketListener {
    @FunctionalInterface
    public interface PacketFactory {
        ServerboundVoicePacket create(VoiceServer server, byte[] secret, Object field3, String response);
    }

    public static PacketFactory loginPacketFactory = (server, secret, field3, response) -> {
        ServerboundStringPacket packet = new ServerboundStringPacket();
        packet.mode = server;
        packet.data = secret;
        packet.field24 = field3 instanceof UUID ? (UUID) field3 : null;
        packet.value = response;
        return packet;
    };

    public final AtomicBoolean connecting = new AtomicBoolean();
    public final EnumMap<VoiceServer, VoiceAuthenticator> authenticators = new EnumMap<>(VoiceServer.class);
    public VoiceUdpClient udpClient;
    public VoiceSessionListener listener = new NoOpVoiceSessionListener();
    public int requestId;
    public int timeout = 20000;

    public VoiceChatClient() {}

    public void requestUserInfo(UUID[] userIds) {
        if (udpClient == null || !udpClient.open.get()) return;
        ServerboundUserInfoRequestPacket packet = new ServerboundUserInfoRequestPacket(requestId);
        try {
            for (UUID userId : userIds) {
                packet.userIds.add(userId);
                if (packet.userIds.size() >= 50) {
                    udpClient.sendPacket(packet, udpClient.connection, null);
                    packet = new ServerboundUserInfoRequestPacket(requestId);
                }
            }
            if (!packet.userIds.isEmpty()) {
                udpClient.sendPacket(packet, udpClient.connection, null);
            }
        } catch (Exception ignored) {
        }
        requestId = (requestId + 1) % 127;
    }

    public void sendProperties(UUID target, PropertyContainer<?> properties) {
        if (udpClient == null || !udpClient.open.get()) return;
        try {
            udpClient.sendPacket(new ServerboundPropertiesPacket(target, properties), udpClient.connection, null);
        } catch (Exception ignored) {
        }
    }

    public void disconnect(String reason) {
        if (udpClient == null) return;
        try {
            udpClient.sendPacket(new ServerboundDisconnectPacket(reason), udpClient.connection, null);
        } catch (Exception ignored) {
        }
        udpClient.setState(ConnectionState.DISCONNECT);
    }

    private static String fetchPublicKey() throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL("https://dl.labymod.net/labyconnect/voice/key.pub").openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);
        conn.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/98.0.4758.102 Safari/537.36");
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            throw new IOException("HTTP " + code + " fetching LabyMod voice public key");
        }
        try (InputStream in = conn.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8).trim();
        } finally {
            conn.disconnect();
        }
    }

    public void connect(InetSocketAddress address, VoiceServer server) {
        if (connecting.getAndSet(true)) return;
        try {
            if (udpClient != null && udpClient.open.get()) {
                udpClient.setState(ConnectionState.DISCONNECT);
            }
            String pubKey = fetchPublicKey();
            udpClient = new VoiceUdpClient(this, address, pubKey, timeout);
            byte[] secret = udpClient.connection.symmetricCrypto.secretKey.getEncoded();
            byte[] publicKey = udpClient.connection.asymmetricCrypto.publicKey.getEncoded();
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            sha1.update("laby".getBytes(StandardCharsets.ISO_8859_1));
            sha1.update(secret);
            sha1.update(publicKey);
            String hash = URLEncoder.encode(new BigInteger(sha1.digest()).toString(16), "UTF-8");
            VoiceAuthenticator authenticator = authenticators.get(server);
            if (authenticator == null) throw new IllegalStateException("No authenticator for " + server + " defined!");
            try {
                AuthenticationResponse response = authenticator.request(hash);
                if (response == null) {
                    udpClient.setState(ConnectionState.AUTHENTICATION_FAILED);
                    return;
                }
                udpClient.start();
                if (loginPacketFactory != null) {
                    ServerboundVoicePacket login = loginPacketFactory.create(server, secret, null, response.string);
                    for (int i = 0; i < 5; i++) udpClient.sendPacket(login, udpClient.connection, null);
                }
            } catch (Exception exception) {
                ModLog.log(LogLevel.ERROR, true, "Voice chat authentication failed: {}", exception);
                udpClient.setState(ConnectionState.AUTHENTICATION_FAILED);
            }
            udpClient.stateListener = state -> listener.onDisconnect(state, "Disconnected");
        } catch (Exception exception) {
            ModLog.log(LogLevel.ERROR, true, "Connecting to Voice Client: {}", exception);
        } finally {
            connecting.set(false);
        }
    }
}
