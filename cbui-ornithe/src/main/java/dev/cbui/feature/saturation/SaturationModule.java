package dev.cbui.feature.saturation;

import dev.cbui.feature.Features;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;

/**
 * Saturation: more information on the hunger bar, in the spirit of AppleSkin (written for luka; AppleSkin itself is public
 * domain). A gold outline over the hunger icons shows saturation, an optional light bar behind them (off by default, it read
 * as a stray backdrop) shows exhaustion, and holding
 * food flashes what eating it would add. Drawing is in {@link SaturationHud}, hooked in by the hunger bar mixin.
 *
 * <p>Shown on the hunger bar or as a number: "Show saturation: Number"
 * turns the hunger bar drawing off and shows the saturation left as a whole number in its own box (just the number, no
 * label), counting down as you play: at 0 your hunger starts to drop, time to eat. So the card is a HUD card whose box only
 * exists in that mode.
 */
public final class SaturationModule extends AbstractHudModule implements Features.Synced {
  static volatile SaturationModule instance;
  private static final String BAR = "Hunger bar", NUMBER = "Number";

  final Setting.Choice display = add(Setting.tip(new Setting.Choice("Show saturation", BAR, BAR, NUMBER),
      "On the hunger bar, or as a number in its own box (whole numbers, counting down to 0: then eat)"));
  final Setting.Toggle saturation = Setting.showWhen(add(new Setting.Toggle(
      "Saturation overlay", true, "A gold outline on the hunger icons shows saturation left")), () -> !numberMode());
  final Setting.Toggle exhaustion = Setting.showWhen(add(new Setting.Toggle(
      "Exhaustion bar", false, "A faint bar behind the hunger icons; estimated, servers do not send it")), () -> !numberMode());
  final Setting.Toggle foodValues = Setting.showWhen(add(new Setting.Toggle(
      "Hunger and saturation restored", true, "While holding food, what eating it would add flashes on the bar")), () -> !numberMode());
  final Setting.Toggle healthRestored = Setting.showWhen(add(new Setting.Toggle(
      "Potential health restored", false, "While holding food, the health it could heal flashes on the hearts")), () -> !numberMode());

  final Setting.Slider warnBelow = Setting.showWhen(grouped("Warning", add(new Setting.Slider(
      "Warn below", 0, 0, 20, 1, "The number takes the colour below when it drops under this (0: never)"))), this::numberMode);
  final Setting.Color warnColor = Setting.showWhen(grouped("Warning", add(new Setting.Color("Warning color", 0xFFFF5555,
      "The number's colour under the value above"))), () -> numberMode() && warnBelow.get() > 0);

  /** Just right of the hunger bar (its icons end 91 units right of the screen centre, 39 above the bottom). */
  private static final float HOME_X = 100, HOME_Y = -28;

  public SaturationModule() {
    super("Saturation", true, Anchor.BOTTOM_CENTER, HOME_X, HOME_Y, 12, 9);
    instance = this;
    // "literally just a number": no box behind it. The card had no box before, but its saved settings carry the box
    // defaults of that time (background on, position 0,0), so the background row is hidden and kept off
    Setting.showWhen(background, () -> false);
    background.set(false);
  }

  /** Every client tick: keeps the exhaustion estimate up to date. */
  @Override
  public void sync() {
    if (background.get()) background.set(false);
    if (anchor() == Anchor.TOP_LEFT && offsetX() == 0 && offsetY() == 0) { // the old box-less card's saved place: to the hunger bar
      anchor(Anchor.BOTTOM_CENTER);
      offset(HOME_X, HOME_Y);
    }
    if (enabled()) SaturationHud.tick();
  }

  /** True when the saturation is shown as a number (no hunger bar drawing, a box instead). */
  boolean numberMode() { return NUMBER.equals(display.get()); }

  @Override public boolean hasHud() { return numberMode(); }

  /** The saturation left, rounded up so 0 means none (the hunger bar starts dropping). */
  private String number(boolean editor) {
    net.minecraft.entity.player.EntityPlayer p = mc.thePlayer;
    if (p == null) return editor ? "14" : "";
    float left = p.getFoodStats().getSaturationLevel();
    return Integer.toString((int) Math.ceil(Math.max(0f, left) - 1e-4f));
  }

  @Override protected boolean nothingToShow() { return mc.thePlayer == null || mc.thePlayer.capabilities.isCreativeMode; }

  @Override protected void draw(float partialTicks, boolean editor) {
    String n = number(editor);
    size(Math.max(textWidth("20"), textWidth(n)), lineHeight());
    int colour = textColor.get();
    if (!editor && !n.isEmpty() && warnBelow.get() > 0) {
      try {
        if (Integer.parseInt(n) < warnBelow.get()) colour = warnColor.get();
      } catch (NumberFormatException ignored) {
        // not a number: the normal colour
      }
    }
    text(n, 0, 0, colour);
  }
}
