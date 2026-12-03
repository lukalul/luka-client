package dev.luka.module.chat;

import dev.luka.module.Module;
import dev.luka.setting.Setting;

/**
 * Item tooltips (and everything else that names a level) show enchantment levels and potion strengths in digits rather
 * than Roman numerals: "Sharpness 5" instead of "Sharpness V". Works by answering the language lookups
 * {@code enchantment.level.N} and {@code potion.potency.N} ({@code ClientLanguageMixin}).
 */
public final class NumericalEnchantmentsModule extends Module {
    private static final String ENCHANTMENT = "enchantment.level.";
    private static final String POTION = "potion.potency.";
    static volatile NumericalEnchantmentsModule instance;

    public final Setting.Toggle digits = add(new Setting.Toggle("Digits instead of numerals", true,
            "Levels as 1, 2, 3 instead of I, II, III"));

    public NumericalEnchantmentsModule() {
        super("Numerical Enchantments", "UTILITY", "Sharpness 5 instead of Sharpness V", true);
        instance = this;
    }

    /** Digits for a level key, or null to let the language file answer. Called for every translation: keep it cheap. */
    public static String lookup(String key) {
        if (key == null || key.length() < 15 || (key.charAt(0) != 'e' && key.charAt(0) != 'p')) return null;
        NumericalEnchantmentsModule m = instance;
        if (m == null || !m.enabled() || !m.digits.on()) return null;
        if (key.startsWith(ENCHANTMENT)) {
            int level = suffix(key, ENCHANTMENT.length());
            return level == Integer.MIN_VALUE ? null : Integer.toString(level);
        }
        if (key.startsWith(POTION)) {
            int amplifier = suffix(key, POTION.length());
            // potency.0 is "" in vanilla (strength I is not written): keep it
            if (amplifier == Integer.MIN_VALUE || amplifier <= 0 || amplifier == Integer.MAX_VALUE) return null;
            return Integer.toString(amplifier + 1);
        }
        return null;
    }

    private static int suffix(String key, int start) {
        if (key.length() == start || key.length() - start > 9) return Integer.MIN_VALUE;
        int v = 0;
        for (int i = start; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c < '0' || c > '9') return Integer.MIN_VALUE;
            v = v * 10 + (c - '0');
        }
        return v;
    }
}
