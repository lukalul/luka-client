package dev.cbui.input;

import dev.cbui.hud.CpsCounter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;

/**
 * The player's own input as luka's HUD shows it (everything luka adds must work in replays, CPS and
 * mouse movement included): keys held, left and right clicks, mouse movement and the block being broken. Live, it comes
 * from the game; while a SubFrame replay plays, it comes from the recording instead.
 *
 * SubFrame talks to this class by reflection (no compile link between the mods): while recording it calls
 * {@link #capture(long)} once per frame and writes what comes back next to the frame; while playing it calls
 * {@link #replayClock(long)}, {@link #replay(int[])} for every recorded entry up to the replay's time, {@link #replayReset()}
 * after a seek back and {@link #replayEnd()} when the replay closes. The modules read {@link #now()}, {@link #left()},
 * {@link #right()}, {@link #down(int, KeyBinding)} and the break state, which pick the replay's values while it plays.
 */
public final class InputTrack {
  /** Layout of a recorded entry (index 0). Bump when the layout changes; old entries are then ignored. */
  public static final int VERSION = 1;
  public static final int FORWARD = 1, LEFT = 2, BACK = 4, RIGHT = 8, JUMP = 16, SNEAK = 32, ATTACK = 64, USE = 128;

  /** Index 10 of an entry: the mouse buttons as they are, and whether a list of shown keys was being kept. */
  private static final int MOUSE_LEFT = 1, MOUSE_RIGHT = 2, WATCHING = 4;
  /** The keys the HUD shows besides the game's actions (at most 64), while something shows them. */
  private static int[] watched = new int[0];
  private static long watchedNs;
  private static long capHeld;
  private static int capRaw = -1;

  // live counters (game thread)
  private static long liveLeft, liveRight, liveMouseX, liveMouseY;
  // what the last capture already handed out
  private static long capLeft, capRight, capMouseX, capMouseY, capNs;
  private static int capKeys = -1, capBx, capBy, capBz, capProg = -2;

  // replay state
  private static volatile boolean replaying;
  /** The replay carries luka input entries (recorded with this version or later); older recordings do not. */
  private static boolean replayHasInput;
  private static long replayMs;
  /** What the recording says about the real keys: {@link #MOUSE_LEFT}..., or -1 when it was made before they were recorded. */
  private static int replayRaw = -1;
  private static final int[] NO_KEYS = new int[0];
  private static int[] replayHeld = NO_KEYS;
  private static int replayKeys, replayBx, replayBy, replayBz, replayProg = -1;
  private static CpsCounter replayLeft = new CpsCounter(64), replayRight = new CpsCounter(64);

  /** The live break state: who fills it (a PlayerControllerMP accessor) differs per version. */
  public interface BreakSource {
    /** Writes x, y, z and progress (0..1, below 0 when nothing is being broken) into out. */
    void read(float[] out);
  }

  private static BreakSource breakSource;
  private static String lastError = "";
  private static final float[] LIVE_BREAK = new float[4];

  private InputTrack() {}

  public static void setBreakSource(BreakSource source) {
    breakSource = source;
  }

  // ---------------------------------------------------------------- live feed

  /** One click in the world (left: attack, right: use). */
  public static void click(boolean right) {
    if (right) liveRight++;
    else liveLeft++;
  }

  /** Mouse counts of one frame, as MouseHelper read them (LWJGL: y up). Live movement reaches Mouse Movement here. */
  public static void mouse(int dx, int dy) {
    liveMouseX += dx;
    liveMouseY += dy;
    if (!replaying) dev.cbui.hud.module.MouseMovementModule.feed(dx, dy);
  }

  // ---------------------------------------------------------------- what the modules read

  public static boolean replaying() {
    return replaying;
  }

  /**
   * True while a replay plays that has no recorded break progress (made before luka recorded it, or
   * -Dluka.breakFromCracks=true): Block Break Progress then reads the crack stage the replay shows.
   */
  public static boolean breakFromCracks() {
    return replaying && (!replayHasInput || Boolean.getBoolean("luka.breakFromCracks"));
  }

  /** Milliseconds for click counts and animations: the replay's own clock while one plays (renders run faster or slower). */
  public static long now() {
    return replaying ? replayMs : System.currentTimeMillis();
  }

  public static CpsCounter left() {
    return replaying ? replayLeft : CpsCounter.LEFT;
  }

  public static CpsCounter right() {
    return replaying ? replayRight : CpsCounter.RIGHT;
  }

  /** Whether the key is held: the recorded keys while a replay plays, else the binding. */
  public static boolean down(int bit, KeyBinding live) {
    if (replaying) return (replayKeys & bit) != 0;
    return live != null && live.getIsKeyPressed();
  }

  /** A mouse button held (0 left, 1 right): the recorded attack/use keys while a replay plays. */
  public static boolean mouseDown(int button) {
    if (replaying) return replayRaw >= 0 ? (replayRaw & (button == 0 ? MOUSE_LEFT : MOUSE_RIGHT)) != 0
        : (replayKeys & (button == 0 ? ATTACK : USE)) != 0;
    return org.lwjgl.input.Mouse.isButtonDown(button);
  }

  /** The keys a HUD box shows by their code, told again every tick: only these are recorded, never what is typed. */
  public static void watch(int[] codes, int count) {
    int n = Math.min(count, 64);
    boolean same = watched.length == n;
    for (int i = 0; same && i < n; i++) same = watched[i] == codes[i];
    if (!same) watched = java.util.Arrays.copyOf(codes, n);
    watchedNs = System.nanoTime();
  }

  /**
   * While a replay plays: whether the key with this code was held. A recording without a list of shown keys still knows
   * the game's own actions, so a key that one of them is bound to follows that action.
   */
  public static boolean replayedKey(int code) {
    for (int held : replayHeld) if (held == code) return true;
    if (replayRaw >= 0 && (replayRaw & WATCHING) != 0) return false;
    net.minecraft.client.settings.GameSettings gs = Minecraft.getMinecraft().gameSettings;
    if (gs == null) return false;
    return bound(FORWARD, gs.keyBindForward, code) || bound(LEFT, gs.keyBindLeft, code) || bound(BACK, gs.keyBindBack, code)
        || bound(RIGHT, gs.keyBindRight, code) || bound(JUMP, gs.keyBindJump, code) || bound(SNEAK, gs.keyBindSneak, code)
        || bound(ATTACK, gs.keyBindAttack, code) || bound(USE, gs.keyBindUseItem, code);
  }

  private static boolean bound(int bit, KeyBinding binding, int code) {
    return (replayKeys & bit) != 0 && binding.getKeyCode() == code;
  }

  private static int liveRaw(boolean watching) {
    int raw = watching ? WATCHING : 0;
    try {
      if (org.lwjgl.input.Mouse.isButtonDown(0)) raw |= MOUSE_LEFT;
      if (org.lwjgl.input.Mouse.isButtonDown(1)) raw |= MOUSE_RIGHT;
    } catch (Throwable notReady) {
      // no mouse yet
    }
    return raw;
  }

  /** The block being broken: x, y, z, progress 0..1 (progress below 0: none). Fills the given array. */
  public static void breaking(float[] out) {
    if (replaying) {
      out[0] = replayBx;
      out[1] = replayBy;
      out[2] = replayBz;
      out[3] = replayProg < 0 ? -1 : replayProg / 1000f;
      return;
    }
    readLiveBreak(out);
  }

  private static void readLiveBreak(float[] out) {
    BreakSource source = breakSource;
    if (source == null) {
      out[3] = -1;
      return;
    }
    try {
      source.read(out);
    } catch (Throwable error) {
      lastError = error.toString();
      out[3] = -1;
    }
  }

  /** Test bot: the break state and replay flag as text (callstatic dev.cbui.input.InputTrack debug). */
  public static String debug() {
    float[] b = new float[4];
    breaking(b);
    return "replaying=" + replaying + " source=" + (breakSource != null) + " break=" + (int) b[0] + "," + (int) b[1] + "," + (int) b[2] + " p=" + b[3]
        + " renders=" + dev.cbui.feature.breakprogress.BreakProgressModule.renders + " error=" + lastError;
  }

  // ---------------------------------------------------------------- recording (SubFrame)

  /**
   * Called by SubFrame once per recorded frame: what changed since the last call, or null when nothing did (mouse-only
   * changes at most every 4 ms; the movement adds up meanwhile). After a pause of over a second (recording just started)
   * the clicks and movement from before are not handed out.
   */
  public static int[] capture(long nowNs) {
    if (replaying) return null;
    Minecraft mc = Minecraft.getMinecraft();
    int keys = 0;
    if (mc.gameSettings != null) {
      if (mc.gameSettings.keyBindForward.getIsKeyPressed()) keys |= FORWARD;
      if (mc.gameSettings.keyBindLeft.getIsKeyPressed()) keys |= LEFT;
      if (mc.gameSettings.keyBindBack.getIsKeyPressed()) keys |= BACK;
      if (mc.gameSettings.keyBindRight.getIsKeyPressed()) keys |= RIGHT;
      if (mc.gameSettings.keyBindJump.getIsKeyPressed()) keys |= JUMP;
      if (mc.gameSettings.keyBindSneak.getIsKeyPressed()) keys |= SNEAK;
      if (mc.gameSettings.keyBindAttack.getIsKeyPressed()) keys |= ATTACK;
      if (mc.gameSettings.keyBindUseItem.getIsKeyPressed()) keys |= USE;
    }
    boolean watching = watched.length > 0 && System.nanoTime() - watchedNs < 1_000_000_000L;
    int raw = liveRaw(watching);
    long held = 0;
    if (watching && mc.currentScreen == null)
      for (int i = 0; i < watched.length; i++) if (Keys.down(watched[i])) held |= 1L << i;
    readLiveBreak(LIVE_BREAK);
    int bx = (int) LIVE_BREAK[0], by = (int) LIVE_BREAK[1], bz = (int) LIVE_BREAK[2];
    int prog = LIVE_BREAK[3] < 0 ? -1 : Math.round(Math.min(1, LIVE_BREAK[3]) * 1000);
    if (capNs == 0 || nowNs - capNs > 1_000_000_000L) {
      capLeft = liveLeft;
      capRight = liveRight;
      capMouseX = liveMouseX;
      capMouseY = liveMouseY;
    }
    long dl = liveLeft - capLeft, dr = liveRight - capRight, dx = liveMouseX - capMouseX, dy = liveMouseY - capMouseY;
    boolean other = keys != capKeys || raw != capRaw || held != capHeld || dl != 0 || dr != 0 || prog != capProg || prog >= 0 && (bx != capBx || by != capBy || bz != capBz);
    boolean moved = dx != 0 || dy != 0;
    if (!other && (!moved || nowNs - capNs < 4_000_000L)) return null;
    capKeys = keys;
    capRaw = raw;
    capHeld = held;
    capLeft = liveLeft;
    capRight = liveRight;
    capMouseX = liveMouseX;
    capMouseY = liveMouseY;
    capProg = prog;
    capBx = bx;
    capBy = by;
    capBz = bz;
    capNs = nowNs;
    // from index 10 on: added later, versions that do not know it read only what is before it
    int[] out = new int[11 + Long.bitCount(held)];
    out[0] = VERSION;
    out[1] = keys;
    out[2] = (int) dl;
    out[3] = (int) dr;
    out[4] = (int) dx;
    out[5] = (int) dy;
    out[6] = bx;
    out[7] = by;
    out[8] = bz;
    out[9] = prog;
    out[10] = raw;
    int n = 11;
    for (int i = 0; i < watched.length && n < out.length; i++) if ((held >> i & 1) != 0) out[n++] = watched[i];
    return out;
  }

  // ---------------------------------------------------------------- playback (SubFrame)

  /** The replay's time in milliseconds (recording clock); the first call switches the HUD to the replay's input. */
  public static void replayClock(long ms) {
    replayMs = ms;
    replaying = true;
  }

  /** One recorded entry, in order, once the replay's time has reached it. */
  public static void replay(int[] d) {
    if (d == null || d.length < 10 || d[0] != VERSION) return;
    replaying = true;
    replayHasInput = true;
    replayKeys = d[1];
    replayRaw = d.length > 10 ? d[10] : -1;
    replayHeld = d.length > 11 ? java.util.Arrays.copyOfRange(d, 11, d.length) : NO_KEYS;
    for (int i = 0; i < Math.min(d[2], 64); i++) replayLeft.click(replayMs);
    for (int i = 0; i < Math.min(d[3], 64); i++) replayRight.click(replayMs);
    if (d[4] != 0 || d[5] != 0) dev.cbui.hud.module.MouseMovementModule.feed(d[4], d[5]);
    replayBx = d[6];
    replayBy = d[7];
    replayBz = d[8];
    replayProg = d[9];
  }

  /** The replay jumped back: start the replay's input over. */
  public static void replayReset() {
    replayLeft = new CpsCounter(64);
    replayRight = new CpsCounter(64);
    replayKeys = 0;
    replayRaw = -1;
    replayHeld = NO_KEYS;
    replayProg = -1;
    dev.cbui.hud.module.MouseMovementModule.clearTrail();
  }

  /** The replay closed: back to live input. */
  public static void replayEnd() {
    replaying = false;
    replayHasInput = false;
    replayReset();
  }
}
