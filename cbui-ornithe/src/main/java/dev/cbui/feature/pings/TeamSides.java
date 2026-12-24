package dev.cbui.feature.pings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Who is on your side, from what the server shows. Three ways, in this order: the members the server names itself (Apollo
 * team view), a scoreboard team of 2 to 30 players, and, where every player sits alone in a team (Hypixel, CompMC), the
 * same side colour in the prefix. In doubt nobody counts: a ping must not reach the other side.
 */
public final class TeamSides {
  public static final int MOST = 30;
  private static final Set<String> SIDES = new HashSet<String>(Arrays.asList("red", "blue", "green", "yellow", "aqua", "white", "pink", "gray",
      "grey", "orange", "purple", "lime", "cyan", "magenta", "black", "brown"));

  /** One player of the tab list or the world. */
  public static final class Player {
    public final String name;
    public final UUID uuid;
    /** The scoreboard team's own name, or null; how many it holds; its prefix; whether its members can hurt each other. */
    final String team, prefix;
    final int size;
    final boolean friendlyFire, spectator;

    public Player(String name, UUID uuid, String team, int size, String prefix, boolean friendlyFire, boolean spectator) {
      this.name = name;
      this.uuid = uuid;
      this.team = team;
      this.size = size;
      this.prefix = prefix == null ? "" : prefix;
      this.friendlyFire = friendlyFire;
      this.spectator = spectator;
    }
  }

  private TeamSides() {}

  /** The colour digit a prefix ends in, or -1. */
  private static int colour(String prefix) {
    int code = -1;
    for (int i = 0; i + 1 < prefix.length(); i++) {
      if (prefix.charAt(i) != '\u00a7') continue;
      int c = "0123456789abcdef".indexOf(Character.toLowerCase(prefix.charAt(i + 1)));
      if (c >= 0) code = c;
    }
    return code;
  }

  private static String plain(String prefix) {
    return prefix.replaceAll("(?i)\u00a7[0-9a-fk-or]", "").replace("\u00a7", "").trim();
  }

  /** Something in brackets that is no side ("[MVP+]", "[12]"): a rank or a level. */
  private static boolean rank(String prefix) {
    String text = plain(prefix);
    int open = text.indexOf('[');
    if (open < 0) return false;
    int close = text.indexOf(']', open);
    String in = (close < 0 ? text.substring(open + 1) : text.substring(open + 1, close)).trim().toLowerCase(Locale.ROOT);
    return !(in.length() == 1 && Character.isLetter(in.charAt(0)) || SIDES.contains(in));
  }

  /** The side a prefix shows, as its colour digit (0 to 15), or -1: no colour, a rank, or grey as spectators have it. */
  public static int side(String prefix) {
    if (prefix == null || rank(prefix)) return -1;
    int c = colour(prefix);
    if (c == 7) return -1;
    // black, dark grey and white are names without a side, unless a letter says which side it is
    if ((c == 0 || c == 8 || c == 15) && plain(prefix).isEmpty()) return -1;
    return c;
  }

  /**
   * Those of {@code all} on the same side as {@code me} whose account is known. {@code sent}: the members the server names;
   * one who is not in {@code all} counts too, without a name.
   */
  public static List<Player> mates(Player me, List<Player> all, Set<UUID> sent) {
    List<Player> mates = new ArrayList<Player>();
    if (me == null || me.spectator) return mates;
    boolean team = teamCounts(me, all);
    int side = !team && me.team != null && me.size <= 1 ? side(me.prefix) : -1;
    if (side >= 0 && !sideCounts(side, me, all)) side = -1;
    Set<UUID> missing = new HashSet<UUID>(sent);
    missing.remove(me.uuid);
    for (Player p : all) {
      missing.remove(p.uuid);
      if (p.uuid == null || p.spectator || p.name.equals(me.name) || p.uuid.equals(me.uuid)) continue;
      if (sent.contains(p.uuid) || team && me.team.equals(p.team) || side >= 0 && p.team != null && p.size <= 1 && side(p.prefix) == side) mates.add(p);
    }
    for (UUID id : missing) mates.add(new Player("", id, null, 0, "", true, false));
    return mates;
  }

  /** A real team: 2 to 30 members, no rank, no spectators, and somebody listed who is not in it. */
  private static boolean teamCounts(Player me, List<Player> all) {
    if (me.team == null || me.size < 2 || me.size > MOST || rank(me.prefix)) return false;
    int c = colour(me.prefix);
    if (c == 7 || c < 0 && me.friendlyFire) return false; // the group everybody without a rank is in
    for (Player p : all) if (!me.team.equals(p.team)) return true;
    return false;
  }

  /** The colour splits the players: at most 30 have it and somebody has another side's. */
  private static boolean sideCounts(int side, Player me, List<Player> all) {
    int same = 0;
    boolean other = false;
    for (Player p : all) {
      int s = p.name.equals(me.name) ? -1 : side(p.prefix);
      if (s == side) same++;
      else if (s >= 0) other = true;
    }
    return other && same < MOST;
  }
}
