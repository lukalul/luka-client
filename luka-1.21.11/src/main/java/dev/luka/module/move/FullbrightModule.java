package dev.luka.module.move;

import dev.luka.module.Module;

/**
 * Fullbright: every block and entity drawn at full light. 1.21.11 clamps the Brightness option, so instead the lightmap is
 * built as if night vision were at full strength (LightTextureFullbrightMixin), and the darkness effect, boss-fog
 * darkening and the world-darkening of withers/bosses are dropped. (26.3 set its lightmap state's ambient colour to white.)
 * There is no key for it: use the switch.
 */
public final class FullbrightModule extends Module {
    private static volatile FullbrightModule instance;

    public FullbrightModule() {
        super("Fullbright", "VISUALS", "See everything at full light, also in caves and at night", true);
        instance = this;
    }

    /** True while the lightmap should be full bright. */
    public static boolean on() {
        FullbrightModule m = instance;
        return m != null && m.enabled();
    }
}
