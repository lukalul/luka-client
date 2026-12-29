package dev.cbui.hud.module;

import dev.cbui.hud.Anchor;
import dev.cbui.hud.CpsCounter;
import dev.cbui.hud.Setting;

/**
 * Clicks per second, left and right side by side (a line between them, left first). Either count can be switched off; with only
 * one on it reads like the old single counter. The hide and colour rules use the left count while it is shown (right-click
 * CPS in the same module, each side can be turned off).
 */
public final class CpsModule extends ValueModule {
  private final Setting.Toggle showLeft = grouped("Display", add(new Setting.Toggle("Left clicks", true, "")));
  private final Setting.Toggle showRight = grouped("Display", add(new Setting.Toggle("Right clicks", true, "")));
  private final Setting.Toggle line = Setting.showWhen(grouped("Display", add(new Setting.Toggle("Line in the middle", true,
      "Off: only the two numbers, with a space between them"))), () -> showLeft.get() && showRight.get());
  /** The old "Buttons" choice (Left / Right / Both), kept hidden so a saved choice carries over once. */
  private final Setting.Choice oldButtons = Setting.showWhen(add(new Setting.Choice("Buttons", "", "", "Left", "Right", "Both")), () -> false);
  private int lastLeft = -1, lastRight = -1;
  private int lastMode = -1;
  private String between = String.valueOf(LINE);

  public CpsModule() { super("CPS", true, Anchor.TOP_RIGHT, -5, 5, "CPS", "12" + LINE + "4", new Range(50, 1, 0, RED, 15, ORANGE)); }

  /** Counts one left click (the counts themselves live in {@link CpsCounter}). */
  public void click() { CpsCounter.LEFT.click(System.currentTimeMillis()); }

  /** A key or mouse button press in the world (KeyBinding.onTick): a press of the use-item key is one right click. */
  public static void press(int keyCode) {
    net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
    if (keyCode == 0 || mc.currentScreen != null || mc.gameSettings == null) return;
    if (keyCode < 0 && (keyCode == mc.gameSettings.keyBindUseItem.getKeyCode() || keyCode == mc.gameSettings.keyBindAttack.getKeyCode())) InputLatencyModule.press();
    if (keyCode == mc.gameSettings.keyBindUseItem.getKeyCode()) {
      CpsCounter.RIGHT.click(System.currentTimeMillis());
      dev.cbui.input.InputTrack.click(true);
    }
  }

  @Override public void tick() {
    String old = oldButtons.get();
    if (!old.isEmpty()) {
      // a choice saved by the 2026-12-02 build: Left / Right / Both become the two switches
      showLeft.set(!"Right".equals(old));
      showRight.set(!"Left".equals(old));
      oldButtons.set("");
    }
    long now = dev.cbui.input.InputTrack.now();
    boolean left = showLeft.get(), right = showRight.get();
    if (!left && !right) left = true; // both off would show nothing: keep the left count
    int mode = (left ? 1 : 0) | (right ? 2 : 0);
    String gap = line.get() ? String.valueOf(LINE) : "  ";
    if (mode != lastMode || !gap.equals(between)) {
      between = gap;
      lastMode = mode;
      lastLeft = lastRight = -1;
      sampleValue(mode == 3 ? "12" + gap + "4" : mode == 2 ? "4" : "12");
    }
    if (mode == 1) value(dev.cbui.input.InputTrack.left().count(now));
    else if (mode == 2) value(dev.cbui.input.InputTrack.right().count(now));
    else {
      int l = dev.cbui.input.InputTrack.left().count(now), r = dev.cbui.input.InputTrack.right().count(now);
      if (l == lastLeft && r == lastRight) return;
      lastLeft = l;
      lastRight = r;
      value(l, l + gap + r);
    }
  }
}
