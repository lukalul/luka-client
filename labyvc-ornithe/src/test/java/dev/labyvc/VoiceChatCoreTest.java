package dev.labyvc;

import dev.labyvc.audio.device.AudioDeviceManager;
import dev.labyvc.audio.device.AudioFormat;
import dev.labyvc.audio.device.ChannelMode;
import dev.labyvc.audio.device.DeviceType;
import dev.labyvc.audio.opus.OpusCodec;
import dev.labyvc.audio.opus.OpusDecoderConfig;
import dev.labyvc.command.LabyVcCommand;
import dev.labyvc.luka.LukaBridge;
import dev.labyvc.protocol.VoiceCryptoHandler;
import dev.labyvc.protocol.packet.VoicePacketRegistry;
import dev.labyvc.protocol.packet.serverbound.ServerboundAudioPacket;
import dev.labyvc.protocol.packet.serverbound.ServerboundKeepAlivePacket;
import dev.labyvc.protocol.transport.reliable.ReliableUdpConnection;
import dev.labyvc.protocol.type.FrameType;
import dev.labyvc.protocol.type.PacketEncryption;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.List;
import org.junit.Assert;
import org.junit.Test;

public class VoiceChatCoreTest {

    @Test
    public void opusRoundTripProducesExpectedFrameSize() {
        OpusDecoderConfig cfg = new OpusDecoderConfig();
        cfg.sampleRate = 48000;
        cfg.channels = 1;
        cfg.frameSize = 960;
        cfg.bitrate = 48000;
        cfg.maxFrameSize = 5760;
        cfg.maxPacketSize = 4096;

        try (OpusCodec codec = new OpusCodec(cfg)) {
            byte[] pcm = new byte[960 * 2];
            for (int i = 0; i < 960; i++) {
                short s = (short) (Math.sin(2.0 * Math.PI * 440.0 * i / 48000.0) * 12000.0);
                pcm[2 * i] = (byte) (s & 0xFF);
                pcm[2 * i + 1] = (byte) ((s >> 8) & 0xFF);
            }
            byte[] encoded = codec.encode(pcm);
            Assert.assertTrue("Encoded Opus packet should be non-empty", encoded.length > 0);
            Assert.assertTrue("Encoded Opus packet should be smaller than raw PCM", encoded.length < pcm.length);

            byte[] decoded = codec.decode(encoded);
            Assert.assertEquals(pcm.length, decoded.length);
        }
    }

    @Test
    public void reliableUdpAndCryptoRoundTrip() throws Exception {
        VoiceCryptoHandler sym = new VoiceCryptoHandler();
        byte[] msg = "hello-labyvc-0ryz".getBytes(StandardCharsets.UTF_8);
        byte[] enc = sym.encrypt(msg, sym.encryptCipher);
        byte[] dec = sym.decrypt(enc, sym.decryptCipher);
        Assert.assertArrayEquals(msg, dec);

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        String pubB64 = Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
        VoiceCryptoHandler asym = new VoiceCryptoHandler(pubB64);
        Assert.assertNotNull(asym.publicKey);

        ReliableUdpConnection conn = new ReliableUdpConnection(new InetSocketAddress("127.0.0.1", 8066), data -> {});
        conn.symmetricCrypto = sym;
        conn.asymmetricCrypto = asym;
        conn.networkVersion = FrameType.V2;

        byte[] frame = conn.encodeFrame(new byte[0], new byte[] {8, 1, 2, 3, 4}, PacketEncryption.SYMMETRIC, null);
        byte[] unwrapped = conn.decodePacket(frame, null);
        Assert.assertArrayEquals(new byte[] {8, 1, 2, 3, 4}, unwrapped);
    }

    @Test
    public void packetRegistryIdsAndCommands() {
        Assert.assertEquals(8, VoicePacketRegistry.getId(new ServerboundAudioPacket(new byte[0])));
        Assert.assertEquals(3, VoicePacketRegistry.getId(new ServerboundKeepAlivePacket()));

        List<String> root = LabyVcCommand.tabComplete("/labyvc ");
        Assert.assertTrue(root.contains("mute"));
        Assert.assertTrue(root.contains("mic"));
        Assert.assertTrue(root.contains("move"));
        Assert.assertFalse(root.contains("soundboard"));

        List<String> mic = LabyVcCommand.tabComplete("/labyvc mic t");
        Assert.assertTrue(mic.contains("test"));

        List<String> hud = LabyVcCommand.tabComplete("/labyvc hud ");
        Assert.assertTrue(hud.contains("icon"));
        Assert.assertTrue(hud.contains("iconmode"));
        Assert.assertTrue(hud.contains("iconpos"));
        Assert.assertTrue(hud.contains("move"));
    }

    @Test
    public void audioDeviceEnumerationDoesNotThrow() {
        AudioDeviceManager mgr = new AudioDeviceManager();
        mgr.refreshInputDevices(new AudioFormat(ChannelMode.MONO, 48000));
        mgr.refreshOutputDevices(new AudioFormat(ChannelMode.STEREO, 48000));
        Assert.assertNotNull(mgr.getDevices(DeviceType.INPUT));
        Assert.assertNotNull(mgr.getDevices(DeviceType.OUTPUT));
    }

    @Test
    public void defaultsDisabledAndBridgeSafeWithoutCbui() {
        VoiceChatSettings settings = new VoiceChatSettings();
        Assert.assertFalse("Voice Chat must be disabled by default", settings.enabled);
        Assert.assertTrue("Speaking icon should be enabled by default", settings.showSpeakingIcon);
        Assert.assertTrue("Speaking icon should default to only-when-speaking", settings.iconOnlyWhenSpeaking);
        Assert.assertEquals(-1, settings.iconX);
        Assert.assertEquals(-1, settings.iconY);
        LukaBridge.sync();
        LukaBridge.onEnabledChanged(true);
        Assert.assertFalse(LukaBridge.openMenu());
    }
}
