package dev.cbui.gui;

import dev.cbui.Cbui;
import dev.cbui.config.OptimalPreset;
import dev.cbui.config.PerfOptions;
import dev.cbui.config.VideoOptions;
import dev.cbui.hud.Setting;
import dev.luka.compat.GlStateManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiVideoSettings;
import net.minecraft.client.gui.GuiYesNo;
import net.minecraft.client.gui.GuiYesNoCallback;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.resources.I18n;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Video Settings in OptiFine's layout, drawn with Minecraft's own buttons and sliders: the main options and five page buttons
 * on the first page, then Quality, Details, Performance, Animations and Other. It is the only settings screen: the vanilla one
 * (and the Vulkan renderer's own, should it get one) is swapped for it.
 */
public final class VideoSettingsScreen extends GuiScreen implements GuiYesNoCallback {
  private static final String ASTATINE = "yt.ren.astatine.gui.AstatineOptionsScreen";
  /** Button label, page title, then the row groups shown on the page. */
  private static final String[][] PAGES = {
      {"Quality", "Quality settings", "Quality"},
      {"Details", "Detail settings", "Details"},
      {"Performance", "Performance settings", "Frame rate", "World", "Particles"},
      {"Animations", "Animation settings", "Animations", "Particle types"},
      {"Other", "Other settings", "Other"},
  };
  private static final int DONE = 200, ALL_ON = 2, ALL_OFF = 3, RESET = 4, RESET_ASK = 5, SHADERS = 6, PAGE = 100;
  /** OptiFine's grid: columns 150 wide at centre-155 and centre+5, rows 21 apart from height/6-12, Done at height/6+179. */
  private static final int LEFT = 155, COLUMN = 160, BUTTON = 150, ROW = 21, HOVER_MS = 500;

  private final GuiScreen parent;
  /** The grid, two per row; a null keeps its slot empty. */
  private final List<GuiButton> cells = new ArrayList<>();
  private final List<Setting<?>> rows = new ArrayList<>();
  /** Clicks run on the next frame: pages swap the buttons out, and Minecraft is still looping over them during a click. */
  private Runnable pending;
  private String[] page;
  private int scroll;
  private final ScrollGrip bar = new ScrollGrip();
  private GuiButton hovered;
  private long hoverStart;
  /** All off asks for a second click; its button shows that while armed. */
  private final TwoStep confirm = new TwoStep();
  private GuiButton allOff;

  private VideoSettingsScreen(GuiScreen parent) {
    this.parent = parent;
  }

  /** Called with every screen the game is about to show: the vanilla and renderer settings screens become this one. */
  public static GuiScreen replace(GuiScreen screen) {
    if (screen == null || screen instanceof VideoSettingsScreen) return screen;
    String name = screen.getClass().getName();
    if (screen instanceof GuiVideoSettings || name.equals(ASTATINE))
      return new VideoSettingsScreen(Minecraft.getMinecraft().currentScreen);
    return screen;
  }

  @SuppressWarnings("unchecked")
  /** The page with this row, scrolled to it and with a light on it (a result of the luka menu's search). */
  public static void showRow(Setting<?> wanted) {
    VideoSettingsScreen screen = new VideoSettingsScreen(Minecraft.getMinecraft().currentScreen);
    for (String[] one : PAGES) if (Arrays.asList(one).subList(2, one.length).contains(wanted.group())) screen.page = one;
    Minecraft.getMinecraft().displayGuiScreen(screen);
    for (int i = 0; i < screen.rows.size(); i++)
      if (screen.rows.get(i).name().equals(wanted.name())) {
        if (i / 2 >= screen.visibleRows()) screen.scroll = i / 2 - screen.visibleRows() / 2;
        screen.layout();
        dev.cbui.gui.onyx.ShowOption.button(screen, screen.cells.get(i));
      }
  }

  @Override public void initGui() {
    buttonList.clear();
    cells.clear();
    rows.clear();
    List<Setting<?>> all = new ArrayList<>(VideoOptions.build());
    Set<String> names = new HashSet<>();
    for (Setting<?> setting : all) names.add(setting.name());
    // the Performance page shows the luka menu's PERFORMANCE rows; a row Video Settings already has elsewhere is not repeated
    for (Setting<?> setting : PerfOptions.build()) if (names.add(setting.name())) all.add(setting);
    for (Setting<?> setting : all) if (onPage(setting)) rows.add(setting.name().equals("FPS boost") ? 0 : rows.size(), setting); // the boost leads its page
    for (Setting<?> setting : rows)
      cells.add(setting instanceof Setting.Slider ? new SliderButton((Setting.Slider) setting) : new RowButton(setting));
    if (page == null) {
      if (cells.size() % 2 == 1) cells.add(null);
      for (int i = 0; i < PAGES.length; i++) cells.add(new GuiButton(PAGE + i, 0, 0, BUTTON, 20, PAGES[i][0] + "..."));
    }
    for (GuiButton cell : cells) if (cell != null) buttonList.add(cell);
    int footer = footerY();
    allOff = null;
    if (page == null) {
      // pinned above Done, so it never scrolls off a short window
      buttonList.add(new GuiButton(SHADERS, width / 2 - 100, footer, 200, 20, "Shaders..."));
    } else if (isPage("Animations")) {
      buttonList.add(new GuiButton(ALL_ON, width / 2 - LEFT, footer, BUTTON, 20, "All on"));
      buttonList.add(allOff = new GuiButton(ALL_OFF, width / 2 - LEFT + COLUMN, footer, BUTTON, 20, "All off"));
    } else if (isPage("Other")) {
      buttonList.add(new GuiButton(RESET, width / 2 - 100, footer, 200, 20, "Apply optimal preset..."));
    }
    buttonList.add(new GuiButton(DONE, width / 2 - 100, doneY(), 200, 20, I18n.format("gui.done")));
    layout();
  }

  private boolean isPage(String label) {
    return page != null && page[0].equals(label);
  }

  private boolean onPage(Setting<?> setting) {
    return page == null ? "Main".equals(setting.group()) : Arrays.asList(page).subList(2, page.length).contains(setting.group());
  }

  private int top() { return Math.max(height / 6 - 12, 27); }

  private int doneY() { return Math.min(height / 6 + 168 + 11, height - 25); }

  /** The extra row above Done (Shaders..., All on / All off, Apply optimal preset). */
  private int footerY() { return doneY() - 24; }

  private boolean hasFooter() { return page == null || isPage("Animations") || isPage("Other"); }

  private int visibleRows() {
    int bottom = hasFooter() ? footerY() : doneY();
    return Math.max(1, (bottom - top() + 1) / ROW);
  }

  private int maxScroll() { return Math.max(0, (cells.size() + 1) / 2 - visibleRows()); }

  private void layout() {
    scroll = Math.max(0, Math.min(scroll, maxScroll()));
    for (int i = 0; i < cells.size(); i++) {
      GuiButton cell = cells.get(i);
      if (cell == null) continue;
      int row = i / 2 - scroll;
      cell.visible = row >= 0 && row < visibleRows();
      cell.xPosition = width / 2 - LEFT + (i % 2) * COLUMN;
      cell.yPosition = top() + row * ROW;
    }
  }

  @Override protected void actionPerformed(GuiButton button) {
    if (!button.enabled || button instanceof SliderButton) return;
    if (button instanceof RowButton) {
      Setting<?> setting = ((RowButton) button).setting;
      pending = () -> {
        flip(setting);
        PerfOptions.apply(setting);
        button.displayString = label(setting);
        if (setting.name().equals("FPS boost")) initGui(); // it changed the rows under it
      };
    } else if (button.id == DONE) {
      pending = this::back;
    } else if (button.id == ALL_ON || button.id == ALL_OFF) {
      boolean on = button.id == ALL_ON;
      // switching every effect off undoes a page of choices at once: it takes a second click
      if (!on && !confirm.click(ALL_OFF)) return;
      pending = () -> {
        for (Setting<?> setting : rows) {
          if (!(setting instanceof Setting.Toggle)) continue;
          ((Setting.Toggle) setting).set(on);
          PerfOptions.apply(setting);
        }
        initGui();
      };
    } else if (button.id == RESET) {
      pending = () -> mc.displayGuiScreen(new GuiYesNo(this, "Apply luka's optimal preset?",
          "Sets graphics, particles, render distance and frame rate to luka's settings for the most FPS.", RESET_ASK));
    } else if (button.id == SHADERS) {
      pending = () -> {
        commit();
        mc.displayGuiScreen(new ShadersScreen(this));
      };
    } else if (button.id >= PAGE) {
      String[] target = PAGES[button.id - PAGE];
      pending = () -> show(target);
    }
  }

  /** The title of the page that holds rows of this group, or null (first page). Used by the luka menu's search. */
  public static String pageTitleFor(String group) {
    for (String[] page : PAGES) if (Arrays.asList(page).subList(2, page.length).contains(group)) return page[0];
    return null;
  }

  /** Shows the page that holds rows of this group (search results in the luka menu); unknown groups keep the first page. */
  public void openPageFor(String group) {
    for (String[] page : PAGES)
      if (Arrays.asList(page).subList(2, page.length).contains(group)) {
        pending = () -> show(page);
        return;
      }
  }

  /** The answer of the Apply optimal preset question. */
  @Override public void confirmClicked(boolean yes, int id) {
    if (id == RESET_ASK && yes) {
      commit();
      OptimalPreset.apply();
    }
    mc.displayGuiScreen(this);
  }

  private static void flip(Setting<?> setting) {
    if (setting instanceof Setting.Toggle) {
      Setting.Toggle toggle = (Setting.Toggle) setting;
      toggle.set(!toggle.get());
    } else if (setting instanceof Setting.Choice) {
      ((Setting.Choice) setting).next();
    }
  }

  private void show(String[] target) {
    commit();
    confirm.reset();
    page = target;
    scroll = 0;
    initGui();
  }

  private void back() {
    if (page != null) show(null);
    else mc.displayGuiScreen(parent);
  }

  private static void commit() {
    PerfOptions.flush();
    if (Cbui.config() != null && Cbui.hud() != null) Cbui.config().save(Cbui.hud());
  }

  @Override public void onGuiClosed() {
    commit();
  }

  @Override protected void keyTyped(char typed, int key) {
    if (key == Keyboard.KEY_ESCAPE) pending = this::back;
  }

  @Override protected void mouseClickMove(int mouseX, int mouseY, int button, long since) {
    super.mouseClickMove(mouseX, mouseY, button, since);
    bar.drag(mouseY);
  }

  @Override protected void mouseReleased(int mouseX, int mouseY, int state) {
    super.mouseReleased(mouseX, mouseY, state);
    if (state >= 0) bar.release();
  }

  /** Right click on a choice goes back one. */
  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    if (button == 0 && pending == null && bar.press(mouseX, mouseY)) return;
    super.mouseClicked(mouseX, mouseY, button);
    if (button != 1 || pending != null) return;
    for (GuiButton cell : cells) {
      if (!(cell instanceof RowButton) || !(((RowButton) cell).setting instanceof Setting.Choice) || !cell.mousePressed(mc, mouseX, mouseY)) continue;
      Setting.Choice choice = (Setting.Choice) ((RowButton) cell).setting;
      cell.playPressSound(mc.getSoundHandler());
      pending = () -> {
        choice.previous();
        PerfOptions.apply(choice);
        cell.displayString = label(choice);
        if (choice.name().equals("FPS boost")) initGui();
      };
      return;
    }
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
      Runnable action = pending;
      pending = null;
      action.run();
      if (mc.currentScreen != this) return;
    }
    if (allOff != null) allOff.displayString = confirm.armed(ALL_OFF) ? "\u00a7c" + TwoStep.SURE : "All off";
    drawDefaultBackground();
    String title = page == null ? I18n.format("options.videoTitle") : page[1];
    drawCenteredString(fontRendererObj, title, width / 2, 15, 0xFFFFFF);
    super.drawScreen(mouseX, mouseY, partialTicks);
    drawScrollbar();
    drawTooltip(mouseX, mouseY);
  }

  private void drawScrollbar() {
    int max = maxScroll();
    bar.gone();
    if (max == 0) return;
    int x = width / 2 + LEFT + 4, top = top(), bottom = top() + visibleRows() * ROW - 1;
    int span = bottom - top, knob = Math.max(16, span * visibleRows() / (visibleRows() + max));
    float at = bar.place(x - 2, top, 9, span, knob, scroll, max);
    if (Math.round(at) != scroll) {
      scroll = Math.round(at);
      layout();
    }
    int y = top + Math.round((span - knob) * at / max);
    Gui.drawRect(x, top, x + 4, bottom, 0xFF000000);
    Gui.drawRect(x, y, x + 4, y + knob, 0xFF808080);
    Gui.drawRect(x, y, x + 3, y + knob - 1, 0xFFC0C0C0);
  }

  @SuppressWarnings("unchecked")
  private void drawTooltip(int mouseX, int mouseY) {
    GuiButton over = null;
    for (GuiButton cell : cells) {
      if (cell != null && cell.visible && mouseX >= cell.xPosition && mouseX < cell.xPosition + BUTTON && mouseY >= cell.yPosition && mouseY < cell.yPosition + 20) over = cell;
    }
    if (over != hovered) {
      hovered = over;
      hoverStart = Minecraft.getSystemTime();
    }
    Setting<?> setting = over instanceof RowButton ? ((RowButton) over).setting : over instanceof SliderButton ? ((SliderButton) over).setting : null;
    if (setting == null || setting.tooltip().isEmpty() || Minecraft.getSystemTime() - hoverStart < HOVER_MS) return;
    if (dev.cbui.gui.onyx.GameSkin.on() && dev.cbui.gui.onyx.GameSkin.tip(setting.name(), setting.tooltip(), mouseX, mouseY)) return;
    List<String> lines = new ArrayList<>();
    lines.add(setting.name());
    lines.addAll(fontRendererObj.listFormattedStringToWidth("§7" + setting.tooltip(), 220));
    drawHoveringText(lines, mouseX, mouseY);
    // the tooltip leaves item lighting on
    RenderHelper.disableStandardItemLighting();
    GlStateManager.disableLighting();
  }

  /**
   * "Name: value", every row through one formatter: switches read On / Off, choices are shown in sentence case, sliders carry
   * their unit. A name that would not fit with its value uses its short form, then is trimmed.
   */
  private String label(Setting<?> setting) {
    String tail = ": " + valueText(setting), name = setting.name();
    // sliders keep some room free, so their text does not run from edge to edge under the knob
    int room = BUTTON - (setting instanceof Setting.Slider ? 24 : 6) - fontRendererObj.getStringWidth(tail);
    if (fontRendererObj.getStringWidth(name) > room) name = shortName(name);
    if (fontRendererObj.getStringWidth(name) > room) {
      // still too long: drop the unit word before cutting the name ("Render distance: 6" reads better than "Render dista...")
      String bare = tail.replaceFirst(" (chunks|blocks|fps)$", "");
      int bareRoom = room + fontRendererObj.getStringWidth(tail) - fontRendererObj.getStringWidth(bare);
      if (!bare.equals(tail) && fontRendererObj.getStringWidth(name) <= bareRoom) return name + bare;
    }
    if (fontRendererObj.getStringWidth(name) > room)
      name = fontRendererObj.trimStringToWidth(name, room - fontRendererObj.getStringWidth("...")).trim() + "...";
    return name + tail;
  }

  /** The value of a row as its button shows it. */
  static String valueText(Setting<?> setting) {
    if (setting instanceof Setting.Toggle) return ((Setting.Toggle) setting).get() ? "On" : "Off";
    if (setting instanceof Setting.Slider) return sliderValue(setting.name(), Math.round(((Setting.Slider) setting).get()));
    return choiceText(String.valueOf(setting.get()));
  }

  /** A choice as its button shows it: on/off words as On / Off, an all-capitals word ("FANCY") in sentence case. */
  static String choiceText(String value) {
    if (value.equalsIgnoreCase("on") || value.equalsIgnoreCase("true")) return "On";
    if (value.equalsIgnoreCase("off") || value.equalsIgnoreCase("false")) return "Off";
    String upper = value.toUpperCase(Locale.ROOT), lower = value.toLowerCase(Locale.ROOT);
    if (value.length() > 2 && value.equals(upper) && !value.equals(lower) && value.indexOf(' ') < 0)
      return value.charAt(0) + lower.substring(1);
    return value;
  }

  /** A shorter name for the rows whose own name does not fit next to its value. The row still acts on its full name. */
  private static String shortName(String name) {
    switch (name) {
      case "Limit FPS when unfocused": return "Unfocused FPS limit";
      case "Item / block break particles": return "Break particles";
      case "Fog in water and lava": return "Liquid fog";
      case "Shader shadow distance": return "Shader shadows";
      case "Chunk update threads": return "Chunk threads";
      case "Block entity distance": return "Block entities";
      case "Entity detail distance": return "Entity details";
      case "Dropped item distance": return "Dropped items";
      case "Weather distance": return "Weather";
      case "Cloud distance": return "Cloud range";
      case "Portal distortion": return "Portal warp";
      case "Shader sky colour": return "Sky colour";
      case "Shader sky speed": return "Sky speed";
      case "Shader sky size": return "Sky size";
      case "Shader sky only at night": return "Only at night";
      default: return name;
    }
  }

  /** A slider value with its unit (blocks, chunks, %, fps, ms, x), or the word for its special ends. */
  static String sliderValue(String name, int value) {
    switch (name) {
      case "Max FPS": return value >= dev.cbui.config.FpsLimit.MAX ? "Unlimited" : value + " fps";
      case "HUD refresh rate": return value >= 250 ? "Every frame" : value + " fps";
      case "Render distance": return value + " chunks";
      case "Shader shadow distance": return value == 0 ? "Off" : value + " chunks";
      case "Fog start": case "Fog end": case "Brightness": case "Portal distortion": case "Render scale": case "Shader sky speed": case "Shader sky size": return value + "%";
      case "Mipmap levels": return value == 0 ? "Off" : Integer.toString(value);
      case "Chunk builders": case "Chunk update threads": return value == 0 ? "Auto" : Integer.toString(value);
      case "Chunk fade-in": return value == 0 ? "Off" : value + " ms";
      case "Cloud distance": case "Weather distance": return value == 0 ? "Vanilla" : value + " blocks";
      case "Shadow distance": case "Block entity distance": return value + " blocks";
      case "Entity detail distance": return value >= 128 ? "No limit" : value + " blocks";
      case "Entity distance": case "Dropped item distance": case "Nametag distance": return value >= 64 ? "No limit" : value + " blocks";
      case "Glint distance": return value == 0 ? "Off" : value >= 64 ? "No limit" : value + " blocks";
      case "F3 refresh": return value == 0 ? "Every frame" : value + " ms";
      case "F3 scale": return value == 0 ? "GUI scale" : value + "x";
      default: return Integer.toString(value);
    }
  }

  /** A click-to-change row. */
  private final class RowButton extends GuiButton {
    final Setting<?> setting;

    RowButton(Setting<?> setting) {
      super(0, 0, 0, BUTTON, 20, label(setting));
      this.setting = setting;
    }
  }

  /** A drag row, drawn the way the game draws its own option sliders. */
  private final class SliderButton extends GuiButton {
    final Setting.Slider setting;
    private boolean dragging;

    SliderButton(Setting.Slider setting) {
      super(0, 0, 0, BUTTON, 20, label(setting));
      this.setting = setting;
    }

    @Override public int getHoverState(boolean mouseOver) { return 0; }

    @Override protected void mouseDragged(Minecraft minecraft, int mouseX, int mouseY) {
      if (!visible) return;
      if (dragging) moveTo(mouseX);
      float range = setting.max() - setting.min();
      float position = range <= 0 ? 0 : (setting.get() - setting.min()) / range;
      minecraft.getTextureManager().bindTexture(buttonTextures);
      GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
      int knob = xPosition + (int) (position * (width - 8));
      drawTexturedModalRect(knob, yPosition, 0, 66, 4, 20);
      drawTexturedModalRect(knob + 4, yPosition, 196, 66, 4, 20);
      // the label is drawn after this, over the knob: shade the part of the knob behind the letters so they stay readable
      int textWidth = fontRendererObj.getStringWidth(displayString);
      int textLeft = xPosition + width / 2 - textWidth / 2 - 1, textTop = yPosition + (height - 8) / 2 - 1;
      int left = Math.max(knob, textLeft), right = Math.min(knob + 8, textLeft + textWidth + 2);
      if (left < right && !dev.cbui.gui.onyx.GameSkin.on()) Gui.drawRect(left, textTop, right, textTop + 10, 0xA0000000);
    }

    @Override public boolean mousePressed(Minecraft minecraft, int mouseX, int mouseY) {
      if (!super.mousePressed(minecraft, mouseX, mouseY)) return false;
      dragging = true;
      moveTo(mouseX);
      return true;
    }

    @Override public void mouseReleased(int mouseX, int mouseY) {
      dragging = false;
    }

    private void moveTo(int mouseX) {
      float position = Math.max(0.0F, Math.min(1.0F, (mouseX - (xPosition + 4)) / (float) (width - 8)));
      float before = setting.get();
      setting.slide(setting.min() + position * (setting.max() - setting.min()));
      if (setting.get() != before) {
        PerfOptions.apply(setting);
        displayString = label(setting);
      }
    }
  }
}
