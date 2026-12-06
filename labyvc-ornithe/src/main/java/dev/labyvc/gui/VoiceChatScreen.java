package dev.labyvc.gui;

import dev.labyvc.InputActivationMode;
import dev.labyvc.VoiceChatModule;
import dev.labyvc.VoiceChatSettings;
import dev.labyvc.audio.device.DeviceInfo;
import dev.labyvc.audio.device.DeviceType;
import dev.labyvc.util.ChatNotify;
import java.util.List;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

/**
 * Standalone settings GUI opened via {@code /labyvc} or {@code /labyvc gui}.
 */
public final class VoiceChatScreen extends GuiScreen {
    private boolean listeningForKey;
    private int panelTop;
    private int panelBottom;
    private int colLeft;
    private int colRight;
    private int sec1Y;
    private int sec2Y;
    private int sec3Y;

    @Override
    public void initGui() {
        buttonList.clear();
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        VoiceChatSettings s = mod.settings;

        int bw = 156;
        int bh = 18;
        int gutter = 16;
        int row = 20;

        colLeft = width / 2 - bw - gutter / 2;
        colRight = width / 2 + gutter / 2;

        int totalNeeded = 244;
        int top = Math.max(8, (height - totalNeeded) / 2);
        panelTop = top;

        int y = top + 28;
        sec1Y = y;
        y += 10;
        buttonList.add(new GuiButton(1, colLeft, y, bw, bh, "Voice Chat: " + onOff(s.enabled)));
        buttonList.add(new GuiButton(2, colRight, y, bw, bh, "Mic Tester: " + onOff(s.micTester)));
        y += row;

        buttonList.add(new GuiButton(3, colLeft, y, bw, bh, "Activation: " + s.inputActivation.displayName));
        buttonList.add(new GuiButton(4, colRight, y, bw, bh,
                listeningForKey ? "PTT Key: > Press Key <" : "PTT Key: " + keyName(s.pushToTalkKey)));
        y += row;

        buttonList.add(new GuiButton(5, colLeft, y, bw, bh, "Mic: " + shortName(currentDeviceName(DeviceType.INPUT), 16)));
        buttonList.add(new GuiButton(6, colRight, y, bw, bh, "Mic Vol: " + s.microphoneVolume + "%"));
        y += row + 5;

        sec2Y = y;
        y += 10;
        buttonList.add(new GuiButton(7, colLeft, y, bw, bh, "Speaker: " + shortName(currentDeviceName(DeviceType.OUTPUT), 14)));
        buttonList.add(new GuiButton(8, colRight, y, bw, bh, "Speaker Vol: " + s.speakerVolume + "%"));
        y += row;

        buttonList.add(new GuiButton(9, colLeft, y, bw, bh, "Proximity: " + s.proximity + "m"));
        buttonList.add(new GuiButton(10, colRight, y, bw, bh, "Stereo: " + onOff(s.stereoSound)));
        y += row;

        buttonList.add(new GuiButton(11, colLeft, y, bw, bh, "Compressor: " + onOff(s.volumeCompressor)));
        buttonList.add(new GuiButton(12, colRight, y, bw, bh, "Noise Supp: " + onOff(s.noiseSuppression)));
        y += row;

        buttonList.add(new GuiButton(13, colLeft, y, bw, bh, "Realistic: " + onOff(s.realisticEnabled)));
        buttonList.add(new GuiButton(14, colRight, y, bw, bh, "HUD: " + onOff(s.hudEnabled) + (s.displayAllPlayers ? " (All)" : "")));
        y += row + 5;

        sec3Y = y;
        y += 10;
        buttonList.add(new GuiButton(17, colLeft, y, bw, bh, "Move HUD"));
        buttonList.add(new GuiButton(18, colRight, y, bw, bh,
                "Icon: " + (s.showSpeakingIcon ? (s.iconOnlyWhenSpeaking ? "\u00a7aSpeaking\u00a7r" : "\u00a7aStatus\u00a7r") : "\u00a7cOFF\u00a7r")));
        y += row;

        buttonList.add(new GuiButton(15, colLeft, y, bw, bh, "Server: " + (s.useBackupServer ? "Backup (voice2)" : "Main (voice)")));
        buttonList.add(new GuiButton(16, colRight, y, bw, bh, "Reconnect Now"));
        y += row;

        buttonList.add(new GuiButton(99, width / 2 - bw / 2, y, bw, bh, "Done"));
        panelBottom = Math.min(height - 6, y + bh + 8);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        VoiceChatSettings s = mod.settings;
        switch (button.id) {
            case 1:
                mod.setEnabled(!s.enabled);
                break;
            case 2:
                s.micTester = !s.micTester;
                if (s.micTester) mod.getAudioManager();
                s.save();
                break;
            case 3:
                InputActivationMode[] modes = InputActivationMode.values();
                s.inputActivation = modes[(s.inputActivation.ordinal() + 1) % modes.length];
                s.save();
                break;
            case 4:
                listeningForKey = !listeningForKey;
                break;
            case 5:
                cycleDevice(DeviceType.INPUT);
                break;
            case 6:
                s.microphoneVolume = (s.microphoneVolume + 25) > 200 ? 0 : (s.microphoneVolume + 25);
                s.save();
                break;
            case 7:
                cycleDevice(DeviceType.OUTPUT);
                break;
            case 8:
                s.speakerVolume = (s.speakerVolume + 25) > 200 ? 0 : (s.speakerVolume + 25);
                s.save();
                break;
            case 9:
                s.proximity = (s.proximity + 4) > 32 ? 8 : (s.proximity + 4);
                s.save();
                break;
            case 10:
                s.stereoSound = !s.stereoSound;
                s.save();
                break;
            case 11:
                s.volumeCompressor = !s.volumeCompressor;
                s.save();
                break;
            case 12:
                s.noiseSuppression = !s.noiseSuppression;
                s.save();
                break;
            case 13:
                s.realisticEnabled = !s.realisticEnabled;
                s.save();
                break;
            case 14:
                if (!s.hudEnabled) {
                    s.hudEnabled = true;
                    s.displayAllPlayers = false;
                } else if (!s.displayAllPlayers) {
                    s.displayAllPlayers = true;
                } else {
                    s.hudEnabled = false;
                    s.displayAllPlayers = false;
                }
                s.save();
                break;
            case 15:
                s.useBackupServer = !s.useBackupServer;
                s.save();
                mod.reconnect();
                break;
            case 16:
                mod.reconnect();
                break;
            case 17:
                mc.displayGuiScreen(new VoiceChatHudMoveScreen(this));
                return;
            case 18:
                if (!s.showSpeakingIcon) {
                    s.showSpeakingIcon = true;
                    s.iconOnlyWhenSpeaking = true;
                } else if (s.iconOnlyWhenSpeaking) {
                    s.iconOnlyWhenSpeaking = false;
                } else {
                    s.showSpeakingIcon = false;
                    s.iconOnlyWhenSpeaking = true;
                }
                s.save();
                break;
            case 99:
                mc.displayGuiScreen(null);
                return;
        }
        initGui();
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        if (listeningForKey) {
            VoiceChatModule mod = VoiceChatModule.INSTANCE;
            int code = keyCode == Keyboard.KEY_ESCAPE ? 0 : keyCode;
            mod.settings.pushToTalkKey = code;
            if (mod.pushToTalkBinding != null) {
                mod.pushToTalkBinding.setKeyCode(code);
                net.minecraft.client.settings.KeyBinding.resetKeyBindingArrayAndHash();
                mc.gameSettings.saveOptions();
            }
            mod.settings.save();
            listeningForKey = false;
            initGui();
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        int panelLeft = colLeft - 10;
        int panelRight = colRight + 156 + 10;
        drawRect(panelLeft, panelTop, panelRight, panelBottom, 0x700B0810);

        drawCenteredString(fontRendererObj, "\u00a7dLabyMod Voice Chat \u00a78by 0ryz", width / 2, panelTop + 6, 0xFFFFFF);
        drawCenteredString(fontRendererObj, "\u00a77Status: \u00a7f" + VoiceChatHud.connectionStatus()
                + "  \u00a78|  \u00a77Command: \u00a7f/labyvc", width / 2, panelTop + 16, 0xAAAAAA);

        drawString(fontRendererObj, "\u00a7dMICROPHONE", colLeft, sec1Y, 0xFFB57BFF);
        drawString(fontRendererObj, "\u00a7dSPEAKER & AUDIO", colLeft, sec2Y, 0xFFB57BFF);
        drawString(fontRendererObj, "\u00a7dHUD & CONNECTION", colLeft, sec3Y, 0xFFB57BFF);

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private void cycleDevice(DeviceType type) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        try {
            mod.getAudioManager().refresh(type);
            List<DeviceInfo> list = mod.getAudioManager().getDevices(type);
            if (list.isEmpty()) {
                ChatNotify.error("No " + type.name().toLowerCase() + " devices found.");
                return;
            }
            String current = type == DeviceType.INPUT ? mod.settings.selectedInputDevice : mod.settings.selectedOutputDevice;
            int idx = 0;
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).identifier.toString().equals(current)) {
                    idx = (i + 1) % list.size();
                    break;
                }
            }
            mod.getAudioManager().selectDevice(type, list.get(idx).identifier.toString());
            mod.settings.save();
        } catch (Exception e) {
            ChatNotify.error("Couldn't switch device: " + e.getMessage());
        }
    }

    private String currentDeviceName(DeviceType type) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod.audioManager == null) return "Default";
        if (type == DeviceType.INPUT && mod.audioManager.captureDevice != null) {
            return mod.audioManager.captureDevice.info.name;
        }
        if (type == DeviceType.OUTPUT && mod.audioManager.outputDevice != null) {
            return mod.audioManager.outputDevice.info.name;
        }
        return "Default";
    }

    private static String onOff(boolean v) { return v ? "\u00a7aON\u00a7r" : "\u00a7cOFF\u00a7r"; }

    private static String keyName(int code) {
        return code == 0 ? "NONE" : (code < 0 ? "MOUSE" + (code + 101) : Keyboard.getKeyName(code));
    }

    private static String shortName(String s, int max) {
        if (s == null) return "Default";
        return s.length() <= max ? s : s.substring(0, max - 2) + "..";
    }
}
