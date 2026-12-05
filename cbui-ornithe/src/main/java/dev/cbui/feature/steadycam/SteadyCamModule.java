package dev.cbui.feature.steadycam;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.feature.betterhurtcam.BetterHurtCamModule;
import dev.cbui.hud.Setting;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.item.ItemMap;
import net.minecraft.item.ItemStack;

/**
 * The Camera card (2026-12-02: Shake Tweaks, BetterHurtCam and the game's View bobbing in one place). Its own switches each
 * remove one movement vanilla adds to the view or the first-person hand (the walking bob, the tilt when hurt, the lag of the
 * held item behind quick turns). The hurt camera strength and style and the health bar blinking are BetterHurtCam's
 * settings, shown here ({@link BetterHurtCamModule} stays a module of its own, without a card, so its mixins and saved
 * values are unchanged). The card's switch covers both. View bobbing is the game's own option (options.txt).
 */
public final class SteadyCamModule extends FeatureModule implements Features.Synced {
  private static final String BOBBING = "Bobbing";
  private static final String HURT = "Hurt camera";
  private static final String HEALTH = "Health bar";
  private static final String TURNING = "Turning";
  private static final String VIEW = "View";

  /** The game's View bobbing, kept in step with {@code gameSettings.viewBobbing} by {@link #sync} (no longer on Video Settings). */
  private final Setting.Toggle viewBobbing = grouped(BOBBING, add(new Setting.Toggle(
      "View bobbing", true, "The game's own option: works whether this card is on or off")));
  private final Setting.Toggle viewBobOff = grouped(BOBBING, add(new Setting.Toggle(
      "Camera walking bob off", false, "")));
  private final Setting.Toggle handBobOff = grouped(BOBBING, add(new Setting.Toggle(
      "Hand walking bob off", false, "")));
  private final Setting.Toggle mapHandStill = grouped(BOBBING, add(new Setting.Toggle(
      "Hand still while holding a map", false, "")));
  private final Setting.Toggle verticalBobOnly = grouped(BOBBING, add(new Setting.Toggle(
      "Up-and-down bob only", false, "Remove the side-to-side sway of the bob, for view and hand")));
  private final Setting.Toggle viewHurtOff = grouped(HURT, add(new Setting.Toggle(
      "Camera hurt tilt off", false, "The \"Toggle HurtCam\" key in Controls flips both hurt tilts")));
  private final Setting.Toggle handHurtOff = grouped(HURT, add(new Setting.Toggle(
      "Hand hurt tilt off", false, "")));
  /** Declared in the constructor so it comes after the hurt camera rows taken from BetterHurtCam. */
  private final Setting.Toggle rigidHand;
  /** Parallax Fix (MC-1846): the first-person camera at the eyes instead of 0.1 block behind them. Last row of the card. */
  private final Setting.Toggle parallaxFix;

  public SteadyCamModule(BetterHurtCamModule hurtCam) {
    // the card was "Shake Tweaks" (UTILITY) before 2026-12-02; CardRenames moves its saved entry
    super("Camera", true);
    if (hurtCam != null) {
      for (Setting<?> s : hurtCam.cameraRows()) {
        s.setGroup(s == hurtCam.heartBlink ? HEALTH : HURT);
        adopt(s);
      }
    }
    rigidHand = grouped(TURNING, add(new Setting.Toggle(
        "Hand follows the view rigidly", false, "The held item no longer trails behind quick mouse turns")));
    parallaxFix = grouped(VIEW, add(new Setting.Toggle(
        "Parallax Fix", false, "Puts the first-person camera at your eyes, not slightly behind your head (MC-1846)")));
  }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() {
    return "shake tweaks steady cam bob bobbing view bobbing hurtcam hurt cam better hurt cam damage tilt health bar hearts blink parallax fix eyes camera too far back mc-1846";
  }

  /** The module when it exists and is switched on, else null. */
  public static SteadyCamModule active() {
    SteadyCamModule module = Features.get(SteadyCamModule.class);
    return module != null && module.enabled() ? module : null;
  }

  private Boolean bobSeen;

  /**
   * Every tick, whether the card is on or off: View bobbing follows the game's value (at start, or when something else
   * changed it), and a change made on the card is written to the game and saved in options.txt.
   */
  @Override
  public void sync() {
    GameSettings g = mc.gameSettings;
    if (g == null) return;
    boolean game = g.viewBobbing;
    if (bobSeen == null || game != bobSeen.booleanValue()) {
      viewBobbing.set(game);
    } else if (viewBobbing.get() != game) {
      g.viewBobbing = viewBobbing.get();
      try {
        g.saveOptions();
      } catch (Throwable error) {
        dev.cbui.Cbui.reportOnce("camera view bobbing save", error);
      }
    }
    bobSeen = g.viewBobbing;
  }

  /** False when the world pass should skip the walking bob. */
  public boolean keepsViewBob() { return !viewBobOff.get(); }

  /** False when the hand pass should skip the walking bob (always, or only while a map is held). */
  public boolean keepsHandBob() {
    if (handBobOff.get()) return false;
    return !(mapHandStill.get() && holdsMap());
  }

  /** True when the sideways shift and roll of the bob should be zeroed. */
  public boolean verticalBobOnly() { return verticalBobOnly.get(); }

  /** False when the world pass should skip the hurt tilt. */
  public boolean keepsViewHurt() { return !viewHurtOff.get(); }

  /** False when the hand pass should skip the hurt tilt. */
  public boolean keepsHandHurt() { return !handHurtOff.get(); }

  /** False when the held item should not lag behind the view. */
  public boolean keepsHandLag() { return !rigidHand.get(); }

  /** True when the first-person camera should sit at the eyes (vanilla puts it 0.1 block behind them). */
  public boolean parallaxFix() { return parallaxFix.get(); }

  /** True while the hurt tilt shows on the view or the hand. */
  public boolean hurtTiltShown() { return !viewHurtOff.get() || !handHurtOff.get(); }

  /** Shows or removes the hurt tilt on both the view and the hand (BetterHurtCam's "Toggle HurtCam" key). */
  public void hurtTilt(boolean shown) {
    viewHurtOff.set(!shown);
    handHurtOff.set(!shown);
  }

  /** Every switch of the old Shake Tweaks card off (what that card did while it was switched off). View bobbing stays. */
  public void clearShakeSwitches() {
    viewBobOff.set(false);
    handBobOff.set(false);
    mapHandStill.set(false);
    verticalBobOnly.set(false);
    viewHurtOff.set(false);
    handHurtOff.set(false);
    rigidHand.set(false);
  }

  private boolean holdsMap() {
    EntityPlayerSP player = mc.thePlayer;
    if (player == null) return false;
    ItemStack held = player.getHeldItem();
    return held != null && held.getItem() instanceof ItemMap;
  }
}
