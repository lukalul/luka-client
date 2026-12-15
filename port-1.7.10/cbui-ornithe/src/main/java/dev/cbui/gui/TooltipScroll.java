package dev.cbui.gui;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Tooltips that do not fit on the screen scroll: the mouse wheel moves a tall tooltip up and down, Shift and the wheel
 * move a wide one sideways. A tooltip that fits is left alone, and the wheel keeps its usual job there (the creative
 * inventory's list). The offset starts again for each new tooltip.
 */
public final class TooltipScroll {
  private static final int STEP = 12;
  private static int key, dx, dy, minX, maxX, maxY;
  private static long drawnAt;

  private TooltipScroll() {}

  /** Before a tooltip is drawn: the offset that applies to it, as {x, y}; {0, 0} when it fits. */
  public static int[] begin(List<?> lines, int x, int y, int screenW, int screenH) {
    drawnAt = System.nanoTime();
    if (lines == null || lines.isEmpty()) { maxX = minX = maxY = 0; return new int[] {0, 0}; }
    int k = lines.hashCode();
    if (k != key) { key = k; dx = dy = 0; }
    FontRenderer font = Minecraft.getMinecraft().fontRendererObj;
    int w = 0;
    for (Object o : lines) w = Math.max(w, font == null ? 0 : font.getStringWidth(String.valueOf(o)));
    int h = 8 + (lines.size() > 1 ? 2 + (lines.size() - 1) * 10 : 0);
    // where the game puts it (see GuiScreen.drawHoveringText), with its 4-pixel border
    int left = x + 12, top = y - 12;
    if (left + w > screenW) left -= 28 + w;
    if (top + h + 6 > screenH) top = screenH - h - 6;
    maxY = Math.max(0, 4 - (top - 4));
    minX = Math.min(0, screenW - 4 - (left + w + 4));
    maxX = Math.max(0, 4 - (left - 4));
    dy = Math.max(0, Math.min(maxY, dy));
    dx = Math.max(minX, Math.min(maxX, dx));
    return new int[] {dx, dy};
  }

  /**
   * One mouse event of a screen: a wheel turn while a tooltip that does not fit is on screen moves it, and the event
   * goes no further. Returns true when it was used.
   */
  public static boolean wheel() {
    int turn = Mouse.getEventDWheel();
    if (turn == 0 || System.nanoTime() - drawnAt > 100_000_000L) return false;
    boolean side = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
    int step = (turn > 0 ? 1 : -1) * STEP;
    if (side) {
      if (minX == 0 && maxX == 0) return false;
      dx = Math.max(minX, Math.min(maxX, dx + step));
    } else {
      if (maxY == 0) return false;
      dy = Math.max(0, Math.min(maxY, dy + step));
    }
    return true;
  }
}
