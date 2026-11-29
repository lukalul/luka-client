package dev.cbui.gui;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Video Settings > Shaders...: OptiFine-format shader packs, on the Vulkan renderer (its Iris port). The list is the
 * renderer's shaderpacks folder: OFF, then every pack there; a click turns that pack on (the renderer rebuilds its
 * pipeline at the start of the next frame). Everything goes through {@code yt.ren.astatine.shaderpack.ShaderpackApi} by
 * reflection, so on the Normal renderer this screen only says that shader packs need Vulkan.
 */
public final class ShadersScreen extends GuiScreen {
  private static final String API = "yt.ren.astatine.shaderpack.ShaderpackApi";
  private static final int DONE = 200, FOLDER = 201, SETTINGS = 202, PACK = 1000;
  private static final int BUTTON = 310, ROW = 21;

  private final GuiScreen parent;
  private final List<String> packs = new ArrayList<>();
  private final List<GuiButton> rows = new ArrayList<>();
  private Runnable pending;
  private int scroll;
  private String message;
  private boolean messageIsError;
  private long lastRefresh;

  public ShadersScreen(GuiScreen parent) {
    this.parent = parent;
  }

  // ---------- the renderer's API (null when the Vulkan renderer with shader packs is not loaded) ----------

  private static Class<?> api() {
    try {
      return Class.forName(API);
    } catch (Throwable notVulkan) {
      return null;
    }
  }

  /** True when the Vulkan renderer with shader pack support is in the game. */
  public static boolean available() {
    return api() != null;
  }

  private static Object call(String name, Class<?>[] types, Object... args) {
    Class<?> api = api();
    if (api == null) return null;
    try {
      Method m = api.getMethod(name, types);
      return m.invoke(null, args);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("shaders " + name, error);
      return null;
    }
  }

  private static Object call(String name) {
    return call(name, new Class<?>[0]);
  }

  @SuppressWarnings("unchecked")
  private static List<String> listPacks() {
    Object list = call("packs");
    return list instanceof List ? (List<String>) list : Collections.<String>emptyList();
  }

  private static String current() {
    Object v = call("current");
    return v instanceof String ? (String) v : null;
  }

  // ---------- screen ----------

  @Override public void initGui() {
    buttonList.clear();
    rows.clear();
    packs.clear();
    if (available()) {
      packs.add(null); // OFF
      packs.addAll(listPacks());
      for (int i = 0; i < packs.size(); i++) {
        GuiButton row = new GuiButton(PACK + i, 0, 0, BUTTON, 20, "");
        rows.add(row);
        buttonList.add(row);
      }
      GuiButton settings = new GuiButton(SETTINGS, width / 2 - 155, doneY() - 24, 310, 20, "Shader settings...");
      settings.enabled = current() != null && ShaderOptionsScreen.available();
      buttonList.add(settings);
      buttonList.add(new GuiButton(FOLDER, width / 2 - 155, doneY(), 150, 20, "Open shader pack folder"));
      buttonList.add(new GuiButton(DONE, width / 2 + 5, doneY(), 150, 20, I18n.format("gui.done")));
    } else {
      buttonList.add(new GuiButton(DONE, width / 2 - 100, doneY(), 200, 20, I18n.format("gui.done")));
    }
    lastRefresh = System.currentTimeMillis();
    layout();
  }

  private int top() { return Math.max(height / 6 + 12, 40); }

  private int doneY() { return Math.min(height / 6 + 168 + 11, height - 25); }

  private int visibleRows() { return Math.max(1, (doneY() - 54 - top()) / ROW); }

  private void layout() {
    scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() - visibleRows())));
    String on = current();
    for (int i = 0; i < rows.size(); i++) {
      GuiButton row = rows.get(i);
      int at = i - scroll;
      row.visible = at >= 0 && at < visibleRows();
      row.xPosition = width / 2 - BUTTON / 2;
      row.yPosition = top() + at * ROW;
      String name = packs.get(i);
      String label = name == null ? "OFF" : shortName(name);
      boolean selected = name == null ? on == null : name.equals(on);
      row.displayString = selected ? "§a" + label + "  §7(on)" : label;
    }
  }

  private String shortName(String name) {
    String s = name.endsWith(".zip") ? name.substring(0, name.length() - 4) : name;
    while (fontRendererObj.getStringWidth(s) > BUTTON - 24 && s.length() > 4) s = s.substring(0, s.length() - 2);
    return s.equals(name) || name.endsWith(".zip") && s.length() == name.length() - 4 ? s : s + "...";
  }

  @Override protected void actionPerformed(GuiButton button) {
    if (!button.enabled) return;
    if (button.id == DONE) {
      pending = () -> mc.displayGuiScreen(parent);
    } else if (button.id == SETTINGS) {
      String on = current();
      pending = () -> mc.displayGuiScreen(new ShaderOptionsScreen(this, null, on == null ? "Shader settings" : shortName(on)));
    } else if (button.id == FOLDER) {
      pending = () -> {
        Object folder = call("folder");
        if (folder instanceof File) {
          try {
            dev.cbui.feature.shotchat.ShotDesktop.open((File) folder);
          } catch (Throwable error) {
            say("Could not open the folder: " + ((File) folder).getAbsolutePath(), true);
          }
        }
      };
    } else if (button.id >= PACK && button.id - PACK < packs.size()) {
      String name = packs.get(button.id - PACK);
      pending = () -> {
        Object error = call("select", new Class<?>[] {String.class}, name);
        if (error instanceof String) say((String) error, true);
        else say(name == null ? "Shaders off." : "Loading " + shortName(name) + "...", false);
        layout();
      };
    }
  }

  private void say(String text, boolean error) {
    message = text;
    messageIsError = error;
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
    // packs dropped into the folder while this screen is open show up within a second
    if (available() && System.currentTimeMillis() - lastRefresh > 1000) {
      List<String> now = new ArrayList<>();
      now.add(null);
      now.addAll(listPacks());
      if (!now.equals(packs)) initGui();
      else {
        lastRefresh = System.currentTimeMillis();
        layout();
        for (Object b : buttonList)
          if (((GuiButton) b).id == SETTINGS) ((GuiButton) b).enabled = current() != null && ShaderOptionsScreen.available();
      }
    }
    drawDefaultBackground();
    drawCenteredString(fontRendererObj, "Shaders", width / 2, 15, 0xFFFFFF);
    if (!available()) {
      drawCenteredString(fontRendererObj, "Shader packs need the Vulkan renderer.", width / 2, height / 2 - 20, 0xFFFFFF);
      drawCenteredString(fontRendererObj, "Pick VULKAN under RENDERER in the luka launcher.", width / 2, height / 2 - 8, 0xA0A0A0);
    } else {
      String status = status();
      drawCenteredString(fontRendererObj, status, width / 2, top() - 14, messageIsError ? 0xFF7070 : 0xA0A0A0);
      if (packs.size() == 1)
        drawCenteredString(fontRendererObj, "No shader packs yet: put a pack (.zip or folder) in the shader pack folder.",
            width / 2, top() + ROW + 6, 0xA0A0A0);
    }
    super.drawScreen(mouseX, mouseY, partialTicks);
  }

  private String status() {
    String error = (String) (call("lastError") instanceof String ? call("lastError") : null);
    if (error != null && current() != null) {
      messageIsError = true;
      return trim(error);
    }
    if (message != null && messageIsError) return trim(message);
    String on = current();
    if (on == null) return "Shaders are off.";
    Object active = call("active");
    return Boolean.TRUE.equals(active) ? "Using " + shortName(on) : "Loading " + shortName(on) + "...";
  }

  private String trim(String s) {
    String t = s.replace('\n', ' ');
    while (fontRendererObj.getStringWidth(t) > width - 20 && t.length() > 10) t = t.substring(0, t.length() - 2);
    return t.length() == s.length() ? t : t + "...";
  }

  @Override public boolean doesGuiPauseGame() {
    return true;
  }
}
