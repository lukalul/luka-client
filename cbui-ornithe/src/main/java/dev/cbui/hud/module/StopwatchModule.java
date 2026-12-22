package dev.cbui.hud.module;

import dev.cbui.feature.ToggleKey;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;

/** "Stopwatch": one key starts and stops it, another sets it back to zero. */
public final class StopwatchModule extends LabelModule implements dev.cbui.hud.SearchWords {
  private final Setting.Key startKey = ToggleKey.action(this, grouped("Keys", add(new Setting.Key("Start / stop", 0, ""))), "stopwatch-key.txt", this::startStop);
  private final Setting.Key resetKey = ToggleKey.action(this, grouped("Keys", add(new Setting.Key("Reset", 0, "Back to zero; keeps running if it runs"))),
      "stopwatch-reset-key.txt", this::reset);
  private final Setting.Choice digits = grouped("Display", add(new Setting.Choice("Show", "Tenths", "Seconds", "Tenths", "Hundredths")));
  /** Time counted before the last start, and that start (0 while stopped). */
  private long counted, startedAt;

  public StopwatchModule() { super("Stopwatch", Anchor.TOP_LEFT, 95, 93, "00:00.0"); }

  public String searchWords() { return "timer chronometer speedrun"; }

  private void startStop() {
    long now = System.nanoTime();
    if (startedAt == 0) startedAt = now;
    else {
      counted += now - startedAt;
      startedAt = 0;
    }
  }

  private void reset() {
    counted = 0;
    if (startedAt != 0) startedAt = System.nanoTime();
  }

  @Override public void tick() {
    long ms = (counted + (startedAt == 0 ? 0 : System.nanoTime() - startedAt)) / 1_000_000;
    long s = ms / 1000;
    String text = s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%02d:%02d", s / 60, s % 60);
    String show = digits.get();
    sample("Seconds".equals(show) ? "00:00" : "Tenths".equals(show) ? "00:00.0" : "00:00.00");
    if ("Tenths".equals(show)) text += "." + ms / 100 % 10;
    else if ("Hundredths".equals(show)) text += String.format(".%02d", ms / 10 % 100);
    label(text);
  }
}
