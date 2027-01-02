package dev.cbui.hud.module;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.input.InputTrack;
import dev.cbui.hud.Setting;
import dev.cbui.render.Draw;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;

/**
 * Mouse Movement (the mouse overlay from PvP videos; Velo's screenshots were the
 * visual reference, none of its code): a pad that shows how the mouse moves. A glowing trail follows a cursor dot and
 * fades out, coloured by speed (slow purple to fast pink); clicks leave a ring; the grid scrolls with the movement. Small
 * stats: speed (cm/s), distance moved (cm), clicks per second (left | right), and the player's cm/360.
 *
 * Drawing: the trail is one continuous ribbon through a Catmull-Rom curve of the recorded points (normals averaged at
 * the joints, so pieces never overlap or leave gaps), with soft edges (alpha falls to 0 over the last pixel), a width that
 * tapers towards the tail, and a wide faint glow ribbon under it. Dot and rings have soft edges too. Everything is one
 * batch of coloured quads per frame; buffers are reused (no allocation while drawing).
 *
 * The game only sees mouse counts, never the mouse's DPI (no program can read it), so the DPI is a setting; sensitivity
 * comes from the game. Movement arrives through {@link #feed} (MouseHelper.mouseXYChange, only while playing).
 */
public final class MouseMovementModule extends AbstractHudModule {
  private static final String FOLLOW = "Follow", FIXED = "Fixed";
  private static final int CAP = 512, CLICK_CAP = 16, SPEED_CAP = 64, CURVE_CAP = 1400;
  private static final float FEATHER = 0.9f;

  private final Setting.Slider dpi = grouped("Mouse", add(new Setting.Slider("Mouse DPI", dev.cbui.feature.mousesens.Sensitivity.DPI, 50, 32000, 50,
      "The game cannot read it: set it once, here or on Mouse Sensitivity. Used for cm, speed and cm/360")));
  private final Setting.Toggle padBackground = grouped("Pad", add(new Setting.Toggle("Pad background", true,
      "Off: the trail, dot and stats float over the game")));
  private final Setting.Color padColor = Setting.showWhen(grouped("Pad", add(new Setting.Color("Background colour", 0x9A0B0A10,
      ""))), () -> padBackground.get());
  private final Setting.Color padEdge = Setting.showWhen(grouped("Pad", add(new Setting.Color("Outline colour", 0x1EFFFFFF,
      "Fully see-through hides it"))), () -> padBackground.get());
  private final Setting.Slider padWidth = grouped("Pad", add(new Setting.Slider("Pad width", 120, 70, 260, 2, "")));
  private final Setting.Slider padHeight = grouped("Pad", add(new Setting.Slider("Pad height", 72, 40, 180, 2, "")));
  private final Setting.Choice view = grouped("Pad", add(Setting.tip(new Setting.Choice("View", FOLLOW, FOLLOW, FIXED),
      "Follow: the view glides after the dot. Fixed: the dot drifts back to the middle")));
  private final Setting.Slider zoom = grouped("Pad", add(new Setting.Slider("Zoom (px per cm)", 6, 1, 24, .5f,
      "")));
  private final Setting.Toggle grid = Setting.showWhen(grouped("Pad", add(new Setting.Toggle("Grid", true, ""))),
      () -> padBackground.get());
  private final Setting.Color gridColor = Setting.showWhen(grouped("Pad", add(new Setting.Color("Grid colour", 0x15FFFFFF, ""))),
      () -> padBackground.get() && grid.get());
  private final Setting.Slider followLag = Setting.showWhen(grouped("Pad", adv(new Setting.Slider("Follow lag (ms)", 120, 0, 600, 10,
      "0 keeps the view locked on the dot"))), () -> FOLLOW.equals(view.get()));

  private final Setting.Toggle trail = grouped("Trail", add(new Setting.Toggle("Trail", true, "")));
  private final Setting.Slider trailTime = Setting.showWhen(grouped("Trail", add(new Setting.Slider("Trail length (ms)", 380, 80, 1500, 10,
      ""))), () -> trail.get());
  private final Setting.Slider trailWidth = Setting.showWhen(grouped("Trail", add(new Setting.Slider("Trail width", 2, .5f, 6, .25f, ""))),
      () -> trail.get());
  private final Setting.Toggle glow = Setting.showWhen(grouped("Trail", add(new Setting.Toggle("Glow", true, ""))),
      () -> trail.get());
  private final Setting.Toggle taper = Setting.showWhen(grouped("Trail", add(new Setting.Toggle("Taper", true, "The line gets thinner towards its fading end"))),
      () -> trail.get());
  private final Setting.Toggle speedColours = Setting.showWhen(grouped("Trail", add(new Setting.Toggle("Speed colours", true,
      ""))), () -> trail.get());
  private final Setting.Color trailColor = Setting.showWhen(grouped("Trail", add(new Setting.Color("Trail colour", 0xFFFFFFFF, ""))),
      () -> trail.get() && !speedColours.get());
  private final Setting.Color slowColor = Setting.showWhen(grouped("Trail", add(new Setting.Color("Slow colour", 0xFF7B2FF2, ""))),
      () -> trail.get() && speedColours.get());
  private final Setting.Color fastColor = Setting.showWhen(grouped("Trail", add(new Setting.Color("Fast colour", 0xFFE04CF0, ""))),
      () -> trail.get() && speedColours.get());
  private final Setting.Color peakColor = Setting.showWhen(grouped("Trail", add(new Setting.Color("Peak colour", 0xFFFFB4D8, ""))),
      () -> trail.get() && speedColours.get());
  private final Setting.Slider speedMax = Setting.showWhen(grouped("Trail", adv(new Setting.Slider("Peak speed (cm/s)", 120, 20, 600, 10,
      ""))), () -> trail.get() && speedColours.get());

  private final Setting.Toggle dot = grouped("Cursor", add(new Setting.Toggle("Cursor dot", true, "")));
  private final Setting.Color dotColor = Setting.showWhen(grouped("Cursor", add(new Setting.Color("Dot colour", 0xFFFFFFFF, ""))),
      () -> dot.get());
  private final Setting.Toggle clickRings = grouped("Cursor", add(new Setting.Toggle("Click rings", true, "")));
  private final Setting.Color leftRing = Setting.showWhen(grouped("Cursor", add(new Setting.Color("Left click colour", 0xFFFFFFFF, ""))),
      () -> clickRings.get());
  private final Setting.Color rightRing = Setting.showWhen(grouped("Cursor", add(new Setting.Color("Right click colour", 0xFFB46BFF, ""))),
      () -> clickRings.get());

  private final Setting.Toggle showSpeed = grouped("Stats", add(new Setting.Toggle("Speed", true, "In cm per second")));
  private final Setting.Toggle showDistance = grouped("Stats", add(new Setting.Toggle("Distance", true, "Since you joined, in cm")));
  private final Setting.Toggle showCps = grouped("Stats", add(new Setting.Toggle("CPS", true, "")));
  private final Setting.Toggle showCm360 = grouped("Stats", add(new Setting.Toggle("cm/360", true,
      "Mouse travel for a full turn, from your DPI and sensitivity")));

  private final Setting.Color labelColor = grouped("Stats", add(new Setting.Color("Label colour", 0x8CFFFFFF, "Colour of SPD, DIST, CPS, 360")));
  private final Setting.Color valueColor = grouped("Stats", add(new Setting.Color("Number colour", 0xFFFFFFFF, "")));
  private final Setting.Color unitColor = grouped("Stats", add(new Setting.Color("Unit colour", 0x80FFFFFF, "")));

  private static MouseMovementModule instance;

  // the dot, in mouse counts (screen axes: x right, y down); fed from the mouse hook between frames
  private double headX, headY, viewX, viewY;
  private double totalCounts;
  // recorded trail points (mouse counts)
  private final double[] px = new double[CAP], py = new double[CAP];
  private final float[] pSpeed = new float[CAP];
  private final long[] pTime = new long[CAP];
  private int pStart, pCount;
  // the smoothed curve on the pad, rebuilt each frame (pad pixels)
  private final float[] qx = new float[CURVE_CAP], qy = new float[CURVE_CAP], qAge = new float[CURVE_CAP], qSpeed = new float[CURVE_CAP];
  private final float[] qnx = new float[CURVE_CAP], qny = new float[CURVE_CAP];
  private int qCount;
  // the curve's source points for this frame (recorded points plus the dot), pad pixels
  private final float[] sx = new float[CAP + 1], sy = new float[CAP + 1], sAge = new float[CAP + 1], sSpd = new float[CAP + 1];
  // click rings
  private final double[] cx = new double[CLICK_CAP], cy = new double[CLICK_CAP];
  private final long[] cTime = new long[CLICK_CAP];
  private final boolean[] cRight = new boolean[CLICK_CAP];
  private int cNext;
  private int lastLeft = -1, lastRight = -1;
  private long leftClicks, rightClicks;
  // speed: distance samples over the last ~120 ms
  private final double[] sDist = new double[SPEED_CAP];
  private final long[] sTime = new long[SPEED_CAP];
  private int sNext;
  private float speed;
  private long lastFrame;
  /** Which clock the last frame used: the replay's (InputTrack.now while a replay plays) or the wall clock. */
  private boolean lastReplaying;
  private Object lastWorld;
  // cached stats text
  private String spdText = "0.0", distText = "0", cpsText = "0 | 0", cmText = "--";
  private int statsKey = Integer.MIN_VALUE;

  public MouseMovementModule() {
    super("Mouse Movement", false, Anchor.BOTTOM_LEFT, 5, -60, 120, 72);
    instance = this;
    background.setDefault(false);
  }

  /** The DPI row, kept the same as the one of Mouse Sensitivity. */
  public static Setting.Slider dpiRow() {
    return instance == null ? null : instance.dpi;
  }

  @Override protected boolean padded() { return false; }

  /** Forgets the trail and clicks (a replay jumped back or ended). */
  public static void clearTrail() {
    MouseMovementModule m = instance;
    if (m == null) return;
    m.pCount = 0;
    m.headX = m.headY = m.viewX = m.viewY = 0;
    m.speed = 0;
    m.lastLeft = m.lastRight = -1;
    m.lastFrame = 0;
    // clicks and speed samples carry times from before the jump: drop them too
    java.util.Arrays.fill(m.cTime, 0L);
    java.util.Arrays.fill(m.sTime, 0L);
    java.util.Arrays.fill(m.sDist, 0.0);
    m.sNext = 0;
  }

  /** Test bot: the trail's state (callstatic dev.cbui.hud.module.MouseMovementModule debug). */
  public static String debug() {
    MouseMovementModule m = instance;
    if (m == null) return "no module";
    return "enabled=" + m.enabled() + " head=" + Math.round(m.headX) + "," + Math.round(m.headY) + " view=" + Math.round(m.viewX) + ","
        + Math.round(m.viewY) + " points=" + m.pCount + " speed=" + m.speed + " lastFrame=" + m.lastFrame + " now=" + InputTrack.now()
        + " dist=" + Math.round(m.totalCounts);
  }

  /** Mouse counts since the last frame (live through InputTrack.mouse, or recorded in a replay); LWJGL's y points up. */
  public static void feed(int dx, int dy) {
    MouseMovementModule m = instance;
    if (m == null || !m.enabled() || dx == 0 && dy == 0) return;
    m.headX += dx;
    m.headY -= dy;
    m.totalCounts += Math.sqrt((double) dx * dx + (double) dy * dy);
  }

  private double cmPerCount() {
    return 2.54 / Math.max(1, dpi.get());
  }

  @Override public void tick() {
    size(padWidth.get(), padHeight.get());
    if (mc.theWorld != lastWorld) {
      lastWorld = mc.theWorld;
      totalCounts = 0;
      leftClicks = rightClicks = 0;
      pCount = 0;
      headX = headY = viewX = viewY = 0;
    }
    // stats text, rebuilt only when a shown number changes
    float sens = mc.gameSettings == null ? 0.5f : mc.gameSettings.mouseSensitivity;
    double f = sens * 0.6 + 0.2;
    double degPerCount = f * f * f * 8.0 * 0.15;
    double cm360 = 360.0 / degPerCount * cmPerCount();
    long nowMs = InputTrack.now();
    int cpsL = InputTrack.left().count(nowMs), cpsR = InputTrack.right().count(nowMs);
    int key = Math.round(speed * 10) * 31 + (int) (totalCounts * cmPerCount()) * 17 + (cpsL * 64 + cpsR) * 7 + (int) Math.round(cm360 * 10);
    if (key != statsKey) {
      statsKey = key;
      spdText = String.format("%.1f", speed);
      distText = Integer.toString((int) Math.round(totalCounts * cmPerCount()));
      cpsText = cpsL + " | " + cpsR;
      cmText = String.format("%.1f", cm360);
    }
  }

  @Override protected void draw(float partialTicks, boolean editor) {
    float w = padWidth.get(), h = padHeight.get();
    long now = InputTrack.now();
    // mouse movement in replays: when a replay starts, now() switches from
    // the wall clock (~1.8e12 ms) to the replay's clock (from 0), so the first replay frame had dt = -1.8e9 s. That made
    // the follow view NaN for the rest of the replay (dot and trail drawn nowhere) and left wall-clock times in the speed
    // samples, so speed stayed 0. A clock switch or a step back now starts the trail over, and dt is never negative.
    boolean replaying = InputTrack.replaying();
    if (replaying != lastReplaying || lastFrame != 0 && now < lastFrame) {
      lastReplaying = replaying;
      clearTrail();
    }
    float dt = lastFrame == 0 ? 0 : Math.max(0f, Math.min(0.1f, (now - lastFrame) / 1000f));
    lastFrame = now;

    boolean demo = editor && pCount == 0;
    if (!demo) update(now, dt);

    double k = zoom.get() * cmPerCount(); // pad pixels per mouse count
    float midX = w / 2f, midY = h / 2f;

    if (padBackground.get()) Draw.rounded(0, 0, w, h, 3, padColor.get());
    boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    GlStateManager.disableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.disableCull();
    GlStateManager.shadeModel(GL11.GL_SMOOTH);
    Tessellator tess = Tessellator.getInstance();
    WorldRenderer wr = tess.getWorldRenderer();
    wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
    try {
      if (padBackground.get() && (padEdge.get() >>> 24) != 0) outline(wr, w, h, padEdge.get());
      if (padBackground.get() && grid.get()) drawGrid(wr, w, h, k);
      float hx, hy;
      if (demo) {
        demoCurve(w, h);
        hx = qCount > 0 ? qx[qCount - 1] : midX;
        hy = qCount > 0 ? qy[qCount - 1] : midY;
      } else {
        hx = (float) (midX + (headX - viewX) * k);
        hy = (float) (midY + (headY - viewY) * k);
        buildCurve(now, k, midX, midY, hx, hy);
      }
      if (trail.get()) drawRibbons(wr, w, h);
      if (clickRings.get() && !demo) drawRings(wr, now, k, midX, midY, w, h);
      if (dot.get() && inside(hx, hy, w, h, 2)) softDot(wr, hx, hy, dotColor.get());
    } finally {
      tess.draw();
      GlStateManager.shadeModel(GL11.GL_FLAT);
      if (cull) GlStateManager.enableCull();
      GlStateManager.enableTexture2D();
      GlStateManager.color(1, 1, 1, 1);
    }
    drawStats(w, h);
  }

  // ---------------------------------------------------------------- state

  private void update(long now, float dt) {
    // clicks: the shared counters only keep the last second, so count the increase
    int l = InputTrack.left().count(now), r = InputTrack.right().count(now);
    if (lastLeft >= 0 && l > lastLeft) { leftClicks += l - lastLeft; ring(now, false); }
    if (lastRight >= 0 && r > lastRight) { rightClicks += r - lastRight; ring(now, true); }
    lastLeft = l;
    lastRight = r;

    // speed from the distance moved over the last ~120 ms
    int prev = (sNext + SPEED_CAP - 1) % SPEED_CAP;
    if (now - sTime[prev] >= 8) {
      sDist[sNext] = totalCounts;
      sTime[sNext] = now;
      sNext = (sNext + 1) % SPEED_CAP;
    }
    int oldest = -1;
    for (int i = 0; i < SPEED_CAP; i++) {
      int j = (sNext + i) % SPEED_CAP;
      if (sTime[j] != 0 && now - sTime[j] <= 120) { oldest = j; break; }
    }
    float target = 0;
    if (oldest >= 0 && now > sTime[oldest]) target = (float) ((totalCounts - sDist[oldest]) * cmPerCount() / ((now - sTime[oldest]) / 1000.0));
    speed += (target - speed) * Math.min(1f, dt * 12f);
    if (speed < 0.05f) speed = 0;

    // fixed view: the dot (and its trail) drift back to the middle
    if (FIXED.equals(view.get())) {
      double pull = 1 - Math.exp(-dt / 0.45);
      double ox = headX * pull, oy = headY * pull;
      headX -= ox;
      headY -= oy;
      for (int i = 0; i < pCount; i++) {
        int j = (pStart + i) % CAP;
        px[j] -= ox;
        py[j] -= oy;
      }
      for (int i = 0; i < CLICK_CAP; i++) { cx[i] -= ox; cy[i] -= oy; }
      viewX = viewY = 0;
    } else {
      float lag = followLag.get() / 1000f;
      double a = lag <= 0 ? 1 : 1 - Math.exp(-dt / lag);
      viewX += (headX - viewX) * a;
      viewY += (headY - viewY) * a;
    }
    if (Double.isNaN(viewX) || Double.isNaN(viewY) || Double.isInfinite(viewX) || Double.isInfinite(viewY)) {
      viewX = headX;
      viewY = headY;
    }
    if (Float.isNaN(speed) || Float.isInfinite(speed)) speed = 0;

    // a new trail point when the dot moved (at most one every 6 ms)
    int last = (pStart + pCount - 1) % CAP;
    boolean moved = pCount == 0 || Math.abs(px[last] - headX) + Math.abs(py[last] - headY) > 0.5;
    if (moved && (pCount == 0 || now - pTime[last] >= 6)) {
      int j = (pStart + pCount) % CAP;
      if (pCount == CAP) pStart = (pStart + 1) % CAP;
      else pCount++;
      px[j] = headX;
      py[j] = headY;
      pTime[j] = now;
      pSpeed[j] = speed;
    }
    // forget faded points
    long life = trailTime.get().longValue();
    while (pCount > 0 && now - pTime[pStart] > life) {
      pStart = (pStart + 1) % CAP;
      pCount--;
    }
  }

  private void ring(long now, boolean right) {
    cx[cNext] = headX;
    cy[cNext] = headY;
    cTime[cNext] = now;
    cRight[cNext] = right;
    cNext = (cNext + 1) % CLICK_CAP;
  }

  // ---------------------------------------------------------------- curve

  /** Recorded points plus the dot, on the pad, as a smooth Catmull-Rom curve with per-point age (0 new, 1 faded). */
  private void buildCurve(long now, double k, float midX, float midY, float hx, float hy) {
    qCount = 0;
    if (pCount < 1) return;
    float life = trailTime.get();
    int n = 0;
    for (int i = 0; i < pCount; i++) {
      int j = (pStart + i) % CAP;
      float x = (float) (midX + (px[j] - viewX) * k), y = (float) (midY + (py[j] - viewY) * k);
      // drop points closer than half a pixel to the previous one: they only add kinks
      if (n > 0 && Math.abs(x - sx[n - 1]) + Math.abs(y - sy[n - 1]) < 0.5f) continue;
      sx[n] = x;
      sy[n] = y;
      sAge[n] = Math.min(1, (now - pTime[j]) / life);
      sSpd[n] = pSpeed[j];
      n++;
    }
    if (n > 0 && Math.abs(hx - sx[n - 1]) + Math.abs(hy - sy[n - 1]) < 0.5f) n--;
    sx[n] = hx;
    sy[n] = hy;
    sAge[n] = 0;
    sSpd[n] = speed;
    n++;
    if (n < 2) return;
    for (int i = 0; i < n - 1; i++) {
      float x0 = sx[Math.max(0, i - 1)], y0 = sy[Math.max(0, i - 1)];
      float x1 = sx[i], y1 = sy[i], x2 = sx[i + 1], y2 = sy[i + 1];
      float x3 = sx[Math.min(n - 1, i + 2)], y3 = sy[Math.min(n - 1, i + 2)];
      float len = Math.abs(x2 - x1) + Math.abs(y2 - y1);
      int steps = Math.max(1, Math.min(8, (int) (len / 2.5f)));
      for (int s = 0; s < steps; s++) {
        if (qCount >= CURVE_CAP - 1) break;
        float t = s / (float) steps, t2 = t * t, t3 = t2 * t;
        qx[qCount] = 0.5f * (2 * x1 + (-x0 + x2) * t + (2 * x0 - 5 * x1 + 4 * x2 - x3) * t2 + (-x0 + 3 * x1 - 3 * x2 + x3) * t3);
        qy[qCount] = 0.5f * (2 * y1 + (-y0 + y2) * t + (2 * y0 - 5 * y1 + 4 * y2 - y3) * t2 + (-y0 + 3 * y1 - 3 * y2 + y3) * t3);
        qAge[qCount] = sAge[i] + (sAge[i + 1] - sAge[i]) * t;
        qSpeed[qCount] = sSpd[i] + (sSpd[i + 1] - sSpd[i]) * t;
        qCount++;
      }
    }
    qx[qCount] = sx[n - 1];
    qy[qCount] = sy[n - 1];
    qAge[qCount] = sAge[n - 1];
    qSpeed[qCount] = sSpd[n - 1];
    qCount++;
    normals();
  }

  /** A sample stroke for the HUD editor, in the same curve buffers. */
  private void demoCurve(float w, float h) {
    qCount = 0;
    int n = 60;
    for (int i = 0; i <= n; i++) {
      float t = i / (float) n;
      qx[qCount] = w * (0.16f + 0.62f * t);
      qy[qCount] = h * (0.58f - 0.26f * (float) Math.sin(t * 3.6));
      qAge[qCount] = 1 - t;
      qSpeed[qCount] = speedMax.get() * t;
      qCount++;
    }
    normals();
  }

  /** Unit normals at each curve point, averaged from both neighbours, so the ribbon bends without gaps. */
  private void normals() {
    for (int i = 0; i < qCount; i++) {
      int a = Math.max(0, i - 1), b = Math.min(qCount - 1, i + 1);
      float dx = qx[b] - qx[a], dy = qy[b] - qy[a];
      float len = (float) Math.sqrt(dx * dx + dy * dy);
      if (len < 1e-4f) {
        qnx[i] = i > 0 ? qnx[i - 1] : 0;
        qny[i] = i > 0 ? qny[i - 1] : 1;
      } else {
        qnx[i] = -dy / len;
        qny[i] = dx / len;
      }
    }
  }

  // ---------------------------------------------------------------- drawing

  private void outline(WorldRenderer wr, float w, float h, int c) {
    rect(wr, 1, 0, w - 1, .5f, c);
    rect(wr, 1, h - .5f, w - 1, h, c);
    rect(wr, 0, 1, .5f, h - 1, c);
    rect(wr, w - .5f, 1, w, h - 1, c);
  }

  private void drawGrid(WorldRenderer wr, float w, float h, double k) {
    float step = 12;
    int c = gridColor.get();
    float ox = (float) -(((viewX * k) % step + step) % step), oy = (float) -(((viewY * k) % step + step) % step);
    for (float x = ox; x < w; x += step) if (x > 1) rect(wr, x, 1, x + .5f, h - 1, c);
    for (float y = oy; y < h; y += step) if (y > 1) rect(wr, 1, y, w - 1, y + .5f, c);
  }

  /** The glow ribbon, then the line ribbon (core plus a soft rim on both sides). */
  private void drawRibbons(WorldRenderer wr, float w, float h) {
    if (qCount < 2) return;
    float width = trailWidth.get();
    boolean tapered = taper.get();
    for (int i = 0; i < qCount - 1; i++) {
      int j = i + 1;
      float fadeA = 1 - qAge[i], fadeB = 1 - qAge[j];
      if (fadeA <= 0 && fadeB <= 0) continue;
      float e0 = edge(qx[i], qy[i], w, h), e1 = edge(qx[j], qy[j], w, h);
      if (e0 <= 0 && e1 <= 0) continue;
      int c0 = colourFor(qSpeed[i]), c1 = colourFor(qSpeed[j]);
      float a0 = ease(fadeA) * e0, a1 = ease(fadeB) * e1;
      float hw0 = width / 2f * (tapered ? 0.35f + 0.65f * fadeA : 1), hw1 = width / 2f * (tapered ? 0.35f + 0.65f * fadeB : 1);
      if (glow.get()) {
        float g0 = hw0 * 3.2f + 1, g1 = hw1 * 3.2f + 1;
        band(wr, i, j, 0, 0, g0, g1, c0, a0 * .22f, c1, a1 * .22f, c0, 0, c1, 0);
        band(wr, i, j, 0, 0, -g0, -g1, c0, a0 * .22f, c1, a1 * .22f, c0, 0, c1, 0);
      }
      // core
      band(wr, i, j, -hw0, -hw1, hw0, hw1, c0, a0, c1, a1, c0, a0, c1, a1);
      // soft rims
      band(wr, i, j, hw0, hw1, hw0 + FEATHER, hw1 + FEATHER, c0, a0, c1, a1, c0, 0, c1, 0);
      band(wr, i, j, -hw0, -hw1, -hw0 - FEATHER, -hw1 - FEATHER, c0, a0, c1, a1, c0, 0, c1, 0);
    }
  }

  /** One strip of the ribbon between curve points i and j, from offset in0/in1 to out0/out1 along the normals. */
  private void band(WorldRenderer wr, int i, int j, float in0, float in1, float out0, float out1,
      int cIn0, float aIn0, int cIn1, float aIn1, int cOut0, float aOut0, int cOut1, float aOut1) {
    vertex(wr, qx[i] + qnx[i] * in0, qy[i] + qny[i] * in0, cIn0, aIn0);
    vertex(wr, qx[i] + qnx[i] * out0, qy[i] + qny[i] * out0, cOut0, aOut0);
    vertex(wr, qx[j] + qnx[j] * out1, qy[j] + qny[j] * out1, cOut1, aOut1);
    vertex(wr, qx[j] + qnx[j] * in1, qy[j] + qny[j] * in1, cIn1, aIn1);
  }

  private void drawRings(WorldRenderer wr, long now, double k, float midX, float midY, float w, float h) {
    for (int i = 0; i < CLICK_CAP; i++) {
      long age = now - cTime[i];
      // age below 0: a ring from later in a replay that jumped back. Its growth curve then ran into the thousands and
      // one ring covered the whole screen in white until the replay caught up (2026-12-02)
      if (cTime[i] == 0 || age < 0 || age > 340) continue;
      float t = age / 340f;
      float grow = 1 - (1 - t) * (1 - t) * (1 - t);
      float x = (float) (midX + (cx[i] - viewX) * k), y = (float) (midY + (cy[i] - viewY) * k);
      float e = edge(x, y, w, h);
      if (e <= 0) continue;
      float r = 2.2f + grow * 7.5f;
      float a = (1 - t) * (1 - t) * 0.95f * e;
      int c = cRight[i] ? rightRing.get() : leftRing.get();
      softRing(wr, x, y, r, 0.55f, c, a);
      // a faint fill that flashes at the start
      if (t < 0.4f) softDisc(wr, x, y, r * 0.8f, c, (0.4f - t) * 0.35f * e);
    }
  }

  private void drawStats(float w, float h) {
    int rows = (showSpeed.get() ? 1 : 0) + (showDistance.get() ? 1 : 0) + (showCps.get() ? 1 : 0) + (showCm360.get() ? 1 : 0);
    if (rows == 0) return;
    float s = 0.5f;
    float step = lineHeight() + 1;
    GlStateManager.pushMatrix();
    try {
      GlStateManager.translate(4, h - 3 - rows * step * s, 0);
      GlStateManager.scale(s, s, 1);
      float y = 0;
      if (showSpeed.get()) { stat("SPD", spdText, "cm/s", y); y += step; }
      if (showDistance.get()) { stat("DIST", distText, "cm", y); y += step; }
      if (showCps.get()) { stat("CPS", cpsText, "", y); y += step; }
      if (showCm360.get()) stat("360", cmText, "cm", y);
    } finally {
      GlStateManager.popMatrix();
    }
  }

  private void stat(String label, String value, String unit, float y) {
    text(label, 0, y, labelColor.get());
    // values line up after the widest label
    float vx = textWidth("DIST") + 6;
    text(value, vx, y, valueColor.get());
    if (!unit.isEmpty()) text(unit, vx + textWidth(value) + 3, y, unitColor.get());
  }

  /** 0 outside the pad, rising to 1 within 8 px of the edge: the trail fades out at the pad's edge. */
  private static float edge(float x, float y, float w, float h) {
    float d = Math.min(Math.min(x, w - x), Math.min(y, h - y));
    return d <= 0 ? 0 : Math.min(1, d / 8f);
  }

  private static boolean inside(float x, float y, float w, float h, float m) {
    return x >= m && y >= m && x <= w - m && y <= h - m;
  }

  /** Fade curve: the tail thins out gently instead of in a straight line. */
  private static float ease(float t) {
    t = Math.max(0, Math.min(1, t));
    return t * t * (3 - 2 * t);
  }

  private int colourFor(float cmPerSecond) {
    if (!speedColours.get()) return trailColor.get();
    float t = Math.max(0, Math.min(1, cmPerSecond / speedMax.get()));
    return t < 0.5f ? Draw.lerpColor(slowColor.get(), fastColor.get(), t * 2) : Draw.lerpColor(fastColor.get(), peakColor.get(), (t - .5f) * 2);
  }

  // ---------------------------------------------------------------- soft shapes (one batch of coloured quads)

  private static void vertex(WorldRenderer wr, float x, float y, int c, float alpha) {
    float a = (c >>> 24 & 255) / 255f * alpha;
    wr.pos(x, y, 0).color((c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, Math.max(0, Math.min(1, a))).endVertex();
  }

  private static void rect(WorldRenderer wr, float x0, float y0, float x1, float y1, int c) {
    vertex(wr, x0, y0, c, 1);
    vertex(wr, x0, y1, c, 1);
    vertex(wr, x1, y1, c, 1);
    vertex(wr, x1, y0, c, 1);
  }

  /** The cursor: a faint halo, a soft-edged dot. */
  private static void softDot(WorldRenderer wr, float x, float y, int c) {
    annulus(wr, x, y, 1.7f, 4.5f, c, 0.22f, 0);
    softDisc(wr, x, y, 1.7f, c, 1f);
  }

  /** A filled circle with a soft edge (alpha falls to 0 over {@link #FEATHER}). */
  private static void softDisc(WorldRenderer wr, float x, float y, float r, int c, float alpha) {
    int n = 20;
    for (int i = 0; i < n; i++) {
      double a0 = i * Math.PI * 2 / n, a1 = (i + 1) * Math.PI * 2 / n;
      float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0), c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
      vertex(wr, x, y, c, alpha);
      vertex(wr, x + c0 * r, y + s0 * r, c, alpha);
      vertex(wr, x + c1 * r, y + s1 * r, c, alpha);
      vertex(wr, x, y, c, alpha);
    }
    annulus(wr, x, y, r, r + FEATHER, c, alpha, 0);
  }

  /** A ring of the given thickness with soft inner and outer edges. */
  private static void softRing(WorldRenderer wr, float x, float y, float r, float thick, int c, float alpha) {
    float ri = r - thick / 2, ro = r + thick / 2;
    annulus(wr, x, y, ri, ro, c, alpha, alpha);
    annulus(wr, x, y, ro, ro + FEATHER, c, alpha, 0);
    annulus(wr, x, y, Math.max(0, ri - FEATHER), ri, c, 0, alpha);
  }

  /** A band between two radii; alpha goes from aIn at the inner radius to aOut at the outer one. */
  private static void annulus(WorldRenderer wr, float x, float y, float rIn, float rOut, int c, float aIn, float aOut) {
    int n = 28;
    for (int i = 0; i < n; i++) {
      double a0 = i * Math.PI * 2 / n, a1 = (i + 1) * Math.PI * 2 / n;
      float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0), c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
      vertex(wr, x + c0 * rIn, y + s0 * rIn, c, aIn);
      vertex(wr, x + c0 * rOut, y + s0 * rOut, c, aOut);
      vertex(wr, x + c1 * rOut, y + s1 * rOut, c, aOut);
      vertex(wr, x + c1 * rIn, y + s1 * rIn, c, aIn);
    }
  }

  // the menu shows the main rows first, the rest folded (2026-12-09)
  {
    fold("Pad", "Trail", "Cursor", "Stats");
    shownWith("Grid", "Grid colour");
    shownWith("Cursor dot", "Dot colour");
    shownWith("Click rings", "Left click colour", "Right click colour");
    shownWith("Trail", "Trail length (ms)", "Trail width", "Glow", "Taper", "Speed colours", "Trail colour");
    shownWith("Speed colours", "Slow colour", "Fast colour", "Peak colour", "Peak speed (cm/s)");
  }
}
