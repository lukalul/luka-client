package dev.labyvc.audio;

import dev.labyvc.VoiceChatModule;
import dev.labyvc.audio.device.ChannelMode;
import dev.labyvc.audio.device.JavaSoundOutputDevice;
import dev.labyvc.channel.VoiceChatController;
import dev.labyvc.playback.AudioStream;
import dev.labyvc.playback.AudioStreamManager;
import dev.labyvc.playback.PlayerAudioStream;
import dev.labyvc.playback.realistic.RealisticAudioStream;
import dev.labyvc.util.MinecraftInstance;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import net.minecraft.util.Vec3;

public final class SpeakerWorker extends AudioWorker implements MinecraftInstance {
    public final AudioStreamManager streams;
    public final VoiceChatController controller;
    public short[] samples;
    public final int frameSize;

    public SpeakerWorker(VoiceAudioManager manager, int frameSize) {
        super(manager);
        streams = VoiceChatModule.INSTANCE.getAudioStreamManager();
        controller = VoiceChatModule.INSTANCE.getController();
        this.frameSize = frameSize;
    }

    public void beginFrame(JavaSoundOutputDevice output) {
        if (mc.thePlayer == null) { output.beginFrame(output.origin, 0.0f); return; }
        float eyeHeight = mc.thePlayer.getEyeHeight();
        Vec3 position = new Vec3(mc.thePlayer.posX, mc.thePlayer.posY + eyeHeight, mc.thePlayer.posZ);
        output.beginFrame(position, mc.thePlayer.rotationYaw);
    }

    public void submit(JavaSoundOutputDevice output, AudioStream stream) {
        if (stream.closed) return;
        double volume = AudioStream.getVolume();
        Vec3 position = output.origin;
        boolean spatial = false;
        if (mc.thePlayer != null && stream instanceof RealisticAudioStream) {
            RealisticAudioStream realistic = (RealisticAudioStream) stream;
            position = new Vec3(realistic.entity.posX, realistic.entity.posY + realistic.entity.getEyeHeight(), realistic.entity.posZ);
            if (!VoiceChatModule.INSTANCE.settings.stereoSound) {
                Vec3 listener = mc.thePlayer.getPositionEyes(1.0f);
                position = listener.addVector(0.0, listener.distanceTo(position), 0.0);
            }
            spatial = true;
        }
        output.submit(stream.playerId, ChannelMode.MONO, samples, position, 0, frameSize, volume, spatial);
    }

    @Override public void closeDevice() {
        super.closeDevice();
        JavaSoundOutputDevice output = manager.outputDevice;
        if (output != null && output.isOpen()) output.close();
    }

    @Override public void processFrame() {
        JavaSoundOutputDevice output = manager.outputDevice;
        if (output == null || !output.isOpen()) return;
        if (!VoiceChatModule.INSTANCE.isEnabled()) {
            output.flushSilence();
            return;
        }
        if (streams.streams.isEmpty()) {
            output.beginFrame(output.origin, 0.0f);
            output.endFrame();
            return;
        }
        boolean testing = VoiceChatModule.INSTANCE.settings.micTester;
        if (!testing && controller.isCurrentChannelProximity() && mc.thePlayer == null) {
            output.beginFrame(output.origin, 0.0f);
            output.endFrame();
            return;
        }
        beginFrame(output);
        try {
            output.referenceDistance = VoiceChatModule.INSTANCE.settings.proximity / 2.0f;
            output.rolloff = 3.4f;
            output.maxDistance = 100.0f;
            int length = frameSize * output.info.format.channels.channels;
            if (samples == null || samples.length != length) samples = new short[length];
            for (PlayerAudioStream stream : streams.streams.values()) {
                stream.drainPending();
                if (stream.availableSamples() < frameSize || !output.canSubmit(stream.playerId)) continue;
                stream.read(samples, 0, frameSize);
                if (stream.userInfo.isSelf() && !testing) continue;
                stream.filterChain.processInput(samples, 0, frameSize);
                submit(output, stream);
            }
            for (Map.Entry<UUID, PlayerAudioStream> entry : streams.streams.entrySet()) {
                PlayerAudioStream stream = entry.getValue();
                if (stream.userInfo.isSelf() && !testing) continue;
                if (!stream.filterChain.hasTail() || stream.filterChain.isActive()) continue;
                UUID tailId = new UUID(entry.getKey().getMostSignificantBits(), entry.getKey().getLeastSignificantBits() + 1L);
                if (!output.canSubmit(tailId)) continue;
                Arrays.fill(samples, (short) 0);
                stream.filterChain.process(samples, 0, samples.length);
                output.submit(tailId, ChannelMode.STEREO, samples, output.origin, 0, frameSize * 2, AudioStream.getVolume(), false);
            }
        } finally {
            output.endFrame();
        }
    }
}
