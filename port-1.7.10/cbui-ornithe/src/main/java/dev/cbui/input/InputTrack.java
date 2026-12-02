package dev.cbui.input;

import dev.cbui.hud.CpsCounter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;

/**
 * The player's own input as luka's HUD shows it (2026-12-02, owner: everything we added must work in replays, CPS and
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
    if (replaying) return (replayKeys & (button == 0 ? ATTACK : USE)) != 0;
    return org.lwjgl.input.Mouse.isButtonDown(button);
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
    boolean other = keys != capKeys || dl != 0 || dr != 0 || prog != capProg || prog >= 0 && (bx != capBx || by != capBy || bz != capBz);
    boolean moved = dx != 0 || dy != 0;
    if (!other && (!moved || nowNs - capNs < 4_000_000L)) return null;
    capKeys = keys;
    capLeft = liveLeft;
    capRight = liveRight;
    capMouseX = liveMouseX;
    capMouseY = liveMouseY;
    capProg = prog;
    capBx = bx;
    capBy = by;
    capBz = bz;
    capNs = nowNs;
    return new int[] {VERSION, keys, (int) dl, (int) dr, (int) dx, (int) dy, bx, by, bz, prog};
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
