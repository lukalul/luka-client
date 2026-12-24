package dev.cbui;

import dev.cbui.feature.pings.PingBook;
import dev.cbui.feature.pings.PingLimit;
import dev.cbui.feature.pings.TeamSides;
import dev.cbui.feature.pings.TeamSides.Player;
import dev.cbui.social.PingLink;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Plain-Java checks for team pings: the limit, who counts as a teammate, and how markers renew. */
final class PingChecks {
  private static final Set<UUID> NOBODY = Collections.emptySet();

  private PingChecks() {}

  static void run() {
    limit();
    sides();
    alone();
    teams();
    book();
    hash();
  }

  private static void limit() {
    PingLimit l = new PingLimit(4, 6000);
    long t = 1_000_000;
    for (int i = 0; i < 4; i++) truth(l.take(t + i * 250), "ping " + i + " of the burst");
    truth(!l.take(t + 1000) && l.left(t + 1000) == 5000, "then a wait: " + l.left(t + 1000));
    truth(!l.take(t + 5999) && l.take(t + 6000), "the first makes room after 6 s");
    truth(!l.take(t + 6100) && l.take(t + 6250), "then the second");
    truth(l.left(t - 100_000) == 0, "a clock set back does not lock it");
    int sent = 0;
    PingLimit all = new PingLimit(4, 6000);
    for (int ms = 0; ms < 60_000; ms += 50) if (all.take(t + ms)) sent++;
    truth(sent == 40, "a held key sends 40 a minute, got " + sent);
  }

  private static void sides() {
    String s = "\u00a7";
    truth(TeamSides.side(s + "a" + s + "lG " + s + "r" + s + "a") == 10, "Hypixel green");
    truth(TeamSides.side(s + "c" + s + "lR " + s + "r" + s + "c") == 12, "Hypixel red");
    truth(TeamSides.side(s + "f" + s + "lW " + s + "r" + s + "f") == 15, "Hypixel white");
    truth(TeamSides.side(s + "8" + s + "lS " + s + "r" + s + "8") == 8, "Hypixel gray");
    truth(TeamSides.side(s + "cR ") == 12 && TeamSides.side(s + "aG ") == 10, "CompMC");
    truth(TeamSides.side(s + "9[BLUE] ") == 9 && TeamSides.side(s + "e[Y] ") == 14, "a side in brackets");
    for (String none : new String[] {null, "", s + "7", s + "8", s + "f", "Red ", s + "l", s, s + "b[MVP" + s + "c+" + s + "b] ", s + "a[VIP] ", s + "c[ADMIN] ",
        s + "7[SPECTATOR] ", s + "6[MVP" + s + "2++" + s + "6] ", s + "7[12] ", s + "c[" + s + "fYOUTUBE" + s + "c] "})
      truth(TeamSides.side(none) == -1, "no side: " + none);
  }

  private static Player p(String name, String team, int size, String prefix) {
    return new Player(name, UUID.nameUUIDFromBytes(name.getBytes()), team, size, prefix, true, false);
  }

  private static String mates(Player me, Set<UUID> sent, Player... others) {
    List<Player> all = new ArrayList<Player>(Arrays.asList(others));
    all.add(me);
    StringBuilder b = new StringBuilder();
    for (Player m : TeamSides.mates(me, all, sent)) b.append(m.name);
    return b.toString();
  }

  /** Every player alone in a team: Hypixel and CompMC. */
  private static void alone() {
    String green = "\u00a7a\u00a7lG \u00a7r\u00a7a", red = "\u00a7c\u00a7lR \u00a7r\u00a7c";
    Player me = p("me", "Green15", 1, green);
    is("a", mates(me, NOBODY, p("a", "Green19", 1, green), p("b", "Red3", 1, red), p("c", null, 0, ""), p("d", "z1", 1, "\u00a77")));
    is("", mates(me, NOBODY, p("a", "Green19", 1, green), p("c", "z1", 1, "\u00a77"))); // no other side: not a team game
    is("", mates(p("me", "x1", 1, "\u00a77"), NOBODY, p("a", "x2", 1, "\u00a77"), p("b", "Red3", 1, red)));
    is("", mates(p("me", "r1", 1, "\u00a7b[MVP\u00a7c+\u00a7b] "), NOBODY, p("a", "r2", 1, "\u00a7b[MVP\u00a7c+\u00a7b] "), p("b", "r3", 1, "\u00a7a[VIP] "), p("c", "r4", 1, red)));
    is("a", mates(p("me", "ta0", 1, "\u00a7cR "), NOBODY, p("a", "ta1", 1, "\u00a7cR "), p("b", "tb0", 1, "\u00a7aG ")));
    is("", mates(p("me", null, 0, ""), NOBODY, p("a", null, 0, ""), p("b", "Red3", 1, red)));
    is("", mates(new Player("me", new UUID(1, 1), "Green15", 1, green, true, true), NOBODY, p("a", "Green19", 1, green), p("b", "Red3", 1, red)));
    is("", mates(me, NOBODY, new Player("a", new UUID(1, 2), "Green19", 1, green, true, true), p("b", "Red3", 1, red)));
    is("", mates(me, NOBODY, new Player("a", null, "Green19", 1, green, true, false), p("b", "Red3", 1, red))); // account not known
    Player[] many = new Player[41];
    for (int i = 0; i < 40; i++) many[i] = p("n" + i, "g" + i, 1, green);
    many[40] = p("b", "Red3", 1, red);
    is("", mates(me, NOBODY, many));
  }

  private static void teams() {
    Player me = p("me", "red", 3, "\u00a7c"), a = p("a", "red", 3, "\u00a7c"), b = p("b", "blue", 3, "\u00a79"), free = p("c", null, 0, "");
    is("a", mates(me, NOBODY, a, b));
    is("a", mates(me, NOBODY, a, free));
    is("", mates(me, NOBODY, a)); // everybody in one team
    is("", mates(p("me", "all", 64, "\u00a7c"), NOBODY, p("a", "all", 64, "\u00a7c"), b));
    is("", mates(p("me", "vip", 5, "\u00a7a[VIP] "), NOBODY, p("a", "vip", 5, "\u00a7a[VIP] "), b));
    is("", mates(p("me", "default", 9, "\u00a77"), NOBODY, p("a", "default", 9, "\u00a77"), b));
    is("", mates(p("me", "default", 9, ""), NOBODY, p("a", "default", 9, ""), b)); // no colour, members can hurt each other
    is("a", mates(new Player("me", new UUID(1, 1), "t", 2, "", false, false), NOBODY, p("a", "t", 2, ""), b));
    is("b", mates(p("me", null, 0, ""), new HashSet<UUID>(Arrays.asList(b.uuid)), a, b)); // named by the server
    UUID far = new UUID(5, 5);
    List<Player> named = TeamSides.mates(me, Arrays.asList(me, a), new HashSet<UUID>(Arrays.asList(me.uuid, a.uuid, far)));
    truth(named.size() == 2 && named.get(0) == a && named.get(1).uuid.equals(far) && named.get(1).name.isEmpty(), "named, but in no list: still a teammate");
  }

  private static void book() {
    PingBook book = new PingBook();
    UUID me = new UUID(0, 1), other = new UUID(0, 2);
    long t = 1_000_000;
    PingBook.Mark m = book.own(me, "You", 10, 64, 10, 0, -1, 20, t, 8000);
    truth(!m.danger && m.until == t + 8000, "a new marker");
    truth(book.own(me, "You", 11, 64, 10.5, 0, -1, 20, t + 300, 8000) == m && m.danger && m.x == 10, "twice quickly: danger, at the same place");
    truth(book.own(me, "You", 11, 64, 10, 0, -1, 20, t + 3000, 8000) == m && m.danger && m.until == t + 11_000, "renewed");
    truth(book.own(me, "You", 20, 64, 10, 0, -1, 20, t + 3200, 8000) != m && book.marks().size() == 2, "another place");
    truth(book.own(me, "You", 26, 64, 10, 0, -1, 150, t + 6000, 8000).x == 20, "far away the same place is wider");
    truth(book.own(me, "You", 10, 64, 10, 1, -1, 20, t + 6000, 8000) != m, "another dimension");
    PingBook.Mark r = book.received(other, "Mate", 10, 64, 10, 0, 5, false, 500, t + 7000, 8000);
    truth(r != m && r.until == t + 14_500, "somebody else's at the same place stays its own; its age counts");
    truth(book.received(other, "Mate", 10, 64, 10, 0, 5, true, 0, t + 7300, 8000) == r && r.danger, "theirs turns to danger");
    truth(book.received(other, "Mate", 0, 0, 0, 0, 5, false, 8000, t + 7300, 8000) == null, "too old");
    for (int i = 0; i < 6; i++) book.received(other, "Mate", 100 + i * 10, 64, 0, 0, 5, false, 0, t + 7400 + i, 8000);
    int n = 0;
    for (PingBook.Mark k : book.marks()) if (k.from.equals(other)) n++;
    truth(n == 4 && !book.marks().contains(r), "four of one player at most, got " + n);
    truth(!book.clean(t + 100_000) && book.marks().isEmpty(), "all gone in the end");
  }

  private static void hash() {
    String h = PingLink.hash("mc.hypixel.net");
    truth(h.matches("[0-9a-f]{16}"), "16 digits: " + h);
    for (String same : new String[] {"hypixel.net", "MC.Hypixel.net:25565", "hypixel.net.", " play.hypixel.net "}) truth(h.equals(PingLink.hash(same)), same);
    truth(!h.equals(PingLink.hash("compmc.net")), "another server");
    truth(PingLink.hash("127.0.0.1:25565").equals(PingLink.hash("127.0.0.1")) && !PingLink.hash("127.0.0.1").equals(PingLink.hash("10.0.0.1")), "numbers");
    truth(PingLink.hash("localhost") != null && PingLink.hash("") == null && PingLink.hash(null) == null, "short and none");
  }

  private static void is(String expected, String found) {
    truth(expected.equals(found), "mates should be '" + expected + "', are '" + found + "'");
  }

  private static void truth(boolean ok, String what) {
    if (!ok) throw new AssertionError(what);
  }
}
