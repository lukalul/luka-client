package dev.labyvc.command;

import dev.labyvc.InputActivationMode;
import dev.labyvc.LabyVcMod;
import dev.labyvc.VoiceChatModule;
import dev.labyvc.audio.device.DeviceInfo;
import dev.labyvc.audio.device.DeviceType;
import dev.labyvc.gui.VoiceChatHud;
import dev.labyvc.util.ChatNotify;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;

/**
 * Client-side {@code /labyvc} command.
 */
public final class LabyVcCommand {
    private static final String[] ROOT_SUBS = {
        "help", "gui", "move", "toggle", "on", "off", "status", "reconnect",
        "mute", "mic", "speaker", "hud", "server"
    };

    private LabyVcCommand() {}

    public static boolean handleOutgoingChat(String message) {
        if (message == null) return false;
        String trimmed = message.trim();
        if (!trimmed.equalsIgnoreCase("/labyvc") && !trimmed.toLowerCase(Locale.ROOT).startsWith("/labyvc ")) {
            return false;
        }
        String rest = trimmed.length() <= 7 ? "" : trimmed.substring(7).trim();
        String[] args = rest.isEmpty() ? new String[0] : rest.split("\\s+");
        execute(args);
        return true;
    }

    public static void execute(String[] args) {
        VoiceChatModule mod = VoiceChatModule.INSTANCE;
        if (mod == null) return;
        try {
            if (args.length == 0) {
                openGui(false);
                return;
            }
            String sub = args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "gui":
                    openGui(true);
                    return;
                case "move":
                    LabyVcMod.requestMoveHud();
                    return;
                case "help":
                    printHelp();
                    return;
                case "toggle":
                    mod.setEnabled(!mod.isEnabled());
                    ChatNotify.info("Voice Chat is now " + (mod.isEnabled() ? "\u00a7aenabled" : "\u00a7cdisabled"));
                    return;
                case "on":
                    mod.setEnabled(true);
                    ChatNotify.info("Voice Chat \u00a7aenabled");
                    return;
                case "off":
                    mod.setEnabled(false);
                    ChatNotify.info("Voice Chat \u00a7cdisabled");
                    return;
                case "status":
                    printStatus(mod);
                    return;
                case "reconnect":
                    mod.reconnect();
                    ChatNotify.info("Reconnecting to LabyMod Voice Chat...");
                    return;
                case "mute":
                    handleMute(mod, args);
                    return;
                case "mic":
                    handleMic(mod, args);
                    return;
                case "speaker":
                    handleSpeaker(mod, args);
                    return;
                case "hud":
                    handleHud(mod, args);
                    return;
                case "server":
                    handleServer(mod, args);
                    return;
                default:
                    ChatNotify.error("Unknown subcommand '" + args[0] + "'. Use /labyvc help");
            }
        } catch (Throwable t) {
            ChatNotify.error("Command failed: " + t.getMessage());
        }
    }

    private static void openGui(boolean forceStandalone) {
        LabyVcMod.requestOpenScreen(forceStandalone);
    }

    private static void printHelp() {
        ChatNotify.info("\u00a7f/labyvc \u00a77- Open settings GUI (\u00a7f/labyvc move\u00a77 to move HUD)");
        ChatNotify.info("\u00a7f/labyvc toggle|on|off|status|reconnect");
        ChatNotify.info("\u00a7f/labyvc mute <player>");
        ChatNotify.info("\u00a7f/labyvc mic list|<idx/name>|vol <0-200>|mode <push|detect|always>|test|denoise");
        ChatNotify.info("\u00a7f/labyvc speaker list|<idx/name>|vol <0-200>|stereo|proximity <8-32>|compressor|realistic|echo|muffle");
        ChatNotify.info("\u00a7f/labyvc hud [toggle|all|icon|iconmode|move|pos <x> <y>|iconpos <x> <y>|reset] \u00a78| \u00a7f/labyvc server [main|backup]");
    }

    private static void printStatus(VoiceChatModule mod) {
        String mic = mod.audioManager != null && mod.audioManager.captureDevice != null
                ? mod.audioManager.captureDevice.info.name : "Not initialized";
        String spk = mod.audioManager != null && mod.audioManager.outputDevice != null
                ? mod.audioManager.outputDevice.info.name : "Not initialized";
        ChatNotify.info("Status: \u00a7f" + VoiceChatHud.connectionStatus()
                + " \u00a77| Mode: \u00a7f" + mod.settings.inputActivation.displayName
                + " \u00a77| Server: \u00a7f" + (mod.settings.useBackupServer ? "voice2.labymod.net" : "voice.labymod.net"));
        ChatNotify.info("Mic: \u00a7f" + mic + " \u00a77(" + mod.settings.microphoneVolume + "%) | Speaker: \u00a7f" + spk + " \u00a77(" + mod.settings.speakerVolume + "%)");
    }

    private static void handleMute(VoiceChatModule mod, String[] args) {
        if (args.length < 2) {
            ChatNotify.error("Usage: /labyvc mute <player>");
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.thePlayer.sendQueue == null) return;
        NetworkPlayerInfo info = mc.thePlayer.sendQueue.getPlayerInfo(args[1]);
        if (info == null || info.getGameProfile() == null) {
            ChatNotify.error("Couldn't find player '" + args[1] + "'.");
            return;
        }
        boolean muted = mod.toggleMute(info.getGameProfile().getId());
        ChatNotify.info(info.getGameProfile().getName() + (muted ? " is now \u00a7cmuted\u00a77." : " is \u00a7ano longer muted\u00a77."));
    }

    private static void handleMic(VoiceChatModule mod, String[] args) throws Exception {
        if (args.length < 2 || "list".equalsIgnoreCase(args[1])) {
            mod.getAudioManager().refresh(DeviceType.INPUT);
            List<DeviceInfo> list = mod.getAudioManager().getDevices(DeviceType.INPUT);
            ChatNotify.info("Input devices (" + list.size() + "):");
            for (int i = 0; i < list.size(); i++) {
                ChatNotify.info("  \u00a7f[" + i + "] \u00a77" + list.get(i).name);
            }
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if ("vol".equals(action) && args.length >= 3) {
            mod.settings.microphoneVolume = Math.max(0, Math.min(200, Integer.parseInt(args[2])));
            mod.settings.save();
            ChatNotify.info("Mic volume: \u00a7f" + mod.settings.microphoneVolume + "%");
        } else if ("mode".equals(action) && args.length >= 3) {
            mod.settings.inputActivation = InputActivationMode.valueOf(args[2].toUpperCase(Locale.ROOT));
            mod.settings.save();
            ChatNotify.info("Input activation: \u00a7f" + mod.settings.inputActivation.displayName);
        } else if ("test".equals(action)) {
            mod.settings.micTester = !mod.settings.micTester;
            if (mod.settings.micTester) mod.getAudioManager();
            mod.settings.save();
            ChatNotify.info("Mic tester: " + (mod.settings.micTester ? "\u00a7aON" : "\u00a7cOFF"));
        } else if ("denoise".equals(action)) {
            mod.settings.noiseSuppression = !mod.settings.noiseSuppression;
            mod.settings.save();
            ChatNotify.info("Noise suppression: " + (mod.settings.noiseSuppression ? "\u00a7aON" : "\u00a7cOFF"));
        } else {
            String target = join(args, 1);
            mod.selectDeviceByIndexOrName(DeviceType.INPUT, target);
            ChatNotify.info("Updated microphone: \u00a7f" + mod.audioManager.captureDevice.info.name);
        }
    }

    private static void handleSpeaker(VoiceChatModule mod, String[] args) throws Exception {
        if (args.length < 2 || "list".equalsIgnoreCase(args[1])) {
            mod.getAudioManager().refresh(DeviceType.OUTPUT);
            List<DeviceInfo> list = mod.getAudioManager().getDevices(DeviceType.OUTPUT);
            ChatNotify.info("Output devices (" + list.size() + "):");
            for (int i = 0; i < list.size(); i++) {
                ChatNotify.info("  \u00a7f[" + i + "] \u00a77" + list.get(i).name);
            }
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if ("vol".equals(action) && args.length >= 3) {
            mod.settings.speakerVolume = Math.max(0, Math.min(200, Integer.parseInt(args[2])));
            mod.settings.save();
            ChatNotify.info("Speaker volume: \u00a7f" + mod.settings.speakerVolume + "%");
        } else if ("proximity".equals(action) && args.length >= 3) {
            mod.settings.proximity = Math.max(8, Math.min(32, Integer.parseInt(args[2])));
            mod.settings.save();
            ChatNotify.info("Proximity distance: \u00a7f" + mod.settings.proximity + "m");
        } else if ("stereo".equals(action)) {
            mod.settings.stereoSound = !mod.settings.stereoSound;
            mod.settings.save();
            ChatNotify.info("Stereo sound: " + (mod.settings.stereoSound ? "\u00a7aON" : "\u00a7cOFF"));
        } else if ("compressor".equals(action)) {
            mod.settings.volumeCompressor = !mod.settings.volumeCompressor;
            mod.settings.save();
            ChatNotify.info("Volume compressor: " + (mod.settings.volumeCompressor ? "\u00a7aON" : "\u00a7cOFF"));
        } else if ("realistic".equals(action)) {
            mod.settings.realisticEnabled = !mod.settings.realisticEnabled;
            mod.settings.save();
            ChatNotify.info("Realistic sound: " + (mod.settings.realisticEnabled ? "\u00a7aON" : "\u00a7cOFF"));
        } else if ("echo".equals(action)) {
            mod.settings.echo = !mod.settings.echo;
            mod.settings.save();
            ChatNotify.info("Echo: " + (mod.settings.echo ? "\u00a7aON" : "\u00a7cOFF"));
        } else if ("muffle".equals(action)) {
            mod.settings.muffle = !mod.settings.muffle;
            mod.settings.save();
            ChatNotify.info("Muffle: " + (mod.settings.muffle ? "\u00a7aON" : "\u00a7cOFF"));
        } else {
            String target = join(args, 1);
            mod.selectDeviceByIndexOrName(DeviceType.OUTPUT, target);
            ChatNotify.info("Updated speaker: \u00a7f" + mod.audioManager.outputDevice.info.name);
        }
    }

    private static void handleHud(VoiceChatModule mod, String[] args) {
        if (args.length >= 2 && "move".equalsIgnoreCase(args[1])) {
            LabyVcMod.requestMoveHud();
            return;
        }
        if (args.length >= 4 && "pos".equalsIgnoreCase(args[1])) {
            mod.settings.hudX = Math.max(0, Integer.parseInt(args[2]));
            mod.settings.hudY = Math.max(0, Integer.parseInt(args[3]));
            mod.settings.save();
            ChatNotify.info("HUD position set to \u00a7f" + mod.settings.hudX + ", " + mod.settings.hudY);
            return;
        }
        if (args.length >= 2 && "iconmode".equalsIgnoreCase(args[1])) {
            mod.settings.iconOnlyWhenSpeaking = !mod.settings.iconOnlyWhenSpeaking;
            mod.settings.save();
            ChatNotify.info("Corner icon mode: \u00a7f" + (mod.settings.iconOnlyWhenSpeaking ? "Only when speaking" : "All status icons"));
            return;
        }
        if (args.length >= 2 && "icon".equalsIgnoreCase(args[1])) {
            mod.settings.showSpeakingIcon = !mod.settings.showSpeakingIcon;
            mod.settings.save();
            ChatNotify.info("Speaking icon: " + (mod.settings.showSpeakingIcon ? "\u00a7aON" : "\u00a7cOFF"));
            return;
        }
        if (args.length >= 3 && "iconpos".equalsIgnoreCase(args[1]) && "reset".equalsIgnoreCase(args[2])) {
            mod.settings.iconX = -1;
            mod.settings.iconY = -1;
            mod.settings.save();
            ChatNotify.info("Speaking icon position reset to bottom-left");
            return;
        }
        if (args.length >= 4 && "iconpos".equalsIgnoreCase(args[1])) {
            mod.settings.iconX = Math.max(0, Integer.parseInt(args[2]));
            mod.settings.iconY = Math.max(0, Integer.parseInt(args[3]));
            mod.settings.save();
            ChatNotify.info("Speaking icon position set to \u00a7f" + mod.settings.iconX + ", " + mod.settings.iconY);
            return;
        }
        if (args.length >= 2 && "all".equalsIgnoreCase(args[1])) {
            mod.settings.displayAllPlayers = !mod.settings.displayAllPlayers;
            mod.settings.save();
            ChatNotify.info("Display all players: " + (mod.settings.displayAllPlayers ? "\u00a7aON" : "\u00a7cOFF"));
            return;
        }
        mod.settings.hudEnabled = !mod.settings.hudEnabled;
        mod.settings.save();
        ChatNotify.info("HUD overlay: " + (mod.settings.hudEnabled ? "\u00a7aON" : "\u00a7cOFF"));
        if (mod.settings.hudEnabled && !mod.isEnabled()) {
            ChatNotify.info("\u00a7eNote: Voice Chat is currently OFF. Enable it with \u00a7f/labyvc toggle \u00a7eor in the GUI to show the HUD.");
        }
    }

    private static void handleServer(VoiceChatModule mod, String[] args) {
        if (args.length >= 2 && "backup".equalsIgnoreCase(args[1])) {
            mod.settings.useBackupServer = true;
        } else if (args.length >= 2 && "main".equalsIgnoreCase(args[1])) {
            mod.settings.useBackupServer = false;
        } else {
            mod.settings.useBackupServer = !mod.settings.useBackupServer;
        }
        mod.settings.save();
        ChatNotify.info("Voice server: \u00a7f" + (mod.settings.useBackupServer ? "voice2.labymod.net" : "voice.labymod.net"));
        mod.reconnect();
    }

    public static List<String> tabComplete(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String lower = text.toLowerCase(Locale.ROOT);
        if ("/labyvc".startsWith(lower) && !lower.contains(" ")) {
            out.add("/labyvc");
            return out;
        }
        if (!lower.startsWith("/labyvc ")) return out;
        String after = text.substring(8);
        boolean trailingSpace = after.endsWith(" ");
        String[] parts = after.trim().isEmpty() ? new String[0] : after.trim().split("\\s+");
        if (parts.length == 0 || (parts.length == 1 && !trailingSpace)) {
            String prefix = parts.length == 0 ? "" : parts[0].toLowerCase(Locale.ROOT);
            for (String s : ROOT_SUBS) {
                if (s.startsWith(prefix)) out.add(s);
            }
            return out;
        }
        String sub = parts[0].toLowerCase(Locale.ROOT);
        String prefix = trailingSpace ? "" : parts[parts.length - 1].toLowerCase(Locale.ROOT);
        if ("mute".equals(sub)) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.thePlayer != null && mc.thePlayer.sendQueue != null) {
                for (NetworkPlayerInfo info : mc.thePlayer.sendQueue.getPlayerInfoMap()) {
                    if (info.getGameProfile() != null && info.getGameProfile().getName() != null) {
                        String name = info.getGameProfile().getName();
                        if (name.toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(name);
                    }
                }
            }
        } else if ("mic".equals(sub)) {
            for (String o : new String[]{"list", "vol", "mode", "test", "denoise"}) {
                if (o.startsWith(prefix)) out.add(o);
            }
        } else if ("speaker".equals(sub)) {
            for (String o : new String[]{"list", "vol", "stereo", "proximity", "compressor", "realistic", "echo", "muffle"}) {
                if (o.startsWith(prefix)) out.add(o);
            }
        } else if ("hud".equals(sub)) {
            for (String o : new String[]{"toggle", "all", "icon", "iconmode", "move", "pos", "iconpos"}) {
                if (o.startsWith(prefix)) out.add(o);
            }
        } else if ("server".equals(sub)) {
            for (String o : new String[]{"main", "backup"}) {
                if (o.startsWith(prefix)) out.add(o);
            }
        }
        return out;
    }

    private static String join(String[] args, int start) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < args.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(args[i]);
        }
        return sb.toString();
    }
}
