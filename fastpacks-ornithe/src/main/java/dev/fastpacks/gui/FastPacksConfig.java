package dev.fastpacks.gui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

final class FastPacksConfig {
    String lastFolder = "";
    boolean transparentBackground = true;
    /** 2: the clear background became the default; older files get it once. */
    int defaults;
    boolean previews = true;
    /** The available packs by when they were added, newest on top; else by name. */
    boolean newestFirst;

    static FastPacksConfig load(File gameDir) {
        File file = file(gameDir);
        try (Reader r = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            FastPacksConfig c = new Gson().fromJson(r, FastPacksConfig.class);
            if (c == null) return new FastPacksConfig();
            if (c.defaults < 2) { c.transparentBackground = true; c.defaults = 2; c.save(gameDir); }
            return c;
        } catch (Exception ignored) { return new FastPacksConfig(); }
    }

    void save(File gameDir) {
        File file = file(gameDir);
        try { Files.createDirectories(file.getParentFile().toPath());
            try (Writer w = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) { new GsonBuilder().setPrettyPrinting().create().toJson(this, w); }
        } catch (Exception ignored) { }
    }
    private static File file(File gameDir) { return new File(new File(gameDir, "config"), "fastpacks.json"); }
}
