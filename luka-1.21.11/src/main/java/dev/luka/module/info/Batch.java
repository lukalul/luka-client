package dev.luka.module.info;

import dev.luka.module.Module;
import java.util.List;

/** The info batch: HUD mods that show numbers and warnings (menu order). */
public final class Batch {
    private Batch() { }

    public static void register(List<Module> out) {
        out.add(new CooldownsModule());
        out.add(new AlertsModule());
        out.add(new TeamHudModule());
        out.add(new PotionCounterModule());
        out.add(new ItemCounterModule());
        out.add(new PearlCooldownModule());
        out.add(new ComboModule());
        out.add(new ReachModule());
        out.add(new PingModule());
        out.add(new DirectionModule());
        out.add(new ServerAddressModule());
        out.add(new ClockModule());
        out.add(new MemoryModule());
        out.add(new ResourcePacksModule());
        out.add(new SaturationModule());
        out.add(new TntCountdownModule());
        out.add(new FpsProfilerModule());
    }
}
