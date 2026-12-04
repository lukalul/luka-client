package dev.labyvc.audio;

import dev.labyvc.InputActivationMode;
import dev.labyvc.VoiceChatModule;
import dev.labyvc.audio.opus.OpusCodec;
import dev.labyvc.audio.opus.OpusDecoderConfig;
import dev.labyvc.audio.opus.OpusEncoderHandle;
import dev.labyvc.channel.VoiceChatController;
import dev.labyvc.channel.model.Channel;
import dev.labyvc.client.VoiceSender;
import dev.labyvc.client.VoiceSessionManager;
import dev.labyvc.playback.AudioStreamManager;
import dev.labyvc.util.LogLevel;
import dev.labyvc.util.MinecraftInstance;
import dev.labyvc.util.ModLog;
import dev.labyvc.util.SessionHelper;
import java.nio.ByteBuffer;
import java.util.UUID;
import net.minecraft.util.Session;

public final class MicrophoneWorker extends AudioWorker implements MinecraftInstance {
    public final VoiceChatController controller;
    public final VoiceSessionManager sessionManager;
    public final VoiceSender sender;
    public final AudioStreamManager streams;
    public OpusEncoderHandle encoder;
    public Denoiser denoiser;
    public short[] samples;
    public short[] previousSamples;
    public final int frameSize;
    public long lastVoiceTime;
    public volatile long lastTalkingTime;
    public int sequence;
    public boolean previousActive;

    public MicrophoneWorker(VoiceAudioManager manager, int frameSize) {
        super(manager);
        this.frameSize = frameSize;
        controller = VoiceChatModule.INSTANCE.getController();
        sessionManager = VoiceChatModule.INSTANCE.getSessionManager();
        sender = sessionManager.sender;
        streams = VoiceChatModule.INSTANCE.getAudioStreamManager();
    }

    public void sendFrame(byte[] packet, int sequence) {
        Session session = VoiceChatModule.INSTANCE.getSessionManager().session;
        if (session == null) session = mc.getSession();
        UUID localId = SessionHelper.resolveSessionUuid(session);
        if (localId != null) {
            streams.accept(localId, packet, (long) sequence);
        }
        if (sessionManager.client.udpClient == null
                || !sessionManager.client.udpClient.open.get()
                || !sessionManager.handler.authenticated
                || VoiceChatModule.INSTANCE.settings.micTester) return;
        ByteBuffer buffer = ByteBuffer.allocate(packet.length + 8);
        buffer.putLong((long) sequence).put(packet).flip();
        sender.sendAudio(buffer.array());
    }

    @Override public void closeDevice() {
        super.closeDevice();
        try {
            if (manager.captureDevice != null && manager.captureDevice.isOpen()) {
                manager.captureDevice.close();
            }
            if (isEncoderOpen()) encoder.close();
            if (denoiser != null) {
                synchronized (denoiser) {
                    if (denoiser.denoiser != null) denoiser.close();
                }
            }
        } catch (Exception ignored) { }
    }

    @Override public void processFrame() {
        VoiceChatModule module = VoiceChatModule.INSTANCE;
        if (!module.isEnabled()) { sequence = 0; return; }
        boolean reset = true;
        boolean captured = false;
        if (manager.captureDevice != null && manager.captureDevice.isOpen()) {
            if (!manager.captureDevice.started) manager.captureDevice.start();
            if (manager.captureDevice.availableSamples() < frameSize) reset = false;
            else {
                if (samples == null || samples.length != frameSize) {
                    samples = new short[frameSize]; previousSamples = new short[frameSize];
                }
                manager.captureDevice.read(samples, frameSize);
                float volume = module.settings.microphoneVolumeFraction();
                double decibels = volume == 0.0f ? -127.0 : Math.max(-127.0, Math.min(32.0, (volume - 1.0) * 30.0));
                if (volume != 1.0f) {
                    double gain = Math.pow(10.0, decibels / (decibels > 1.0 ? 20.0 : 10.0));
                    for (int i = 0; i < samples.length; i++) {
                        int scaled = (int) (samples[i] * gain);
                        if (scaled > 32767) scaled = 32767; else if (scaled < -32768) scaled = -32768;
                        samples[i] = (short) scaled;
                    }
                }
                if (denoiser != null) {
                    try {
                        synchronized (denoiser) {
                            if (denoiser.denoiser != null && module.settings.noiseSuppression) denoiser.denoise(samples);
                        }
                    } catch (Throwable ignored) { denoiser.close(); }
                }
                reset = false; captured = true;
            }
        }
        if (captured && (module.settings.micTester || shouldTransmit()) && isEncoderOpen()) {
            lastTalkingTime = System.currentTimeMillis();
            if (sequence < 1) sequence = 0;
            byte[] encoded = encoder.encode(samples);
            sendFrame(encoded, sequence++);
        }
        if (reset) sequence = 0;
    }

    public boolean shouldTransmit() {
        Channel channel = controller.getCurrentChannel();
        Session session = sessionManager.session;
        UUID localId = SessionHelper.resolveSessionUuid(session);
        if (localId != null && channel != null && !channel.properties.canTalk(localId)) return true;
        InputActivationMode mode = VoiceChatModule.INSTANCE.settings.inputActivation;
        switch (mode) {
            case PUSH:
                previousActive = false;
                return VoiceChatModule.INSTANCE.isPushToTalkDown();
            case DETECT:
                if (detectVoice()) {
                    boolean active = previousActive;
                    AudioUtil.swap(samples, previousSamples, 0, samples.length);
                    previousActive = true;
                    return active;
                }
                System.arraycopy(samples, 0, previousSamples, 0, samples.length);
                previousActive = true;
                return false;
            case ALWAYS:
                previousActive = false;
                return true;
            default:
                return false;
        }
    }

    public boolean detectVoice() {
        boolean detected = false;
        for (int start = 0; start < samples.length; start += 100) {
            int end = Math.min(start + 100, samples.length);
            if (AudioUtil.level(samples, start, end) >= -50.0) { detected = true; break; }
        }
        long now = System.nanoTime();
        if (detected) { lastVoiceTime = now; return true; }
        return now - lastVoiceTime < 350_000_000L;
    }

    public void initialize() {
        denoiser = new Denoiser();
        try {
            denoiser.denoiser = new de.maxhenkel.rnnoise4j.Denoiser();
        } catch (Throwable exception) {
            ModLog.log(LogLevel.WARN, true, "RNNoise unavailable (continuing without hardware denoiser): {}", exception.getMessage());
        }
        OpusDecoderConfig config = new OpusDecoderConfig();
        config.frameSize = 960; config.sampleRate = 48000; config.channels = 1;
        config.bitrate = 48000; config.maxFrameSize = 57600; config.maxPacketSize = 38280;
        try {
            OpusCodec codec = new OpusCodec(config);
            encoder = new OpusEncoderHandle();
            encoder.codec = codec;
        } catch (Throwable exception) {
            ModLog.log(LogLevel.ERROR, true, "Couldn't create Opus encoder {}", exception);
            return;
        }
        synchronized (this) {
            if (loopFuture != null && !loopFuture.isDone() && isEncoderOpen()) return;
            if (loopFuture != null) loopFuture.cancel(true);
            loopFuture = executor.submit(this::runLoop);
        }
    }

    public boolean isTalking() {
        return lastTalkingTime + 250L > System.currentTimeMillis();
    }

    public boolean isEncoderOpen() {
        if (encoder == null) return false;
        synchronized (encoder) { return encoder.codec != null; }
    }
}
