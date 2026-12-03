package dev.luka.module.info;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import net.minecraft.client.gui.GuiGraphics;

/**
 * A box that shows one number (ping, memory, combo, reach). The number and its name are put together by the player's
 * format ({value} and {label}); the number can hide the box or pick the text colour. The text is rebuilt only when the
 * number or the format changes.
 */
abstract class ValueHud extends HudModule {
    static final int RED = 0xFFFF5555, GREEN = 0xFF55FF55;
    private static final String DEFAULT_FORMAT = "{value} {label}";
    private static final double EPS = 1e-3;

    private final String unit, sampleValue;
    private final Setting.Text format;
    private final Setting.Choice hideWhen;
    private final Setting.Slider hideValue;
    private final Setting.Toggle colorByValue;
    private final Setting.Slider below, atOrAbove;
    private final Setting.Color belowColor, aboveColor;

    /** The number the rules use (NaN: none, e.g. no ping in singleplayer) and its text for {value}. */
    private double number = Double.NaN;
    private String valueText;
    private String shown = "", sample = "", builtFormat;

    ValueHud(String name, String description, float x, float y, String unit, String sampleValue,
             float max, float step, float belowAt, int belowCol, float aboveAt, int aboveCol) {
        super(name, description, false, x, y);
        this.unit = unit;
        this.sampleValue = sampleValue;
        format = add(new Setting.Text("Format", DEFAULT_FORMAT, 40,
                "How the text reads: {value} is the number, {label} is \"" + unit + "\". Empty: " + DEFAULT_FORMAT));
        hideWhen = add(new Setting.Choice("Hide when", "Off", "Hide the box when the number is at, above or below Hide value",
                "Off", "At", "Above", "Below"));
        hideValue = add(new Setting.Slider("Hide value", 0, 0, max, step, "The number Hide when compares with"));
        colorByValue = add(new Setting.Toggle("Colour by value", false,
                "One colour below a value, another at or above a second value"));
        below = add(new Setting.Slider("Below", belowAt, 0, max, step, "Numbers under this use Below colour"));
        belowColor = add(new Setting.Color("Below colour", belowCol, ""));
        atOrAbove = add(new Setting.Slider("At or above", aboveAt, 0, max, step, "Numbers from this up use At or above colour"));
        aboveColor = add(new Setting.Color("At or above colour", aboveCol, ""));
    }

    /** Shows a whole number. */
    protected final void value(int n) { value(n, Integer.toString(n)); }

    /** Shows {@code text} for {value}; {@code n} is the number the hide and colour rules use (NaN: none). */
    protected final void value(double n, String text) {
        number = n;
        if (text.equals(valueText) && format.get() == builtFormat) return;
        valueText = text;
        rebuild();
    }

    /** No number right now (shows {@code text}, like "--"; the hide and colour rules are off). */
    protected final void noValue(String text) { value(Double.NaN, text); }

    private void rebuild() {
        String f = format.get();
        builtFormat = f;
        String pattern = f == null || f.trim().isEmpty() ? DEFAULT_FORMAT : f;
        sample = fill(pattern, sampleValue);
        shown = valueText == null ? sample : fill(pattern, valueText);
    }

    private String fill(String pattern, String value) {
        return pattern.replace("{value}", value).replace("{label}", unit);
    }

    private boolean hidden() {
        String when = hideWhen.get();
        if ("Off".equals(when) || Double.isNaN(number)) return false;
        double x = hideValue.get();
        if ("At".equals(when)) return Math.abs(number - x) < EPS;
        if ("Above".equals(when)) return number > x + EPS;
        return "Below".equals(when) && number < x - EPS;
    }

    private int valueColor() {
        if (!colorByValue.on() || Double.isNaN(number)) return color();
        if (number < below.get() - EPS) return belowColor.get();
        if (number >= atOrAbove.get() - EPS) return aboveColor.get();
        return color();
    }

    @Override
    protected boolean visible(boolean editor) { return editor || !hidden(); }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        if (format.get() != builtFormat) rebuild();
        String s = editor && valueText == null ? sample : shown;
        size(Math.max(textWidth(s), textWidth(sample)), 9);
        text(g, s, 0, 0, valueColor());
    }
}
