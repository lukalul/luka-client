package dev.labyvc.audio.device;

import java.util.ArrayList;
import java.util.List;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;

public final class AudioDeviceManager {
    public final List<DeviceInfo> inputDevices = new ArrayList<>();
    public final List<DeviceInfo> outputDevices = new ArrayList<>();

    public AudioDevice createDevice(DeviceInfo info) {
        switch (info.type) {
            case INPUT: return new JavaSoundCaptureDevice(info);
            case OUTPUT: return new JavaSoundOutputDevice(info);
            default: throw new IllegalArgumentException("Unknown device type: " + info.type);
        }
    }

    public List<DeviceInfo> getDevices(DeviceType type) {
        switch (type) {
            case INPUT: return inputDevices;
            case OUTPUT: return outputDevices;
            default: throw new IllegalArgumentException("Unknown device type: " + type);
        }
    }

    public List<DeviceInfo> enumerate(DeviceType type, AudioFormat format) {
        List<DeviceInfo> result = new ArrayList<>();
        javax.sound.sampled.AudioFormat jsFormat = new javax.sound.sampled.AudioFormat(
                format.sampleRate, 16, format.channels.channels, true, false);
        Class<?> lineClass = type == DeviceType.INPUT ? TargetDataLine.class : SourceDataLine.class;
        DataLine.Info lineInfo = new DataLine.Info(lineClass, jsFormat);

        if (AudioSystem.isLineSupported(lineInfo)) {
            result.add(new DeviceInfo(this, new DeviceIdentifier("javasound", "Default"), "System Default", type, format));
        }

        for (Mixer.Info mixerInfo : AudioSystem.getMixerInfo()) {
            try {
                Mixer mixer = AudioSystem.getMixer(mixerInfo);
                if (mixer.isLineSupported(lineInfo)) {
                    String rawName = mixerInfo.getName();
                    if (rawName == null || rawName.isEmpty()) continue;
                    if (rawName.toLowerCase().contains("port ")) continue;
                    DeviceInfo info = new DeviceInfo(this, new DeviceIdentifier("javasound", rawName), rawName, type, format);
                    if (!result.contains(info)) {
                        result.add(info);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return result;
    }

    public void refreshInputDevices(AudioFormat format) {
        for (DeviceInfo device : enumerate(DeviceType.INPUT, format)) {
            if (!inputDevices.contains(device)) inputDevices.add(device);
        }
    }

    public void refreshOutputDevices(AudioFormat format) {
        for (DeviceInfo device : enumerate(DeviceType.OUTPUT, format)) {
            if (!outputDevices.contains(device)) outputDevices.add(device);
        }
    }
}
