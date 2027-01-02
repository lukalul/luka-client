package dev.cbui.feature.mousesens;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import net.minecraft.client.settings.GameSettings;

/**
 * Sensitivity as other shooters give it: the centimetres the mouse travels for a full turn, for the mouse's DPI. The card
 * sets the game's own sensitivity, nothing else, so it stays right with every other mod and after the card is switched off.
 * Moving the game's own slider moves the centimetres here.
 */
public final class MouseSensitivityModule extends FeatureModule implements Features.Synced {
  /** Ticks without a change before options.txt is written: a dragged slider changes every tick. */
  private static final int SETTLED = 20;

  private final Setting.Slider dpi = add(new Setting.Slider("Mouse DPI", Sensitivity.DPI, 50, 32000, 50,
      "What your mouse is set to, in its own software. The game cannot read it"));
  private final Setting.Slider cm = add(new Setting.Slider("cm/360", 7.62f, .5f, 200, .1f,
      "How far you move the mouse for a full turn. Out of the game's reach (0% to 200%): the nearest it can do. Keep Raw Input on, or Windows' pointer speed changes it"));

  /** The centimetres were chosen here, so another DPI keeps them; until then another DPI only tells what the feel already is. */
  private final Setting.Toggle chosen = Setting.showWhen(add(new Setting.Toggle("cm/360 chosen", false, "")), () -> false);

  private float seenDpi = Float.NaN, seenCm, seenGame;
  /** The centimetres were typed while the card was off: they count once it is on. */
  private boolean waiting;
  private int saveIn;

  public MouseSensitivityModule() { super("Mouse Sensitivity", false); }

  @Override public String category() { return "UTILITY"; }

  @Override public String searchWords() {
    return "cm/360 cm360 360 dpi sens sensitivity edpi centimetres centimeters inches mouse aim turn";
  }

  @Override public void sync() {
    shareDpi();
    GameSettings game = mc.gameSettings;
    if (game == null) return;
    if (saveIn > 0 && --saveIn == 0) game.saveOptions();
    if (Float.isNaN(seenDpi)) {
      follow(game);
      return;
    }
    boolean typed = cm.get() != seenCm, mouse = dpi.get() != seenDpi && chosen.get(), moved = game.mouseSensitivity != seenGame;
    if (typed) chosen.set(true);
    else if (moved) chosen.set(false);
    if (enabled() && (typed || mouse || waiting)) {
      waiting = false;
      game.mouseSensitivity = Sensitivity.of(cm.get(), dpi.get());
      // out of reach: show what it really is now
      if (Math.abs(Sensitivity.cm(game.mouseSensitivity, dpi.get()) - cm.get()) > .02 * cm.get()) cm.set((float) Sensitivity.cm(game.mouseSensitivity, dpi.get()));
      saveIn = SETTLED;
      remember(game);
    } else if (typed) {
      waiting = true;
      remember(game);
    } else if (moved || dpi.get() != seenDpi && !waiting) {
      waiting = false;
      follow(game);
    }
  }

  /** What both DPI rows had last. */
  private float sharedDpi = Float.NaN;

  /** One mouse, one DPI: the row here and the one of the Mouse Movement box always show the same. */
  private void shareDpi() {
    Setting.Slider other = dev.cbui.hud.module.MouseMovementModule.dpiRow();
    if (other == null) return;
    float now = Sensitivity.shared(sharedDpi, dpi.get(), other.get());
    if (dpi.get() != now) dpi.set(now);
    if (other.get() != now) other.set(now);
    sharedDpi = now;
  }

  private void follow(GameSettings game) {
    cm.set((float) Sensitivity.cm(game.mouseSensitivity, dpi.get()));
    remember(game);
  }

  private void remember(GameSettings game) {
    seenDpi = dpi.get();
    seenCm = cm.get();
    seenGame = game.mouseSensitivity;
  }
}
