package dev.labyvc.audio.device;

import java.util.Arrays;
import java.util.UUID;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;

/**
 * Stereo 48kHz PCM output device backed by JavaSound ({@link SourceDataLine}),
 * mixing active voice streams per 20ms frame with 3D stereo panning and OpenAL-style
 * exponent-clamped distance attenuation.
 */
public class JavaSoundOutputDevice extends AudioDevice {
    public final DeviceInfo info;
    public final Vec3 origin = new Vec3(0.0, 0.0, 0.0);
    public final int sampleRate;
    public final int frameSamples;

    public Vec3 listenerPosition = origin;
    public float listenerYaw;
    public float maxDistance = 100.0f;
    public float referenceDistance = 12.0f;
    public float rolloff = 3.4f;

    private SourceDataLine line;
    private double[] mixLeft;
    private double[] mixRight;
    private byte[] outBytes;
    private int currentFrameSamples;
    private boolean frameDirty;
    private boolean activePlayback;
    private int silentBytesWritten;

    public JavaSoundOutputDevice(DeviceInfo info) {
        this.info = info;
        this.sampleRate = info.format.sampleRate;
        this.frameSamples = (sampleRate / 1000) * 20; // 960 samples at 48kHz
    }

    public void open(dev.labyvc.audio.device.AudioFormat format) throws AudioDeviceException {
        if (isOpen()) throw new AudioDeviceException("Device is already open");
        AudioFormat jsFormat = new AudioFormat(format.sampleRate, 16, 2, true, false);
        DataLine.Info dataInfo = new DataLine.Info(SourceDataLine.class, jsFormat);
        try {
            SourceDataLine opened = openLineForMixer(info.identifier.name, dataInfo);
            if (opened == null) {
                opened = (SourceDataLine) AudioSystem.getLine(dataInfo);
            }
            // ~80ms stereo 16-bit buffer (4 frames) to keep latency low with jitter headroom
            int bufferBytes = (format.sampleRate / 1000) * 80 * 4;
            opened.open(jsFormat, bufferBytes);
            opened.start();
            this.line = opened;
            this.mixLeft = new double[frameSamples];
            this.mixRight = new double[frameSamples];
            this.outBytes = new byte[frameSamples * 4];
        } catch (Exception e) {
            throw new AudioDeviceException("Failed to open output device " + info.name + ": " + e.getMessage());
        }
    }

    private static SourceDataLine openLineForMixer(String mixerName, DataLine.Info dataInfo) {
        if (mixerName == null || mixerName.isEmpty() || "Default".equals(mixerName)) {
            return null;
        }
        for (Mixer.Info mixerInfo : AudioSystem.getMixerInfo()) {
            if (mixerInfo.getName().equals(mixerName)) {
                try {
                    Mixer mixer = AudioSystem.getMixer(mixerInfo);
                    if (mixer.isLineSupported(dataInfo)) {
                        return (SourceDataLine) mixer.getLine(dataInfo);
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    public boolean isOpen() {
        return line != null && line.isOpen();
    }

    public boolean canSubmit(UUID id) {
        return isOpen();
    }

    public void beginFrame(Vec3 position, float yaw) {
        this.listenerPosition = position != null ? position : origin;
        this.listenerYaw = yaw;
        if (mixLeft != null) Arrays.fill(mixLeft, 0.0);
        if (mixRight != null) Arrays.fill(mixRight, 0.0);
        this.currentFrameSamples = 0;
        this.frameDirty = false;
    }

    public void submit(UUID id, ChannelMode channels, short[] samples, Vec3 position, int offset, int length, double volume, boolean spatial) {
        if (!isOpen() || samples == null) return;
        int monoCount = channels == ChannelMode.MONO ? length : (length / 2);
        if (monoCount <= 0) return;
        if (monoCount > mixLeft.length) monoCount = mixLeft.length;

        double leftGain = volume;
        double rightGain = volume;

        if (spatial && position != null && listenerPosition != null) {
            double dx = position.xCoord - listenerPosition.xCoord;
            double dy = position.yCoord - listenerPosition.yCoord;
            double dz = position.zCoord - listenerPosition.zCoord;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double ref = Math.max(1.0, referenceDistance);
            double clamped = Math.max(ref, Math.min(maxDistance, dist));
            double attenuation = dist > maxDistance ? 0.0 : Math.pow(clamped / ref, -rolloff);

            double horiz = Math.sqrt(dx * dx + dz * dz);
            double pan = 0.0;
            if (horiz > 0.001) {
                // Listener forward in MC: (-sin(yaw), cos(yaw)), right vector: (-cos(yaw), -sin(yaw))?
                // Let's verify: at yaw=0 (south, +Z), right is west (-X): (-cos(0), -sin(0)) = (-1, 0).
                float rad = (float) Math.toRadians(listenerYaw);
                double rightX = -MathHelper.cos(rad);
                double rightZ = -MathHelper.sin(rad);
                pan = Math.max(-1.0, Math.min(1.0, (dx * rightX + dz * rightZ) / Math.max(horiz, 1.0)));
            }
            // Gentle stereo panning (keeps 0.25 floor in far ear so proximity voices stay clear)
            double angle = (pan + 1.0) * (Math.PI * 0.25);
            double panL = Math.cos(angle) * 1.15;
            double panR = Math.sin(angle) * 1.15;
            leftGain = volume * attenuation * Math.min(1.0, Math.max(0.25, panL));
            rightGain = volume * attenuation * Math.min(1.0, Math.max(0.25, panR));
        }

        if (channels == ChannelMode.MONO) {
            for (int i = 0; i < monoCount; i++) {
                double s = samples[offset + i];
                mixLeft[i] += s * leftGain;
                mixRight[i] += s * rightGain;
            }
        } else {
            for (int i = 0; i < monoCount; i++) {
                double l = samples[offset + i * 2];
                double r = samples[offset + i * 2 + 1];
                mixLeft[i] += l * leftGain;
                mixRight[i] += r * rightGain;
            }
        }
        if (monoCount > currentFrameSamples) currentFrameSamples = monoCount;
        frameDirty = true;
    }

    public void endFrame() {
        if (!isOpen()) return;
        if (!frameDirty || currentFrameSamples <= 0) {
            writeTrailingSilence();
            return;
        }
        int byteCount = currentFrameSamples * 4;
        if (outBytes == null || outBytes.length < byteCount) {
            outBytes = new byte[byteCount];
        }
        for (int i = 0; i < currentFrameSamples; i++) {
            int l = (int) Math.round(mixLeft[i]);
            int r = (int) Math.round(mixRight[i]);
            if (l > 32767) l = 32767; else if (l < -32768) l = -32768;
            if (r > 32767) r = 32767; else if (r < -32768) r = -32768;
            int idx = i * 4;
            outBytes[idx] = (byte) (l & 0xFF);
            outBytes[idx + 1] = (byte) ((l >> 8) & 0xFF);
            outBytes[idx + 2] = (byte) (r & 0xFF);
            outBytes[idx + 3] = (byte) ((r >> 8) & 0xFF);
        }
        line.write(outBytes, 0, byteCount);
        activePlayback = true;
        silentBytesWritten = 0;
    }

    private void writeTrailingSilence() {
        if (!activePlayback || line == null || !line.isOpen()) return;
        int frameBytes = frameSamples * 4;
        if (outBytes == null || outBytes.length < frameBytes) {
            outBytes = new byte[frameBytes];
        }
        Arrays.fill(outBytes, 0, frameBytes, (byte) 0);
        int toWrite = Math.min(frameBytes, line.available());
        if (toWrite > 0) {
            line.write(outBytes, 0, toWrite);
            silentBytesWritten += toWrite;
        }
        if (silentBytesWritten >= frameBytes * 6) {
            activePlayback = false;
            silentBytesWritten = 0;
            line.flush();
        }
    }

    public void flushSilence() {
        if (line != null && line.isOpen()) {
            if (outBytes != null) {
                Arrays.fill(outBytes, (byte) 0);
            }
            line.flush();
        }
        activePlayback = false;
        silentBytesWritten = 0;
    }

    public void close() {
        activePlayback = false;
        silentBytesWritten = 0;
        if (line != null) {
            try {
                line.stop();
            } catch (Exception ignored) {}
            try {
                line.close();
            } catch (Exception ignored) {}
            line = null;
        }
    }
}
