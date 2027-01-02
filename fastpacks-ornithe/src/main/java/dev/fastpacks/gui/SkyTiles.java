package dev.fastpacks.gui;

import dev.fastpacks.mix.SceneFiles;
import dev.fastpacks.mix.VanillaFiles;
import dev.fastpacks.scene.SceneSource;
import dev.fastpacks.scene.SkyArt;
import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;

/** The skies of several packs, each in a small picture of its own in which a day goes by. Game thread only. */
final class SkyTiles {
    /** How long a day is, in milliseconds. */
    private static final long DAY = 12000;
    /** Sides larger than this are not seen in so small a picture. */
    private static final int SIDE = 192;
    /** Skies that stay in memory after they were last seen. */
    private static final int KEPT = 24;

    private final SceneView view = new SceneView();
    private final SceneSource source = new SceneFiles(VanillaFiles.of(Minecraft.class), new File(Minecraft.getMinecraft().mcDataDir, "fastpacks/scene-cache"),
        Math.max(1, Math.min(3, Runtime.getRuntime().availableProcessors() / 3)));
    private final Map<List<File>, CompletableFuture<SkyArt>> skies = new LinkedHashMap<List<File>, CompletableFuture<SkyArt>>(32, 0.75f, true);
    private final List<List<File>> missing = new ArrayList<List<File>>();
    private int asked;

    /** Draws the sky of these packs (strongest first) into a box of GUI units; false while it is being read. */
    boolean draw(List<File> packs, float left, float top, float right, float bottom, float clipTop, float clipBottom) {
        CompletableFuture<SkyArt> sky = skies.get(packs);
        if (sky == null) {
            missing.add(packs);
            return false;
        }
        SkyArt art = sky.getNow(null);
        if (art == null) return false;
        long now = System.currentTimeMillis();
        view.drawSky(art, (now % DAY * 24000f / DAY + 6000) % 24000, left, top, right, bottom, clipTop, clipBottom);
        return true;
    }

    /** After everything was drawn: reads what was missing, one after the other. */
    void next() {
        if (!missing.isEmpty()) {
            final List<File> packs = missing.get(0);
            SceneSource.Scene scene = source.scene(packs);
            final SkyArt large = scene == null ? null : scene.sky;
            if (large != null) skies.put(packs, CompletableFuture.supplyAsync(new Supplier<SkyArt>() {
                @Override public SkyArt get() { return large.smaller(SIDE); }
            }));
            List<File> later = new ArrayList<File>();
            for (int i = 1; i < missing.size(); i++) later.addAll(missing.get(i));
            if (later.hashCode() != asked) source.soon(later);
            asked = later.hashCode();
        }
        missing.clear();
        for (Iterator<CompletableFuture<SkyArt>> it = skies.values().iterator(); skies.size() > KEPT && it.hasNext(); ) {
            SkyArt old = it.next().getNow(null);
            if (old == null) continue;
            view.forget(old);
            it.remove();
        }
    }

    void close() {
        source.close();
        view.close();
        skies.clear();
    }
}
