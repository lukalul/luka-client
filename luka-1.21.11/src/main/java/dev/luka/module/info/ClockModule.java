package dev.luka.module.info;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import java.util.Calendar;
import net.minecraft.client.gui.GuiGraphics;

/** Real-world local time, 12 or 24 hour, refreshed once a second. */
public final class ClockModule extends HudModule {
    private final Setting.Choice format = add(new Setting.Choice("Format", "24h", "24-hour (13:37) or 12-hour (1:37 PM)", "24h", "12h"));
    private final Setting.Toggle seconds = add(new Setting.Toggle("Show seconds", false, ""));
    private final Calendar calendar = Calendar.getInstance();
    private String text = "13:37";
    private int ticks = 20;

    public ClockModule() { super("Clock", "Your local time", false, 0.90f, 0.075f); }

    @Override
    public void tick() {
        if (++ticks < 20) return;
        ticks = 0;
        text = now();
    }

    private String now() {
        calendar.setTimeInMillis(System.currentTimeMillis());
        boolean twelve = "12h".equals(format.get());
        int hour = calendar.get(twelve ? Calendar.HOUR : Calendar.HOUR_OF_DAY);
        if (twelve && hour == 0) hour = 12;
        StringBuilder b = new StringBuilder(12);
        if (!twelve && hour < 10) b.append('0');
        b.append(hour).append(':');
        two(b, calendar.get(Calendar.MINUTE));
        if (seconds.on()) { b.append(':'); two(b, calendar.get(Calendar.SECOND)); }
        if (twelve) b.append(calendar.get(Calendar.AM_PM) == Calendar.AM ? " AM" : " PM");
        return b.toString();
    }

    private static void two(StringBuilder b, int v) { if (v < 10) b.append('0'); b.append(v); }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        // settings changed in the menu show at once, not on the next second
        if (editor) text = now();
        size(Math.max(textWidth(text), textWidth("13:37")), 9);
        text(g, text, 0, 0, color());
    }
}
