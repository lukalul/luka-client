package dev.luka.module.info;

import dev.luka.module.Module;
import dev.luka.setting.Setting;

/**
 * As on 1.8.9: records what the game spends its time on while you play, and saves a text report. Bind the key on this card
 * (no default key); press it to start recording and again to stop and save (config/luka-profile-DATE.txt). See FpsProfiler.
 */
public final class FpsProfilerModule extends Module {
    public final Setting.Key key = add(new Setting.Key("Profiler key", 0, "Press to start recording, again to stop and save the report"));
    public final Setting.Toggle showIndicator = add(new Setting.Toggle("Show recording message", true,
            "A red line at the top of the screen while a profile is being recorded"));
    static FpsProfilerModule instance;

    public FpsProfilerModule() {
        super("FPS Profiler", "UTILITY", "Record what costs frame time and save a report (bind a key)", true);
        instance = this;
    }

    @Override
    public boolean onKey(int code) {
        if (!enabled() || code == 0 || code != key.code()) return false;
        FpsProfiler.toggle();
        return true;
    }

    /** Switching the module off while recording stops and saves. */
    @Override
    protected void onDisable() {
        if (FpsProfiler.running()) FpsProfiler.toggle();
    }

    public static boolean indicatorShown() {
        return instance == null || instance.showIndicator.on();
    }
}
