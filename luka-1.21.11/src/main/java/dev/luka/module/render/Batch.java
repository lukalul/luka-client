package dev.luka.module.render;

import dev.luka.module.Module;
import java.util.List;

/** The render batch: overlay, render, dropped item, shake and sound tweaks, and the menu blur switch, in menu order. */
public final class Batch {
    private Batch() { }

    public static void register(List<Module> out) {
        out.add(new OverlayTweaks());
        out.add(new RenderTweaks());
        out.add(new DroppedItemTweaks());
        out.add(new ParticlesModule());
        out.add(new ShakeTweaks());
        out.add(new SoundTweaks());
        out.add(new MenuBlur());
        out.add(new BorderlessModule());
        out.add(new PerformanceModule());
    }
}
