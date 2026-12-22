package dev.cbui.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cbui.Cbui;
import dev.cbui.feature.online.LukaOnlineModule;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.entity.player.EntityPlayer;

/**
 * The client's link to luka's online service: signs in, tells the service you are online, asks which of the players around you use luka
 * (and their rank and cape), and keeps the friends list. Nothing here ever blocks the game: all requests run on one background thread and the
 * game only reads what has already arrived. If the service cannot be reached the client just retries later, and the game is unaffected.
 *
 * The address of the service is https://api.luka.wtf unless config/luka-network.json ({"api": "http://127.0.0.1:8787"}), the system property
 * luka.api or the environment variable LUKA_API says otherwise (the last two win over the file).
 */
public final class LukaNet {
  public static final String DEFAULT_API = "https://api.luka.wtf";

  /** What is known about one luka user. */
  public static final class Info {
    /** {@code cape} is the id of the cape they wear ("" for none); {@code capeRef} has its picture and animation, or is null. */
    public final String uuid, name, rank, cape;
    public final CapeRef capeRef, wings, hat;

    Info(String uuid, String name, String rank, CapeRef capeRef, CapeRef wings, CapeRef hat) {
      this.wings = wings;
      this.hat = hat;
      this.uuid = uuid;
      this.name = name;
      this.rank = rank;
      this.capeRef = capeRef;
      this.cape = capeRef == null ? "" : capeRef.id;
    }
  }

  /** A cape the service hands out: its id, its picture (the SHA-256 of the PNG the service serves) and its animation. */
  public static final class CapeRef {
    public final String id, name, art;
    public final int frames, frameMs;

    public final dev.cbui.cosmetics.WingModel model;
    public final dev.cbui.cosmetics.HatModel hat;
    public final String meshKey;

    CapeRef(String id, String name, String art, int frames, int frameMs, dev.cbui.cosmetics.WingModel model, dev.cbui.cosmetics.HatModel hat) {
      this.model = model;
      this.hat = hat;
      this.meshKey = model != null ? art + model.config.toString() : hat != null ? art + hat.config.toString() : null;
      this.id = id;
      this.name = name;
      this.art = art;
      this.frames = frames;
      this.frameMs = frameMs;
    }

    /** Where the picture is, on luka's service (built from the hash, never from an address in the reply). */
    public String path() { return "/v1/cosmetics/art/" + art + ".png"; }

    /** "cape", "wings" or "hat": also the slot it is worn in. */
    public String kind() { return hat != null ? "hat" : model != null ? "wings" : "cape"; }

    JsonObject toJson() {
      JsonObject o = new JsonObject();
      o.addProperty("id", id);
      o.addProperty("name", name);
      o.addProperty("art", art);
      o.addProperty("frames", frames);
      o.addProperty("frameMs", frameMs);
      if (model != null) o.add("model", model.config);
      if (hat != null) o.add("hat", hat.config);
      return o;
    }

    /** The service's object of that kind, or null. */
    static CapeRef parse(JsonElement e, String kind) {
      CapeRef ref = parse(e);
      return ref != null && ref.kind().equals(kind) ? ref : null;
    }

    /** The service's cape object, or null (no cape, an older service that sends none, or anything unusable). */
    static CapeRef parse(JsonElement e) {
      if (e == null || !e.isJsonObject()) return null;
      JsonObject o = e.getAsJsonObject();
      String id = str(o, "id"), art = str(o, "art").toLowerCase(java.util.Locale.ROOT);
      if (!id.matches("[A-Za-z0-9_]{1,32}") || !art.matches("[0-9a-f]{64}")) return null;
      int frames = num(o, "frames", 1), ms = num(o, "frameMs", 100);
      if (frames < 1 || frames > 64) return null;
      String name = SafeText.safeText(str(o, "name"), 40);
      return new CapeRef(id, name.isEmpty() ? id : name, art, frames, Math.max(20, Math.min(10_000, ms)), dev.cbui.cosmetics.WingModel.parse(o.get("model")),
          dev.cbui.cosmetics.HatModel.parse(o.get("hat")));
    }
  }

  /** One row of the friends screen. */
  public static final class Person {
    public final String uuid, name, rank, cape, server;
    public final boolean online;

    public Person(JsonObject o) {
      uuid = SafeText.uuidOrEmpty(str(o, "uuid"));
      name = SafeText.playerName(str(o, "name"));
      rank = str(o, "rank");
      cape = str(o, "cape");
      server = SafeText.serverAddress(str(o, "server"));
      online = o.has("online") && !o.get("online").isJsonNull() && o.get("online").getAsBoolean();
    }
  }

  /** The friends, incoming requests and requests I sent, as last received. */
  public static final class FriendsData {
    public final List<Person> friends, incoming, outgoing;

    FriendsData(List<Person> f, List<Person> i, List<Person> o) {
      friends = f;
      incoming = i;
      outgoing = o;
    }
  }

  /** One cape of the catalogue, as this account sees it. */
  public static final class CapeEntry {
    public final String id, name;
    /** "rank" (comes with a rank: owned through mine, or only for those ranks), "gift", "purchase", or "" (not owned, no rank gives it). */
    public final String kind;
    public final boolean owned, animated;
    public final CapeRef ref;

    CapeEntry(CapeRef ref, boolean animated, boolean owned, String kind) {
      this.ref = ref;
      this.id = ref.id;
      this.name = ref.name;
      this.animated = animated;
      this.owned = owned;
      this.kind = kind;
    }
  }

  /** One direct message between me and a friend. */
  public static final class Message {
    public final long id, ts;
    public final String from, to, text;

    Message(JsonObject o) {
      id = o.has("id") ? o.get("id").getAsLong() : 0;
      ts = o.has("ts") ? o.get("ts").getAsLong() : 0;
      from = SafeText.uuidOrEmpty(str(o, "from"));
      to = SafeText.uuidOrEmpty(str(o, "to"));
      text = SafeText.safeText(str(o, "text"), MESSAGE_MAX);
    }
  }

  /** What the render thread reads: keyed by the UUID object so a lookup per player per frame builds no strings. */
  private static final class Cached {
    final Info info; // null: known not to be a luka user
    final long at;

    Cached(Info info, long at) {
      this.info = info;
      this.at = at;
    }
  }

  private static final Info NONE = new Info("", "", "", null, null, null);
  // badges and capes change rarely: looked up again after 5 minutes (10 when the player is not on luka); 2026-12-03, fewer calls
  private static final long FOUND_TTL = 300_000L, MISSING_TTL = 600_000L;
  /** How long a player once seen as a luka user keeps the logo while the service says they are not online. */
  private static final long STICKY_MS = 30 * 60_000L;
  private static final Map<String, Long> missingSince = new ConcurrentHashMap<String, Long>();

  private static final Map<String, Info> known = new ConcurrentHashMap<String, Info>();
  private static final Map<String, Long> fetchedAt = new ConcurrentHashMap<String, Long>();
  private static final Map<UUID, Cached> byUuid = new ConcurrentHashMap<UUID, Cached>();
  private static volatile UUID selfUuid;
  private static final Set<String> wanted = Collections.synchronizedSet(new HashSet<String>());
  private static final Set<String> lastOnline = new HashSet<String>();
  private static final List<String> notices = Collections.synchronizedList(new ArrayList<String>());

  private static final ExecutorService worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
    @Override public Thread newThread(Runnable r) {
      Thread t = new Thread(r, "luka-net");
      t.setDaemon(true);
      return t;
    }
  });

  private static volatile String token;
  /** The Minecraft account {@code token} belongs to: when the game switches accounts, luka signs in again as the new one. */
  private static volatile String signedFor;
  /** The login the last sign-in was tried with: another one (account switched, or signed in again) is tried at once. */
  private static net.minecraft.util.Session triedWith;
  private static volatile Info self;
  private static volatile FriendsData friends = new FriendsData(Collections.<Person>emptyList(), Collections.<Person>emptyList(), Collections.<Person>emptyList());
  private static volatile String status = "Not connected";
  /** Set when the service refused a sign-in and Mojang had refused this account's login token (an offline account). */
  private static volatile boolean needsMicrosoft;
  /** The last mojangProof found no usable Minecraft login (no token, or Mojang answered 401/403 to it). */
  private static volatile boolean loginRefused;
  private static volatile String lastAction = "";
  private static volatile boolean friendsLoaded;
  private static volatile boolean fastFriends;
  private static volatile String apiBase;
  /** Conversations by the friend's uuid; guarded by itself. */
  private static final Map<String, List<Message>> conversations = new HashMap<String, List<Message>>();
  private static final Map<String, Integer> unreadCount = new HashMap<String, Integer>();
  /** A ping from a friend waiting to be shown (made on the network thread, shown on the client thread). */
  private static final class IncomingPing {
    final long id;
    final String name, rank;
    final int x, y, z, dim;

    IncomingPing(JsonObject o) {
      id = o.get("id").getAsLong();
      name = str(o, "name");
      rank = str(o, "rank");
      x = o.get("x").getAsInt();
      y = o.get("y").getAsInt();
      z = o.get("z").getAsInt();
      dim = o.has("dim") ? o.get("dim").getAsInt() : 0;
    }
  }

  private static final List<IncomingPing> incomingPings = Collections.synchronizedList(new ArrayList<IncomingPing>());
  /** Waypoints made for pings: {waypoint id, expiry time}. Client thread only. */
  private static final List<Object[]> pingMarks = new ArrayList<Object[]>();
  private static long lastPingId;
  private static long nextPings;
  private static volatile boolean busyPings;
  private static String pingServer = "";
  private static final long PING_LIFETIME = 180_000L;

  private static long lastMessageId;
  private static long nextMessages;
  private static volatile boolean busyMessages, messagesLoaded;
  private static volatile String openChat = "";
  private static volatile List<CapeEntry> capeCatalog = Collections.emptyList();
  private static volatile String capeSelected = "";
  private static volatile boolean capesLoaded, busyCapes;
  /** The service answered 404 to the cosmetics endpoints: it has no capes yet (the screen says so, nothing retries). */
  private static volatile boolean capesUnavailable;

  private static long nextSession, nextHeartbeat, nextFriends, nextScan, nextLookup;
  /** How often the service wants to hear that this player is still online (it says so at sign-in). */
  private static volatile long heartbeatMs = 30_000L;
  /**
   * Fewer requests per player: the heartbeat asks for friends and the newest message id too
   * ({@code want: all}), so the separate friends and message polls stop while no friends or chat screen is open.
   * False against an API that does not answer with them (the old polls then run as before).
   */
  private static volatile boolean combined;
  private static volatile long combinedHeartbeatMs = 30_000L;
  private static long backoff = 10_000L;
  private static volatile boolean signingIn, busyHeartbeat, busyFriends, busyLookup;
  private static volatile String presenceServer;

  private LukaNet() {}

  // ---- read side (render and UI threads)

  /** The luka user behind this player, or null when they do not use luka (or it is not known yet; a lookup is then queued). */
  /** Test rig: known players and their cape ids. */
  static String debugCapes() {
    StringBuilder b = new StringBuilder();
    for (Info i : known.values()) b.append(i.name).append('=').append(i.cape == null || i.cape.isEmpty() ? "-" : i.cape).append(i.capeRef == null ? "" : "*").append(' ');
    return b.toString();
  }

  /** The player you play as, whatever uuid the server gave it (offline-mode servers make one from the name). */
  private static boolean isLocalPlayer(UUID id) {
    try {
      net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
      return mc != null && mc.thePlayer != null && id.equals(mc.thePlayer.getUniqueID());
    } catch (Throwable ignored) {
      return false;
    }
  }

  /** A render-only lookup. The regular scan fills the UUID cache and queues refreshes. */
  public static CapeRef wingsFor(UUID id) {
    if (id == null) return null;
    CapeRef trying = tryOn;
    if (trying != null && trying.model != null && dev.cbui.cosmetics.CapeLayer.still && isLocalPlayer(id)) return trying;
    Info found = shown(id);
    return found == null ? null : found.wings;
  }

  /** The hat this player shows, or null; a render-only lookup like {@link #wingsFor}. */
  public static CapeRef hatFor(UUID id) {
    if (id == null) return null;
    CapeRef trying = tryOn;
    if (trying != null && trying.hat != null && dev.cbui.cosmetics.CapeLayer.still && isLocalPlayer(id)) return trying;
    Info found = shown(id);
    return found == null ? null : found.hat;
  }

  private static Info shown(UUID id) {
    Map<UUID, Info> replayed = replayInfo;
    Info me = self;
    Info found;
    if (replayed != null) found = replayed.get(id);
    else if (token == null && !anonymous()) return null;
    else if (me != null && (id.equals(selfUuid) || isLocalPlayer(id))) found = me;
    else {
      Cached cached = byUuid.get(id);
      found = cached == null ? null : cached.info;
    }
    return found;
  }

  public static Info info(UUID id) {
    CapeRef trying = tryOn;
    if (trying != null && trying.model == null && trying.hat == null && id != null && dev.cbui.cosmetics.CapeLayer.still && isLocalPlayer(id)) {
      Info me = self;
      return new Info(id.toString(), me == null ? "" : me.name, me == null ? "member" : me.rank, trying, me == null ? null : me.wings, me == null ? null : me.hat);
    }
    Map<UUID, Info> replayed = replayInfo;
    if (replayed != null) return id == null ? null : replayed.get(id); // a replay shows what was shown when it was recorded
    if (id == null || (token == null && !anonymous())) return null; // not signed in (service down): nobody is known, and nothing is queued or built per frame
    if (id.equals(selfUuid)) return self; // first: a cape I just changed shows at once, not after the lookup cache runs out
    if (self != null && isLocalPlayer(id)) return self; // offline-mode servers give you another uuid: you are still you
    Cached fast = byUuid.get(id);
    if (fast != null && System.currentTimeMillis() - fast.at <= (fast.info == null ? MISSING_TTL : FOUND_TTL)) return fast.info;
    String key = id.toString();
    Info me = self;
    if (me != null && me.uuid.equals(key)) return me;
    Info cached = known.get(key);
    Long when = fetchedAt.get(key);
    long age = when == null ? Long.MAX_VALUE : System.currentTimeMillis() - when;
    if (cached == null || age > (cached == NONE ? MISSING_TTL : FOUND_TTL)) wanted.add(key);
    return cached == null || cached == NONE ? null : cached;
  }

  // ---- replays (SubFrame, by class name): the luka users shown while recording, so a replay shows the same rank
  // icons and capes instead of asking the service at playback time (the luka logo of the other
  // player vanished near the end of a replay; it was looked up live)

  private static volatile Map<UUID, Info> replayInfo;
  private static String lastCaptured;
  private static long lastCaptureAt, lastFullAt;

  /**
   * Recording: the luka users among the players in the world now, as JSON, when it changed since the last call (and
   * once every 10 s anyway, so any cut of an instant replay holds one); null otherwise. Checked at most twice a second.
   */
  public static String replayCapture() {
    long now = System.currentTimeMillis();
    if (now - lastCaptureAt < 500L) return null;
    lastCaptureAt = now;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.theWorld == null || replayInfo != null) return null;
    JsonObject all = new JsonObject();
    for (Object o : mc.theWorld.playerEntities) {
      Info i = info(((EntityPlayer) o).getUniqueID());
      boolean emoting = !dev.cbui.feature.emotes.Emotes.playing(((EntityPlayer) o).getUniqueID()).isEmpty();
      if (i == null && !emoting) continue;
      if (i == null) i = new Info("", "", "", null, null, null);
      JsonObject e = new JsonObject();
      e.addProperty("n", i.name);
      e.addProperty("r", i.rank);
      if (i.capeRef != null) e.add("c", i.capeRef.toJson());
      if (i.wings != null && i.wings.model != null) e.add("wings", i.wings.toJson());
      if (i.hat != null) e.add("hat", i.hat.toJson());
      dev.cbui.feature.emotes.Emotes.capture(((EntityPlayer) o).getUniqueID(), e);
      all.add(((EntityPlayer) o).getUniqueID().toString(), e);
    }
    String text = all.toString();
    if (text.length() > 60_000) { // a record holds at most 64 KB: a crowd goes without its hats
      for (Map.Entry<String, JsonElement> en : all.entrySet()) en.getValue().getAsJsonObject().remove("hat");
      text = all.toString();
      if (text.length() > 60_000) return null;
    }
    String same = text.replaceAll("\"emoteAge\":-?\\d+", ""); // the age alone is no change
    if (same.equals(lastCaptured) && now - lastFullAt < 10_000L) return null;
    lastCaptured = same;
    lastFullAt = now;
    return text;
  }

  /** Playback: from now on luka shows exactly these users (one recorded snapshot). */
  public static void replayApply(String json) {
    replayApplyAt(json, 0);
  }

  /** The same, for a moment {@code later} ms after the snapshot was taken. */
  public static void replayApplyAt(String json, long later) {
    Map<UUID, Info> map = new java.util.HashMap<UUID, Info>();
    Map<UUID, Object[]> emotes = new java.util.HashMap<UUID, Object[]>();
    try {
      JsonObject all = new JsonParser().parse(json).getAsJsonObject();
      for (Map.Entry<String, JsonElement> en : all.entrySet()) {
        if (!en.getValue().isJsonObject()) continue;
        JsonObject e = en.getValue().getAsJsonObject();
        map.put(UUID.fromString(en.getKey()), new Info(en.getKey(), SafeText.safeText(str(e, "n"), 16), SafeText.safeText(str(e, "r"), 24), CapeRef.parse(e.get("c")), CapeRef.parse(e.get("wings")), CapeRef.parse(e.get("hat"), "hat")));
        if (e.has("emote")) emotes.put(UUID.fromString(en.getKey()), new Object[] {e.get("emote").getAsString(), e.get("emoteAge").getAsLong() + later});
      }
    } catch (RuntimeException bad) {
      return; // a damaged record changes nothing
    }
    replayInfo = map;
    dev.cbui.feature.emotes.Emotes.only(emotes, null);
  }

  /** Whether a replay is being watched or rendered. */
  public static boolean inReplay() { return replayInfo != null; }

  /** The replay closed: back to the live service. */
  public static void replayEnd() {
    replayInfo = null;
    lastCaptured = null;
    dev.cbui.feature.emotes.Emotes.clear();
  }

  public static Info self() { return self; }
  public static boolean connected() { return token != null; }
  /** This game's account is an offline account (Mojang refused its login): Luka Online needs a Microsoft account. */
  public static boolean needsMicrosoftAccount() { return needsMicrosoft; }
  public static String status() { return status; }
  public static String lastAction() { return lastAction; }
  public static FriendsData friends() { return friends; }
  public static boolean friendsLoaded() { return friendsLoaded; }
  public static String api() { return api0(); }

  /** The friends screen asks for quicker refreshes while it is open. */
  public static void fastFriends(boolean on) {
    fastFriends = on;
    if (on) nextFriends = 0;
  }

  // ---- emotes: which luka players near you play one now

  private static long nextEmotes;
  private static volatile boolean busyEmotes;

  /** Whether the service lets this account play emotes (told at sign-in). */
  private static volatile boolean emotesAllowed;

  public static boolean emotesAllowed() {
    return emotesAllowed && token != null;
  }

  /** What the service was last told of my emote ("" = none) and when that one began. */
  private static String toldEmote = "";
  private static long toldStart, nextTold;
  private static volatile boolean busyTold;
  /** The last report did not arrive: tell it again. */
  private static volatile boolean toldFailed;

  /**
   * Every client tick: the emote I play now ("" = none) and how many ms it has run. A change is told at once, again
   * when it did not arrive, and a running one every 30 seconds: the service drops what is no longer reported.
   */
  public static void ownEmote(final String id, long age) {
    long now = System.currentTimeMillis();
    if (token == null || busyTold || now < nextTold || now < emotesOffUntil) return;
    final long start = now - age;
    boolean same = !toldFailed && id.equals(toldEmote) && (id.isEmpty() || Math.abs(start - toldStart) < 900);
    if (same && (id.isEmpty() || now < toldAgain)) return;
    toldEmote = id;
    toldStart = start;
    toldFailed = false;
    toldAgain = now + 30_000L;
    nextTold = now + 400L; // the service keeps no two closer than 300 ms
    busyTold = true;
    worker.execute(new Runnable() {
      @Override public void run() {
        try {
          JsonObject body = new JsonObject();
          if (!id.isEmpty()) {
            body.addProperty("id", id);
            body.addProperty("age", Math.max(0, System.currentTimeMillis() - start));
          }
          call("POST", "/v1/emotes", body);
        } catch (ApiException e) {
          if (e.code == 404) emotesOffUntil = System.currentTimeMillis() + 600_000L;
          else if (e.code == 403) emotesAllowed = false;
          else retryEmote();
        } catch (Exception e) {
          retryEmote();
        } finally {
          busyTold = false;
        }
      }
    });
  }

  private static long toldAgain;

  private static void retryEmote() {
    toldFailed = true;
    nextTold = System.currentTimeMillis() + 2000L;
  }

  /** A service without emotes is asked again after ten minutes. */
  private static volatile long emotesOffUntil;

  /** Once a second, and only while another luka player is near enough to be seen. */
  private static void tickEmotes(Minecraft mc, long now) {
    if (now < nextEmotes || now < emotesOffUntil || busyEmotes || mc.theWorld == null || mc.isSingleplayer() || !dev.cbui.feature.emotes.EmotesModule.wantsOthers()) return;
    nextEmotes = now + 1000L;
    final StringBuilder ids = new StringBuilder();
    int n = 0;
    for (Object o : mc.theWorld.playerEntities) {
      EntityPlayer p = (EntityPlayer) o;
      if (p == mc.thePlayer || n == 40 || p.getDistanceSqToEntity(mc.thePlayer) > 64 * 64) continue;
      Info i = info(p.getUniqueID());
      if (i == null || i.name.isEmpty()) continue;
      ids.append(n++ == 0 ? "" : ",").append(p.getUniqueID());
    }
    final UUID me = mc.thePlayer.getUniqueID();
    if (n == 0) return;
    busyEmotes = true;
    worker.execute(new Runnable() {
      @Override public void run() {
        try {
          final Map<UUID, Object[]> list = new java.util.HashMap<UUID, Object[]>();
          long asked = System.currentTimeMillis();
          JsonObject emotes = call("GET", "/v1/emotes?uuids=" + ids, null).getAsJsonObject("emotes");
          // the ages were right about halfway through the request
          long way = Math.min(1000, Math.max(0, System.currentTimeMillis() - asked) / 2);
          for (Map.Entry<String, JsonElement> e : emotes.entrySet()) {
            JsonObject v = e.getValue().getAsJsonObject();
            list.put(UUID.fromString(e.getKey()), new Object[] {v.get("id").getAsString(), v.get("age").getAsLong() + way});
          }
          Minecraft.getMinecraft().addScheduledTask(new Runnable() {
            @Override public void run() { if (replayInfo == null) dev.cbui.feature.emotes.Emotes.only(list, me); }
          });
        } catch (ApiException e) {
          if (e.code == 404) emotesOffUntil = System.currentTimeMillis() + 600_000L;
        } catch (Exception ignored) {
          // asked again in a second
        } finally {
          busyEmotes = false;
        }
      }
    });
  }

  // ---- pings: mark a place for the friends who are on the same server

  /** Sends the place to friends on this server and marks it for yourself. Call on the client thread while in a multiplayer world. */
  public static void sendPing(int x, int y, int z) {
    Minecraft mc = Minecraft.getMinecraft();
    final String server = currentServer(mc);
    if (token == null || server == null || mc.theWorld == null) {
      lastAction = "Pings need luka online and a multiplayer server";
      return;
    }
    final int dim = mc.theWorld.provider.getDimensionId();
    final int px = x, py = y, pz = z;
    mark("Ping: you", px, py, pz, 0xFFFFFFFF);
    lastAction = "Ping sent";
    worker.execute(new Runnable() {
      @Override public void run() {
        try {
          JsonObject body = new JsonObject();
          body.addProperty("server", server);
          body.addProperty("x", px);
          body.addProperty("y", py);
          body.addProperty("z", pz);
          body.addProperty("dim", dim);
          call("POST", "/v1/pings", body);
          nextPings = 0;
        } catch (ApiException e) {
          lastAction = e.getMessage();
        } catch (Exception e) {
          lastAction = "Could not reach luka online";
        }
      }
    });
  }

  private static void mark(String name, int x, int y, int z, int argb) {
    String id = PingWaypoints.add(name, x, y, z, argb);
    if (id != null) pingMarks.add(new Object[] {id, System.currentTimeMillis() + PING_LIFETIME});
  }

  private static void refreshPings(final String server) {
    try {
      JsonObject reply = call("GET", "/v1/pings?after=" + lastPingId + "&server=" + URLEncoder.encode(server, "UTF-8"), null);
      JsonArray array = reply.getAsJsonArray("pings");
      if (array != null) {
        for (JsonElement e : array) {
          IncomingPing p = new IncomingPing(e.getAsJsonObject());
          if (p.id <= lastPingId) continue;
          lastPingId = p.id;
          incomingPings.add(p);
        }
      }
    } catch (Exception ignored) {
      // tried again soon
    } finally {
      nextPings = System.currentTimeMillis() + 3_000L;
      busyPings = false;
    }
  }

  /** Client thread: shows what arrived and removes the markers that ran out. */
  private static void tickPings(Minecraft mc, LukaOnlineModule module, long now) {
    String server = currentServer(mc);
    if (server == null || mc.theWorld == null) {
      pingServer = "";
      return;
    }
    if (!server.equals(pingServer)) { // a new server: start the list again
      pingServer = server;
      lastPingId = 0;
      incomingPings.clear();
      if (pingMarks.isEmpty()) PingWaypoints.purgeLeftovers();
    }
    if (now >= nextPings && !busyPings && module.showPings()) {
      busyPings = true;
      final String s = server;
      worker.execute(new Runnable() {
        @Override public void run() { refreshPings(s); }
      });
    }
    if (!incomingPings.isEmpty()) {
      List<IncomingPing> batch;
      synchronized (incomingPings) {
        batch = new ArrayList<IncomingPing>(incomingPings);
        incomingPings.clear();
      }
      int dimension = mc.theWorld.provider.getDimensionId();
      for (IncomingPing p : batch) {
        if (!module.showPings() || p.dim != dimension) continue;
        mark("Ping: " + p.name, p.x, p.y, p.z, 0xFF000000 | Ranks.get(p.rank).color);
        if (module.friendAlerts()) mc.thePlayer.addChatMessage(new net.minecraft.util.ChatComponentText("§5[luka] §f" + p.name + " §7pinged §f" + p.x + " " + p.y + " " + p.z));
        if (mc.getSoundHandler() != null) mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.create(new net.minecraft.util.ResourceLocation("note.pling"), 1.4f));
      }
    }
    for (java.util.Iterator<Object[]> it = pingMarks.iterator(); it.hasNext();) {
      Object[] m = it.next();
      if (now >= (Long) m[1]) {
        PingWaypoints.remove((String) m[0]);
        it.remove();
      }
    }
  }

  // ---- direct messages

  /** The conversation with this friend, oldest first. */
  public static List<Message> conversation(String uuid) {
    synchronized (conversations) {
      List<Message> list = conversations.get(uuid);
      return list == null ? new ArrayList<Message>() : new ArrayList<Message>(list);
    }
  }

  public static int unread(String uuid) {
    synchronized (conversations) {
      Integer n = unreadCount.get(uuid);
      return n == null ? 0 : n;
    }
  }

  public static int totalUnread() {
    int sum = 0;
    synchronized (conversations) {
      for (Integer n : unreadCount.values()) sum += n;
    }
    return sum;
  }

  /** The message screen reports which friend it shows: that conversation counts as read and refreshes faster. */
  public static void openChat(String uuid) {
    openChat = uuid == null ? "" : uuid;
    if (!openChat.isEmpty()) {
      synchronized (conversations) { unreadCount.remove(openChat); }
      dev.cbui.gui.onyx.MessagePopups.read(openChat);
      nextMessages = 0;
    }
  }

  /** Sends a message to a friend (in the background; it appears in the conversation when the service has it). */
  public static void sendMessage(final String toUuid, final String text) {
    final String clean = SafeText.safeText(text, MESSAGE_MAX);
    if (clean.isEmpty() || token == null) return;
    lastAction = "...";
    worker.execute(new Runnable() {
      @Override public void run() {
        try {
          JsonObject body = new JsonObject();
          body.addProperty("to", toUuid);
          body.addProperty("text", clean);
          call("POST", "/v1/messages", body);
          lastAction = "";
          nextMessages = 0;
        } catch (ApiException e) {
          lastAction = e.getMessage();
        } catch (Exception e) {
          lastAction = "Could not reach luka online";
        }
      }
    });
  }

  private static void refreshMessages() {
    try {
      JsonObject reply = call("GET", "/v1/messages?after=" + lastMessageId, null);
      JsonArray array = reply.getAsJsonArray("messages");
      Info me = self;
      boolean quiet = !messagesLoaded; // the first load is history: no alerts for it
      Map<String, Integer> fresh = new java.util.LinkedHashMap<String, Integer>(); // friend: how many new
      Map<String, String> last = new HashMap<String, String>();
      if (array != null && me != null) {
        for (JsonElement e : array) {
          // each message on its own: one the game cannot read is skipped, never stops the ones after it
          Message m;
          try {
            if (e == null || !e.isJsonObject()) continue;
            m = new Message(e.getAsJsonObject());
          } catch (RuntimeException bad) {
            continue;
          }
          if (m.id <= lastMessageId) continue;
          lastMessageId = m.id;
          if (m.text.isEmpty() || m.from.isEmpty() || m.to.isEmpty()) continue;
          boolean incoming = m.to.equals(me.uuid);
          if (!incoming && !m.from.equals(me.uuid)) continue; // not mine
          String other = incoming ? m.from : m.to;
          synchronized (conversations) {
            List<Message> list = conversations.get(other);
            if (list == null) {
              if (conversations.size() >= MAX_CONVERSATIONS) continue;
              list = new ArrayList<Message>();
              conversations.put(other, list);
            }
            list.add(m);
            if (list.size() > 200) list.remove(0);
            if (incoming && !quiet && !other.equals(openChat)) {
              Integer n = unreadCount.get(other);
              unreadCount.put(other, n == null ? 1 : n + 1);
            }
          }
          if (incoming && !quiet && !other.equals(openChat)) {
            Integer n = fresh.get(other);
            fresh.put(other, n == null ? 1 : n + 1);
            last.put(other, m.text);
          }
        }
      }
      for (Map.Entry<String, Integer> e : fresh.entrySet()) {
        Person from = person(e.getKey());
        if (from != null) dev.cbui.gui.onyx.MessagePopups.arrived(from, last.get(e.getKey()), e.getValue());
      }
      messagesLoaded = true;
    } catch (Exception ignored) {
      // tried again on the next round
    } finally {
      nextMessages = System.currentTimeMillis() + (!openChat.isEmpty() ? 2_000L : combined ? 600_000L : 9_000L);
      busyMessages = false;
    }
  }

  private static Person person(String uuid) {
    for (Person p : friends.friends) if (p.uuid.equals(uuid)) return p;
    return null;
  }

  public static String nameOf(String uuid) {
    Person p = person(uuid);
    return p == null ? "a friend" : p.name;
  }

  // ---- capes

  public static List<CapeEntry> capes() { return capeCatalog; }
  public static String selectedWings() {
    Info me = self;
    return me == null || me.wings == null ? "" : me.wings.id;
  }

  public static String selectedHat() {
    Info me = self;
    return me == null || me.hat == null ? "" : me.hat.id;
  }

  public static String selectedCape() { return capeSelected; }
  public static boolean capesLoaded() { return capesLoaded; }
  /** True when luka online answered that it has no capes (an older service): the cape screen says so. */
  public static boolean capesUnavailable() { return capesUnavailable; }

  private static final String NO_CAPES = "Capes are not on luka online yet";

  /**
   * Asks the service for its capes, the ones this account owns and the one it wears (the cape screen calls this when it opens).
   * A service without capes answers 404: that is remembered, the screen says so, and nothing is asked again until the next sign-in.
   */
  public static void refreshCapes() {
    if (token == null || busyCapes || capesUnavailable) return;
    busyCapes = true;
    worker.execute(new Runnable() {
      @Override public void run() {
        try {
          JsonObject catalogue = call("GET", "/v1/cosmetics/catalogue", null);
          JsonObject mine = call("GET", "/v1/me/cosmetics", null);
          Map<String, String> owned = new HashMap<String, String>();
          JsonArray ownedArray = mine.has("owned") && mine.get("owned").isJsonArray() ? mine.getAsJsonArray("owned") : new JsonArray();
          for (JsonElement e : ownedArray) {
            if (e != null && e.isJsonObject()) owned.put(str(e.getAsJsonObject(), "id"), str(e.getAsJsonObject(), "source"));
          }
          List<CapeEntry> list = new ArrayList<CapeEntry>();
          JsonArray array = catalogue.has("cosmetics") && catalogue.get("cosmetics").isJsonArray() ? catalogue.getAsJsonArray("cosmetics") : new JsonArray();
          for (JsonElement e : array) {
            if (e == null || !e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            CapeRef ref = CapeRef.parse(o, o.has("kind") ? str(o, "kind") : "cape");
            if (ref == null) continue;
            boolean forRanks = o.has("ranks") && o.get("ranks").isJsonArray() && o.getAsJsonArray("ranks").size() > 0;
            String source = owned.get(ref.id);
            boolean animated = (o.has("animated") && o.get("animated").isJsonPrimitive() && o.get("animated").getAsBoolean()) || ref.frames > 1;
            list.add(new CapeEntry(ref, animated, source != null, source != null ? source : forRanks ? "rank" : ""));
          }
          JsonObject equipped = mine.has("equipped") && mine.get("equipped").isJsonObject() ? mine.getAsJsonObject("equipped") : new JsonObject();
          CapeRef worn = CapeRef.parse(equipped.get("cape"));
          capeSelected = worn == null ? "" : worn.id;
          Info me = self;
          if (me != null) self = new Info(me.uuid, me.name, me.rank, worn, CapeRef.parse(equipped.get("wings")), CapeRef.parse(equipped.get("hat"), "hat"));
          capeCatalog = list;
          capesLoaded = true;
        } catch (ApiException e) {
          if (e.code == 404) {
            capesUnavailable = true;
            capesLoaded = true;
          }
        } catch (Exception ignored) {
          // the screen keeps what it had
        } finally {
          busyCapes = false;
        }
      }
    });
  }

  // ---- store

  /** One item for sale: the cosmetic, its kind ("cape", "wings" or "hat"), Tebex's price and whether this account owns it. */
  public static final class StoreItem {
    public final CapeRef ref;
    public final String kind, price, currency;
    public final boolean owned;

    StoreItem(CapeRef ref, String kind, String price, String currency, boolean owned) {
      this.ref = ref;
      this.kind = kind;
      this.price = price;
      this.currency = currency;
      this.owned = owned;
    }
  }

  private static volatile List<StoreItem> storeItems = Collections.emptyList();
  private static volatile boolean storeLoaded, storeOpen, busyStore;
  private static volatile String storeStatus = "";

  public static List<StoreItem> storeItems() { return storeItems; }
  public static boolean storeLoaded() { return storeLoaded; }
  /** False when the service has no store yet (or answered that it is closed). */
  public static boolean storeOpen() { return storeOpen; }
  /** The last store message ("" when nothing to say). */
  public static String storeStatus() { return storeStatus; }

  /**
   * Set while a menu draws the local player to try something on (with {@code CapeLayer.still}): wings replace the worn
   * wings, a cape the worn cape. Nobody else sees it.
   */
  public static volatile CapeRef tryOn;

  /** Asks the service what is for sale (the store screen calls this when it opens and after a checkout). */
  public static void refreshStore() {
    if (token == null || busyStore) return;
    busyStore = true;
    worker.execute(new Runnable() {
      @Override public void run() {
        try {
          JsonObject reply = call("GET", "/v1/store", null);
          List<StoreItem> list = new ArrayList<StoreItem>();
          JsonArray array = new JsonArray();
          // hats come in a list of their own: clients from before hats would sell them as capes
          for (String part : new String[] {"items", "hats"}) if (reply.has(part) && reply.get(part).isJsonArray()) array.addAll(reply.getAsJsonArray(part));
          for (JsonElement e : array) {
            if (e == null || !e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            String kind = str(o, "kind");
            CapeRef ref = CapeRef.parse(o, kind);
            if (ref == null) continue;
            boolean owned = o.has("owned") && o.get("owned").isJsonPrimitive() && o.get("owned").getAsBoolean();
            list.add(new StoreItem(ref, kind, str(o, "price"), str(o, "currency"), owned));
          }
          storeOpen = reply.has("open") && reply.get("open").getAsBoolean();
          storeItems = list;
          storeLoaded = true;
        } catch (ApiException e) {
          if (e.code == 404) {
            storeOpen = false;
            storeLoaded = true;
          } else {
            storeStatus = e.getMessage();
          }
        } catch (Exception e) {
          storeStatus = "Could not reach luka online";
        } finally {
          busyStore = false;
        }
      }
    });
  }

  /** Asks for a checkout link for this item and opens it in the browser (the purchase shows up after the payment). */
  public static void checkout(final String id) {
    if (token == null) return;
    storeStatus = "Opening the checkout...";
    worker.execute(new Runnable() {
      @Override public void run() {
        try {
          JsonObject body = new JsonObject();
          body.addProperty("id", id);
          String url = str(call("POST", "/v1/store/checkout", body), "url");
          if (!url.startsWith("https://")) throw new IOException("no checkout link");
          openBrowser(url);
          storeStatus = "Checkout opened in your browser. The item shows here once the payment is through.";
        } catch (ApiException e) {
          storeStatus = e.getMessage();
        } catch (Exception e) {
          storeStatus = "Could not reach luka online";
        }
      }
    });
  }

  /** Opens an address in the system browser (the game runs without Java's desktop toolkit). */
  static void openBrowser(String url) throws IOException {
    String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
    if (os.contains("win")) new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
    else if (os.contains("mac")) new ProcessBuilder("open", url).start();
    else new ProcessBuilder("xdg-open", url).start();
  }

  /** Wears this cape on my account (null = no cape). Other luka players see it within a minute (their lookup), I see it at once. */
  public static void equipCape(final String id) {
    equip(id, "cape");
  }

  /**
   * Wings are sold in the store and worn like capes (the server refuses wings the account does not own). When false,
   * everyone can see and try on wings in the cosmetics preview, and only wings given to the account can be worn.
   */
  public static final boolean WINGS_WEARABLE = true;

  /** True when this account owns these wings (a gift), so they can be worn before the store sells wings. */
  public static boolean ownsWings(String id) {
    if (id == null) return false;
    for (CapeEntry c : capes()) if (c.owned && c.ref.model != null && id.equals(c.id)) return true;
    return false;
  }

  public static void equipWings(String id) {
    if (id != null && !WINGS_WEARABLE && !ownsWings(id)) {
      lastAction = "Wings are coming soon";
      return;
    }
    equip(id, "wings");
  }

  /** Wears this hat on my account (null = no hat). */
  public static void equipHat(String id) {
    equip(id, "hat");
  }

  private static void equip(final String id, final String slot) {
    final boolean cape = "cape".equals(slot);
    final String previous = capeSelected;
    if (cape) capeSelected = id == null ? "" : id; // shown at once; put back if the service says no
    lastAction = "...";
    worker.execute(new Runnable() {
      @Override public void run() {
        try {
          JsonObject body = new JsonObject();
          body.addProperty("slot", slot);
          if (id == null) body.add("id", com.google.gson.JsonNull.INSTANCE);
          else body.addProperty("id", id);
          JsonObject reply = call("POST", "/v1/me/equip", body);
          JsonObject equipped = reply.has("equipped") && reply.get("equipped").isJsonObject() ? reply.getAsJsonObject("equipped") : new JsonObject();
          CapeRef worn = CapeRef.parse(equipped.get(slot));
          if (cape) capeSelected = worn == null ? "" : worn.id;
          Info me = self;
          if (me != null) self = new Info(me.uuid, me.name, me.rank, cape ? worn : me.capeRef, "wings".equals(slot) ? worn : me.wings, "hat".equals(slot) ? worn : me.hat);
          lastAction = (cape ? "Cape" : "hat".equals(slot) ? "Hat" : "Wings") + (id == null ? " removed" : " changed");
        } catch (ApiException e) {
          if (cape) capeSelected = previous;
          lastAction = e.code == 404 && id != null && capeCatalog.isEmpty() ? NO_CAPES : e.getMessage();
        } catch (Exception e) {
          if (cape) capeSelected = previous;
          lastAction = "Could not reach luka online";
        }
      }
    });
  }

  // ---- friend actions (run in the background; the list refreshes right after)

  public static void sendRequest(final String name) { action("request", "name", name, "Request sent to " + name); }
  public static void accept(Person p) { action("accept", "uuid", p.uuid, "You and " + p.name + " are friends now"); }
  public static void decline(Person p) { action("decline", "uuid", p.uuid, "Request removed"); }
  public static void remove(Person p) { action("remove", "uuid", p.uuid, p.name + " removed from your friends"); }

  private static void action(final String what, final String key, final String value, final String done) {
    lastAction = "...";
    worker.execute(new Runnable() {
      @Override public void run() {
        try {
          JsonObject body = new JsonObject();
          body.addProperty(key, value);
          JsonObject reply = call("POST", "/v1/friends/" + what, body);
          String state = reply.has("state") ? reply.get("state").getAsString() : "";
          lastAction = "friends".equals(state) ? "You are friends now" : done;
          nextFriends = 0;
        } catch (ApiException e) {
          lastAction = e.getMessage();
        } catch (Exception e) {
          lastAction = "Could not reach luka online";
        }
      }
    });
  }

  // ---- the tick (client thread)

  /** Called every client tick (by the Luka Online module). Schedules the background work that is due and shows pending friend alerts. */
  public static void tick(LukaOnlineModule module) {
    Minecraft mc = Minecraft.getMinecraft();
    long now = System.currentTimeMillis();
    try {
      if (token != null && signedFor != null && mc.getSession() != null && !signedFor.equals(String.valueOf(mc.getSession().getProfile().getId()))) {
        // another account now (the account switcher): nothing of the last one stays, its items and its store included
        reset();
      }
      if (token == null) {
        if (triedWith != null && triedWith != mc.getSession() && !signingIn) {
          // the last login was refused or luka was not reachable; that wait (up to 30 minutes) is not this login's
          reset();
          needsMicrosoft = false;
          status = "Signing in";
          backoff = 10_000L;
        }
        if (now >= nextSession && !signingIn && mc.getSession() != null) {
          signingIn = true;
          triedWith = mc.getSession();
          final String id = String.valueOf(mc.getSession().getProfile().getId());
          final String name = mc.getSession().getUsername();
          worker.execute(new Runnable() {
            @Override public void run() { signIn(id, name); }
          });
        }
        if (anonymous()) scanAndLookup(mc, now); // an offline account: capes only, through the public lookup
        return;
      }
      if (now >= nextHeartbeat && !busyHeartbeat) {
        busyHeartbeat = true;
        presenceServer = module.shareServer() ? currentServer(mc) : null;
        final String server = presenceServer;
        worker.execute(new Runnable() {
          @Override public void run() { heartbeat(server); }
        });
      }
      if (now >= nextFriends && !busyFriends) {
        busyFriends = true;
        worker.execute(new Runnable() {
          @Override public void run() { refreshFriends(); }
        });
      }
      if (dev.cbui.Release.PINGS) tickPings(mc, module, now);
      tickEmotes(mc, now);
      if (dev.cbui.Release.MESSAGES && now >= nextMessages && !busyMessages && self != null) {
        busyMessages = true;
        worker.execute(new Runnable() {
          @Override public void run() { refreshMessages(); }
        });
      }
      scanAndLookup(mc, now);
      if (!notices.isEmpty() && mc.thePlayer != null && module.friendAlerts()) {
        synchronized (notices) {
          for (String line : notices) mc.thePlayer.addChatMessage(new net.minecraft.util.ChatComponentText(line));
          notices.clear();
        }
      } else if (!module.friendAlerts()) {
        notices.clear();
      }
    } catch (Throwable error) {
      Cbui.reportOnce("luka online tick", error);
    }
  }

  private static String currentServer(Minecraft mc) {
    if (mc.theWorld == null || mc.isSingleplayer()) return null;
    net.minecraft.client.multiplayer.ServerData data = mc.getCurrentServerData();
    return data == null ? null : data.serverIP;
  }

  /**
   * Offline (cracked) accounts cannot sign in, but luka's team can give one a cape by its Discord: the public
   * /v1/users lookup still answers capes for them and for the players around them, so they see their own.
   */
  private static boolean anonymous() {
    return token == null && needsMicrosoft && dev.cbui.Release.COSMETICS;
  }

  private static void scanAndLookup(Minecraft mc, long now) {
    if (now >= nextScan) {
      nextScan = now + 2000L;
      scanPlayers(mc);
    }
    if (now >= nextLookup && !wanted.isEmpty() && !busyLookup) {
      nextLookup = now + 1500L;
      busyLookup = true;
      final List<String> batch = takeBatch(40);
      worker.execute(new Runnable() {
        @Override public void run() { lookup(batch); }
      });
    }
  }

  private static void scanPlayers(Minecraft mc) {
    if (mc.theWorld == null) return;
    long now = System.currentTimeMillis();
    List<String> found = new ArrayList<String>();
    if (mc.getNetHandler() != null) {
      Collection<NetworkPlayerInfo> infos = mc.getNetHandler().getPlayerInfoMap();
      for (NetworkPlayerInfo i : infos) if (i.getGameProfile() != null && i.getGameProfile().getId() != null) found.add(i.getGameProfile().getId().toString());
    }
    for (Object o : mc.theWorld.playerEntities) {
      EntityPlayer p = (EntityPlayer) o;
      if (p != mc.thePlayer || anonymous()) found.add(p.getUniqueID().toString());
    }
    for (String uuid : found) {
      Info cached = known.get(uuid);
      Long when = fetchedAt.get(uuid);
      long age = when == null ? Long.MAX_VALUE : now - when;
      if (cached == null || age > (cached == NONE ? MISSING_TTL : FOUND_TTL)) wanted.add(uuid);
    }
  }

  /** When each player's last cape or wings change was seen in a heartbeat (service time), so each is looked up once. */
  private static final Map<String, Long> changeSeen = new ConcurrentHashMap<String, Long>();

  /**
   * The heartbeat lists who changed their cape or wings lately ([uuid, time] pairs): players this game has looked up
   * are looked up again now, so a change shows within a heartbeat instead of when the 5 minute cache runs out.
   */
  private static void lookUpChanged(com.google.gson.JsonArray changes) {
    if (changeSeen.size() > 2000) changeSeen.clear();
    for (com.google.gson.JsonElement e : changes) {
      if (!e.isJsonArray() || e.getAsJsonArray().size() < 2) continue;
      String uuid = e.getAsJsonArray().get(0).getAsString().toLowerCase(java.util.Locale.ROOT);
      long at = e.getAsJsonArray().get(1).getAsLong();
      Long seen = changeSeen.put(uuid, at);
      if (seen != null && seen >= at) continue;
      if (known.containsKey(uuid) || fetchedAt.containsKey(uuid)) wanted.add(uuid);
    }
  }

  private static List<String> takeBatch(int max) {
    List<String> batch = new ArrayList<String>();
    synchronized (wanted) {
      java.util.Iterator<String> it = wanted.iterator();
      while (it.hasNext() && batch.size() < max) {
        batch.add(it.next());
        it.remove();
      }
    }
    return batch;
  }

  // ---- background work

  private static void signIn(String uuid, String name) {
    try {
      // Verified sign-in: the service hands out a server id and the game joins it at Mojang's session server, as it does
      // for an online-mode server; the service then asks Mojang whether this account joined it. The access token goes to
      // Mojang only, never to luka. A service without this step (the local stand-in) answers 404 and is used as before.
      String serverId = null;
      JsonObject start = new JsonObject();
      start.addProperty("uuid", uuid);
      start.addProperty("name", name);
      try {
        JsonObject s = call("POST", "/v1/session/start", start);
        if (s.has("serverId")) serverId = s.get("serverId").getAsString();
      } catch (IOException noVerification) {
        serverId = null;
      }
      JsonObject proof = serverId == null ? null : mojangProof(uuid, serverId);
      if (serverId != null && proof == null) {
        Minecraft mc = Minecraft.getMinecraft();
        try {
          mc.getSessionService().joinServer(mc.getSession().getProfile(), mc.getSession().getToken(), serverId);
        } catch (Exception notJoined) {
          // an offline account cannot join; the service then refuses the sign-in (a local test service may let it through)
        }
      }
      JsonObject body = new JsonObject();
      body.addProperty("uuid", uuid);
      body.addProperty("name", name);
      body.addProperty("version", Cbui.VERSION);
      if (serverId != null) body.addProperty("serverId", serverId);
      if (proof != null) body.add("proof", proof);
      JsonObject reply = call("POST", "/v1/session", body);
      if (reply.has("heartbeatSeconds")) heartbeatMs = Math.max(15, Math.min(300, reply.get("heartbeatSeconds").getAsInt())) * 1000L;
      if (reply.has("combinedHeartbeatSeconds")) combinedHeartbeatMs = Math.max(15, Math.min(300, reply.get("combinedHeartbeatSeconds").getAsInt())) * 1000L;
      JsonObject user = reply.getAsJsonObject("user");
      self = new Info(str(user, "uuid"), str(user, "name"), str(user, "rank"), CapeRef.parse(user.get("cape")), CapeRef.parse(user.get("wings")), CapeRef.parse(user.get("hat"), "hat"));
      // a service that does not say it yet: the owner rank
      emotesAllowed = user.has("emotes") ? user.get("emotes").getAsBoolean() : "owner".equals(str(user, "rank"));
      capesUnavailable = false; // a new sign-in may be to a newer service
      try {
        selfUuid = UUID.fromString(self.uuid);
      } catch (IllegalArgumentException e) {
        selfUuid = null;
      }
      signedFor = uuid;
      token = reply.get("token").getAsString();
      Feedback.offer(reply.get("feedback"), self);
      status = "Connected";
      needsMicrosoft = false;
      backoff = 10_000L;
      nextHeartbeat = 0;
      nextFriends = 0;
      try {
        Ranks.update(call("GET", "/v1/ranks", null).getAsJsonArray("ranks"));
      } catch (Exception ignored) {
        // the built-in table is fine
      }
    } catch (Exception e) {
      if (loginRefused && e instanceof ApiException && (((ApiException) e).code == 401 || ((ApiException) e).code == 400)) {
        // an offline account: the service only takes accounts Mojang vouches for, so asking again soon cannot help
        needsMicrosoft = true;
        status = "Needs a Microsoft account";
        nextSession = System.currentTimeMillis() + 30 * 60_000L;
      } else {
        status = "Offline";
        nextSession = System.currentTimeMillis() + backoff;
        backoff = Math.min(backoff * 2, 300_000L);
      }
    } finally {
      signingIn = false;
    }
  }

  /**
   * The sign-in proof luka's service checks with Mojang's published keys (Mojang refuses requests from luka's service, so it
   * cannot be asked directly): this account's Mojang player certificate (the key pair Mojang makes for signed chat), a
   * signature over this sign-in's server id made with it, and the account's textures property, which Mojang signs and which
   * holds the account name. Both come from Mojang with the game's own access token; the token goes to Mojang only. Null when
   * any part is not available (offline accounts, Mojang down): the older sign-in is used then.
   */
  private static JsonObject mojangProof(String uuid, String serverId) {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      String token = mc.getSession().getToken();
      loginRefused = false;
      if (token == null || token.isEmpty() || token.length() < 20) {
        loginRefused = true; // offline launchers pass no real token
        return null;
      }
      JsonObject cert;
      try {
        cert = mojang("POST", "https://api.minecraftservices.com/player/certificates", token);
      } catch (IOException e) {
        String m = String.valueOf(e.getMessage());
        loginRefused = m.endsWith(" 401") || m.endsWith(" 403"); // a token Mojang does not accept; anything else: Mojang unreachable
        return null;
      }
      JsonObject pair = cert.getAsJsonObject("keyPair");
      byte[] privateDer = java.util.Base64.getDecoder().decode(pem(pair.get("privateKey").getAsString()));
      java.security.PrivateKey privateKey = java.security.KeyFactory.getInstance("RSA").generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(privateDer));
      java.security.Signature signer = java.security.Signature.getInstance("SHA256withRSA");
      signer.initSign(privateKey);
      signer.update(serverId.getBytes(StandardCharsets.UTF_8));
      String undashed = uuid.replace("-", "");
      JsonObject profile = mojang("GET", "https://sessionserver.mojang.com/session/minecraft/profile/" + undashed + "?unsigned=false", null);
      JsonObject textures = null;
      for (com.google.gson.JsonElement e : profile.getAsJsonArray("properties")) {
        JsonObject prop = e.getAsJsonObject();
        if ("textures".equals(str(prop, "name")) && prop.has("signature")) textures = prop;
      }
      if (textures == null) return null;
      JsonObject proof = new JsonObject();
      proof.addProperty("publicKey", pem(pair.get("publicKey").getAsString()));
      proof.addProperty("expiresAt", java.time.Instant.parse(cert.get("expiresAt").getAsString()).toEpochMilli());
      proof.addProperty("keySignature", cert.get("publicKeySignatureV2").getAsString());
      proof.addProperty("challengeSignature", java.util.Base64.getEncoder().encodeToString(signer.sign()));
      JsonObject t = new JsonObject();
      t.addProperty("value", textures.get("value").getAsString());
      t.addProperty("signature", textures.get("signature").getAsString());
      proof.add("textures", t);
      return proof;
    } catch (Throwable notAvailable) {
      return null;
    }
  }

  /** The base64 body of a PEM block (header, footer and line breaks removed). */
  private static String pem(String text) {
    return text.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
  }

  /** A JSON call to Mojang (only Mojang ever gets the access token). */
  private static JsonObject mojang(String method, String url, String bearer) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
    c.setConnectTimeout(5000);
    c.setReadTimeout(8000);
    c.setRequestMethod(method);
    c.setRequestProperty("Accept", "application/json");
    if (bearer != null) c.setRequestProperty("Authorization", "Bearer " + bearer);
    if ("POST".equals(method)) {
      c.setDoOutput(true);
      c.setRequestProperty("Content-Type", "application/json");
      c.setFixedLengthStreamingMode(0);
      c.getOutputStream().close();
    }
    if (c.getResponseCode() != 200) throw new IOException("Mojang answered " + c.getResponseCode());
    try (InputStream in = c.getInputStream()) {
      return new JsonParser().parse(new String(readAll(in), StandardCharsets.UTF_8)).getAsJsonObject();
    }
  }

  private static void heartbeat(String server) {
    try {
      JsonObject body = new JsonObject();
      if (server != null) body.addProperty("server", server);
      // which builds are in use (staff-only status in the luka Discord; friends never see these, see PRIVACY.md)
      String luka = dev.cbui.report.LogSender.lukaVersion(); // "" without the launcher
      if (!luka.isEmpty()) body.addProperty("luka", luka);
      body.addProperty("minecraft", dev.cbui.report.LogSender.MINECRAFT);
      body.addProperty("renderer", dev.cbui.report.DebugRecorder.vulkan() ? "vulkan" : "normal");
      body.addProperty("want", "all");
      JsonObject reply = call("POST", "/v1/presence", body);
      long now = System.currentTimeMillis();
      if (reply != null && reply.has("friends") && reply.get("friends").isJsonArray()) {
        combined = true;
        FriendsData data = new FriendsData(people(reply, "friends"), people(reply, "incoming"), people(reply, "outgoing"));
        noticeChanges(data);
        friends = data;
        friendsLoaded = true;
        if (!fastFriends) nextFriends = now + 600_000L;
        if (reply.has("latestMessage") && reply.get("latestMessage").getAsLong() > lastMessageId) nextMessages = 0;
        if (reply.has("cosmeticChanges") && reply.get("cosmeticChanges").isJsonArray()) lookUpChanged(reply.getAsJsonArray("cosmeticChanges"));
      } else {
        combined = false;
      }
      nextHeartbeat = now + (combined ? combinedHeartbeatMs : heartbeatMs);
      status = "Connected";
    } catch (Exception e) {
      nextHeartbeat = System.currentTimeMillis() + 15_000L;
    } finally {
      busyHeartbeat = false;
    }
  }

  private static void refreshFriends() {
    try {
      JsonObject reply = call("GET", "/v1/friends", null);
      FriendsData data = new FriendsData(people(reply, "friends"), people(reply, "incoming"), people(reply, "outgoing"));
      noticeChanges(data);
      friends = data;
      friendsLoaded = true;
    } catch (Exception ignored) {
      // shown again on the next refresh
    } finally {
      nextFriends = System.currentTimeMillis() + (fastFriends ? 5_000L : combined ? 600_000L : 60_000L);
      busyFriends = false;
    }
  }

  private static void noticeChanges(FriendsData data) {
    Set<String> online = new HashSet<String>();
    for (Person p : data.friends) if (p.online) online.add(p.uuid);
    if (friendsLoaded) {
      for (Person p : data.friends) {
        if (p.online && !lastOnline.contains(p.uuid)) {
          notices.add("§5[luka] §f" + p.name + " §7is online" + (p.server.isEmpty() ? "" : " on " + p.server));
        }
      }
      for (Person p : data.incoming) {
        boolean seen = false;
        for (Person old : friends.incoming) if (old.uuid.equals(p.uuid)) seen = true;
        if (!seen) notices.add("§5[luka] §f" + p.name + " §7sent you a friend request");
      }
    }
    lastOnline.clear();
    lastOnline.addAll(online);
  }

  private static void lookup(List<String> batch) {
    try {
      StringBuilder ids = new StringBuilder();
      for (String id : batch) ids.append(ids.length() == 0 ? "" : ",").append(id);
      JsonObject reply = call("GET", "/v1/users?uuids=" + URLEncoder.encode(ids.toString(), "UTF-8"), null);
      JsonObject users = reply.getAsJsonObject("users");
      long now = System.currentTimeMillis();
      for (String id : batch) {
        JsonElement e = users.get(id);
        Info before = known.get(id);
        if (e != null && e.isJsonObject()) {
          JsonObject o = e.getAsJsonObject();
          known.put(id, new Info(id, str(o, "name"), str(o, "rank"), CapeRef.parse(o.get("cape")), CapeRef.parse(o.get("wings")), CapeRef.parse(o.get("hat"), "hat")));
          missingSince.remove(id);
        } else if (before != null && before != NONE && now - missingSince.computeIfAbsent(id, k -> now) < STICKY_MS) {
          // seen as a luka user before: a short gap in their connection to the service (it only counts players heard
          // from in the last 150 s) does not take the logo away mid-fight
        } else {
          known.put(id, NONE);
          missingSince.remove(id);
        }
        fetchedAt.put(id, now);
        try {
          Info found = known.get(id);
          byUuid.put(UUID.fromString(id), new Cached(found == NONE ? null : found, now));
        } catch (IllegalArgumentException ignored) {
          // not a UUID: only the slow path knows it
        }
      }
    } catch (Exception e) {
      synchronized (wanted) {
        wanted.addAll(batch);
      }
      nextLookup = System.currentTimeMillis() + 10_000L;
    } finally {
      busyLookup = false;
    }
  }

  private static List<Person> people(JsonObject reply, String key) {
    List<Person> out = new ArrayList<Person>();
    JsonArray array = reply.getAsJsonArray(key);
    if (array != null) for (JsonElement e : array) out.add(new Person(e.getAsJsonObject()));
    return out;
  }

  // ---- HTTP

  /** An error the service answered with (its message is meant to be shown). */
  static final class ApiException extends IOException {
    final int code;

    ApiException(int code, String message) {
      super(message);
      this.code = code;
    }
  }

  private static String api0() {
    String base = apiBase;
    if (base == null) {
      base = System.getProperty("luka.api");
      if (base == null || base.isEmpty()) base = System.getenv("LUKA_API");
      if (base == null || base.isEmpty()) base = fromFile();
      if (base == null || base.isEmpty()) base = DEFAULT_API;
      while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
      apiBase = base;
    }
    return base;
  }

  private static String fromFile() {
    try {
      File f = new File(Minecraft.getMinecraft().mcDataDir, "config/luka-network.json");
      if (!f.isFile()) return null;
      try (InputStreamReader in = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
        JsonObject o = new JsonParser().parse(in).getAsJsonObject();
        return o.has("api") ? o.get("api").getAsString().trim() : null;
      }
    } catch (Exception e) {
      return null;
    }
  }

  static void background(Runnable work) { worker.execute(work); }

  /** GET or POST JSON; returns the parsed reply object. */
  static JsonObject call(String method, String path, JsonObject body) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(api0() + path).openConnection();
    c.setConnectTimeout(4000);
    c.setReadTimeout(6000);
    c.setRequestMethod(method);
    c.setRequestProperty("Accept", "application/json");
    c.setRequestProperty("User-Agent", "luka/" + Cbui.VERSION);
    String t = token;
    if (t != null && !path.equals("/v1/session")) c.setRequestProperty("Authorization", "Bearer " + t);
    if (body != null) {
      byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
      c.setDoOutput(true);
      c.setRequestProperty("Content-Type", "application/json");
      c.setFixedLengthStreamingMode(data.length);
      try (OutputStream out = c.getOutputStream()) { out.write(data); }
    }
    int code = c.getResponseCode();
    InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
    String text = in == null ? "" : new String(readAll(in), StandardCharsets.UTF_8);
    JsonObject o;
    try {
      o = text.isEmpty() ? new JsonObject() : new JsonParser().parse(text).getAsJsonObject();
    } catch (RuntimeException e) {
      throw new IOException("bad reply from luka online");
    }
    if (code == 401 && !path.equals("/v1/session")) {
      token = null; // sign in again
      status = "Signing in";
      nextSession = 0;
    }
    if (code >= 400) {
      String error = SafeText.safeText(str(o, "error"), 80);
      throw new ApiException(code, error.isEmpty() ? "Error " + code : error);
    }
    return o;
  }

  /** GET raw bytes (cape files). */
  public static byte[] fetch(String path) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(api0() + path).openConnection();
    c.setConnectTimeout(4000);
    c.setReadTimeout(8000);
    c.setRequestProperty("User-Agent", "luka/" + Cbui.VERSION);
    if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
    try (InputStream in = c.getInputStream()) { return readAll(in); }
  }

  private static byte[] readAll(InputStream in) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buffer = new byte[8192];
    int n;
    long total = 0;
    while ((n = in.read(buffer)) > 0) {
      total += n;
      if (total > 4_000_000L) throw new IOException("reply too large");
      out.write(buffer, 0, n);
    }
    return out.toByteArray();
  }

  /** A whole-number field, or {@code fallback} when it is missing or not a number. */
  static int num(JsonObject o, String key, int fallback) {
    JsonElement e = o.get(key);
    try {
      return e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber() ? fallback : e.getAsInt();
    } catch (RuntimeException notInt) {
      return fallback;
    }
  }

  /** A text or number field, or "" (also when the field is an object or array: a bad reply never throws here). */
  static String str(JsonObject o, String key) {
    JsonElement e = o.get(key);
    return e == null || !e.isJsonPrimitive() ? "" : e.getAsString();
  }

  public static final int MESSAGE_MAX = SafeText.MESSAGE_MAX;
  private static final int MAX_CONVERSATIONS = 300;

  /** For tests and tools: forget everything and sign in again. */
  public static void reset() {
    Feedback.clear();
    token = null;
    self = null;
    emotesAllowed = false;
    toldEmote = "";
    known.clear();
    fetchedAt.clear();
    byUuid.clear();
    selfUuid = null;
    wanted.clear();
    nextSession = 0;
    friendsLoaded = false;
    capesLoaded = false;
    capesUnavailable = false;
    capeCatalog = Collections.emptyList();
    capeSelected = "";
    synchronized (conversations) {
      conversations.clear();
      unreadCount.clear();
    }
    lastMessageId = 0;
    messagesLoaded = false;
    nextMessages = 0;
    signedFor = null;
    storeItems = Collections.emptyList();
    storeLoaded = false;
    storeOpen = false;
    storeStatus = "";
  }

  /** Used by the test bot: a readable summary of the state. */
  public static String debug() {
    Info me = self;
    return "status=" + status + " api=" + api0() + " self=" + (me == null ? "-" : me.name + "/" + me.rank + "/" + me.cape)
        + " known=" + known.size() + " friends=" + friends.friends.size() + " incoming=" + friends.incoming.size() + " luka=" + lukaPlayers();
  }

  /** The luka players seen around this player, name=rank, for the test bot. */
  private static String lukaPlayers() {
    StringBuilder out = new StringBuilder("[");
    for (Info i : known.values()) if (i != null && i != NONE && i.name != null) out.append(i.name).append('=').append(i.rank).append(' ');
    return out.toString().trim() + "]";
  }
}
