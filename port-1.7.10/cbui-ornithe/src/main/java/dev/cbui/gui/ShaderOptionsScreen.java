package dev.cbui.gui;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Shaders > Shader settings...: the selected shader pack's own settings, like OptiFine's and Iris's pack options. The
 * pack decides the layout (its main screen, sub-screens, the Profile row for its presets); a click moves an option to
 * its next value (shift-click: the previous one). Changes wait until Apply or Done, which reload the pack with them
 * (the pack's settings are kept in shaderpacks/&lt;pack&gt;.txt). Everything goes through the Vulkan renderer's
 * {@code yt.ren.astatine.shaderpack.ShaderpackOptions} by reflection.
 */
public final class ShaderOptionsScreen extends GuiScreen {
  private static final String API = "yt.ren.astatine.shaderpack.ShaderpackOptions";
  private static final int DONE = 200, APPLY = 201, RESET = 202, ROW_BASE = 1000;
  private static final int LEFT = 155, COLUMN = 160, BUTTON = 150, ROW = 21;

  private final GuiScreen parent;
  private final String screenId;
  private final String title;
  private final List<String[]> rows = new ArrayList<>();
  private final List<GuiButton> cells = new ArrayList<>();
  private Runnable pending;
  private int scroll;
  private String tooltip = "";
  /** Reset throws away every change to the pack's settings: it takes a second click. */
  private final TwoStep confirm = new TwoStep();
  private GuiButton reset;

  public ShaderOptionsScreen(GuiScreen parent, String screenId, String title) {
    this.parent = parent;
    this.screenId = screenId;
    this.title = title;
  }

  // ---------- the renderer's API ----------

  private static Object call(String name, Class<?>[] types, Object... args) {
    try {
      Method m = Class.forName(API).getMethod(name, types);
      return m.invoke(null, args);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("shader settings " + name, error);
      return null;
    }
  }

  /** True when the renderer can show the selected pack's settings. */
  public static boolean available() {
    try {
      return Boolean.TRUE.equals(Class.forName(API).getMethod("available").invoke(null));
    } catch (Throwable notVulkan) {
      return false;
    }
  }

  @SuppressWarnings("unchecked")
  private void load() {
    rows.clear();
    Object list = call("screen", new Class<?>[] {String.class}, screenId);
    if (list instanceof List) rows.addAll((List<String[]>) list);
  }

  private static int pendingCount() {
    Object n = call("pendingCount", new Class<?>[0]);
    return n instanceof Integer ? (Integer) n : 0;
  }

  // ---------- screen ----------

  @Override public void initGui() {
    buttonList.clear();
    cells.clear();
    load();
    for (int i = 0; i < rows.size(); i++) {
      String[] row = rows.get(i);
      if ("empty".equals(row[0])) {
        cells.add(null);
        continue;
      }
      GuiButton cell = new GuiButton(ROW_BASE + i, 0, 0, BUTTON, 20, label(row));
      cells.add(cell);
      buttonList.add(cell);
    }
    int y = doneY();
    buttonList.add(reset = new GuiButton(RESET, width / 2 - 155, y, 100, 20, "Reset"));
    buttonList.add(new GuiButton(APPLY, width / 2 - 50, y, 100, 20, applyLabel()));
    buttonList.add(new GuiButton(DONE, width / 2 + 55, y, 100, 20, "Done"));
    layout();
  }

  private String applyLabel() {
    int n = pendingCount();
    return n > 0 ? "Apply (" + n + ")" : "Apply";
  }

  private static String label(String[] row) {
    switch (row[0]) {
      case "link":
        return row[2] + "...";
      case "bool":
        return row[2] + ": " + ("true".equals(row[3]) ? "§aOn" : "§cOff");
      default:
        return row[2] + ": " + row[3];
    }
  }

  private int top() { return Math.max(height / 6 - 12, 27); }

  private int doneY() { return Math.min(height / 6 + 168 + 11, height - 25); }

  private int visibleRows() { return Math.max(1, (doneY() - 40 - top()) / ROW); }

  private void layout() {
    scroll = Math.max(0, Math.min(scroll, Math.max(0, (cells.size() + 1) / 2 - visibleRows())));
    for (int i = 0; i < cells.size(); i++) {
      GuiButton cell = cells.get(i);
      if (cell == null) continue;
      int row = i / 2 - scroll;
      cell.visible = row >= 0 && row < visibleRows();
      cell.xPosition = width / 2 - LEFT + (i % 2) * COLUMN;
      cell.yPosition = top() + row * ROW;
    }
  }

  private String fit(String text) {
    String t = text;
    while (fontRendererObj.getStringWidth(t) > BUTTON - 8 && t.length() > 4) t = t.substring(0, t.length() - 2);
    return t.length() == text.length() ? t : t + "...";
  }

  @Override protected void actionPerformed(GuiButton button) {
    if (!button.enabled) return;
    boolean back = isShiftKeyDown();
    if (button.id == DONE) {
      pending = () -> {
        if (pendingCount() > 0) call("apply", new Class<?>[0]);
        mc.displayGuiScreen(parent);
      };
    } else if (button.id == APPLY) {
      pending = () -> {
        call("apply", new Class<?>[0]);
        initGui();
      };
    } else if (button.id == RESET) {
      if (!confirm.click(RESET)) return;
      pending = () -> {
        call("reset", new Class<?>[0]);
        initGui();
      };
    } else if (button.id >= ROW_BASE && button.id - ROW_BASE < rows.size()) {
      String[] row = rows.get(button.id - ROW_BASE);
      pending = () -> {
        switch (row[0]) {
          case "link":
            mc.displayGuiScreen(new ShaderOptionsScreen(this, row[1], row[2]));
            return;
          case "profile":
            call("cycleProfile", new Class<?>[] {boolean.class}, back);
            break;
          default:
            call("cycle", new Class<?>[] {String.class, boolean.class}, row[1], back);
            break;
        }
        int keep = scroll;
        initGui();
        scroll = keep;
        layout();
      };
    }
  }

  @Override protected void keyTyped(char typed, int key) {
    if (key == Keyboard.KEY_ESCAPE) pending = () -> mc.displayGuiScreen(parent);
  }

  @Override public void handleMouseInput() {
    super.handleMouseInput();
    int wheel = Mouse.getEventDWheel();
    if (wheel != 0) {
      scroll += wheel > 0 ? -1 : 1;
      layout();
    }
  }

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    if (pending != null) {
      Runnable run = pending;
      pending = null;
      run.run();
    }
    if (reset != null) reset.displayString = confirm.armed(RESET) ? "§cSure?" : "Reset";
    drawDefaultBackground();
    drawCenteredString(fontRendererObj, title, width / 2, 15, 0xFFFFFF);
    if (rows.isEmpty())
      drawCenteredString(fontRendererObj, "This shader pack has no settings, or it is still loading.", width / 2, height / 2 - 10, 0xA0A0A0);
    for (int i = 0; i < cells.size(); i++) {
      GuiButton cell = cells.get(i);
      if (cell != null) cell.displayString = fit(label(rows.get(i)));
    }
    super.drawScreen(mouseX, mouseY, partialTicks);
    // the hovered option's description from the pack (its lang file), under the buttons
    tooltip = "";
    for (int i = 0; i < cells.size(); i++) {
      GuiButton cell = cells.get(i);
      if (cell != null && cell.visible && mouseX >= cell.xPosition && mouseX < cell.xPosition + BUTTON
          && mouseY >= cell.yPosition && mouseY < cell.yPosition + 20) {
        String[] row = rows.get(i);
        tooltip = row[4] == null || row[4].isEmpty() ? row[2] : row[4];
      }
    }
    if (!tooltip.isEmpty()) {
      List<String> lines = fontRendererObj.listFormattedStringToWidth(tooltip, width - 40);
      int y = doneY() - 12 - 10 * Math.min(lines.size(), 3) + 10;
      for (int i = 0; i < Math.min(lines.size(), 3); i++)
        drawCenteredString(fontRendererObj, lines.get(i), width / 2, y + i * 10, 0xD0D0D0);
    }
  }

  @Override public boolean doesGuiPauseGame() {
    return true;
  }
}
