package dev.cbui.feature.kills;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;

/** "Session": kills, deaths, streak and playing time since the game was started, on any server. */
public final class SessionModule extends AbstractHudModule implements dev.cbui.hud.SearchWords, dev.cbui.hud.Sample {
  private static int kills, deaths, streak, best, version;

  private final Setting.Toggle time = grouped("Show", add(new Setting.Toggle("Time played", true, "Time in worlds and on servers, not in the main menu")));
  private final Setting.Toggle killRow = grouped("Show", add(new Setting.Toggle("Kills", true, "Players")));
  private final Setting.Toggle deathRow = grouped("Show", add(new Setting.Toggle("Deaths", true, "")));
  private final Setting.Toggle ratio = grouped("Show", add(new Setting.Toggle("K/D", true, "Kills for each death")));
  private final Setting.Toggle streakRow = grouped("Show", add(new Setting.Toggle("Streak", true, "Kills since the last death")));
  private final Setting.Toggle bestRow = grouped("Show", add(new Setting.Toggle("Best streak", false, "")));
  private final Setting.Toggle reset = grouped("Session", add(new Setting.Toggle("Reset now", false, "Starts the counts over").button("Reset")));

  private final Setting.Toggle[] rows = {time, killRow, deathRow, ratio, streakRow, bestRow};
  private final String[] lines = new String[rows.length];
  private int count, played, builtVersion = -1, builtFlags = -1, builtMinute = -1;

  public SessionModule() {
    super("Session", false, Anchor.CENTER_LEFT, 5, 0, 60, 40);
  }

  public String searchWords() { return "kd kdr kills deaths ratio streak stats playtime stopwatch"; }

  static void kill() {
    kills++;
    best = Math.max(best, ++streak);
    version++;
  }

  static void death() {
    deaths++;
    streak = 0;
    version++;
  }

  @Override public void tick() {
    if (mc.theWorld != null && !dev.cbui.social.LukaNet.inReplay()) played++;
    sample();
  }

  @Override public void sample() {
    if (reset.get()) {
      reset.set(false);
      kills = deaths = streak = best = played = 0;
      version++;
    }
    int flags = 0;
    for (int i = 0; i < rows.length; i++) if (rows[i].get()) flags |= 1 << i;
    int minute = played / 1200;
    if (builtVersion != version || builtFlags != flags || builtMinute != minute) build(flags, minute);
    // every tick: the font and its size can change
    float widest = 40;
    for (int i = 0; i < count; i++) widest = Math.max(widest, textWidth(lines[i]));
    size(widest, linesHeight(Math.max(count, 1)));
  }

  private void build(int flags, int minute) {
    builtVersion = version;
    builtFlags = flags;
    builtMinute = minute;
    count = 0;
    if (time.get()) put("Time §7" + (minute >= 60 ? minute / 60 + "h " + minute % 60 + "m" : minute + "m"));
    if (killRow.get()) put("Kills §7" + kills);
    if (deathRow.get()) put("Deaths §7" + deaths);
    if (ratio.get()) put("K/D §7" + String.format(java.util.Locale.ROOT, "%.2f", kills / (double) Math.max(1, deaths)));
    if (streakRow.get()) put("Streak §7" + streak);
    if (bestRow.get()) put("Best streak §7" + best);
  }

  private void put(String line) {
    lines[count++] = line;
  }

  @Override protected boolean nothingToShow() { return count == 0; }

  @Override protected void draw(float partialTicks, boolean editor) {
    float y = 0;
    for (int i = 0; i < count; i++) {
      text(lines[i], 0, y, textColor.get());
      y += lineStep();
    }
  }
}
