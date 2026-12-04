package dev.labyvc.audio.device;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;

public class JavaSoundCaptureDevice extends AudioDevice {
    public final DeviceInfo info;
    private TargetDataLine line;
    private byte[] rawBuffer;
    public volatile boolean started;

    public JavaSoundCaptureDevice(DeviceInfo info) {
        this.info = info;
    }

    public void open(dev.labyvc.audio.device.AudioFormat format, int bufferSamples) throws AudioDeviceException {
        if (isOpen()) throw new AudioDeviceException("Device is already open");
        AudioFormat jsFormat = new AudioFormat(format.sampleRate, 16, format.channels.channels, true, false);
        DataLine.Info dataInfo = new DataLine.Info(TargetDataLine.class, jsFormat);
        try {
            TargetDataLine opened = openLineForMixer(info.identifier.name, dataInfo);
            if (opened == null) {
                opened = (TargetDataLine) AudioSystem.getLine(dataInfo);
            }
            int bufferBytes = Math.max(bufferSamples * 2, (format.sampleRate / 10) * 2 * format.channels.channels);
            opened.open(jsFormat, bufferBytes);
            this.line = opened;
            this.started = false;
        } catch (Exception e) {
            throw new AudioDeviceException("Failed to open capture device " + info.name + ": " + e.getMessage());
        }
    }

    private static TargetDataLine openLineForMixer(String mixerName, DataLine.Info dataInfo) {
        if (mixerName == null || mixerName.isEmpty() || "Default".equals(mixerName)) {
            return null;
        }
        for (Mixer.Info mixerInfo : AudioSystem.getMixerInfo()) {
            if (mixerInfo.getName().equals(mixerName)) {
                try {
                    Mixer mixer = AudioSystem.getMixer(mixerInfo);
                    if (mixer.isLineSupported(dataInfo)) {
                        return (TargetDataLine) mixer.getLine(dataInfo);
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    public void start() {
        if (!isOpen()) throw new IllegalStateException("Device is not open");
        line.start();
        started = true;
    }

    public int availableSamples() {
        if (!isOpen() || !started) return 0;
        return line.available() / 2;
    }

    public void read(short[] samples, int count) {
        if (!isOpen()) throw new IllegalStateException("Device is not open");
        int bytesNeeded = count * 2;
        if (rawBuffer == null || rawBuffer.length < bytesNeeded) {
            rawBuffer = new byte[bytesNeeded];
        }
        int read = 0;
        while (read < bytesNeeded) {
            int n = line.read(rawBuffer, read, bytesNeeded - read);
            if (n <= 0) break;
            read += n;
        }
        int samplesRead = read / 2;
        for (int i = 0; i < samplesRead; i++) {
            samples[i] = (short) ((rawBuffer[2 * i] & 0xFF) | (rawBuffer[2 * i + 1] << 8));
        }
        for (int i = samplesRead; i < count; i++) {
            samples[i] = 0;
        }
    }

    public boolean isOpen() {
        return line != null && line.isOpen();
    }

    public void close() {
        started = false;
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
