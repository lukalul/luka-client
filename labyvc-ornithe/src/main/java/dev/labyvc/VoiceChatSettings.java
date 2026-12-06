package dev.labyvc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.lwjgl.input.Keyboard;

public final class VoiceChatSettings {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public boolean enabled = false;
    public int speakerVolume = 100;
    public boolean stereoSound = true;
    public int proximity = 24;
    public boolean volumeCompressor = true;
    public boolean noiseSuppression = true;
    public boolean realisticEnabled = true;
    public boolean echo = true;
    public boolean muffle = true;
    public int microphoneVolume = 100;
    public boolean micTester = false;
    public InputActivationMode inputActivation = InputActivationMode.PUSH;
    public int pushToTalkKey = Keyboard.KEY_V;
    public boolean hudEnabled = true;
    public boolean displayAllPlayers = false;
    public boolean showSpeakingIcon = true;
    public boolean iconOnlyWhenSpeaking = true;
    public boolean useBackupServer = false;
    public String selectedInputDevice = "";
    public String selectedOutputDevice = "";
    public int hudX = 6;
    public int hudY = 6;
    public int iconX = -1;
    public int iconY = -1;

    private File configFile;

    public float microphoneVolumeFraction() {
        return microphoneVolume / 100.0f;
    }

    public void init(File configDir) {
        this.configFile = new File(configDir, "labyvc.json");
        load();
    }

    public void load() {
        if (configFile == null || !configFile.isFile()) return;
        try {
            String raw = new String(Files.readAllBytes(configFile.toPath()), StandardCharsets.UTF_8);
            JsonObject obj = new JsonParser().parse(raw).getAsJsonObject();
            if (obj.has("enabled")) enabled = obj.get("enabled").getAsBoolean();
            if (obj.has("speakerVolume")) speakerVolume = clampInt(obj.get("speakerVolume").getAsInt(), 0, 200);
            if (obj.has("stereoSound")) stereoSound = obj.get("stereoSound").getAsBoolean();
            if (obj.has("proximity")) proximity = clampInt(obj.get("proximity").getAsInt(), 8, 32);
            if (obj.has("volumeCompressor")) volumeCompressor = obj.get("volumeCompressor").getAsBoolean();
            if (obj.has("noiseSuppression")) noiseSuppression = obj.get("noiseSuppression").getAsBoolean();
            if (obj.has("realisticEnabled")) realisticEnabled = obj.get("realisticEnabled").getAsBoolean();
            if (obj.has("echo")) echo = obj.get("echo").getAsBoolean();
            if (obj.has("muffle")) muffle = obj.get("muffle").getAsBoolean();
            if (obj.has("microphoneVolume")) microphoneVolume = clampInt(obj.get("microphoneVolume").getAsInt(), 0, 200);
            if (obj.has("micTester")) micTester = obj.get("micTester").getAsBoolean();
            if (obj.has("inputActivation")) {
                try {
                    inputActivation = InputActivationMode.valueOf(obj.get("inputActivation").getAsString().toUpperCase());
                } catch (IllegalArgumentException ignored) {}
            }
            if (obj.has("pushToTalkKey")) pushToTalkKey = obj.get("pushToTalkKey").getAsInt();
            if (obj.has("hudEnabled")) hudEnabled = obj.get("hudEnabled").getAsBoolean();
            if (obj.has("displayAllPlayers")) displayAllPlayers = obj.get("displayAllPlayers").getAsBoolean();
            if (obj.has("showSpeakingIcon")) showSpeakingIcon = obj.get("showSpeakingIcon").getAsBoolean();
            if (obj.has("iconOnlyWhenSpeaking")) iconOnlyWhenSpeaking = obj.get("iconOnlyWhenSpeaking").getAsBoolean();
            if (obj.has("useBackupServer")) useBackupServer = obj.get("useBackupServer").getAsBoolean();
            if (obj.has("selectedInputDevice")) selectedInputDevice = obj.get("selectedInputDevice").getAsString();
            if (obj.has("selectedOutputDevice")) selectedOutputDevice = obj.get("selectedOutputDevice").getAsString();
            if (obj.has("hudX")) hudX = obj.get("hudX").getAsInt();
            if (obj.has("hudY")) hudY = obj.get("hudY").getAsInt();
            if (obj.has("iconX")) iconX = obj.get("iconX").getAsInt();
            if (obj.has("iconY")) iconY = obj.get("iconY").getAsInt();
        } catch (Exception ignored) {
        }
    }

    public void save() {
        if (configFile == null) return;
        try {
            File parent = configFile.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            JsonObject obj = new JsonObject();
            obj.addProperty("enabled", enabled);
            obj.addProperty("speakerVolume", speakerVolume);
            obj.addProperty("stereoSound", stereoSound);
            obj.addProperty("proximity", proximity);
            obj.addProperty("volumeCompressor", volumeCompressor);
            obj.addProperty("noiseSuppression", noiseSuppression);
            obj.addProperty("realisticEnabled", realisticEnabled);
            obj.addProperty("echo", echo);
            obj.addProperty("muffle", muffle);
            obj.addProperty("microphoneVolume", microphoneVolume);
            obj.addProperty("micTester", micTester);
            obj.addProperty("inputActivation", inputActivation.name());
            obj.addProperty("pushToTalkKey", pushToTalkKey);
            obj.addProperty("hudEnabled", hudEnabled);
            obj.addProperty("displayAllPlayers", displayAllPlayers);
            obj.addProperty("showSpeakingIcon", showSpeakingIcon);
            obj.addProperty("iconOnlyWhenSpeaking", iconOnlyWhenSpeaking);
            obj.addProperty("useBackupServer", useBackupServer);
            obj.addProperty("selectedInputDevice", selectedInputDevice == null ? "" : selectedInputDevice);
            obj.addProperty("selectedOutputDevice", selectedOutputDevice == null ? "" : selectedOutputDevice);
            obj.addProperty("hudX", hudX);
            obj.addProperty("hudY", hudY);
            obj.addProperty("iconX", iconX);
            obj.addProperty("iconY", iconY);
            Files.write(configFile.toPath(), GSON.toJson(obj).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    private static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
