package dev.cbui.feature.snaptap;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import dev.cbui.server.ServerRulesBridge;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.MovementInput;

/**
 * Snap Tap (SOCD cleaning): when both keys of an opposite pair are held (A+D or W+S), vanilla adds them up to zero and you
 * stop. With this on, the key pressed last wins (or the one held first, in that mode); letting go of it hands control back
 * to the other key if it is still held. Only the result of the movement input is changed, no key presses are faked.
 */
public final class SnapTapModule extends FeatureModule {
  private static final String LAST = "Last pressed";
  private static final String FIRST = "First pressed";

  private final Setting.Toggle strafe = add(new Setting.Toggle(
      "Strafe (A/D)", true, "Holding both keys moves you one way instead of stopping."));
  private final Setting.Toggle forward = add(new Setting.Toggle(
      "Forward/back (W/S)", false, ""));
  private final Setting.Choice mode = add(Setting.tip(new Setting.Choice("Which key wins", LAST, LAST, FIRST),
      "Last pressed: the newer key takes over. First pressed: the held key stays."));

  private final Axis strafeAxis = new Axis();
  private final Axis forwardAxis = new Axis();

  /** Server rules version the extra alias check was read at, and its answer. */
  private long rulesVersion = -2;
  private boolean rulesBlocked;

  public SnapTapModule() { super("Snap Tap", false); }

  @Override public String category() { return "UTILITY"; }

  @Override public String searchWords() { return "socd snaptap rappy null binds strafe movement keys"; }

  /** The module when it exists, is switched on and the server allows it, otherwise null. */
  public static SnapTapModule active() {
    try {
      SnapTapModule module = Features.get(SnapTapModule.class);
      return module != null && module.enabled() && !module.otherIdBlocked() ? module : null;
    } catch (Throwable failure) {
      return null;
    }
  }

  /**
   * enabled() already honours a server that disables "snaptap" (the module's own name). This also honours the other
   * id servers use for the same thing ("socd"), read again only when the server's rules change.
   */
  private boolean otherIdBlocked() {
    long version = ServerRulesBridge.cachedVersion();
    if (version != rulesVersion) {
      rulesVersion = version;
      rulesBlocked = ServerRulesBridge.modDisabled("socd") || ServerRulesBridge.modDisabled("snaptap");
    }
    return rulesBlocked;
  }

  /** Called at the end of the movement input update, after vanilla has read the keys. */
  public static void apply(MovementInput input) {
    SnapTapModule module = active();
    if (module == null) {
      resetIfPresent();
      return;
    }
    module.resolve(input);
  }

  private static void resetIfPresent() {
    try {
      SnapTapModule module = Features.get(SnapTapModule.class);
      if (module != null) {
        module.strafeAxis.reset();
        module.forwardAxis.reset();
      }
    } catch (Throwable ignored) {
      // nothing to reset
    }
  }

  private void resolve(MovementInput input) {
    GameSettings options = mc.gameSettings;
    if (options == null) return;
    // the key bindings read as up while a screen is open (vanilla lets go of them), so this changes nothing there
    boolean left = options.keyBindLeft.getIsKeyPressed();
    boolean right = options.keyBindRight.getIsKeyPressed();
    boolean ahead = options.keyBindForward.getIsKeyPressed();
    boolean back = options.keyBindBack.getIsKeyPressed();
    boolean lastWins = !FIRST.equals(mode.get());
    // same slowdown vanilla applied for sneaking; also right when toggle sneak changes sneak before or after this
    float scale = input.sneak ? 0.3F : 1.0F;

    int side = strafeAxis.track(left, right);
    if (strafe.get() && left && right) input.moveStrafe = (lastWins ? side : -side) * scale;
    int straight = forwardAxis.track(ahead, back);
    if (forward.get() && ahead && back) input.moveForward = (lastWins ? straight : -straight) * scale;
  }

  /** Press order of one pair of opposite keys, followed tick by tick from when each key goes down. */
  private static final class Axis {
    private boolean wasPlus;
    private boolean wasMinus;
    /** +1 when the plus key went down most recently, -1 for the minus key, 0 when unknown (both in the same tick). */
    private int newest;

    /** Updates the order with this tick's key states and returns which key went down last. */
    int track(boolean plus, boolean minus) {
      boolean plusNew = plus && !wasPlus;
      boolean minusNew = minus && !wasMinus;
      if (plusNew && !minusNew) newest = 1;
      else if (minusNew && !plusNew) newest = -1;
      else if (plusNew) newest = 0; // both went down in the same tick: no order, stay neutral like vanilla
      wasPlus = plus;
      wasMinus = minus;
      return newest;
    }

    void reset() {
      wasPlus = false;
      wasMinus = false;
      newest = 0;
    }
  }
}
