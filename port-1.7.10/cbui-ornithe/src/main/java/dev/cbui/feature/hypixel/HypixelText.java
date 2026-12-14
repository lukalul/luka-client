package dev.cbui.feature.hypixel;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Plain-text checks on Hypixel chat lines (no game classes, the same in every version). */
final class HypixelText {
  private HypixelText() {}

  /** Lines that end a game on most Hypixel modes (the summary block). */
  private static final String[] GAME_END_START = {
    "1st Killer - ", "1st Place - ", "Winner: ", "Winners: ", "Winning Team - ", "Winning Team: ", "Winner #1 (",
    "Top Survivors", "Your Overall Winstreak:"
  };
  private static final String[] GAME_END_CONTAINS = {" - Damage Dealt - "};

  /** Removes the section-sign colour codes. */
  static String strip(String s) {
    if (s == null) return "";
    if (s.indexOf('§') < 0) return s;
    StringBuilder out = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '§') {
        i++;
        continue;
      }
      out.append(c);
    }
    return out.toString();
  }

  /** A line typed by someone ("[RANK] Name: text"), not a server message. */
  static boolean playerChat(String line) {
    int i = line.indexOf(": ");
    return i > 0 && i < 52;
  }

  static boolean gameEnd(String line) {
    if (playerChat(line) && !line.startsWith("Winner") && !line.startsWith("Winning") && !line.startsWith("1st") && !line.startsWith("Your Overall")) return false;
    for (String s : GAME_END_START) if (line.startsWith(s)) return true;
    for (String s : GAME_END_CONTAINS) if (line.contains(s)) return true;
    return false;
  }

  static boolean gameStart(String line) {
    return line.equals("The game starts in 1 second!");
  }

  static boolean bedWarsStart(String line) {
    return line.startsWith("Protect your bed and destroy the enemy beds");
  }

  /** The number right after a leading '+' ("+25 coins!"), or -1. */
  static long plusNumber(String line) {
    if (line.length() < 2 || line.charAt(0) != '+') return -1;
    long v = 0;
    int i = 1, digits = 0;
    for (; i < line.length(); i++) {
      char c = line.charAt(i);
      if (c >= '0' && c <= '9') {
        v = v * 10 + (c - '0');
        digits++;
        if (v > 100000000L) return -1;
      } else if (c != ',') break;
    }
    if (digits == 0 || i >= line.length() || line.charAt(i) != ' ') return -1;
    return v;
  }

  /** Index of {@code name} as a whole word in {@code line} at or after {@code from}, or -1. */
  static int word(String line, String name, int from) {
    if (name == null || name.isEmpty()) return -1;
    int i = line.indexOf(name, from);
    while (i >= 0) {
      boolean startOk = i == 0 || !nameChar(line.charAt(i - 1));
      int end = i + name.length();
      boolean endOk = end >= line.length() || !nameChar(line.charAt(end));
      if (startOk && endOk) return i;
      i = line.indexOf(name, i + 1);
    }
    return -1;
  }

  private static boolean nameChar(char c) {
    return c == '_' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
  }

  /** Name after "Friend request from " with any [RANK] removed, or null. */
  static String friendRequester(String line) {
    int i = line.indexOf("Friend request from ");
    if (i < 0) return null;
    String rest = line.substring(i + "Friend request from ".length()).trim();
    if (rest.startsWith("[")) {
      int close = rest.indexOf(']');
      if (close < 0) return null;
      rest = rest.substring(close + 1).trim();
    }
    int space = rest.indexOf(' ');
    if (space >= 0) rest = rest.substring(0, space);
    for (int k = 0; k < rest.length(); k++) if (!nameChar(rest.charAt(k))) return null;
    return rest.isEmpty() || rest.length() > 16 ? null : rest;
  }

  static boolean lobbyJoin(String line) {
    if (playerChat(line)) return false;
    return line.contains("joined the lobby!") || line.contains(" into the lobby!");
  }

  private static final String[] ADS = {"/visit", "/g join", "/guild join", "discord.gg", "dsc.gg", "discord.com/invite"};

  static boolean ad(String line) {
    if (!playerChat(line)) return false;
    String lower = line.toLowerCase(Locale.ROOT);
    for (String a : ADS) if (lower.contains(a)) return true;
    return false;
  }

  static boolean mysteryBox(String line) {
    return !playerChat(line) && line.contains(" found ") && line.contains("Mystery Box");
  }

  static boolean tipReply(String line) {
    return line.startsWith("You tipped ") || line.startsWith("You already tipped ") || line.startsWith("No one has a network booster active");
  }

  static boolean booster(String line) {
    if (playerChat(line) || !line.contains("Booster")) return false;
    return line.contains("activated") || line.contains("is now active") || line.contains("has expired");
  }

  static boolean questDone(String line) {
    return !playerChat(line) && (line.startsWith("Daily Quest: ") || line.startsWith("Weekly Quest: ")) && line.endsWith("Completed!");
  }

  /** "Red Bed" out of "BED DESTRUCTION > Red Bed was ... by X!", or null when the line is not a bed message. */
  static String bedTeam(String line) {
    if (!line.startsWith("BED DESTRUCTION")) return null;
    int gt = line.indexOf('>');
    if (gt < 0) return null;
    String rest = line.substring(gt + 1).trim();
    int was = rest.indexOf(" was ");
    return was > 0 ? rest.substring(0, was) : rest;
  }

  /** User filter: comma or semicolon separated words (case ignored); an entry starting with "re:" is a regular expression. */
  static final class Filter {
    private String source;
    private final List<String> words = new ArrayList<String>();
    private final List<Pattern> patterns = new ArrayList<Pattern>();

    boolean matches(String spec, String line) {
      if (spec == null || spec.trim().isEmpty()) return false;
      if (!spec.equals(source)) compile(spec);
      if (words.isEmpty() && patterns.isEmpty()) return false;
      String lower = line.toLowerCase(Locale.ROOT);
      for (int i = 0; i < words.size(); i++) if (lower.contains(words.get(i))) return true;
      for (int i = 0; i < patterns.size(); i++) if (patterns.get(i).matcher(line).find()) return true;
      return false;
    }

    private void compile(String spec) {
      source = spec;
      words.clear();
      patterns.clear();
      for (String part : spec.split("[,;]")) {
        String p = part.trim();
        if (p.isEmpty()) continue;
        if (p.startsWith("re:")) {
          try { patterns.add(Pattern.compile(p.substring(3).trim(), Pattern.CASE_INSENSITIVE)); }
          catch (PatternSyntaxException ignored) { }
        } else words.add(p.toLowerCase(Locale.ROOT));
      }
    }
  }
}
