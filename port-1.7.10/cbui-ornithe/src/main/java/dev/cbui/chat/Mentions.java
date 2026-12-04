package dev.cbui.chat;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds the player's name in chat text and colours it, leaving the rest of the line's formatting as it was. */
public final class Mentions {
  private static final String HIGHLIGHT = "§e";
  private Mentions() { }

  /**
   * Matches any of the words (whole words, any case), like {@link #pattern(String)}; null when no word is usable.
   * Blank entries are skipped.
   */
  public static Pattern anyOf(java.util.List<String> words) {
    StringBuilder alternatives = new StringBuilder();
    for (String word : words) {
      if (word == null || word.trim().isEmpty()) continue;
      if (alternatives.length() > 0) alternatives.append('|');
      alternatives.append(Pattern.quote(word.trim()));
    }
    if (alternatives.length() == 0) return null;
    return Pattern.compile("(?:(?<=§.)|(?<![A-Za-z0-9_]))(?:" + alternatives + ")(?![A-Za-z0-9_])", Pattern.CASE_INSENSITIVE);
  }

  /** Matches the whole name in any case; it also matches straight after a colour code, but not inside a longer name. */
  public static Pattern pattern(String name) {
    return Pattern.compile("(?:(?<=§.)|(?<![A-Za-z0-9_]))" + Pattern.quote(name) + "(?![A-Za-z0-9_])", Pattern.CASE_INSENSITIVE);
  }

  /** True when someone else wrote the name. A line you sent ("name: hi", "<name> hi", "Guild > name [Rank]: hi") never counts. */
  public static boolean mentioned(String plain, Pattern name) {
    Matcher m = name.matcher(plain);
    if (!m.find()) return false;
    return !sender(plain, m.start(), m.end()); // your own line never pings, even when it names you again (2026-12-04)
  }

  private static boolean sender(String text, int start, int end) {
    if (end >= text.length()) return false;
    char next = text.charAt(end);
    if (next == ':' || next == '>') return true;
    if (next == ']') return start <= 1;
    if (text.startsWith(" »", end)) return true;
    // 2026-12-04 (owner: on Hypixel your own chat pinged you): servers put tags or symbols between the name and the colon,
    // e.g. "Guild > [MVP+] Name [Officer]: hi" or "Name ✦: hi". Still the sender when only bracketed tags, symbols and
    // spaces stand between the name and the first ':' / '»' after it (and that is close by).
    int colon = text.indexOf(':', end), arrow = text.indexOf('»', end);
    int sep = colon < 0 ? arrow : arrow < 0 ? colon : Math.min(colon, arrow);
    if (sep < 0 || sep - end > 32) return false;
    return SENDER_TAIL.matcher(text.substring(end, sep)).matches();
  }

  /** Bracketed tags ([Officer], (VIP)), spaces and symbols that are not letters or digits. */
  private static final Pattern SENDER_TAIL = Pattern.compile("(?:\\s*[\\[(][^\\])]{0,24}[\\])]|\\s|[^\\p{L}\\p{N}_\\s:»])*");

  /** Returns the text with each match highlighted. {@code base} holds the codes of the surrounding style, which are restored after each match. */
  public static String highlight(String text, Pattern name, String base) {
    return highlight(text, name, base, HIGHLIGHT);
  }

  /** Like {@link #highlight(String, Pattern, String)} with the given colour code (e.g. "§e") in front of each match. */
  public static String highlight(String text, Pattern name, String base, String colour) {
    Matcher m = name.matcher(text);
    StringBuilder out = null;
    int at = 0;
    while (m.find()) {
      if (out == null) out = new StringBuilder();
      out.append(text, at, m.start()).append(colour).append(m.group()).append("§r").append(base).append(activeCodes(text, m.start()));
      at = m.end();
    }
    return out == null ? text : out.append(text, at, text.length()).toString();
  }

  /** The formatting codes still in effect at a position: the last colour, and any styles after it. */
  private static String activeCodes(String text, int end) {
    StringBuilder codes = new StringBuilder();
    for (int i = 0; i + 1 < end; i++) {
      if (text.charAt(i) != '§') continue;
      char code = Character.toLowerCase(text.charAt(++i));
      if (code == 'r') codes.setLength(0);
      else if ((code >= '0' && code <= '9') || (code >= 'a' && code <= 'f')) { codes.setLength(0); codes.append('§').append(code); }
      else codes.append('§').append(code);
    }
    return codes.toString();
  }
}
