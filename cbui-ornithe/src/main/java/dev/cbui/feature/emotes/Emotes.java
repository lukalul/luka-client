package dev.cbui.feature.emotes;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cbui.Cbui;
import dev.cbui.render.ReplayClock;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;

/**
 * The emotes and who plays one now. Only the drawn model moves: nothing about the player itself changes and nothing is
 * sent to the game server. Times run on the HUD's clock, so a paused or slowed replay shows them right.
 */
public final class Emotes {
  private static final float DEG = (float) (Math.PI / 180), HIP = 12;
  private static final long IN = 220, OUT = 220;
  private static List<Emote> all;
  private static final Map<UUID, Play> plays = new ConcurrentHashMap<>();
  /** While set, every player model drawn plays this (the wheel's small figures). */
  static Play preview;

  /** The emote wheel is drawing its figures: no name over them. */
  public static boolean previewing() {
    return preview != null;
  }
  private static final float[] A = new float[6];

  /** Whose emote ended here because they moved, and when that emote had begun: the service says so a moment later. */
  private static final Map<UUID, Long> walked = new ConcurrentHashMap<>();

  /** One player's running emote. */
  static final class Play {
    final Emote emote;
    final long start;
    /** When it was told to stop, or 0. */
    long stop;

    Play(Emote emote, long start) {
      this.emote = emote;
      this.start = start;
    }

    boolean over(long now) {
      if (frozen >= 0 && stop == 0) return false;
      // one that starts later waits: a replay reads its first snapshot ahead of time
      return stop != 0 ? now - stop > OUT || now < start - 1000 : !emote.loop && now - start > emote.length * 1000;
    }

    /** How much of the pose shows: a short blend in and out. */
    float weight(long now) {
      if (frozen >= 0 && stop == 0) return 1;
      float w = Math.min(1, Math.max(0, now - start) / (float) IN);
      if (stop != 0) w = Math.min(w, 1 - Math.min(1, Math.max(0, now - stop) / (float) OUT));
      return w * w * (3 - 2 * w);
    }
  }

  public static synchronized List<Emote> all() {
    if (all == null) {
      List<Emote> read = new ArrayList<>();
      try (InputStreamReader in = new InputStreamReader(Emotes.class.getResourceAsStream("/assets/cbui/emotes.json"), StandardCharsets.UTF_8)) {
        for (JsonElement e : new JsonParser().parse(in).getAsJsonObject().getAsJsonArray("emotes")) read.add(new Emote(e.getAsJsonObject()));
      } catch (Throwable error) {
        Cbui.reportOnce("emotes load", error);
      }
      all = Collections.unmodifiableList(read);
    }
    return all;
  }

  public static Emote byId(String id) {
    for (Emote e : all()) if (e.id.equals(id)) return e;
    return null;
  }

  /** Test aid: every emote shown at this many ms (-1 = off), for still pictures. */
  public static volatile int frozen = -1;

  private static long shown(Play p, long now) {
    return frozen >= 0 && preview == null ? frozen : Math.max(0, now - p.start);
  }

  // ---- who plays what ----

  /** Starts an emote that began {@code age} ms ago; the same one still running from about then goes on. */
  public static void start(UUID player, String id, long age) {
    Emote e = byId(id);
    if (e == null || player == null) return;
    long at = ReplayClock.hudMillis() - age;
    Play now = plays.get(player);
    Long walkedOff = walked.get(player);
    if (walkedOff != null && Math.abs(walkedOff - at) < 1500 && !dev.cbui.input.InputTrack.replaying()) return;
    if (now != null && now.stop == 0 && now.emote == e && Math.abs(now.start - at) < 900) return;
    if (!e.loop && age > e.length * 1000) return;
    plays.put(player, new Play(e, at));
  }

  public static void stop(UUID player) {
    Play p = player == null ? null : plays.get(player);
    if (p != null && p.stop == 0) p.stop = ReplayClock.hudMillis();
  }

  /** The id of what this player plays, or "". */
  public static String playing(UUID player) {
    Play p = player == null ? null : plays.get(player);
    return p == null || p.stop != 0 || p.over(ReplayClock.hudMillis()) ? "" : p.emote.id;
  }

  /** How long ago it started, in ms. */
  public static long age(UUID player) {
    Play p = plays.get(player);
    return p == null ? 0 : ReplayClock.hudMillis() - p.start;
  }

  /** Every client tick: forgets what is over. */
  static void clean() {
    if (plays.isEmpty()) return;
    long now = ReplayClock.hudMillis();
    for (Map.Entry<UUID, Play> e : plays.entrySet()) if (e.getValue().over(now)) plays.remove(e.getKey(), e.getValue());
  }

  public static void clear() {
    plays.clear();
    walked.clear();
  }

  /** Exactly these players emote, others stop (service replies and replays): {uuid: {id, age}}. */
  public static void only(Map<UUID, Object[]> list, UUID except) {
    for (UUID id : plays.keySet()) if (!id.equals(except) && !list.containsKey(id)) stop(id);
    for (Map.Entry<UUID, Object[]> e : list.entrySet())
      if (!e.getKey().equals(except)) start(e.getKey(), (String) e.getValue()[0], (Long) e.getValue()[1]);
  }

  private static Play of(Entity entity) {
    if (preview != null) return entity instanceof EntityPlayer ? preview : null;
    if (plays.isEmpty() || !(entity instanceof EntityPlayer) || !EmotesModule.shows(entity)) return null;
    Play p = plays.get(entity.getUniqueID());
    if (p != null && p.stop == 0 && !p.emote.walk && ((EntityPlayer) entity).limbSwingAmount > 0.35f && ReplayClock.hudMillis() - p.start > 600) {
      if (walked.size() > 200) walked.clear();
      walked.put(entity.getUniqueID(), p.start);
      stop(entity.getUniqueID());
    }
    return p;
  }

  // ---- the model ----

  /** How much of the emote's legs and whole-body moves shows at this walking speed (0 to 1): the rest is the game's walk. */
  static float standing(Emote e, float speed) {
    if (!e.walk) return 1;
    float w = 1 - Math.min(1, Math.max(0, speed) / 0.35f);
    return w * w * (3 - 2 * w);
  }

  /** Whether {@link #pose} would move this model now. */
  public static boolean active(Entity entity) {
    return (preview != null || !plays.isEmpty()) && of(entity) != null;
  }

  private static ModelRenderer[] parts(ModelBiped m) {
    return new ModelRenderer[] {m.bipedHead, m.bipedBody, m.bipedRightArm, m.bipedLeftArm, m.bipedRightLeg, m.bipedLeftLeg};
  }

  /** The parts' places and turns, to put back what the game itself does not set each frame. */
  public static float[] rest(ModelBiped m) {
    float[] out = new float[24];
    ModelRenderer[] parts = parts(m);
    for (int i = 0; i < 6; i++) {
      ModelRenderer r = parts[i];
      out[i * 4] = r.rotationPointX;
      out[i * 4 + 1] = r.rotationPointY;
      out[i * 4 + 2] = r.rotationPointZ;
      out[i * 4 + 3] = r.rotateAngleZ;
    }
    return out;
  }

  /** Undoes a pose before the game sets its own angles again. */
  public static void restore(ModelBiped m, float[] rest) {
    ModelRenderer[] parts = parts(m);
    for (int i = 0; i < 6; i++) {
      ModelRenderer r = parts[i];
      r.rotationPointX = rest[i * 4];
      r.rotationPointY = rest[i * 4 + 1];
      r.rotationPointZ = rest[i * 4 + 2];
      r.rotateAngleZ = rest[i * 4 + 3];
      if (i == Emote.BODY || i >= Emote.RIGHT_LEG) r.rotateAngleY = 0;
    }
    copy(m.bipedHead, m.bipedHeadwear);
  }

  private static void copy(ModelRenderer from, ModelRenderer to) {
    to.rotateAngleX = from.rotateAngleX;
    to.rotateAngleY = from.rotateAngleY;
    to.rotateAngleZ = from.rotateAngleZ;
    to.rotationPointX = from.rotationPointX;
    to.rotationPointY = from.rotationPointY;
    to.rotationPointZ = from.rotationPointZ;
  }

  /** Puts the emote's pose over the one the game has just set; {@code speed} is how fast the legs swing, 0 to 1. */
  public static void pose(ModelBiped m, Entity entity, float speed) {
    Play p = of(entity);
    if (p == null) return;
    long now = ReplayClock.hudMillis();
    float w = p.weight(now), time = shown(p, now) / 1000f;
    if (w <= 0) return;
    Emote e = p.emote;
    float legs = w * (preview != null ? 1 : standing(e, speed));
    float bx = 0, by = 0, bz = 0;
    if (e.moves(Emote.BODY)) {
      e.sample(Emote.BODY, time, A);
      bx = A[0] * DEG * w;
      by = A[1] * DEG * w;
      bz = A[2] * DEG * w;
    }
    turn(m.bipedHead, e, Emote.HEAD, time, w, bx * 0.6f, by, bz);
    turn(m.bipedRightArm, e, Emote.RIGHT_ARM, time, w, bx, by, bz);
    turn(m.bipedLeftArm, e, Emote.LEFT_ARM, time, w, bx, by, bz);
    turn(m.bipedRightLeg, e, Emote.RIGHT_LEG, time, legs, 0, 0, 0);
    turn(m.bipedLeftLeg, e, Emote.LEFT_LEG, time, legs, 0, 0, 0);
    if (e.moves(Emote.BODY)) {
      // the torso turns at the hips; head and arms ride on it
      m.bipedBody.rotateAngleX = m.bipedBody.rotateAngleX * (1 - w) + bx;
      m.bipedBody.rotateAngleY = m.bipedBody.rotateAngleY * (1 - w) + by;
      m.bipedBody.rotateAngleZ = bz;
      ride(m.bipedBody, bx, by, bz);
      ride(m.bipedHead, bx, by, bz);
      ride(m.bipedRightArm, bx, by, bz);
      ride(m.bipedLeftArm, bx, by, bz);
    }
    copy(m.bipedHead, m.bipedHeadwear);
  }

  private static void turn(ModelRenderer r, Emote e, int part, float time, float w, float bx, float by, float bz) {
    if (e.moves(part)) {
      e.sample(part, time, A);
      r.rotateAngleX = r.rotateAngleX * (1 - w) + A[0] * DEG * w;
      r.rotateAngleY = r.rotateAngleY * (1 - w) + A[1] * DEG * w;
      r.rotateAngleZ = r.rotateAngleZ * (1 - w) + A[2] * DEG * w;
    }
    r.rotateAngleX += bx;
    r.rotateAngleY += by;
    r.rotateAngleZ += bz;
  }

  /** Moves a part's pivot with the torso's turn around the hips (x, then y, then z, as the model turns). */
  private static void ride(ModelRenderer r, float ax, float ay, float az) {
    float x = r.rotationPointX, y = r.rotationPointY - HIP, z = r.rotationPointZ;
    float s = (float) Math.sin(ax), c = (float) Math.cos(ax), t = y * c - z * s;
    z = y * s + z * c;
    y = t;
    s = (float) Math.sin(ay);
    c = (float) Math.cos(ay);
    t = x * c + z * s;
    z = -x * s + z * c;
    x = t;
    s = (float) Math.sin(az);
    c = (float) Math.cos(az);
    t = x * c - y * s;
    y = x * s + y * c;
    r.rotationPointX = t;
    r.rotationPointY = y + HIP;
    r.rotationPointZ = z;
  }

  /** The whole character's move and turn, on the matrix the model is drawn with (origin at the feet, y down, blocks). */
  public static void root(Entity entity, float speed) {
    Play p = of(entity);
    if (p == null || !p.emote.moves(Emote.ROOT)) return;
    long now = ReplayClock.hudMillis();
    float w = p.weight(now) * (preview != null ? 1 : standing(p.emote, speed));
    if (w <= 0) return;
    p.emote.sample(Emote.ROOT, shown(p, now) / 1000f, A);
    GlStateManager.translate(A[0] / 16 * w, -A[1] / 16 * w - HIP / 16, A[2] / 16 * w);
    if (A[5] != 0) GlStateManager.rotate(A[5] * w, 0, 0, 1);
    if (A[4] != 0) GlStateManager.rotate(A[4] * w, 0, 1, 0);
    if (A[3] != 0) GlStateManager.rotate(A[3] * w, 1, 0, 0);
    GlStateManager.translate(0, HIP / 16, 0);
  }

  /** Moves what hangs on the torso (capes, wings) with it: called on their matrix before they place themselves. */
  public static void attach(Entity entity) {
    Play p = of(entity);
    if (p == null || !p.emote.moves(Emote.BODY)) return;
    long now = ReplayClock.hudMillis();
    float w = p.weight(now);
    p.emote.sample(Emote.BODY, shown(p, now) / 1000f, A);
    GlStateManager.translate(0, HIP / 16, 0);
    if (A[2] != 0) GlStateManager.rotate(A[2] * w, 0, 0, 1);
    if (A[1] != 0) GlStateManager.rotate(A[1] * w, 0, 1, 0);
    if (A[0] != 0) GlStateManager.rotate(A[0] * w, 1, 0, 0);
    GlStateManager.translate(0, -HIP / 16, 0);
  }

  // ---- replays (through LukaNet's capture) ----

  /** What a player plays, for the recording: into their entry. */
  public static void capture(UUID player, JsonObject entry) {
    String id = playing(player);
    if (id.isEmpty()) return;
    entry.addProperty("emote", id);
    entry.addProperty("emoteAge", age(player));
  }

  private Emotes() { }
}
