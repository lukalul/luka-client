package dev.luka.module.render;

import dev.luka.module.Module;
import dev.luka.perf.FrameLimiter;
import dev.luka.perf.GamePriority;
import dev.luka.perf.ParticleCollisions;
import dev.luka.perf.ParticleSectionCull;
import dev.luka.setting.Setting;

/**
 * luka's system and particle speed-ups on 1.21.11 (2026-12-03; clean-room, from the behaviour notes only). Each one is a
 * switch read live by the code in {@code dev.luka.perf}; with the module off all of them are off (vanilla behaviour).
 * A {@code -Dluka.<name>=true|false} property wins over the setting (rig A/B runs).
 */
public final class PerformanceModule extends Module {
    private static PerformanceModule instance;

    private final Setting.Toggle particleCull = add(new Setting.Toggle("Particle culling", true,
            "Particles inside parts of the world the renderer is not drawing (behind walls, inside hills) are skipped. VulkanMod does this already; this adds it on Sodium"));
    private final Setting.Toggle particleCollisions = add(new Setting.Toggle("Particle collision cache", false,
            "A particle keeps the blocks it can bump into while it stays in the same few blocks and none of them change, instead of looking them up every tick (same bounces)"));
    private final Setting.Toggle preciseCap = add(new Setting.Toggle("Precise frame cap", false,
            "With Max Framerate below unlimited, every frame comes at the same pace: the game sleeps, then waits the last fraction of a millisecond exactly (keeps one CPU core busy during that wait)"));
    private final Setting.Toggle priority = add(new Setting.Toggle("Above normal priority", true,
            "Asks Windows to favour the game over ordinary background programs. Voice chat and recording keep running"));
    private final Setting.Toggle mmcss = add(new Setting.Toggle("Games thread scheduling", false,
            "Registers the game's render thread with Windows' multimedia scheduler as a game (MMCSS). Windows only; undone when switched off"));

    public PerformanceModule() {
        super("Performance", "UTILITY", "Particle culling and collisions, precise frame cap, Windows priority", true);
        instance = this;
    }

    private static PerformanceModule active() {
        PerformanceModule m = instance;
        return m != null && m.enabled() ? m : null;
    }

    private static boolean pick(String property, Setting.Toggle setting) {
        String p = System.getProperty(property);
        if (p != null) return Boolean.parseBoolean(p);
        PerformanceModule m = active();
        return m != null && setting.on();
    }

    /** Copies the settings into the live switches (once per client tick; the rig flips the switches directly with -D unset). */
    @Override
    public void tick() {
        sync();
    }

    public static void sync() {
        PerformanceModule m = instance;
        if (m == null) return;
        ParticleSectionCull.wanted = pick("luka.particleCull", m.particleCull);
        ParticleCollisions.wanted = pick("luka.particleCollisions", m.particleCollisions);
        FrameLimiter.wanted = pick("luka.preciseCap", m.preciseCap);
        GamePriority.wantAboveNormal = pick("luka.highPriority", m.priority);
        GamePriority.wantMmcss = pick("luka.mmcss", m.mmcss);
        GamePriority.apply(); // client tick = render thread (MMCSS is per thread); acts only on a change
    }
}
