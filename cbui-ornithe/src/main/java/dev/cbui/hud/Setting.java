package dev.cbui.hud;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Typed, resettable values shared by the HUD, config and menu. */
public abstract class Setting<T> {
    private final String name;
    protected String tooltipText;
    private T defaultValue;
    private T value;
    private boolean advanced;
    private String group = "";

    protected Setting(String name, T value, String tooltip) {
        this.name = name;
        this.value = value;
        this.defaultValue = value;
        this.tooltipText = tooltip == null ? "" : tooltip;
    }

    public final String name() { return name; }
    public final String tooltip() { return tooltipText; }
    public final T get() { return value; }
    public void set(T value) { this.value = value; }
    public final void reset() { set(defaultValue); }
    /** Cosmetic detail: hidden behind "More options" in the menu. */
    public final boolean isAdvanced() { return advanced; }
    private java.util.function.BooleanSupplier shownWhen;
    /** Shows the row only while the condition holds (e.g. one mode's own sliders); the value is kept and saved either way. */
    public static <S extends Setting<?>> S showWhen(S setting, java.util.function.BooleanSupplier condition) { ((Setting<?>) setting).shownWhen = condition; return setting; }
    /** A row that keeps its own condition and depends on one more. */
    public static Setting<?> alsoWhen(Setting<?> setting, java.util.function.BooleanSupplier condition) {
        java.util.function.BooleanSupplier own = setting.shownWhen;
        setting.shownWhen = own == null ? condition : () -> condition.getAsBoolean() && own.getAsBoolean();
        return setting;
    }
    /** Whether the menu lists this row now. */
    public final boolean shown() { try { return shownWhen == null || shownWhen.getAsBoolean(); } catch (Throwable error) { return true; } }
    public final T defaultValue() { return defaultValue; }
    public final void markAdvanced() { advanced = true; }
    /** Back in the basic list (a module that wants a shared fine-tuning row up front, e.g. Keystrokes' colours). */
    public final void markBasic() { advanced = false; }
    /**
     * A module's own default for a shared setting, and its value now (2026-12-03, UI review: modules called set(false)
     * in their constructor, so a fresh install showed the reset icon on untouched rows and RESET MODULE gave the wrong look).
     */
    public final void setDefault(T value) { defaultValue = value; set(value); }
    /**
     * A row the menu does not draw itself (2026-12-09: the crosshair canvas on its card). The menu gives it the row's
     * place; coordinates are the menu's own. Painting while a button is held is up to the widget (poll the mouse in draw).
     */
    public interface Widget {
        int height();
        void draw(int x, int y, int w, int mx, int my);
        /** A left click inside the row; true when it was used. */
        boolean click(int x, int y, int w, int mx, int my);
        /** The mouse moved with the left button held after a click in the row. */
        default void drag(int mx, int my) {}
        /** The left button went up after a click in the row. */
        default void release() {}
    }
    private Widget widget;
    public static <S extends Setting<?>> S widget(S setting, Widget widget) { ((Setting<?>) setting).widget = widget; return setting; }
    /** The row's own drawing code, or null for a normal row. */
    public final Widget widget() { return widget; }
    /** Heading the menu draws above (and a box around) neighbouring settings with the same group. */
    public final String group() { return group; }
    public final void setGroup(String group) { this.group = group == null ? "" : group; }

    /**
     * Which rows belong to which switch: {@code parent[i]} is the switch that hides row i while it is off (or -1), {@code could[i]}
     * whether the row is listed at all with every switch on. The switches are tried by value only, nothing is told about it.
     */
    public static void relations(List<Setting<?>> rows, int[] parent, boolean[] could) {
        int n = rows.size();
        Object[] was = new Object[n];
        Arrays.fill(parent, -1);
        try {
            for (int i = 0; i < n; i++) { was[i] = rows.get(i).value; if (isSwitch(rows.get(i))) raw(rows.get(i), true); }
            for (int i = 0; i < n; i++) could[i] = rows.get(i).shown();
            for (int t = 0; t < n; t++) {
                if (!isSwitch(rows.get(t))) continue;
                raw(rows.get(t), false);
                for (int i = 0; i < n; i++)
                    if (i != t && could[i] && (parent[i] < 0 || t < i) && !rows.get(i).shown()) parent[i] = t;
                raw(rows.get(t), true);
            }
        } finally {
            for (int i = 0; i < n; i++) if (isSwitch(rows.get(i))) raw(rows.get(i), was[i]);
        }
    }

    private static boolean isSwitch(Setting<?> s) { return s instanceof Toggle && ((Toggle) s).button() == null; }

    @SuppressWarnings("unchecked")
    private static void raw(Setting<?> s, Object value) { ((Setting<Object>) s).value = value; }

    /** A key the game itself saves in options.txt, edited from a mod's card. It is not stored in luka's config. */
    public static final class Key extends Setting<Integer> {
        public interface Binding {
            int get();
            void set(int key);
            /** The game's control (KeyBinding) behind it, or null for a key only luka knows. */
            default Object control() { return null; }
        }
        private Binding binding;
        public Key(String name, int value, String tooltip) { super(name, value, tooltip); }
        public void bind(Binding binding) { this.binding = binding; super.set(binding.get()); }
        public int code() { return binding == null ? get() : binding.get(); }
        public Object control() { return binding == null ? null : binding.control(); }
        @Override public void set(Integer key) { super.set(key); if (binding != null) binding.set(key); }
    }

    public static final class Toggle extends Setting<Boolean> {
        public Toggle(String name, boolean value) { this(name, value, ""); }
        public Toggle(String name, boolean value, String tooltip) { super(name, value, tooltip); }
        private String button;
        /** Something to do, not something to keep: the menu shows a button with this word, and the module switches it off again when it is done. */
        public Toggle button(String word) { button = word; return this; }
        public String button() { return button; }
    }

    public static final class Text extends Setting<String> {
        public Text(String name, String value) { this(name, value, ""); }
        public Text(String name, String value, String tooltip) { super(name, value, tooltip); }
        @Override public void set(String value) { super.set(value == null ? "" : value); }
    }

    public static class Slider extends Setting<Float> {
        private final float min, max, step;
        /** How many of the finest typed steps make 1: whole numbers for whole steps, else 0.01 or as fine as the step is. */
        private final double parts;
        public Slider(String name, float value, float min, float max, float step) { this(name, value, min, max, step, ""); }
        public Slider(String name, float value, float min, float max, float step, String tooltip) {
            super(name, value, tooltip); this.min = min; this.max = max; this.step = step; this.parts = parts(step); set(value);
        }
        public float min() { return min; }
        public float max() { return max; }
        public float step() { return step; }
        /** Digits after the point that a value can have. */
        public int digits() { return (int) Math.round(Math.log10(parts)); }
        private static double parts(float step) {
            double parts = step >= 1 ? 1 : 100;
            while (parts < 10000 && Math.abs(step * parts - Math.rint(step * parts)) > 1e-4 * parts) parts *= 10;
            return parts;
        }
        /** Any value in the range (typed, or read from a file); {@link #slide} keeps to the steps. */
        @Override public void set(Float value) { float v=Math.max(min,Math.min(max,value)); super.set((float) (Math.rint(v * parts) / parts)); }
        /** A dragged value: the nearest step. */
        public void slide(float value) { set((float) (Math.rint(Math.max(min, Math.min(max, value)) / (double) step) * step)); }
    }

    public static final class Color extends Setting<Integer> {
        public Color(String name, int value) { this(name, value, ""); }
        public Color(String name, int value, String tooltip) { super(name, value, tooltip); }
    }

    public static final class Choice extends Setting<String> {
        private volatile List<String> choices;
        public Choice(String name, String value, String... choices) {
            super(name, value, ""); this.choices=Collections.unmodifiableList(Arrays.asList(choices));
            if(!this.choices.contains(value))throw new IllegalArgumentException("Unknown default choice: "+value);
        }
        public List<String> choices(){return choices;}
        /** A list that changes while the game runs (e.g. the microphones plugged in); the value is kept even if it left the list. */
        public void choices(String... list){if(list.length>0)choices=Collections.unmodifiableList(Arrays.asList(list.clone()));}
        public void next(){int i=choices.indexOf(get());set(choices.get((i+1)%choices.size()));}
        public void previous(){int n=choices.size();set(choices.get((choices.indexOf(get())+n-1)%n));}
        private java.util.Map<String, String> before;
        /** A choice that had another name: saved settings and profile codes with the old one still mean it. */
        public Choice was(String old, String now) {
            if (before == null) before = new java.util.HashMap<>();
            before.put(old, now);
            return this;
        }
        @Override public void set(String value) {
            if (before != null && before.containsKey(value)) value = before.get(value);
            if (choices.contains(value)) super.set(value);
        }
    }

    /** Adds a hover hint to a choice (its constructor has no tooltip parameter). */
    public static Choice tip(Choice choice, String tooltip) { choice.tooltipText = tooltip; return choice; }
}
