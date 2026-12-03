package dev.luka.module.info;

/** Used / maximum Java heap in MB, refreshed once a second. The hide and colour rules use the used MB. */
public final class MemoryModule extends ValueHud {
    private int ticks = 20;

    public MemoryModule() {
        super("Memory", "Memory the game is using", 0.90f, 0.04f, "MB", "512/2048", 16384, 64, 0, GREEN, 4096, RED);
    }

    @Override
    public void tick() {
        if (!enabled() || ++ticks < 20) return;
        ticks = 0;
        Runtime rt = Runtime.getRuntime();
        long used = (rt.totalMemory() - rt.freeMemory()) >> 20, max = rt.maxMemory() >> 20;
        value(used, used + "/" + max);
    }
}
