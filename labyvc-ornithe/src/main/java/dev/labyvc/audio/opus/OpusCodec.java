package dev.labyvc.audio.opus;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.jaredmdobson.concentus.OpusEncoder;
import io.github.jaredmdobson.concentus.OpusException;
import java.util.Arrays;

public class OpusCodec implements AutoCloseable {
    public OpusDecoderConfig config;
    public OpusEncoder encoder;
    public OpusDecoder decoder;

    public OpusCodec(OpusDecoderConfig config) {
        this.config = config;
        try {
            encoder = new OpusEncoder(config.sampleRate, config.channels, OpusApplication.OPUS_APPLICATION_VOIP);
            encoder.setBitrate(config.bitrate);
            decoder = new OpusDecoder(config.sampleRate, config.channels);
        } catch (OpusException e) {
            throw new IllegalStateException("Failed to initialize Concentus Opus codec", e);
        }
    }

    public byte[] encode(byte[] samples) {
        if (encoder == null) throw new IllegalStateException("Opus encoder is closed");
        short[] pcm = new short[samples.length / 2];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = (short) ((samples[2 * i] & 0xFF) | (samples[2 * i + 1] << 8));
        }
        byte[] output = new byte[Math.max(4096, config.maxPacketSize)];
        try {
            int size = encoder.encode(pcm, 0, config.frameSize, output, 0, output.length);
            return Arrays.copyOf(output, size);
        } catch (OpusException e) {
            throw new IllegalStateException("Opus encode failed: " + e.getMessage(), e);
        }
    }

    public byte[] decode(byte[] data) {
        if (decoder == null) throw new IllegalStateException("Opus decoder is closed");
        int maxSamples = Math.max(config.frameSize, config.channels * 5760);
        short[] pcm = new short[maxSamples];
        try {
            int decodedSamples = decoder.decode(data, 0, data.length, pcm, 0, maxSamples / config.channels, false);
            byte[] result = new byte[2 * config.channels * decodedSamples];
            for (int i = 0; i < config.channels * decodedSamples; i++) {
                short sample = pcm[i];
                result[2 * i] = (byte) (sample & 0xFF);
                result[2 * i + 1] = (byte) (sample >>> 8);
            }
            return result;
        } catch (OpusException e) {
            throw new IllegalStateException("Opus decode failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void close() {
        encoder = null;
        decoder = null;
    }
}
