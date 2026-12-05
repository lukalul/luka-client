package dev.labyvc.audio;

import dev.labyvc.VoiceChatModule;
import dev.labyvc.audio.device.AudioDevice;
import dev.labyvc.audio.device.AudioDeviceException;
import dev.labyvc.audio.device.AudioDeviceManager;
import dev.labyvc.audio.device.AudioFormat;
import dev.labyvc.audio.device.ChannelMode;
import dev.labyvc.audio.device.DeviceIdentifier;
import dev.labyvc.audio.device.DeviceInfo;
import dev.labyvc.audio.device.DeviceType;
import dev.labyvc.audio.device.JavaSoundCaptureDevice;
import dev.labyvc.audio.device.JavaSoundOutputDevice;
import dev.labyvc.util.LogLevel;
import dev.labyvc.util.MinecraftInstance;
import dev.labyvc.util.ModLog;
import java.util.ArrayList;
import java.util.List;

public final class VoiceAudioManager implements MinecraftInstance {
    public final List<AudioDeviceManager> backends = new ArrayList<>();
    public final AudioFormat captureFormat = new AudioFormat(ChannelMode.MONO, 48000);
    public final AudioFormat outputFormat = new AudioFormat(ChannelMode.STEREO, 48000);
    public final MicrophoneWorker microphone;
    public final SpeakerWorker speaker;
    public JavaSoundCaptureDevice captureDevice;
    public JavaSoundOutputDevice outputDevice;

    public VoiceAudioManager() {
        microphone = new MicrophoneWorker(this, 960);
        speaker = new SpeakerWorker(this, 960);
        backends.clear();
        backends.add(new AudioDeviceManager());
        selectInitialDevices();
    }

    public void refresh(DeviceType type) {
        switch (type) {
            case INPUT: refreshInput(); break;
            case OUTPUT: refreshOutput(); break;
        }
    }

    public boolean isMicrophoneReady() {
        return captureDevice != null && captureDevice.isOpen() && microphone.loopFuture != null
                && !microphone.loopFuture.isDone() && microphone.isEncoderOpen();
    }

    public void setCaptureDevice(JavaSoundCaptureDevice device) throws AudioDeviceException {
        if (captureDevice != null && captureDevice.info.equals(device.info)) return;
        if (captureDevice != null && captureDevice.isOpen()) {
            JavaSoundCaptureDevice old = captureDevice;
            microphone.tasks.add(() -> {
                try {
                    if (old.isOpen()) old.close();
                } catch (Exception ignored) { }
            });
        }
        try {
            captureDevice = device;
            VoiceChatModule.INSTANCE.settings.selectedInputDevice = device.info.identifier.toString();
            reopenCapture(device);
        } catch (AudioDeviceException exception) {
            captureDevice = null;
            throw exception;
        }
    }

    public void setOutputDevice(JavaSoundOutputDevice device) throws AudioDeviceException {
        if (outputDevice != null && outputDevice.info.equals(device.info)) return;
        if (outputDevice != null && outputDevice.isOpen()) {
            JavaSoundOutputDevice old = outputDevice;
            speaker.tasks.add(() -> {
                try { old.close(); } catch (Exception ignored) { }
            });
        }
        try {
            outputDevice = device;
            VoiceChatModule.INSTANCE.settings.selectedOutputDevice = device.info.identifier.toString();
            reopenOutput(device);
        } catch (AudioDeviceException exception) {
            outputDevice = null;
            throw exception;
        }
    }

    public void setDevice(AudioDevice device) throws AudioDeviceException {
        if (device instanceof JavaSoundCaptureDevice) setCaptureDevice((JavaSoundCaptureDevice) device);
        else setOutputDevice((JavaSoundOutputDevice) device);
    }

    public AudioDeviceManager getBackend(String id) {
        if ("javasound".equals(id) && !backends.isEmpty()) return backends.get(0);
        return null;
    }

    public DeviceInfo findDevice(DeviceType type, String identifier) {
        if (identifier == null || identifier.isEmpty()) return null;
        String[] parts = identifier.split(":", 2);
        if (parts.length != 2) {
            for (AudioDeviceManager backend : backends)
                for (DeviceInfo device : backend.getDevices(type))
                    if (device.identifier.toString().equals(identifier) || device.name.equalsIgnoreCase(identifier)) return device;
            return null;
        }
        AudioDeviceManager backend = getBackend(parts[0]);
        if (backend == null) return null;
        for (DeviceInfo device : backend.getDevices(type)) if (device.identifier.name.equals(parts[1])) return device;
        return null;
    }

    public void reopenCapture(JavaSoundCaptureDevice device) throws AudioDeviceException {
        if (!device.isOpen()) device.open(captureFormat, 500 * captureFormat.channels.channels * (captureFormat.sampleRate / 1000));
        mc.addScheduledTask(microphone::initialize);
    }

    public void reopenOutput(JavaSoundOutputDevice device) throws AudioDeviceException {
        if (!device.isOpen()) device.open(outputFormat);
        mc.addScheduledTask(() -> {
            synchronized (speaker) {
                if (speaker.loopFuture != null && !speaker.loopFuture.isDone()) return;
                if (speaker.loopFuture != null) speaker.loopFuture.cancel(true);
                speaker.start();
            }
        });
    }

    public List<DeviceInfo> getDevices(DeviceType type) {
        List<DeviceInfo> devices = new ArrayList<>();
        for (AudioDeviceManager backend : backends) devices.addAll(backend.getDevices(type));
        return devices;
    }

    public void selectDevice(DeviceType type, String identifier) throws AudioDeviceException {
        DeviceInfo info = findDevice(type, identifier);
        if (info == null) throw new IllegalArgumentException("Device with identifier " + identifier + " not found");
        if (info.type != type) throw new IllegalArgumentException("Device with identifier " + identifier + " is not an " + type + " device");
        AudioDevice current = type == DeviceType.INPUT ? captureDevice : outputDevice;
        if (current != null) {
            DeviceInfo currentInfo = current instanceof JavaSoundCaptureDevice
                    ? ((JavaSoundCaptureDevice) current).info
                    : ((JavaSoundOutputDevice) current).info;
            if (currentInfo.equals(info)) return;
        }
        setDevice(info.manager.createDevice(info));
    }

    public void refreshInput() {
        for (AudioDeviceManager backend : backends) {
            backend.inputDevices.clear();
            backend.refreshInputDevices(captureFormat);
        }
        if (captureDevice != null && !isMicrophoneReady()) {
            try {
                reopenCapture(captureDevice);
            } catch (Exception exception) {
                ModLog.log(LogLevel.ERROR, true, "Failed to reopen capture device: {}", exception);
                captureDevice = null;
            }
        }
    }

    public void applySelection(DeviceType type, String identifier) throws AudioDeviceException { selectDevice(type, identifier); }

    public void refreshOutput() {
        for (AudioDeviceManager backend : backends) {
            backend.outputDevices.clear();
            backend.refreshOutputDevices(outputFormat);
        }
        if (outputDevice != null && (!outputDevice.isOpen()
                || speaker.loopFuture == null || speaker.loopFuture.isDone())) {
            try {
                reopenOutput(outputDevice);
            } catch (Exception exception) {
                ModLog.log(LogLevel.ERROR, true, "Failed to reopen output device: {}", exception);
                outputDevice = null;
            }
        }
    }

    public DeviceInfo getDefaultDevice(DeviceType type) {
        if (backends.isEmpty()) return null;
        return new DeviceInfo(backends.get(0), new DeviceIdentifier("javasound", "Default"), "System Default",
                type, type == DeviceType.INPUT ? captureFormat : outputFormat);
    }

    public void refreshAll() { refreshInput(); refreshOutput(); }

    public void selectInitialDevices() {
        refreshAll();
        try {
            String savedOut = VoiceChatModule.INSTANCE.settings.selectedOutputDevice;
            List<DeviceInfo> outputs = getDevices(DeviceType.OUTPUT);
            if (savedOut != null && !savedOut.isEmpty() && findDevice(DeviceType.OUTPUT, savedOut) != null) {
                applySelection(DeviceType.OUTPUT, savedOut);
            } else if (!outputs.isEmpty()) {
                applySelection(DeviceType.OUTPUT, outputs.get(0).identifier.toString());
            }
        } catch (Exception ignored) { }
        try {
            String savedIn = VoiceChatModule.INSTANCE.settings.selectedInputDevice;
            List<DeviceInfo> inputs = getDevices(DeviceType.INPUT);
            if (savedIn != null && !savedIn.isEmpty() && findDevice(DeviceType.INPUT, savedIn) != null) {
                applySelection(DeviceType.INPUT, savedIn);
            } else if (!inputs.isEmpty()) {
                applySelection(DeviceType.INPUT, inputs.get(0).identifier.toString());
            }
        } catch (Exception ignored) { }
        refreshAll();
    }
}
