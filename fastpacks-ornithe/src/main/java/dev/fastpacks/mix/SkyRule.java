package dev.fastpacks.mix;

import java.util.Locale;
import java.util.Properties;

/** The few values of a sky layer needed to tell whether the game shows it, and how strongly at a time of day. */
final class SkyRule {
    private static final int DAY = 24000;
    final String source, blend;
    /** Clock ticks from midnight: start and end of the fade in, start and end of the fade out; null = always shown. */
    private final int[] fade;

    private SkyRule(String source, String blend, int[] fade) {
        this.source = source;
        this.blend = blend;
        this.fade = fade;
    }

    /** Null when the game skips the layer. */
    static SkyRule parse(Properties p, String path) {
        String raw = Props.get(p, "source");
        String source = raw.isEmpty() ? path.substring(0, path.lastIndexOf('.')) + ".png" : Props.resolve(raw, path);
        if (source == null || !source.endsWith(".png")) return null;
        try {
            if (!Props.get(p, "speed").isEmpty() && Float.parseFloat(Props.get(p, "speed")) < 0) return null;
        } catch (NumberFormatException e) {
            // the game uses its normal speed then
        }
        String blend = Props.get(p, "blend").toLowerCase(Locale.ROOT);
        String[] keys = {"startFadeIn", "endFadeIn", "startFadeOut", "endFadeOut"};
        boolean none = true;
        for (String k : keys) none &= Props.get(p, k).isEmpty();
        if (none) return new SkyRule(source, blend, null);
        int in0 = time(Props.get(p, keys[0])), in1 = time(Props.get(p, keys[1])), out0 = time(Props.get(p, keys[2])), out1 = time(Props.get(p, keys[3]));
        if (in0 < 0 || in1 < 0 || out1 < 0) return null;
        while (in1 <= in0) in1 += DAY;
        while (out1 <= in1) out1 += DAY;
        if (out1 - in0 >= DAY) return null;
        // without a start the fade out takes as long as the fade in
        if (out0 < 0) out0 = out1 - (in1 - in0);
        while (out0 < in1) out0 += DAY;
        if (out0 >= out1) out0 = Math.max(in1, out1 - 1);
        return new SkyRule(source, blend, new int[] {in0, in1, out0, out1});
    }

    private static int time(String text) {
        String[] t = text.split(":");
        if (t.length < 2 || t.length > 3) return -1;
        try {
            int h = Integer.parseInt(t[0].trim()), m = Integer.parseInt(t[1].trim());
            return h < 0 || h > 23 || m < 0 || m > 59 ? -1 : h * 1000 + m * 1000 / 60;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The four fade numbers, or null when the layer is always shown. */
    int[] fade() {
        return fade == null ? null : fade.clone();
    }

    /** 0 to 1 at a clock hour. */
    float strength(int hour) {
        if (fade == null) return 1;
        int t = hour * 1000;
        while (t < fade[0]) t += DAY;
        if (t >= fade[3]) return 0;
        if (t < fade[1]) return (t - fade[0]) / (float) (fade[1] - fade[0]);
        return t <= fade[2] ? 1 : (fade[3] - t) / (float) (fade[3] - fade[2]);
    }
}
