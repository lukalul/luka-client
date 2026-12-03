package dev.subframe;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * SubFrame for Minecraft 26.3: luka's replay mod. F6 starts a recording, F7 stops and saves it to
 * {@code subframe/rec-<time>.sfr}; F8 (or REPLAYS on luka's title screen) lists the recordings. A recording is the server's
 * packets plus what only this client knows (the own player's state each tick, the camera each frame), so a replay redraws the
 * real world with the current packs and settings and can be rendered offline at any frame rate with frame blending.
 */
public final class SubFrameMod implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("SubFrame");

    // settings (config/subframe.properties); names as on 1.8.9 so the same file reads the same way
    static int gpuQp = 17;
    static boolean hevcLossless = true;
    static int outputFps = 60;
    static int subframes = 16;
    static double shutter = 0.5;
    static String weighting = "equal";
    static boolean blend = true;
    static boolean outputPng;
    static boolean showIndicator = true;
    static String ffmpegPath = "ffmpeg";
    static String encoderArgs = Encoders.CPU_BLENDED;
    static String rawEncoderArgs = Encoders.CPU_RAW;
    static String encoderMode = "auto";
    static String vaapiDevice = "";
    static int recordKey = InputConstants.KEY_F6, stopKey = InputConstants.KEY_F7, replaysKey = InputConstants.KEY_F8;

    private static final boolean[] wasDown = new boolean[3];

    @Override
    public void onInitializeClient() {
        loadConfig();
        dir().mkdirs();
        Recorder.cleanOldSpools();
        LOG.info("SubFrame for 1.21.11 loaded (F6 record, F7 stop, F8 replays)");
    }

    static File dir() {
        return new File(FabricLoader.getInstance().getGameDir().toFile(), "subframe");
    }

    /** Every client tick (Minecraft.tick RETURN), also during replays. */
    static void clientTick() {
        Minecraft mc = Minecraft.getInstance();
        boolean rec = pressed(0, recordKey), stop = pressed(1, stopKey), list = pressed(2, replaysKey);
        if (Replay.active()) {
            return;
        }
        if (mc.screen == null && mc.player != null) {
            if (rec && !Recorder.taking()) {
                Recorder.requestStart();
            } else if (stop && Recorder.taking()) {
                Recorder.requestStop();
            }
        }
        if (list && mc.screen instanceof TitleScreen) {
            mc.setScreen(new ReplayManagerScreen(mc.screen));
        }
    }

    private static boolean pressed(int i, int key) {
        boolean down;
        try {
            down = key > 0 && InputConstants.isKeyDown(net.minecraft.client.Minecraft.getInstance().getWindow(), key);
        } catch (Throwable t) {
            down = false;
        }
        boolean edge = down && !wasDown[i];
        wasDown[i] = down;
        return edge;
    }

    static void chat(String s) {
        Minecraft mc = Minecraft.getInstance();
        try {
            if (mc.player != null) {
                mc.gui.getChat().addMessage(Component.literal("§5[SubFrame]§r " + s));
            }
        } catch (Throwable t) {
            LOG.info(s);
        }
    }

    private static void loadConfig() {
        File file = FabricLoader.getInstance().getConfigDir().resolve("subframe.properties").toFile();
        Properties p = new Properties();
        if (file.isFile()) {
            try (FileInputStream in = new FileInputStream(file)) {
                p.load(in);
            } catch (Exception e) {
                LOG.warn("Could not read " + file, e);
            }
        }
        outputFps = integer(p, "outputFps", outputFps, 1, 1_000_000);
        subframes = integer(p, "subframes", subframes, 1, 4096);
        shutter = BlendPlan.clampIntensity(decimal(p, "shutter", shutter));
        weighting = BlendPlan.normalizeName(p.getProperty("weighting", weighting));
        gpuQp = integer(p, "gpuQuality", gpuQp, 1, 51);
        blend = bool(p, "blend", blend);
        outputPng = bool(p, "outputPng", outputPng);
        hevcLossless = bool(p, "hevcLossless", hevcLossless);
        showIndicator = bool(p, "showIndicator", showIndicator);
        ffmpegPath = System.getProperty("subframe.ffmpeg", p.getProperty("ffmpegPath", ffmpegPath));
        encoderArgs = p.getProperty("encoderArgs", encoderArgs).replace('~', ' ');
        if (Encoders.OLD_CPU_BLENDED.equals(encoderArgs)) {
            encoderArgs = Encoders.CPU_BLENDED;
        }
        rawEncoderArgs = p.getProperty("rawEncoderArgs", rawEncoderArgs).replace('~', ' ');
        encoderMode = p.getProperty("encoder", encoderMode);
        vaapiDevice = p.getProperty("vaapiDevice", vaapiDevice);
        recordKey = integer(p, "recordKey", recordKey, 0, 1000);
        stopKey = integer(p, "stopKey", stopKey, 0, 1000);
        replaysKey = integer(p, "replaysKey", replaysKey, 0, 1000);
        saveConfig(file, p);
    }

    static void saveConfig() {
        saveConfig(FabricLoader.getInstance().getConfigDir().resolve("subframe.properties").toFile(), new Properties());
    }

    private static void saveConfig(File file, Properties p) {
        p.setProperty("outputFps", Integer.toString(outputFps));
        p.setProperty("subframes", Integer.toString(subframes));
        p.setProperty("shutter", Double.toString(shutter));
        p.setProperty("weighting", weighting);
        p.setProperty("gpuQuality", Integer.toString(gpuQp));
        p.setProperty("blend", Boolean.toString(blend));
        p.setProperty("outputPng", Boolean.toString(outputPng));
        p.setProperty("hevcLossless", Boolean.toString(hevcLossless));
        p.setProperty("showIndicator", Boolean.toString(showIndicator));
        p.setProperty("ffmpegPath", ffmpegPath);
        p.setProperty("encoder", encoderMode);
        p.setProperty("vaapiDevice", vaapiDevice);
        p.setProperty("encoderArgs", encoderArgs);
        p.setProperty("rawEncoderArgs", rawEncoderArgs);
        p.setProperty("recordKey", Integer.toString(recordKey));
        p.setProperty("stopKey", Integer.toString(stopKey));
        p.setProperty("replaysKey", Integer.toString(replaysKey));
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) {
            p.store(out, "SubFrame (luka replays) for 1.21.11; keys are GLFW key codes");
        } catch (Exception e) {
            LOG.warn("Could not write " + file, e);
        }
    }

    private static boolean bool(Properties p, String key, boolean fallback) {
        return Boolean.parseBoolean(p.getProperty(key, Boolean.toString(fallback)));
    }

    private static int integer(Properties p, String key, int fallback, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(p.getProperty(key, Integer.toString(fallback)).trim())));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static double decimal(Properties p, String key, double fallback) {
        try {
            return Double.parseDouble(p.getProperty(key, Double.toString(fallback)).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
