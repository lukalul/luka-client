package dev.luka.module.combat;

import dev.luka.module.Module;
import java.util.List;

/** The "combat" batch: visual PvP mods (category VISUALS), in menu order. */
public final class Batch {
    private Batch() { }

    public static void register(List<Module> out) {
        out.add(new HitboxesModule());
        out.add(new BlockOverlayModule());
        out.add(new BetterHurtCamModule());
        out.add(new DamageTintModule());
        out.add(new CrosshairModule());
        out.add(new NoGlintModule());
        out.add(new NametagsModule());
        out.add(new OldAnimationsModule());
    }
}
