package dev.luka.config;

import dev.luka.Luka;
import java.io.File;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.GraphicsPreset;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.server.level.ParticleStatus;

/**
 * luka's optimal video settings, as on 1.8.9 and 1.7.10: a new player (no config/luka.json before this launch) gets them
 * once, the first time the game is up. Fast graphics (no smooth lighting, fast leaves, no clouds, no entity shadows, no
 * biome blend), render and simulation distance 8 (6 on a weak graphics chip, {@code WeakGpu}), fewer particles, unlimited FPS without VSync. FOV, GUI scale,
 * brightness, bobbing, mipmaps, sounds, keys and the HUD are left alone, and so are Sodium's own options.
 */
public final class OptimalPreset {
    private static Boolean hadConfig;
    private static boolean decided;

    private OptimalPreset() {
    }

    /** Before luka reads its settings: whether this game folder already had them. Only the first call counts. */
    public static void noticeConfig() {
        if (hadConfig != null) {
            return;
        }
        try {
            File f = Config.file();
            hadConfig = f.isFile() || new File(f.getPath() + ".tmp").isFile();
        } catch (Throwable t) {
            hadConfig = Boolean.TRUE;
            Luka.report("optimal settings", t);
        }
    }

    /** Once the game runs (luka's first client tick): a new player gets the preset, once. */
    public static void firstLaunch() {
        if (decided) {
            return;
        }
        decided = true;
        noticeConfig();
        if (hadConfig) {
            return;
        }
        try {
            apply();
            Luka.LOG.info("luka: new player, optimal video settings applied ({})", dev.luka.perf.WeakGpu.reason);
        } catch (Throwable t) {
            Luka.report("optimal settings", t);
        }
    }

    /** Sets the preset and saves options.txt (and luka.json, so the next start is not a first start). */
    public static void apply() {
        Minecraft mc = Minecraft.getInstance();
        Options o = mc.options;
        if (o == null) {
            return;
        }
        o.graphicsPreset().set(GraphicsPreset.CUSTOM);
        o.ambientOcclusion().set(false);
        o.cutoutLeaves().set(false);
        o.improvedTransparency().set(false);
        o.cloudStatus().set(CloudStatus.OFF);
        o.entityShadows().set(false);
        o.biomeBlendRadius().set(0);
        // weak (integrated / entry-level) graphics: a shorter distance, decided once for this new player (dev.luka.perf.WeakGpu)
        int distance = dev.luka.perf.WeakGpu.weak() ? 6 : 8;
        o.renderDistance().set(distance);
        o.simulationDistance().set(distance);
        o.particles().set(ParticleStatus.DECREASED);
        o.framerateLimit().set(260);
        o.enableVsync().set(false);
        o.save(); // luka's first client tick is on the title screen: no world to rebuild yet
        Config.save();
    }
}
