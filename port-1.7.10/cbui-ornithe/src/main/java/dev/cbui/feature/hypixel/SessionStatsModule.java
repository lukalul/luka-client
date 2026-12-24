package dev.cbui.feature.hypixel;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;

/**
 * "Bed Wars Stats" (called Session Stats before 2026-12-15): what this play session on Hypixel added up to, counted from the server's own chat lines (game start,
 * kill and bed messages, "+N coins" and experience rewards, finished quests). Kills, finals and beds count in Bed Wars.
 */
public final class SessionStatsModule extends AbstractHudModule implements dev.cbui.hud.Sample {
  private static final int MAX = 11;
  private final Setting.Toggle time = grouped("Show", add(new Setting.Toggle("Session time", true, "")));
  private final Setting.Toggle games = grouped("Show", add(new Setting.Toggle("Games", true, "")));
  private final Setting.Toggle wins = grouped("Show", add(new Setting.Toggle("Wins", true, "")));
  private final Setting.Toggle kills = grouped("Show", add(new Setting.Toggle("Kills", true, "Bed Wars")));
  private final Setting.Toggle finals = grouped("Show", add(new Setting.Toggle("Final kills", true, "Bed Wars")));
  private final Setting.Toggle beds = grouped("Show", add(new Setting.Toggle("Beds broken", true, "Bed Wars")));
  private final Setting.Toggle deaths = grouped("Show", add(new Setting.Toggle("Deaths", false, "Bed Wars, final deaths in brackets")));
  private final Setting.Toggle coins = grouped("Show", add(new Setting.Toggle("Coins", true, "")));
  private final Setting.Toggle xp = grouped("Show", add(new Setting.Toggle("Experience", false, "")));
  private final Setting.Toggle tokens = grouped("Show", add(new Setting.Toggle("Tokens", false, "")));
  private final Setting.Toggle quests = grouped("Show", add(new Setting.Toggle("Quests", false, "")));
  private final Setting.Toggle reset = grouped("Session", add(new Setting.Toggle("Reset now", false, "Starts the counts over").button("Reset")));

  private final Setting.Toggle[] rows = {time, games, wins, kills, finals, beds, deaths, coins, xp, tokens, quests};
  private final String[] lines = new String[MAX];
  private int count;
  private int builtVersion = -1, builtFlags = -1;
  private long builtMinute = -1;

  public SessionStatsModule() {
    super("Bed Wars Stats", false, Anchor.CENTER_LEFT, 5, 40, 80, 40);
  }

  @Override public void tick() {
    HypixelState.tick();
    sample();
  }

  @Override public void sample() {
    if (reset.get()) {
      reset.set(false);
      HypixelState.resetSession();
    }
    int flags = 0;
    for (int i = 0; i < rows.length; i++) if (rows[i].get()) flags |= 1 << i;
    long minute = HypixelState.sessionStart == 0L ? -1 : (System.currentTimeMillis() - HypixelState.sessionStart) / 60000L;
    flags |= (textWidth("Final kills 0") * 31 + lineStep()) << 10; // another font, another size of the box
    if (builtVersion == HypixelState.version && builtFlags == flags && builtMinute == minute) return;
    builtVersion = HypixelState.version;
    builtFlags = flags;
    builtMinute = minute;
    count = 0;
    if (time.get()) put("Time §7" + (minute < 0 ? "0m" : minute >= 60 ? minute / 60 + "h " + minute % 60 + "m" : minute + "m"));
    if (games.get()) put("Games §7" + HypixelState.games);
    if (wins.get()) put("Wins §7" + HypixelState.wins);
    if (kills.get()) put("Kills §7" + HypixelState.kills);
    if (finals.get()) put("Final kills §7" + HypixelState.finals);
    if (beds.get()) put("Beds §7" + HypixelState.beds);
    if (deaths.get()) put("Deaths §7" + HypixelState.deaths + " (" + HypixelState.finalDeaths + ")");
    if (coins.get()) put("Coins §6" + HypixelState.coins);
    if (xp.get()) put("Experience §b" + HypixelState.xp);
    if (tokens.get()) put("Tokens §2" + HypixelState.tokens);
    if (quests.get()) put("Quests §a" + HypixelState.quests);
    float widest = 0;
    for (int i = 0; i < count; i++) widest = Math.max(widest, textWidth(lines[i]));
    size(Math.max(widest, 40), linesHeight(Math.max(count, 1)));
  }

  private void put(String s) {
    if (count < MAX) lines[count++] = s;
  }

  @Override protected boolean nothingToShow() {
    return !HypixelState.onHypixel || count == 0;
  }

  @Override protected void draw(float partialTicks, boolean editor) {
    float y = 0;
    for (int i = 0; i < count; i++) {
      text(lines[i], 0, y, textColor.get());
      y += lineStep();
    }
  }
}
