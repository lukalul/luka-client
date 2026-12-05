package dev.labyvc.luka;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import dev.labyvc.InputActivationMode;
import dev.labyvc.LabyVcMod;
import dev.labyvc.VoiceChatModule;
import dev.labyvc.VoiceChatSettings;
import dev.labyvc.audio.device.DeviceInfo;
import dev.labyvc.audio.device.DeviceType;
import dev.labyvc.gui.VoiceChatHud;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;

/**
 * Native Luka Client (CBUI) module card and movable HUD box for LabyMod Voice Chat.
 * Loaded only when {@code cbui} is present.
 */
public final class LukaVoiceChatModule extends AbstractHudModule {
    public static LukaVoiceChatModule INSTANCE;

    private final Setting.Choice inputDevice;
    private final Setting.Slider micVolume;
    private final Setting.Toggle micTester;
    private final Setting.Choice inputActivation;
    private final Setting.Key pushToTalk;

    private final Setting.Choice outputDevice;
    private final Setting.Slider speakerVolume;
    private final Setting.Toggle stereoSound;
    private final Setting.Slider proximity;
    private final Setting.Toggle volumeCompressor;
    private final Setting.Toggle noiseSuppression;

    private final Setting.Toggle realisticEnabled;
    private final Setting.Toggle echo;
    private final Setting.Toggle muffle;

    private final Setting.Toggle displayAllPlayers;
    private final Setting.Toggle speakingIcon;
    private final Setting.Toggle iconOnlyWhenSpeaking;
    private final Setting.Toggle useBackupServer;
    private final Setting.Toggle reconnectNow;

    private final List<DeviceInfo> inputChoices = new ArrayList<>();
    private final List<DeviceInfo> outputChoices = new ArrayList<>();

    private String appliedInputChoice = "";
    private String appliedOutputChoice = "";
    private boolean initializedSync;

    public LukaVoiceChatModule() {
        super("Voice Chat", false, Anchor.TOP_LEFT, 8, 8, 140, 28);
        LabyVcMod.ensureBootstrapped();
        INSTANCE = this;

        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        VoiceChatSettings s = mod.settings;
        super.enabled(s.enabled);
        background.setDefault(false);
        background.set(false);

        List<String> inNames = enumerateNames(DeviceType.INPUT, inputChoices);
        String defaultIn = inNames.get(0);
        inputDevice = grouped("Microphone", add(Setting.tip(
                new Setting.Choice("Input device", defaultIn, inNames.toArray(new String[0])),
                "Audio capture device (microphone)")));
        micVolume = grouped("Microphone", add(new Setting.Slider("Mic volume", s.microphoneVolume, 0, 200, 5, "Microphone gain (%)")));
        micTester = grouped("Microphone", add(new Setting.Toggle("Mic tester", s.micTester, "Loop your mic back locally to test levels")));
        inputActivation = grouped("Microphone", add(Setting.tip(
                new Setting.Choice("Input activation", s.inputActivation.displayName, "Push", "Detect", "Always"),
                "Push to talk, voice detection, or always on")));
        pushToTalk = grouped("Microphone", add(Setting.showWhen(
                new Setting.Key("Push to talk", s.pushToTalkKey, "Hold to talk when Input activation is Push"),
                () -> "Push".equals(inputActivation.get()))));
        pushToTalk.bind(new Setting.Key.Binding() {
            @Override public int get() { return VoiceChatModule.INSTANCE.settings.pushToTalkKey; }
            @Override public void set(int key) {
                VoiceChatModule.INSTANCE.settings.pushToTalkKey = key;
                if (VoiceChatModule.INSTANCE.pushToTalkBinding != null) {
                    VoiceChatModule.INSTANCE.pushToTalkBinding.setKeyCode(key);
                    net.minecraft.client.settings.KeyBinding.resetKeyBindingArrayAndHash();
                }
                VoiceChatModule.INSTANCE.settings.save();
            }
        });

        List<String> outNames = enumerateNames(DeviceType.OUTPUT, outputChoices);
        String defaultOut = outNames.get(0);
        outputDevice = grouped("Speaker", add(Setting.tip(
                new Setting.Choice("Output device", defaultOut, outNames.toArray(new String[0])),
                "Audio playback device (speakers / headphones)")));
        speakerVolume = grouped("Speaker", add(new Setting.Slider("Speaker volume", s.speakerVolume, 0, 200, 5, "Playback volume (%)")));
        stereoSound = grouped("Speaker", add(new Setting.Toggle("Stereo sound", s.stereoSound, "Directional left/right audio panning")));
        proximity = grouped("Speaker", add(new Setting.Slider("Proximity", s.proximity, 8, 32, 1, "Proximity voice range in blocks")));
        volumeCompressor = grouped("Speaker", add(new Setting.Toggle("Volume compressor", s.volumeCompressor, "Automatic gain normalization")));
        noiseSuppression = grouped("Speaker", add(new Setting.Toggle("Noise suppression", s.noiseSuppression, "Suppress background mic noise")));

        realisticEnabled = grouped("Realistic Sound", add(new Setting.Toggle("Realistic sound", s.realisticEnabled, "Cave echo and wall muffling")));
        echo = grouped("Realistic Sound", add(Setting.showWhen(
                new Setting.Toggle("Echo", s.echo, "Underground cave reverb"),
                realisticEnabled::get)));
        muffle = grouped("Realistic Sound", add(Setting.showWhen(
                new Setting.Toggle("Muffle", s.muffle, "Muffle voices through blocks and water"),
                realisticEnabled::get)));

        displayAllPlayers = grouped("HUD", add(new Setting.Toggle("Display all players", s.displayAllPlayers, "Show all nearby players in the Voice Chat HUD")));
        speakingIcon = grouped("HUD", add(new Setting.Toggle("Speaking icon", s.showSpeakingIcon, "Show microphone/status icon in the corner")));
        iconOnlyWhenSpeaking = grouped("HUD", add(Setting.showWhen(
                new Setting.Toggle("Icon only speaking", s.iconOnlyWhenSpeaking, "Only show the corner icon while you are speaking"),
                speakingIcon::get)));

        useBackupServer = grouped("Connection", adv(new Setting.Toggle("Use backup server", s.useBackupServer, "Connect via voice2.labymod.net")));
        reconnectNow = grouped("Connection", adv(new Setting.Toggle("Reconnect now", false, "Toggle to force a fresh connection")));

        appliedInputChoice = inputDevice.get();
        appliedOutputChoice = outputDevice.get();
        LukaBridgeImpl.markRegistered(this);
    }

    private static List<String> enumerateNames(DeviceType type, List<DeviceInfo> outList) {
        List<String> names = new ArrayList<>();
        try {
            VoiceChatModule mod = VoiceChatModule.INSTANCE;
            mod.getAudioManager().refresh(type);
            List<DeviceInfo> devices = mod.getAudioManager().getDevices(type);
            outList.addAll(devices);
            for (DeviceInfo d : devices) {
                if (!names.contains(d.name)) names.add(d.name);
            }
        } catch (Throwable ignored) {
        }
        if (names.isEmpty()) names.add("System Default");
        return names;
    }

    @Override
    public void enabled(boolean value) {
        super.enabled(value);
        if (VoiceChatModule.INSTANCE != null && VoiceChatModule.INSTANCE.settings.enabled != value) {
            VoiceChatModule.INSTANCE.setEnabled(value);
        }
    }

    @Override
    protected boolean padded() {
        return background.get();
    }

    @Override
    protected boolean nothingToShow() {
        return !enabled() || !hudVisible() || VoiceChatHud.collectEntries(mc, false).isEmpty();
    }

    @Override
    public void tick() {
        syncFromCard();
    }

    public void syncFromCard() {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null) return;
        VoiceChatSettings s = mod.settings;

        boolean cardOn = userEnabled();
        if (!initializedSync) {
            initializedSync = true;
            if (s.enabled != cardOn) {
                mod.setEnabled(cardOn);
            }
        } else if (s.enabled != cardOn) {
            mod.setEnabled(cardOn);
        }

        s.hudEnabled = hudVisible();
        s.microphoneVolume = Math.round(micVolume.get());
        s.micTester = micTester.get();
        s.speakerVolume = Math.round(speakerVolume.get());
        s.stereoSound = stereoSound.get();
        s.proximity = Math.round(proximity.get());
        s.volumeCompressor = volumeCompressor.get();
        s.noiseSuppression = noiseSuppression.get();
        s.realisticEnabled = realisticEnabled.get();
        s.echo = echo.get();
        s.muffle = muffle.get();
        s.displayAllPlayers = displayAllPlayers.get();
        s.showSpeakingIcon = speakingIcon.get();
        s.iconOnlyWhenSpeaking = iconOnlyWhenSpeaking.get();
        s.pushToTalkKey = pushToTalk.code();

        String act = inputActivation.get();
        if ("Detect".equalsIgnoreCase(act)) s.inputActivation = InputActivationMode.DETECT;
        else if ("Always".equalsIgnoreCase(act)) s.inputActivation = InputActivationMode.ALWAYS;
        else s.inputActivation = InputActivationMode.PUSH;

        if (s.useBackupServer != useBackupServer.get()) {
            s.useBackupServer = useBackupServer.get();
            s.save();
            mod.reconnect();
        }

        if (reconnectNow.get()) {
            reconnectNow.set(false);
            mod.reconnect();
        }

        String inChoice = inputDevice.get();
        if (inChoice != null && !inChoice.equals(appliedInputChoice)) {
            appliedInputChoice = inChoice;
            for (DeviceInfo d : inputChoices) {
                if (d.name.equals(inChoice)) {
                    try {
                        mod.getAudioManager().selectDevice(DeviceType.INPUT, d.identifier.toString());
                    } catch (Exception ignored) {}
                    break;
                }
            }
        }

        String outChoice = outputDevice.get();
        if (outChoice != null && !outChoice.equals(appliedOutputChoice)) {
            appliedOutputChoice = outChoice;
            for (DeviceInfo d : outputChoices) {
                if (d.name.equals(outChoice)) {
                    try {
                        mod.getAudioManager().selectDevice(DeviceType.OUTPUT, d.identifier.toString());
                    } catch (Exception ignored) {}
                    break;
                }
            }
        }
    }

    public void pushEnabledToCard(boolean on) {
        if (userEnabled() != on) {
            super.enabled(on);
        }
    }

    @Override
    protected void draw(float partialTicks, boolean editor) {
        Minecraft mc = Minecraft.getMinecraft();
        List<VoiceChatHud.Entry> entries = VoiceChatHud.collectEntries(mc, editor);
        if (entries.isEmpty()) {
            size(0f, 0f);
            return;
        }

        int lh = lineHeight();
        float maxW = 0f;
        for (VoiceChatHud.Entry e : entries) {
            float needed = VoiceChatHud.NAME_OFFSET_X + textWidth(e.name);
            if (needed > maxW) maxW = needed;
        }
        float totalH = entries.size() * VoiceChatHud.ROW_STEP - (VoiceChatHud.ROW_STEP - VoiceChatHud.HEAD_BOX);
        size(maxW, totalH);

        int cy = 0;
        for (VoiceChatHud.Entry e : entries) {
            VoiceChatHud.drawPlayerHead(mc, e.skin, 0, cy, e.talking, e.muted);
            text(e.name, VoiceChatHud.NAME_OFFSET_X, cy + (VoiceChatHud.HEAD_BOX - lh) * 0.5f, textColor.get());
            cy += VoiceChatHud.ROW_STEP;
        }
    }
}
