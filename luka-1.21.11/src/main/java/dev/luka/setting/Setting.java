package dev.luka.setting;

import java.util.Arrays;
import java.util.List;

/** One option of a module: a name, a value, a default and a short explanation shown in the menu. */
public abstract class Setting<T> {
    private final String name;
    private final String tip;
    private T defaultValue;
    protected T value;

    protected Setting(String name, T value, String tip) {
        this.name = name;
        this.tip = tip == null ? "" : tip;
        this.defaultValue = value;
        this.value = value;
    }

    public String name() { return name; }
    public String tip() { return tip; }
    public T get() { return value; }
    public void set(T value) { this.value = value; }
    public void reset() { set(defaultValue); }
    public T defaultValue() { return defaultValue; }

    private String group = "";

    /** The heading the menu draws above (with a box around) neighbouring settings of the same group, as in 1.8.9. */
    public final String group() { return group; }

    private boolean advanced;

    /** Folded behind its group's "+ N MORE" on the module's page (1.8.9's advanced settings). */
    public final boolean advanced() { return advanced; }

    public static <S extends Setting<?>> S advanced(S setting) {
        ((Setting<?>) setting).advanced = true;
        return setting;
    }

    /** A shared fine-tuning setting this module shows unfolded (1.8.9's markBasic; UI review 2026-12-03). */
    public void markBasic() { advanced = false; }

    public static <S extends Setting<?>> S grouped(String group, S setting) {
        ((Setting<?>) setting).group = group == null ? "" : group;
        return setting;
    }

    /** A module's own default for a setting it shares (e.g. no background for this HUD box); reset goes back to it. */
    public void setDefault(T value) {
        this.defaultValue = value;
        this.value = value;
    }

    /** On or off. */
    public static final class Toggle extends Setting<Boolean> {
        public Toggle(String name, boolean value, String tip) { super(name, value, tip); }
        public boolean on() { return Boolean.TRUE.equals(value); }
    }

    /** A number between min and max, rounded to step. */
    public static final class Slider extends Setting<Float> {
        private final float min, max, step;

        public Slider(String name, float value, float min, float max, float step, String tip) {
            super(name, value, tip);
            this.min = min;
            this.max = max;
            this.step = step;
        }

        public float min() { return min; }
        public float max() { return max; }
        public float step() { return step; }

        @Override
        public void set(Float v) {
            if (v == null || Float.isNaN(v)) return;
            float clamped = Math.max(min, Math.min(max, v));
            if (step > 0) clamped = Math.round(clamped / step) * step;
            super.set(clamped);
        }
    }

    /** One of a fixed list of words. */
    public static final class Choice extends Setting<String> {
        private final List<String> choices;

        public Choice(String name, String value, String tip, String... choices) {
            super(name, value, tip);
            this.choices = Arrays.asList(choices);
        }

        public List<String> choices() { return choices; }

        @Override
        public void set(String v) {
            if (choices.contains(v)) super.set(v);
        }

        public void next() {
            set(choices.get((choices.indexOf(value) + 1) % choices.size()));
        }
    }

    /**
     * A key or mouse button. 26.x codes: keyboard keys are SDL scancodes (positive, InputConstants.KEY_*), mouse buttons are
     * stored negative (-1 left, -2 middle, -3 right, -4/-5 side buttons); 0 is none.
     */
    public static final class Key extends Setting<Integer> {
        public Key(String name, int code, String tip) { super(name, code, tip); }
        public int code() { return value == null ? 0 : value; }
        public boolean isDown() { return dev.luka.Luka.isDown(code()); }
        public String label() { return dev.luka.Luka.keyName(code()); }
    }

    /** A line of text. */
    public static final class Text extends Setting<String> {
        private final int max;
        public Text(String name, String value, int max, String tip) { super(name, value, tip); this.max = max; }
        public int max() { return max; }
        @Override
        public void set(String v) { super.set(v == null ? "" : v.length() > max ? v.substring(0, max) : v); }
    }

    /** A colour as ARGB. */
    public static final class Color extends Setting<Integer> {
        public Color(String name, int argb, String tip) { super(name, argb, tip); }
    }
}
