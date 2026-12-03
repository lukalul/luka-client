package dev.luka.module.info;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.module.Modules;
import dev.luka.setting.Setting;
import java.text.NumberFormat;
import java.util.Locale;
import net.minecraft.client.renderer.entity.state.TntRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.phys.Vec3;

/**
 * A floating label over every primed TNT that counts down to the explosion. 26.x draws it as the TNT's name tag (set in
 * the TNT's render state), so it has the vanilla name tag look: a dark backdrop and a faint copy through blocks.
 */
public final class TntCountdownModule extends Module {
    private static final String UNIT_S = "s (seconds)", UNIT_T = "t (game ticks)", UNIT_MS = "ms (milliseconds)";
    private static final String LAYOUT_PLAIN = "2.50", LAYOUT_SUFFIX = "2.50 + unit", LAYOUT_BRACKETS = "[2.50]",
            LAYOUT_BRACKETS_SUFFIX = "[2.50 + unit]", LAYOUT_NAMED = "TNT 2.50", LAYOUT_FUSE = "Fuse: 2.50 + unit";
    /** Vanilla's fuse for a freshly lit block, which is also where the colour fade starts. */
    private static final int VANILLA_FUSE = 80;
    private static final double MAX_DISTANCE_SQ = 64.0 * 64.0;

    private final Setting.Choice unit = add(new Setting.Choice("Show time in", UNIT_S, "Unit of the countdown number", UNIT_S, UNIT_T, UNIT_MS));
    private final Setting.Choice layout = add(new Setting.Choice("Text layout", LAYOUT_PLAIN,
            "How the label is worded. \"unit\" stands for the unit picked above",
            LAYOUT_PLAIN, LAYOUT_SUFFIX, LAYOUT_BRACKETS, LAYOUT_BRACKETS_SUFFIX, LAYOUT_NAMED, LAYOUT_FUSE));
    private final Setting.Slider decimals = add(new Setting.Slider("Decimals", 2, 0, 3, 1, ""));
    private final Setting.Slider correction = add(new Setting.Slider("Fuse correction (ticks)", 0, -80, 80, 1, "Match servers whose TNT burns longer or shorter"));
    private final Setting.Color startColour = add(new Setting.Color("Colour at start", 0xFF00FF00, "Colour while plenty of time is left"));
    private final Setting.Color endColour = add(new Setting.Color("Colour at end", 0xFFFF0000, "Colour just before it explodes"));
    private final Setting.Slider size = add(new Setting.Slider("Label size", 1, 0.5f, 3, 0.1f, "1 is the normal nametag size"));
    /** Marks the countdown's text (a style insertion nothing shows) so the name tag hook can size it on its own. */
    private static final String MARK = "luka:tnt-countdown";

    private NumberFormat format;
    private int formatDigits = -1;

    public TntCountdownModule() { super("TNTCountdown", "HUD", "A countdown over lit TNT", true); }

    /** The size for a name tag with this text: Label size for the countdown, or -1 for any other name tag. */
    public static float labelSize(Component text) {
        if (text == null || !MARK.equals(text.getStyle().getInsertion())) return -1;
        TntCountdownModule m = Modules.get(TntCountdownModule.class);
        return m == null ? 1f : m.size.get();
    }

    /** From the TNT renderer, after vanilla filled the render state. */
    public static void label(PrimedTnt tnt, TntRenderState state, float partialTick) {
        TntCountdownModule m = Modules.get(TntCountdownModule.class);
        if (m == null || !m.enabled()) return;
        try {
            m.apply(tnt, state, partialTick);
        } catch (Throwable t) {
            Luka.report("TNTCountdown label", t);
        }
    }

    private void apply(PrimedTnt tnt, TntRenderState state, float partialTick) {
        int ticks = tnt.getFuse() + Math.round(correction.get());
        if (ticks <= 0 || state.distanceToCameraSq > MAX_DISTANCE_SQ) return;
        state.nameTag = Component.literal(text(ticks)).withColor(colourFor(ticks)).withStyle(st -> st.withInsertion(MARK));
        Vec3 at = tnt.getAttachments().getNullable(EntityAttachment.NAME_TAG, 0, tnt.getYRot(partialTick));
        state.nameTagAttachment = at != null ? at : new Vec3(0, tnt.getBbHeight(), 0);
    }

    private String text(int ticks) {
        int digits = Math.max(0, Math.min(3, Math.round(decimals.get())));
        if (format == null || digits != formatDigits) {
            formatDigits = digits;
            format = NumberFormat.getNumberInstance(Locale.getDefault());
            format.setGroupingUsed(false);
            format.setMinimumFractionDigits(digits);
            format.setMaximumFractionDigits(digits);
        }
        String chosen = unit.get();
        double value = UNIT_T.equals(chosen) ? ticks : UNIT_MS.equals(chosen) ? ticks * 50.0 : ticks / 20.0;
        String suffix = UNIT_T.equals(chosen) ? "t" : UNIT_MS.equals(chosen) ? "ms" : "s";
        String number = format.format(value);
        return switch (layout.get()) {
            case LAYOUT_SUFFIX -> number + suffix;
            case LAYOUT_BRACKETS -> "[" + number + "]";
            case LAYOUT_BRACKETS_SUFFIX -> "[" + number + suffix + "]";
            case LAYOUT_NAMED -> "TNT " + number;
            case LAYOUT_FUSE -> "Fuse: " + number + suffix;
            default -> number;
        };
    }

    /** RGB for this many ticks: the start colour until the last 4 s (plus the correction), then a blend to the end colour. */
    private int colourFor(int ticks) {
        int window = VANILLA_FUSE + Math.round(correction.get());
        int from = startColour.get(), to = endColour.get();
        if (window <= 0 || ticks <= 0) return to & 0xFFFFFF;
        if (ticks >= window) return from & 0xFFFFFF;
        float t = ticks / (float) window;
        int r = mix((to >> 16) & 0xFF, (from >> 16) & 0xFF, t);
        int g = mix((to >> 8) & 0xFF, (from >> 8) & 0xFF, t);
        int b = mix(to & 0xFF, from & 0xFF, t);
        return (r << 16) | (g << 8) | b;
    }

    private static int mix(int a, int b, float t) {
        return Math.max(0, Math.min(255, Math.round(a + (b - a) * t)));
    }
}
