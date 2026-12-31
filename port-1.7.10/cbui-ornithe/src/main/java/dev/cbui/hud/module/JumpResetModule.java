package dev.cbui.hud.module;

import dev.cbui.Cbui;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import net.minecraft.client.entity.EntityClientPlayerMP;

/**
 * Display-only: how well you timed the jump after a hit's knockback. The knockback arrives as a velocity packet, which the game
 * handles before the next client tick; jumping in that very tick (while on the ground) replaces the knockback's upward push with
 * the jump's and cuts the push back. Shown: "Perfect" for that tick, "N ticks late" for a jump within a few ticks after it,
 * "N ticks early" when you had already jumped just before the hit, "No jump" when you stood on the ground and did not jump.
 * Hits taken in the air with no jump just before are not counted. Optional: the share of perfect resets.
 */
public final class JumpResetModule extends LabelModule {
  private static final int LATE_WINDOW = 5, EARLY_WINDOW = 3;
  private static final int PERFECT = 0xFF55FF55, CLOSE = 0xFFFFAA00, MISSED = 0xFFFF5555;

  private final Setting.Slider clearAfter = grouped("Display", add(new Setting.Slider("Clear after", 3, 0, 30, 1,
      "Seconds the last result stays; 0 keeps it shown")));
  private final Setting.Toggle showRate = grouped("Display", add(new Setting.Toggle("Show perfect rate", true,
      "The share of counted hits you reset perfectly, since you joined the world")));
  private final Setting.Toggle colours = grouped("Display", add(new Setting.Toggle("Colour by result", true,
      "Green for perfect, orange for one tick off, red otherwise")));

  private static JumpResetModule instance;
  /** Tick (the player's ticksExisted) the knockback arrived after, or -1 while none waits for a jump. */
  private int hitTick = -1;
  private int lastJumpTick = Integer.MIN_VALUE / 2;
  private int perfect, counted;
  private int resultColour = PERFECT;
  private long shownAt;
  private boolean showing;
  private String lastText = "";
  private final StringBuilder results = new StringBuilder();

  public JumpResetModule() {
    super("Jump Reset", false, Anchor.TOP_CENTER, 0, 93, "1 tick late (100%)");
    instance = this;
  }

  /** The game handled a velocity packet for your own player (client thread). */
  public static void onVelocity(EntityClientPlayerMP player) {
    JumpResetModule m = instance;
    if (m == null || player == null || !m.enabled()) return;
    try {
      m.velocity(player);
    } catch (Throwable error) {
      Cbui.reportOnce("Jump Reset", error);
    }
  }

  /** Your own player jumps (client thread). */
  public static void onJump(EntityClientPlayerMP player) {
    JumpResetModule m = instance;
    if (m == null || player == null || !m.enabled()) return;
    try {
      m.jumped(player);
    } catch (Throwable error) {
      Cbui.reportOnce("Jump Reset", error);
    }
  }

  private void velocity(EntityClientPlayerMP player) {
    // knockback from a hit: the hurt flash started at most two ticks ago (fishing rods, arrows and snowballs count too)
    if (player.hurtTime < player.maxHurtTime - 2 || player.maxHurtTime <= 0) return;
    if (hitTick >= 0) {
      if (player.ticksExisted <= hitTick) return; // a second packet for the same hit
      result("No jump", MISSED, false);
    }
    int now = player.ticksExisted;
    if (!player.onGround) {
      int early = now + 1 - lastJumpTick;
      if (early >= 1 && early <= EARLY_WINDOW) result(early + (early == 1 ? " tick early" : " ticks early"), early == 1 ? CLOSE : MISSED, false);
      hitTick = -1;
      return;
    }
    hitTick = now;
  }

  private void jumped(EntityClientPlayerMP player) {
    int now = player.ticksExisted;
    lastJumpTick = now;
    if (hitTick < 0) return;
    int late = now - (hitTick + 1);
    hitTick = -1;
    if (late <= 0) result("Perfect", PERFECT, true);
    else if (late <= LATE_WINDOW) result(late + (late == 1 ? " tick late" : " ticks late"), late == 1 ? CLOSE : MISSED, false);
  }

  private void result(String text, int colour, boolean good) {
    counted++;
    if (good) perfect++;
    resultColour = colour;
    lastText = text;
    if (results.length() < 400) results.append(text.replace(' ', '_')).append(',');
    shownAt = dev.cbui.render.ReplayClock.hudMillis();
    showing = true;
    label(showRate.get() ? text + " (" + Math.round(perfect * 100.0 / counted) + "%)" : text);
  }

  /** Test rig (callstatic): the last result and the counts. */
  public static String debug() {
    JumpResetModule m = instance;
    return m == null ? "none" : "last=" + m.lastText + " counted=" + m.counted + " perfect=" + m.perfect + " results=" + m.results;
  }

  @Override public void tick() {
    EntityClientPlayerMP player = mc.thePlayer;
    if (player == null) {
      hitTick = -1;
      perfect = counted = 0;
      return;
    }
    if (hitTick >= 0 && (player.ticksExisted < hitTick || player.ticksExisted > hitTick + 1 + LATE_WINDOW)) {
      boolean respawned = player.ticksExisted < hitTick;
      hitTick = -1;
      if (!respawned) result("No jump", MISSED, false);
    }
    float secs = clearAfter.get();
    if (showing && secs > 0 && Math.abs(dev.cbui.render.ReplayClock.hudMillis() - shownAt) > secs * 1000L) showing = false;
  }

  @Override protected boolean nothingToShow() { return !showing; }

  @Override protected int labelColor() { return colours.get() && showing ? resultColour : textColor.get(); }
}
