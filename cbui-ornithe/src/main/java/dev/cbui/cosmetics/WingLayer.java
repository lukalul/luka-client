package dev.cbui.cosmetics;

import dev.cbui.feature.Features;
import dev.cbui.feature.online.LukaOnlineModule;
import dev.cbui.social.CapeArt;
import dev.cbui.social.LukaNet;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.GL11;

/** Invoked inside the existing distance and visibility checks for equipped layers. */
public final class WingLayer {
  private WingLayer() {}

  // Populated by the binding and lightmap hooks, without querying the driver.
  public static int bound;
  public static float lightX, lightY;
  private static final Map<String, Asset> library = new HashMap<>();

  /** Measuring switch: time spent drawing capes and wings per player (read with {@link #timings}). */
  public static boolean timing;
  private static long timedNs, timedCalls;
  public static void timed(long ns) { timedNs += ns; timedCalls++; }
  /** Average microseconds per player since the last call, and how many players were drawn; then starts again. */
  public static String timings() {
    String out = String.format(java.util.Locale.ROOT, "us=%.3f calls=%d", timedCalls == 0 ? 0 : timedNs / 1000.0 / timedCalls, timedCalls);
    timedNs = timedCalls = 0;
    return out;
  }
  private static final Pose[] poses = new Pose[1024];
  static {
    for (int i=0; i<poses.length; i++) poses[i] = new Pose();
  }

  private static final class Asset {
    volatile BufferedImage image;
    BufferedImage mask;
    WingMesh mesh;
    volatile long retry;
    int tries;

    void load(LukaNet.CapeRef ref) {
      retry = Long.MAX_VALUE;
      tries++;
      Thread loader = new Thread(() -> {
        try {
          BufferedImage sheet = CapeArt.sheet(ref);
          String hash = ref.model.emissive;
          if (!hash.isEmpty()) {
            mask = ImageIO.read(new ByteArrayInputStream(LukaNet.fetch("/v1/cosmetics/art/" + hash + ".png")));
            if (mask == null || mask.getWidth()!=sheet.getWidth() || mask.getHeight()!=sheet.getHeight())
              throw new IOException("Invalid glow mask");
          }
          image = sheet;
        } catch (IOException failure) {
          retry = System.currentTimeMillis() + 120000;
        }
      }, "luka-wing-art");
      loader.setDaemon(true);
      loader.start();
    }
  }

  private static WingMesh resolve(LukaNet.CapeRef ref) {
    Asset a = library.get(ref.meshKey);
    if (a == null) {
      if (library.size() >= 40) return null;
      a = new Asset();
      library.put(ref.meshKey,a);
    }
    if (a.mesh == null) {
      BufferedImage ready = a.image;
      if (ready == null) {
        if (a.tries < 3 && System.currentTimeMillis() >= a.retry) a.load(ref);
        return null;
      }
      a.image = null;
      a.mesh = new WingMesh(ref.model,ready,a.mask);
      a.mask = null;
    }
    return a.mesh;
  }

  private static final class Pose {
    int id, equipped, landed, lastTick, airTicks;
    WingMesh mesh;
    final float[] angles = new float[4];
    /** The pose being eased towards the current one (standing, sprinting, gliding, sneaking) and the flap's strength. */
    final float[] base = new float[4];
    float strength, lastTime;
    boolean fresh = true;

    /** Ticks off the ground before a landing counts: steps, slabs and a remote player's flickering ground flag do not. */
    private static final int REAL_JUMP = 4;
    /** How quickly the wings follow a change of pose, in ticks (about a third of the way per tick). */
    private static final float EASE_TICKS = 2.5f;

    void update(AbstractClientPlayer e, float partial, WingMesh next) {
      WingModel m = next.model;
      int tick = e.ticksExisted;
      if (mesh != next || id != e.getEntityId() || tick < equipped) {
        mesh = next;
        id = e.getEntityId();
        equipped = tick;
        landed = tick - m.landTicks;
        lastTick = tick;
        airTicks = 0;
        fresh = true;
      }
      boolean air = !e.onGround && !e.isInWater() && !e.isRiding();
      if (tick != lastTick) {
        if (air) airTicks += tick - lastTick;
        else {
          if (airTicks >= REAL_JUMP) landed = tick;
          airTicks = 0;
        }
        lastTick = tick;
      }
      boolean jumping = air && airTicks >= REAL_JUMP;
      boolean glide = e.capabilities.isFlying || (jumping && (e.posY < e.prevPosY || Math.abs(e.posY-e.prevPosY)<.01));
      float time = tick + partial;
      int phase = (int) (time * (12.8f * m.speed));
      float open = m.settle[Math.min(64, (int)((time-equipped)*64/m.openTicks))];
      float land = m.settle[Math.min(64, (int)((time-landed)*64/m.landTicks))];
      float hurt = Math.max(0, e.hurtTime-partial)/10f;
      boolean sneak = e.isSneaking();
      float want = sneak ? .08f : glide ? .18f : 1;
      // drawn more than once a frame (shadows, previews): only time that passed moves the ease
      float dt = Math.max(0, Math.min(4, time - lastTime));
      float k = fresh ? 1 : 1 - (float) Math.exp(-dt / EASE_TICKS);
      lastTime = time;
      strength += (want - strength) * k;
      for (int i=0; i<m.joints.length; i++) {
        WingModel.Joint j = m.joints[i];
        float target = sneak ? j.sneak : glide ? j.glide : e.isSprinting() ? j.sprint : j.rest;
        base[i] += (target - base[i]) * k;
        float beat = m.wave[(phase-j.lag)&255] * strength;
        angles[i] = (CapeLayer.still ? j.rest : base[i] + j.flap*beat + j.open*open + j.land*land + j.hurt*hurt) - (i == 0 ? WingMesh.SWEEP_CUT : 0);
      }
      fresh = false;
    }
  }

  private static final java.nio.FloatBuffer matrix = org.lwjgl.BufferUtils.createFloatBuffer(16);

  /** Moves to (x, y, z) and turns about Y, in one matrix call. */
  private static void turn(float x, float y, float z, float degrees) {
    double r = Math.toRadians(degrees);
    float c = (float) Math.cos(r), s = (float) Math.sin(r);
    matrix.clear();
    matrix.put(c).put(0).put(-s).put(0)
        .put(0).put(1).put(0).put(0)
        .put(s).put(0).put(c).put(0)
        .put(x).put(y).put(z).put(1);
    matrix.flip();
    GL11.glMultMatrix(matrix);
  }

  /** Set per wearer: the light there is already full, so the glow pass would draw the same colours again. */
  private static boolean fullLight;

  /** A shape list, then its glow list at full brightness. */
  private static void draw(int shape, int glow) {
    GL11.glCallList(shape);
    if (glow != 0 && !fullLight) {
      float u = lightX, v = lightY;
      OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
      try { GL11.glCallList(glow); }
      finally { OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, u, v); }
    }
  }

  /** Tip-to-tip width of the wings this player wears, in blocks (0 when none): previews size the player by it. */
  public static float span(java.util.UUID id) {
    LukaNet.CapeRef ref = id == null ? null : LukaNet.wingsFor(id);
    if (ref == null || ref.model == null) return 0;
    float half = WingMesh.root(ref.model);
    for (WingModel.Joint j : ref.model.joints) half += j.length;
    return 2 * half / 16;
  }

  public static void render(AbstractClientPlayer e, float partial, boolean cape) {
    if (!dev.cbui.Release.COSMETICS || e.isInvisible()) return;
    LukaOnlineModule online = Features.get(LukaOnlineModule.class);
    if (online == null || !online.enabled() || !online.wings.get()) return;
    LukaNet.CapeRef ref = LukaNet.wingsFor(e.getUniqueID());
    if (ref == null || ref.model == null) return;
    int previous = bound;
    try {
      WingMesh mesh = resolve(ref);
      if (mesh == null) return;
      Minecraft mc = Minecraft.getMinecraft();
      boolean distant = !CapeLayer.still && mc.thePlayer != null && e.getDistanceSqToEntity(mc.thePlayer) > 144;
      Pose pose = poses[e.getEntityId() & 1023];
      pose.update(e,partial,mesh);
      WingModel m = mesh.model;
      int frame = m.frames==1 || CapeLayer.still ? 0 : (int)(dev.cbui.render.ReplayClock.hudMillis()/m.frameMs % m.frames);
      mc.getTextureManager().bindTexture(mesh.texture);
      // full block light, or full sky light in daylight: the lightmap is already at its brightest there
      fullLight = !CapeLayer.still && (lightX >= 240 || lightY >= 240 && mc.theWorld != null && mc.theWorld.getSunBrightness(partial) >= .95f);
      GlStateManager.color(1,1,1,1);
      float y = m.top/16;
      cape = cape || e.isWearing(net.minecraft.entity.player.EnumPlayerModelParts.CAPE) && e.getLocationCape() != null;
      float z = (Math.min(m.back, WingMesh.BACK) + (cape ? 1 : 0))/16;
      // in the body's frame, like the game's own body: when sneaking it drops and leans forward (ModelBiped), and the wings with it
      GlStateManager.pushMatrix();
      dev.cbui.feature.emotes.Emotes.attach(e);
      try {
        if (!CapeLayer.still && e.isSneaking()) {
          GlStateManager.translate(0, 0.2f, 0);
          GlStateManager.rotate(0.5f * (float) (180 / Math.PI), 1, 0, 0);
        }
        if (distant) {
          // both wings in one draw: the inner joints' turn in 3 degree steps, the outer joints resting
          int[] lists = mesh.far(frame, pose.angles[0]);
          GlStateManager.translate(0, y, z);
          try { draw(lists[0], lists[1]); }
          finally { GlStateManager.translate(0, -y, -z); }
        } else for (int sign=-1; sign<=1; sign+=2) {
          GlStateManager.pushMatrix();
          try {
            for (int j=0; j<m.joints.length; j++) {
              if (j == 0) {
                // the root, then the wing raised outwards (WingMesh.LIFT), then its sweep about the raised hinge
                GlStateManager.translate(sign*WingMesh.root(m)/16, y, z);
                GlStateManager.rotate(-sign*WingMesh.LIFT, 0, 0, 1);
                turn(0, 0, 0, -sign*pose.angles[0]);
              } else turn(sign*m.joints[j-1].length/16, 0, 0, -sign*pose.angles[j]);
              int at = mesh.nearIndex(frame, sign, j);
              draw(mesh.near[at], mesh.near[at+1]);
            }
          } finally { GlStateManager.popMatrix(); }
        }
      } finally { GlStateManager.popMatrix(); }
    } finally {
      if (previous != bound) GlStateManager.bindTexture(previous);
      bound = previous;
    }
  }
}
