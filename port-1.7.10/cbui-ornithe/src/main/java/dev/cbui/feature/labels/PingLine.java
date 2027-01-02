package dev.cbui.feature.labels;

/** The line with a player's ping above the name: its text in the tab list's colours. */
public final class PingLine {
  private static final int KEPT = 1000;
  private static final char[] CODES = {'a', 'e', 'c'};
  /** Made once each: every player in view asks for one every frame. */
  private static final String[][] TEXTS = new String[CODES.length][KEPT];

  private PingLine() {}

  /** Null when the server tells no ping for the player (many send 0 for everybody). */
  public static String text(int ms, int colour) {
    if (ms <= 0) return null;
    int which = colour == 0xFF55FF55 ? 0 : colour == 0xFFFF5555 ? 2 : 1;
    if (ms >= KEPT) return make(ms, which);
    String text = TEXTS[which][ms];
    return text != null ? text : (TEXTS[which][ms] = make(ms, which));
  }

  private static String make(int ms, int which) {
    return "\u00a7" + CODES[which] + ms + " ms";
  }
}
