package dev.cbui.feature.pings;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import dev.cbui.input.GameKey;
import dev.cbui.input.InputTrack;
import dev.cbui.render.ReplayClock;
import dev.cbui.social.LukaNet;
import dev.cbui.social.PingLink;
import dev.cbui.social.SafeText;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import org.lwjgl.input.Keyboard;

/**
 * Card "Team Pings": a key marks the place you look at for a few seconds, for you and for teammates who use luka too.
 * The game picks the teammates ({@link TeamSides}); luka's service passes the ping to exactly those ({@link PingLink}),
 * and their game checks again that you are on their team.
 */
public final class TeamPingsModule extends FeatureModule implements Features.Synced {
  static final int BURST = 4;
  static final long WINDOW = 6000;
  /** What one teammate may send here: a little more than their game allows, for pings that bunch up on the way. */
  private static final long WINDOW_IN = 5000;
  private static final int MOST_TARGETS = 16;
  private static final int OWN = 0xFFFFFFFF;
  private static final int[] COLOURS = {0xFF5AB8FF, 0xFFFFD34D, 0xFF6BE38B, 0xFFFF9F45, 0xFFFF8AD1, 0xFFB48CFF, 0xFF4DE3DC, 0xFFC6F25A};

  private final GameKey key = new GameKey("Ping for your team", Keyboard.KEY_G);
  private final Setting.Key keyRow = grouped("Key", add(new Setting.Key("Ping key", Keyboard.KEY_G,
      "Marks the place you look at. Twice quickly: danger")));
  private final Setting.Slider stay = grouped("Markers", add(new Setting.Slider("Stay for (s)", 8, 4, 15, 1, "Seconds until a marker is gone")));
  private final Setting.Slider markerSize = grouped("Markers", add(new Setting.Slider("Marker size (%)", 100, 60, 180, 5)));
  private final Setting.Toggle names = grouped("Markers", add(new Setting.Toggle("Show names", true, "")));
  private final Setting.Toggle others = grouped("Markers", add(new Setting.Toggle("Show pings from others", true,
      "Only from teammates who use luka")));
  private final Setting.Toggle sound = grouped("Sound", add(new Setting.Toggle("Ping sound", true, "")));
  private final Setting.Slider volume = grouped("Sound", add(Setting.showWhen(new Setting.Slider("Ping volume (%)", 50, 5, 100, 5), sound::get)));

  final PingBook book = new PingBook();
  private PingLimit limit = new PingLimit(BURST, WINDOW);
  private final Map<UUID, PingLimit> limits = new HashMap<UUID, PingLimit>();
  private final Map<UUID, Integer> colours = new HashMap<UUID, Integer>();
  private List<TeamSides.Player> mates = Collections.emptyList();
  private WorldClient world;
  private int ticks;
  /** What was last said about who gets the pings: teammates on luka and all of them, or -1. */
  private int toldOn = -1, toldAll = -1;
  private static boolean toldOff;
  private long lastRefused;

  /** The line under the crosshair: a text, or with {@code noteReady} the countdown to the next ping. */
  String note = "";
  long noteUntil, noteReady;

  public TeamPingsModule() {
    super("Team Pings", true);
    keyRow.bind(key);
  }

  @Override public String category() { return "UTILITY"; }

  @Override public String searchWords() { return "ping marker fortnite callout mark waypoint team danger"; }

  static TeamPingsModule instance() { return Features.get(TeamPingsModule.class); }

  boolean showNames() { return names.get(); }
  float markerScale() { return markerSize.get() / 100f; }
  private long stayMs() { return Math.round(stay.get() * 1000.0); }

  @Override public void enabled(boolean value) {
    super.enabled(value);
    if (!value && book != null) clear(); // the base class may call this before the fields exist
  }

  private void clear() {
    book.clear();
    mates = Collections.emptyList();
    noteUntil = 0;
  }

  @Override public void sync() {
    try {
      key.list();
      Minecraft mc = Minecraft.getMinecraft();
      if (mc.theWorld != world) { // another server, world or dimension
        world = mc.theWorld;
        clear();
        colours.clear();
        limits.clear();
        toldOn = toldAll = -1;
        ticks = 0;
      }
      boolean pressed = key.pressed();
      if (mc.thePlayer == null || mc.theWorld == null || InputTrack.replaying() || LukaNet.inReplay() || !enabled()) {
        PingLink.listen(null);
        while (PingLink.poll() != null) { } // not for now
        return;
      }
      String server = LukaNet.pingServer();
      if (server == null) mates = Collections.emptyList();
      else if (ticks++ % 10 == 0) {
        mates = PingGame.mates(mc);
        onLuka(); // asks for those not known yet, before the first ping
      }
      PingLink.listen(others.get() && !mates.isEmpty() ? server : null);
      long now = System.currentTimeMillis();
      receive(mc, server, now);
      int failed = PingLink.failed();
      if (failed != 0) failed(failed, now);
      if (pressed && mc.currentScreen == null) ping(mc, server, now);
      book.clean(now);
    } catch (Throwable error) {
      Cbui.reportOnce("team pings", error);
    }
  }

  /** The accounts of the teammates who use luka and are online. */
  private List<UUID> onLuka() {
    List<UUID> out = new ArrayList<UUID>();
    for (TeamSides.Player p : mates) if (LukaNet.mateOnLuka(p.uuid) && out.size() < MOST_TARGETS) out.add(p.uuid);
    return out;
  }

  private void ping(Minecraft mc, String server, long now) {
    long left = limit.left(now);
    if (left > 0) {
      noteReady = now + left;
      note = "";
      noteUntil = Math.min(noteReady, now + 1500);
      if (now - lastRefused > 250) tone(mc, "note.bass", 0.35f, 0.7f);
      lastRefused = now;
      return;
    }
    limit.take(now);
    double[] t = PingGame.target(mc);
    int dim = PingGame.dimension(mc);
    PingBook.Mark m = book.own(mc.thePlayer.getUniqueID(), "You", t[0], t[1], t[2], dim, OWN, t[3], now, stayMs());
    sound(mc, m.danger);
    mates = server == null ? Collections.<TeamSides.Player>emptyList() : PingGame.mates(mc);
    List<UUID> to = onLuka();
    tell(mc, server, to.size(), mates.size(), now);
    if (!to.isEmpty()) PingLink.send(to, server, m.x, m.y, m.z, dim, m.danger); // else only for yourself, as in singleplayer
  }

  /** Who does not get the pings, said once and again when it changes. */
  private void tell(Minecraft mc, String server, int on, int all, long now) {
    if (mc.isSingleplayer() || on == toldOn && all == toldAll) return;
    toldOn = on;
    toldAll = all;
    if (server == null) note("Luka Online is not connected", now);
    else if (all == 0) note("No teammates found here", now);
    else if (on == 0) note("No teammate on luka here", now);
    else if (on < all) note("Only " + on + " of " + all + " teammates " + (on == 1 ? "is" : "are") + " on luka", now);
  }

  private void receive(Minecraft mc, String server, long now) {
    PingLink.Got g;
    while ((g = PingLink.poll()) != null) {
      if (!others.get()) continue;
      TeamSides.Player from = mate(g.from);
      if (from == null) {
        mates = PingGame.mates(mc); // teams may have changed since
        from = mate(g.from);
      }
      if (from == null) continue;
      // seen here means the same server, whatever address each of the two joined with
      if (!g.server.equals(server) && !PingGame.listed(mc, name(from))) continue;
      PingLimit l = limits.get(g.from);
      if (l == null) limits.put(g.from, l = new PingLimit(BURST, WINDOW_IN));
      if (!l.take(now)) continue;
      PingBook.Mark m = book.received(g.from, name(from), g.x, g.y, g.z, g.dim, colour(g.from), g.danger, g.age, now, stayMs());
      if (m != null && g.dim == PingGame.dimension(mc)) sound(mc, m.danger);
    }
  }

  /** A teammate the server only names by account has the name luka's service knows. */
  private static String name(TeamSides.Player p) {
    LukaNet.Info i = p.name.isEmpty() ? LukaNet.info(p.uuid) : null;
    return !p.name.isEmpty() ? p.name : i == null || i.name.isEmpty() ? "Teammate" : SafeText.safeText(i.name, 16);
  }

  private TeamSides.Player mate(UUID id) {
    for (TeamSides.Player p : mates) if (id.equals(p.uuid)) return p;
    return null;
  }

  /** A teammate's colour: the same all game, and no two alike while there are enough. */
  private int colour(UUID id) {
    Integer c = colours.get(id);
    if (c != null) return c;
    int first = (id.hashCode() & 0x7FFFFFFF) % COLOURS.length, pick = COLOURS[first];
    for (int i = 0; i < COLOURS.length; i++) {
      int o = COLOURS[(first + i) % COLOURS.length];
      if (colours.containsValue(o)) continue;
      pick = o;
      break;
    }
    colours.put(id, pick);
    return pick;
  }

  private void failed(int why, long now) {
    if (why == PingLink.NOT_THERE) {
      if (!toldOff) note("Team pings are not on yet", now);
      toldOff = true;
    } else if (why == PingLink.NO_ANSWER) {
      note("Not sent: no answer from Luka Online", now);
    }
  }

  private void note(String text, long now) {
    note = text;
    noteReady = 0;
    noteUntil = now + 2200;
  }

  private void sound(Minecraft mc, boolean danger) {
    tone(mc, "note.pling", 0.6f, danger ? 0.8f : 1.5f);
  }

  private void tone(Minecraft mc, String name, float loud, float pitch) {
    if (sound.get()) PingGame.play(mc, name, loud * volume.get() / 100f, pitch);
  }

  // ---- replays: the markers that showed, inside the luka snapshot (LukaNet.replayCapture)

  private static PingBook replayed;

  /** What shows now, or null. */
  static PingBook shown() {
    if (LukaNet.inReplay() || InputTrack.replaying()) return replayed;
    TeamPingsModule m = instance();
    return m == null ? null : m.book;
  }

  /** The markers on screen for a recording, or null when there are none. */
  public static JsonArray capture() {
    TeamPingsModule m = instance();
    if (m == null || m.book.marks().isEmpty()) return null;
    long now = System.currentTimeMillis();
    JsonArray out = new JsonArray();
    for (PingBook.Mark k : m.book.marks()) {
      if (now >= k.until) continue;
      JsonObject o = new JsonObject();
      o.addProperty("from", k.from.toString());
      o.addProperty("name", k.name);
      o.addProperty("x", Math.round(k.x * 10) / 10.0);
      o.addProperty("y", Math.round(k.y * 10) / 10.0);
      o.addProperty("z", Math.round(k.z * 10) / 10.0);
      o.addProperty("dim", k.dim);
      o.addProperty("colour", k.colour);
      o.addProperty("danger", k.danger);
      o.addProperty("stay", k.until - k.at);
      o.addProperty("pingAge", now - k.at);
      out.add(o);
    }
    return out;
  }

  /** Playback: exactly these markers, {@code later} ms after they were captured. Null: none. */
  public static void replay(JsonElement list, long later) {
    PingBook b = new PingBook();
    if (list != null && list.isJsonArray()) try {
      long now = ReplayClock.hudMillis();
      for (JsonElement e : list.getAsJsonArray()) {
        if (!e.isJsonObject() || b.marks().size() >= 64) continue;
        JsonObject o = e.getAsJsonObject();
        PingBook.Mark k = new PingBook.Mark(UUID.fromString(o.get("from").getAsString()), SafeText.safeText(o.get("name").getAsString(), 16),
            o.get("x").getAsDouble(), o.get("y").getAsDouble(), o.get("z").getAsDouble(), o.get("dim").getAsInt(), o.get("colour").getAsInt() | 0xFF000000);
        k.danger = o.get("danger").getAsBoolean();
        long at = now - later - o.get("pingAge").getAsLong();
        b.put(k, at, at + o.get("stay").getAsLong());
      }
    } catch (RuntimeException damaged) {
      // the ones before it show
    }
    replayed = b;
  }

  public static void replayEnd() { replayed = null; }

  // ---- test aids

  /** x,y,z of a test marker relative to the player, a name, and ",danger" for one of those. */
  public static String test = "0,0,10,Steve";

  /** Shows {@link #test} as if a teammate had sent it. */
  public static String show() {
    TeamPingsModule m = instance();
    Minecraft mc = Minecraft.getMinecraft();
    String[] p = test.split(",");
    UUID id = UUID.nameUUIDFromBytes(p[3].getBytes());
    boolean danger = p.length > 4;
    m.book.received(id, p[3], mc.thePlayer.posX + Double.parseDouble(p[0]), mc.thePlayer.boundingBox.minY + Double.parseDouble(p[1]),
        mc.thePlayer.posZ + Double.parseDouble(p[2]), PingGame.dimension(mc), m.colour(id), danger, 0, System.currentTimeMillis(), m.stayMs());
    return debug();
  }

  /** For the test bot: teammates, markers and the link. */
  public static String debug() {
    TeamPingsModule m = instance();
    StringBuilder b = new StringBuilder("mates=[");
    for (TeamSides.Player p : m.mates) b.append(name(p)).append(LukaNet.mateOnLuka(p.uuid) ? "* " : " ");
    b.append("] marks=[");
    long now = System.currentTimeMillis();
    for (PingBook.Mark k : m.book.marks())
      b.append(k.name).append(k.danger ? "!" : "").append('@').append(Math.round(k.x)).append(',').append(Math.round(k.y)).append(',').append(Math.round(k.z))
          .append(':').append(k.until - now).append(' ');
    return b.append("] wait=").append(m.limit.left(now)).append(' ').append(PingLink.debug()).append(" key=").append(m.key.get()).append(" on=").append(m.enabled()).toString();
  }
}
