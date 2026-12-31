package dev.cbui.gui;

import com.google.gson.JsonObject;
import dev.cbui.gui.onyx.Onyx;
import dev.cbui.Cbui;
import dev.cbui.config.ProfileFiles;
import dev.cbui.font.Fonts;
import dev.cbui.font.LukaFontRenderer;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.HudElement;
import dev.cbui.hud.LayoutMath;
import dev.cbui.hud.Setting;
import dev.cbui.render.Draw;
import java.awt.Color;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** Responsive card-based modules GUI. */
public class ModuleMenu extends GuiScreen {
  private static final ResourceLocation PROFILE_ICON =
      new ResourceLocation("cbui", "icons/profiles-64.png");
  private static final java.util.Map<String, String> MODULE_ICON_FILE = new java.util.HashMap<>();
  private static final java.util.Map<String, int[]> MODULE_ICON_SIZE = new java.util.HashMap<>();

  static {
    icon("Keystrokes", "wasd.png", 110, 74);
    icon("Armour status", "diamond_chestplate.png", 150, 150);
    icon("Potion status", "speed_icon.png", 60, 60);
  }

  private static void icon(String module, String file, int w, int h) {
    MODULE_ICON_FILE.put(module, file);
    MODULE_ICON_SIZE.put(module, new int[] {w, h});
  }

  private static final ResourceLocation LOGO = new ResourceLocation("cbui", "logo_mark.png"); // luka V2: one mark everywhere (white stays for tinted icons)
  private static final ResourceLocation COG_ICON = new ResourceLocation("cbui", "icons/cog-64.png");
  /** HUD box buttons: shown on the HUD (eye), hidden from it (crossed eye). */
  private static final ResourceLocation EYE_ICON = new ResourceLocation("cbui", "icons/eye-64.png"),
      EYE_OFF_ICON = new ResourceLocation("cbui", "icons/eye-off-64.png");
  /** The X that switches a HUD box's module off. */
  private static final int REMOVE_RED = 0xFFFF4A4A;
  private static final int RED = 0xFF8942DA, CARD = 0xD51A151F, MUTED = 0xFFA0A8B5;

  private enum View {
    HUB,
    CARDS,
    SETTINGS,
    PROFILES,
    HUD
  }

  private final GuiScreen parent;
  private final boolean modsOnly;
  private final List<Card> allCards = new ArrayList<>(), visibleCards = new ArrayList<>();
  private final List<String> categories = new ArrayList<>();
  private final List<UiFade> cardFades = new ArrayList<>();
  private ModulesLayout layout;
  private GuiTextField search, editField, profileField;
  private ProfileFiles profiles;
  private List<String> profileNames = Collections.emptyList();
  private long lastProfileScan;
  /** Lunar Client profiles found on this PC ({folder, display name}), offered for import in the profiles view. */
  private List<String[]> lunarProfiles = Collections.emptyList();
  private String lunarStatus = "";
  private String activeProfile = dev.cbui.config.ConfigStore.activeProfile(), category = "ALL", profileError = "";
  private Card selected;
  private View view = View.CARDS;

  /** True while the luka menu shows the HUD editor (for the HUD editor frame rate cap). */
  public static boolean hudEditorOpen() {
    net.minecraft.client.gui.GuiScreen s = net.minecraft.client.Minecraft.getMinecraft().currentScreen;
    return s instanceof ModuleMenu && ((ModuleMenu) s).view == View.HUD;
  }
  private float scroll, targetScroll, settingsScroll, settingsTarget;
  private final ScrollGrip bar = new ScrollGrip();
  private HudElement dragging;
  private float dragX, dragY;
  private float dragGrabX, dragGrabY;
  /** HUD editor: the selected box, the box being resized (and the corner opposite the grabbed one, which stays put), undo history, library panel. */
  private HudElement hudSelected, resizing;
  private float resizeFx, resizeFy, resizeS0, resizeD0;
  private boolean resizeLeft, resizeTop, dragMoved, libraryOpen;
  private List<HudHistory.Entry> pendingSnapshot;
  private final HudHistory history = new HudHistory();
  private Object editing;
  private Object editOriginal;
  private boolean renameProfile;
  /** The name popup is for a style preset (STYLE tab), not a profile. */
  private boolean presetModal;
  private List<String> presetNames = Collections.emptyList();
  private long openedAt;

  /** The menu panel's fill: luka's dark glass tinted a third of the way to the STYLE tab's background colour. */
  private static int panelFill() {
    int rgb = 0x08070A;
    try {
      Object c = dev.cbui.hud.GlobalStyle.value("Background color", Cbui.hud().modules());
      if (c instanceof Integer) rgb = Draw.lerpColor(0xFF08070A, 0xFF000000 | (Integer) c, 0.35f) & 0xFFFFFF;
    } catch (Throwable ignored) {
      // no HUD yet: the plain glass
    }
    return 0x99000000 | rgb;
  }

  /** The STYLE tab's border around the menu panel, when it is switched on there. */
  private static void panelBorder(float x, float y, float x2, float y2) {
    try {
      if (!Boolean.TRUE.equals(dev.cbui.hud.GlobalStyle.value("Border", Cbui.hud().modules()))) return;
      Object c = dev.cbui.hud.GlobalStyle.value("Border color", Cbui.hud().modules());
      int color = c instanceof Integer ? (Integer) c : 0xFFFFFFFF;
      dev.cbui.render.Shapes.roundedOutline(x, y, x2, y2, 0, 1, color); // sharp, like the panel it outlines
    } catch (Throwable ignored) {
      // no HUD yet
    }
  }

  /** 0..1 over {@code ms} after opening; at once when the player switched menu animations off (luka V2). */
  private float introProgress(float ms) {
    if (!dev.cbui.config.GlobalOptions.menuAnimations) return 1f;
    return Math.min(1f, (System.currentTimeMillis() - openedAt) / ms);
  }
  /** GUI scale factor: this screen is laid out in framebuffer pixels (width/height are scaled up by it), as the original is. */
  private int sf = 1;
  /** The menu zooms with the window (its layout is in zoomed pixels); the HUD editor always works 1:1. */
  private float zoom = 1f, menuZoom = 1f;
  private int baseW, baseH;
  /**
   * Where Back/Escape goes: the views (and the module page, if one was open) this one was reached from. Escape pops one
   * level; the menu only closes when the stack is empty. The toolbar views (MODS, PROFILES, SETTINGS) are siblings under
   * MODS, so switching between them never piles up history.
   */
  private final java.util.ArrayDeque<Object[]> backStack = new java.util.ArrayDeque<>();
  /** A destructive button waiting for its second click ("SURE?"), and when it was armed. */
  private String armed;
  private long armedAt;
  private boolean armedTouched;
  private static final long ARM_MS = 3000;
  /** A search result jumped to this row: it is outlined for a moment and scrolled into view. */
  private String highlightName, highlightGroup;
  private long highlightUntil;
  private boolean highlightScroll;
  private int highlightViewTop, highlightViewH;
  /** Sideways scroll of the category chips (one row that scrolls when the chips do not fit). */
  private float chipScroll;
  /** The profiles list scrolls like the settings list. */
  private float profileScroll, profileTarget;
  /** Everything a search can find besides cards: card options, settings tab rows, Video Settings rows. Built on demand. */
  private List<Found> searchIndex;
  private final List<Found> searchResults = new ArrayList<>();
  private static final int RESULT_ROW = 16, RESULT_HEAD = 16, MAX_RESULTS = 30;
  /** A label cut short by the row being drawn (hovered): its hint shows the whole label. Set by drawLabel. */
  private String cutLabel;
  /**
   * The groups of the open module page whose folded rows are shown (fix 6, UI review 2026-12-03: one "+ N MORE" fold per
   * group instead of a page-wide MORE OPTIONS split); "" is the ungrouped block at the top (Anchor and the like).
   */
  private final java.util.Set<String> openGroups = new java.util.HashSet<>();
  /** The look settings of the global style page (copies; changing one writes to every module). */
  private List<Setting<?>> globalSettings;
  private final java.util.Set<String> openSections = new java.util.HashSet<>();

  public ModuleMenu() {
    this(null, false);
  }

  public ModuleMenu(GuiScreen parent) {
    this(parent, false);
  }

  private boolean startInHud;
  /** The transparent hub (logo, friends, MODS, cosmetics) over the live HUD, which can be dragged right there; MODS opens the full panel. */
  private boolean hubMode, hubShown;
  private float hubX, hubY, hubW, hubH;

  /** Opens straight into the HUD editor (used by the HUD button of the main menu). */
  public ModuleMenu inHud() {
    startInHud = true;
    return this;
  }

  /** The HUD editor as the menu key opens it: Mods, Cosmetics and Settings in the middle, the editor's tools under them. */
  private boolean home;

  /** The menu key's screen: the HUD, free to move at once, with the way to the mods, cosmetics and settings over it. */
  public ModuleMenu inHome() {
    home = true;
    return inHud();
  }

  public ModuleMenu(GuiScreen parent, boolean modsOnly) {
    this.parent = parent;
    this.modsOnly = modsOnly;
    this.hubMode = !modsOnly;
  }

  @Override
  public void initGui() {
    try {
      openedAt = System.currentTimeMillis();
      if (startInHud) {
        startInHud = false;
        view = View.HUD;
        hubShown = true;
      } else if (hubMode && !hubShown) {
        hubShown = true;
        view = View.HUB;
      }
      sf = Math.max(1, new ScaledResolution(mc).getScaleFactor());
      baseW = width * sf;
      baseH = height * sf;
      // The menu is drawn at Minecraft's own GUI scale (Video Settings > GUI Scale), a whole number: pixel fonts, the live
      // HUD previews and icons stay crisp, and it is the size the player picked for every other screen. (It used to
      // zoom with the window in 0.25 steps, which blurred the Minecraft font at 1.25x, 1.75x...)
      menuZoom = sf;
      zoom = view == View.HUD ? 1f : menuZoom;
      UiWidgets.zoom = zoom;
      width = (int) Math.ceil(baseW / zoom);
      height = (int) Math.ceil(baseH / zoom);
      layout = ModulesLayout.fit(width, height);
      Keyboard.enableRepeatEvents(true);
      // coming back from a child screen (Video Settings, cosmetics, friends) keeps what was typed in the search box
      String typed = search == null ? "" : search.getText();
      search = new GuiTextField(11, fontRendererObj, layout.panelX + 11, layout.panelY + 10, layout.panelWidth - 22, 8);
      search.setEnableBackgroundDrawing(false);
      search.setTextColor(0xFFFFFFFF);
      search.setMaxStringLength(80);
      search.setText(typed);
      profiles = new ProfileFiles(new File(mc.mcDataDir, "config/cbui/profiles"));
      refreshProfiles();
      searchIndex = null;
      buildCards();
      if (modsOnly) category = "MODS";
      filterCards();
    } catch (Throwable error) {
      fallback("initialization", error);
    }
  }

  private void buildCards() {
    allCards.clear();
    categories.clear();
    searchIndex = null; // it points at these cards
    Collections.addAll(categories, "ALL", "ENABLED", "HUD", "UTILITY", "VISUALS", "MODS");
    List<AbstractHudModule> ordered = new ArrayList<>(Cbui.hud().modules());
    Collections.sort(ordered, (m1, m2) -> Integer.compare(usefulness(m1.name()), usefulness(m2.name())));
    for (AbstractHudModule module : ordered) {
      if (!module.visible()) continue;
      if (livesInSettings(module)) continue; // on a settings tab instead (SETTINGS_HOME)
      allCards.add(new Card(module, nativeCategory(module)));
    }
    // the "Keybinds" card (keys other mods register) was removed 2026-12-09: those keys are in Options > Controls
  }

  /** Most useful first for HCF: timers and status, then movement, then info readouts, then looks. */
  private static final String[] USEFULNESS = {
    "Instant Replay", "Cooldowns", "Potion status", "Armour status", "Alerts", "Potion counter", "Scoreboard", "Coordinates",
    "Toggle sprint", "Keystrokes", "CPS", "Combo", "Reach", "FPS", "Ping", "Menu Blur"
  };

  private static int usefulness(String name) {
    for (int i = 0; i < USEFULNESS.length; i++) if (USEFULNESS[i].equalsIgnoreCase(name)) return i;
    return USEFULNESS.length;
  }

  private static String nativeCategory(AbstractHudModule module) {
    if (module instanceof dev.cbui.feature.FeatureModule) return ((dev.cbui.feature.FeatureModule) module).category();
    String n = module.name();
    if (n.equals("Toggle sprint")) return "UTILITY";
    if (n.equals("Menu Blur")) return "VISUALS";
    return "HUD";
  }

  private void filterCards() {
    visibleCards.clear();
    visibleCards.addAll(
        ModuleSearch.filter(
            allCards, search == null ? "" : search.getText(), "ENABLED".equals(category) ? "ALL" : category));
    if ("ENABLED".equals(category)) {
      // only what is switched on (a HUD module that is off, or a mod whose HUD is hidden, is not listed)
      for (int i = visibleCards.size() - 1; i >= 0; i--) if (!visibleCards.get(i).enabled()) visibleCards.remove(i);
    }
    searchResults.clear();
    String query = search == null ? "" : search.getText().trim();
    if (!query.isEmpty()) {
      try {
        if (searchIndex == null) searchIndex = buildSearchIndex();
        for (Found found : ModuleSearch.filter(searchIndex, query, "ALL")) {
          // a card's option is listed only while its card is (the category chips and ENABLED filter cards)
          if (found.card != null && !visibleCards.contains(found.card)) continue;
          searchResults.add(found);
        }
      } catch (Throwable error) {
        Cbui.reportOnce("menu search index", error);
      }
    }
    // rows whose own name matches come first (the client-wide tab rows before each card's), then hint-only matches;
    // the rows always come after the matching cards (modules first, then the longer list of settings)
    String needle = query.toLowerCase(Locale.ROOT);
    List<Found> named = new ArrayList<>(), other = new ArrayList<>();
    for (Found found : searchResults) (found.label.toLowerCase(Locale.ROOT).contains(needle) ? named : other).add(found);
    Collections.sort(named, (a, b) -> Integer.compare(a.kind == Found.TAB_ROW ? 0 : 1, b.kind == Found.TAB_ROW ? 0 : 1));
    resultsFirst = !query.isEmpty() && visibleCards.isEmpty();
    searchResults.clear();
    searchResults.addAll(named);
    searchResults.addAll(other);
    cardFades.clear();
    for (int i = 0; i < visibleCards.size(); i++) cardFades.add(new UiFade(175));
    targetScroll = scroll = 0;
  }

  @Override
  public void updateScreen() {
    if (search != null) search.updateCursorCounter();
    if (editField != null) editField.updateCursorCounter();
    if (profileField != null) profileField.updateCursorCounter();
  }

  @Override
  public void onGuiClosed() {
    UiWidgets.zoom = 1f;
    Keyboard.enableRepeatEvents(false);
    if (Cbui.hud() != null) Cbui.hud().editorOpen(false);
    dev.cbui.hud.HudManager.home(false);
    if (helpView != null) helpUsed(helpView);
    closePicker();
    saveCurrent();
  }

  /** The view drawn last (to see the player leave the hub or the HUD editor). */
  private View helpView;

  /** The player left {@code left} after it was shown: its help plate now waits behind "?" (saved with the options). */
  private void helpUsed(View left) {
    if (left == View.HUB && !dev.cbui.config.GlobalOptions.hubHelpSeen) dev.cbui.config.GlobalOptions.hubHelpSeen = true;
    else if (left == View.HUD && !dev.cbui.config.GlobalOptions.hudHelpSeen) dev.cbui.config.GlobalOptions.hudHelpSeen = true;
    else return;
    saveCurrent();
  }

  @Override
  public void drawScreen(int guiMouseX, int guiMouseY, float partialTicks) {
    bar.gone();
    applyZoom();
    dev.cbui.font.LukaFontRenderer.menuText = true;
    GlStateManager.pushMatrix();
    GlStateManager.scale(zoom / sf, zoom / sf, 1f);
    try {
      int mx = (int) (Mouse.getX() * (float) width / mc.displayWidth);
      int my = (int) (height - Mouse.getY() * (float) height / mc.displayHeight - 1);
      drawPixels(mx, my, partialTicks);
    } finally {
      GlStateManager.popMatrix();
      dev.cbui.font.LukaFontRenderer.menuText = false;
    }
  }

  /** Switches between the zoomed menu and the 1:1 HUD editor when the view changes. */
  private void applyZoom() {
    if (Cbui.hud() != null) Cbui.hud().editorOpen(view == View.HUD || view == View.HUB);
    dev.cbui.hud.HudManager.home(home);
    float want = view == View.HUD ? 1f : menuZoom;
    if (want == zoom || baseW == 0) return;
    zoom = want;
    UiWidgets.zoom = zoom;
    width = (int) Math.ceil(baseW / zoom);
    height = (int) Math.ceil(baseH / zoom);
    layout = ModulesLayout.fit(width, height);
    String text = search == null ? "" : search.getText();
    boolean focus = search != null && search.isFocused();
    search = new GuiTextField(11, fontRendererObj, layout.panelX + 11, layout.panelY + 10, layout.panelWidth - 22, 8);
    search.setEnableBackgroundDrawing(false);
    search.setTextColor(0xFFFFFFFF);
    search.setMaxStringLength(80);
    search.setText(text);
    search.setFocused(focus);
  }

  private void drawPixels(int mouseX, int mouseY, float partialTicks) {
    try {
      if (view != helpView) {
        if (helpView != null) helpUsed(helpView);
        helpView = view;
      }
      if (view == View.HUD) {
        drawHudEditor(mouseX, mouseY, partialTicks);
        return;
      }
      hintText = null;
      if (view == View.HUB) {
        drawHub(mouseX, mouseY, partialTicks);
        return;
      }
      drawGradientRect(0, 0, width, height, 0x59100C13, 0x9917121C);
      float intro = introProgress(240f);
      GlStateManager.pushMatrix();
      GlStateManager.translate(0, (1 - intro) * 8, 0);
      drawBrand();
      drawToolbar(mouseX, mouseY);
      // see-through glass: the blurred game shows behind the cards. luka V2 (players): one see-through level in every
      // view, tinted by the client-wide STYLE background colour, with its border when the STYLE border is on.
      // Radius 0: glass() draws a square outline, so a rounded fill left mixed sharp/rounded corners
      UiWidgets.glass(
          layout.panelX,
          layout.panelY,
          layout.panelX + layout.panelWidth,
          layout.panelY + layout.panelHeight,
          0,
          panelFill());
      panelBorder(layout.panelX, layout.panelY, layout.panelX + layout.panelWidth, layout.panelY + layout.panelHeight);
      if (view == View.CARDS) drawCards(mouseX, mouseY);
      else if (view == View.SETTINGS) drawSettings(mouseX, mouseY);
      else drawProfiles(mouseX, mouseY);
      drawHint(mouseX, mouseY);
      GlStateManager.popMatrix();
      if (picker != null && view == View.SETTINGS) drawPicker(mouseX, mouseY);
      if (editField != null) editField.drawTextBox();
      if (profileField != null) drawProfileModal();
    } catch (Throwable error) {
      fallback("drawing", error);
    }
  }

  private void drawBrand() {
    float alpha = introProgress(350f);
    int color = ((int) (alpha * 255) << 24) | 0xD9C2FF;
    boolean hero = layout.toolbarY >= 70;
    // fontSize must stay near what's proven safe in LukaFontRenderer's glyph atlas: 30pt overflowed it
    // at high GUI scale (atlas full, font silently disabled) - nothing above 16 is used elsewhere in cbui.
    float logoSize = hero ? 36 : 20;
    float fontSize = hero ? 20 : 16;
    float gap = hero ? 9 : 5;
    LukaFontRenderer font = Fonts.bold(fontSize);
    float lockup = logoSize + gap + font.getStringWidth("luka");
    float lx = Math.round(width / 2f - lockup / 2f);
    float ly = hero ? Math.max(14, layout.toolbarY - logoSize - 18) : layout.toolbarY - 31;
    Draw.texture(LOGO, lx, ly, logoSize, logoSize, alpha);
    font.drawStringWithShadow("luka", lx + logoSize + gap, ly + (logoSize - fontSize) / 2f, color);
  }

  private void drawToolbar(int mx, int my) {
    int center = width / 2;
    // a module page lights the button it belongs to: MODS when opened from a card, HUD when opened from a HUD box
    boolean modulePage = view == View.SETTINGS && selected != null;
    View origin = backStack.isEmpty() ? null : (View) backStack.peek()[0];
    boolean fromHud = modulePage && (origin == View.HUD || origin == View.HUB);
    iconButton(PROFILE_ICON, center - 82, layout.toolbarY, 28, mx, my, view == View.PROFILES);
    UiWidgets.cbButton(
        "MODS",
        center - 50,
        layout.toolbarY,
        100,
        28,
        Draw.inside(mx, my, center - 50, layout.toolbarY, 100, 28),
        view == View.CARDS || (modulePage && !fromHud));
    iconButton(COG_ICON, center + 54, layout.toolbarY, 28, mx, my, view == View.SETTINGS && selected == null);
    UiWidgets.cbButton(
        "HUD", center + 90, layout.toolbarY, 42, 28, Draw.inside(mx, my, center + 90, layout.toolbarY, 42, 28),
        view == View.HUD || fromHud);
  }

  // ---- navigation: one stack, Escape/Back pops one level ----

  /** Goes deeper: the current view (and open module page) is remembered for Back/Escape. */
  private void navigate(View to, Card page) {
    backStack.push(new Object[] {view, selected});
    show(to, page);
  }

  /** A toolbar button: MODS, PROFILES, SETTINGS and HUD are siblings under MODS, so they replace each other. */
  private void toolbar(View to) {
    if (view == to && selected == null) return;
    // unwind to the card list if it is on the stack (or is the current view); its siblings then sit on top of it
    boolean onCards = view == View.CARDS && selected == null;
    if (!onCards) {
      for (Object[] entry : backStack) {
        if (entry[0] == View.CARDS && entry[1] == null) {
          while (!(backStack.peek()[0] == View.CARDS && backStack.peek()[1] == null)) backStack.pop();
          Object[] cards = backStack.pop();
          view = (View) cards[0];
          selected = null;
          onCards = true;
          break;
        }
      }
    }
    // with no card list below (a module page opened from the HUD editor), the new view replaces the current one
    if (to == View.CARDS || !onCards) show(to, null);
    else navigate(to, null);
  }

  /** Back one level; closes the menu only from the top. */
  private void back() {
    if (backStack.isEmpty()) {
      close();
      return;
    }
    Object[] entry = backStack.pop();
    show((View) entry[0], (Card) entry[1]);
  }

  /** Switches the view in place (no history), refreshing what the new view shows. */
  private void show(View to, Card page) {
    View from = view;
    view = to;
    selected = page;
    armed = null;
    closePicker();
    settingsScroll = settingsTarget = 0;
    if (to == View.SETTINGS && page == null) globalSettings = buildGlobalSettings();
    if (to == View.PROFILES) profileScroll = profileTarget = 0;
    if (to == View.HUD) Cbui.hud().editorOpen(true);
    if (to == View.CARDS && (from == View.HUD || from == View.HUB)) {
      // boxes were switched on or off over there: the ENABLED list and card states follow
      Cbui.hud().editorOpen(false);
      saveCurrent();
      buildCards();
      filterCards();
    }
  }

  /** A destructive button's click: true on the second click within 3 s ("SURE?"), false on the first (which arms it). */
  private boolean confirm(String key) {
    armedTouched = true;
    long now = System.currentTimeMillis();
    if (key.equals(armed) && now - armedAt < ARM_MS) {
      armed = null;
      return true;
    }
    armed = key;
    armedAt = now;
    return false;
  }

  private boolean isArmed(String key) {
    return key.equals(armed) && System.currentTimeMillis() - armedAt < ARM_MS;
  }

  /** A red "click again" button. */
  private static void dangerButton(String label, float x, float y, float w, float h, boolean hover) {
    Draw.rounded(x, y, x + w, y + h, 2, hover ? 0xF0D83A3A : 0xD9B32A2A);
    UiWidgets.outline(x, y, x + w, y + h, 0xC0FF8080);
    String text = Fonts.screenBold().getStringWidth(label) <= w - 4 ? label : "SURE?";
    Fonts.screenBold().drawCentered(text, x + w / 2, y + (h - 9) / 2, 0xFFFFFFFF);
  }

  private void iconButton(
      ResourceLocation texture, int x, int y, int size, int mx, int my, boolean active) {
    boolean hover = Draw.inside(mx, my, x, y, size, size);
    UiWidgets.cbButton("", x, y, size, size, hover, active);
    Draw.texture(texture, x + 7, y + 7, size - 14, size - 14, hover ? 1 : .65f);
  }

  private int pendingWheel;

  /** Wheel ticks since the last frame. The per-event delta is collected in handleMouseInput because the polled value is empty on LWJGL 3 backends. */
  private int takeWheel() {
    int polled = Mouse.getDWheel();
    int w = pendingWheel != 0 ? pendingWheel : polled;
    pendingWheel = 0;
    // LWJGL 3 backends may report one unit per notch instead of 120
    if (w != 0 && Math.abs(w) < 120) w = w > 0 ? 120 : -120;
    return w;
  }

  @Override
  public void handleMouseInput() {
    super.handleMouseInput();
    pendingWheel += Mouse.getEventDWheel();
  }
  private void drawCards(int mx, int my) {
    int wheel = takeWheel();
    if (wheel != 0 && overChips(mx, my) && maxChipScroll() > 0) chipScroll -= wheel / 6f; // the chip row scrolls sideways
    else if (wheel != 0
        && Draw.inside(mx, my, layout.panelX, layout.panelY, layout.panelWidth, layout.panelHeight))
      targetScroll -= wheel / 6f;
    int strip = layout.strip,
        max = Math.max(0, layout.contentHeight(visibleCards.size()) + resultsHeight() - (layout.panelHeight - strip));
    targetScroll = clamp(targetScroll, 0, max);
    scroll += (targetScroll - scroll) * .32f;
    Draw.rect(layout.panelX + 6, layout.panelY + strip - 1, layout.panelX + layout.panelWidth - 6, layout.panelY + strip, 0x1FFFFFFF);
    UiWidgets.glass(
        layout.panelX + 6,
        layout.panelY + 5,
        layout.panelX + layout.panelWidth - 6,
        layout.panelY + 23,
        0,
        search.isFocused() ? 0x33FFFFFF : 0x1AFFFFFF);
    drawSearchText();
    drawCategoryBar(mx, my);
    clipX = layout.panelX;
    clipY = layout.panelY + strip;
    clipW = layout.panelWidth;
    clipH = layout.panelHeight - strip;
    UiWidgets.beginClipPx(clipX, clipY, clipW, clipH);
    if (visibleCards.isEmpty() && searchResults.isEmpty())
      Fonts.screen().drawCentered(search.getText().trim().isEmpty() ? "NO MODULES HERE" : "NOTHING MATCHES",
          width / 2f, layout.panelY + strip + 17, MUTED);
    long now = System.currentTimeMillis();
    for (int i = 0; i < visibleCards.size(); i++) {
      int x = layout.cardX(i), y = cardTop(i);
      if (y > clipY + clipH || y + layout.cardHeight < clipY) continue;
      drawCard(visibleCards.get(i), i, x, y, mx, my, now);
    }
    drawResults(mx, my);
    UiWidgets.endClip();
    drawScrollbar(max, scroll, layout.panelY + strip, layout.panelHeight - strip);
    if (bar.held()) scroll = targetScroll = barAt;
  }

  // ---- category chips: one row, always shown; it scrolls sideways (wheel or the arrows) when the chips do not fit ----

  private static final int CHIP_GAP = 3, CHIP_ARROW = 10;

  /** A tab is its label plus the same padding on every tab, so the gaps between labels are even. */
  private int chipWidth(String item) {
    int text = Fonts.screen().getStringWidth(item);
    return text + (layout.compact ? 8 : 12);
  }

  private int chipsWidth() {
    int total = 0;
    for (String item : categories) total += chipWidth(item) + CHIP_GAP;
    return Math.max(0, total - CHIP_GAP);
  }

  /** The chip row's visible span {left, right}; narrower by the arrows when it scrolls. */
  private int[] chipSpan() {
    int left = layout.panelX + 7, right = layout.panelX + layout.panelWidth - 7;
    if (chipsWidth() > right - left) {
      left += CHIP_ARROW + 2;
      right -= CHIP_ARROW + 2;
    }
    return new int[] {left, right};
  }

  private int maxChipScroll() {
    int[] span = chipSpan();
    return Math.max(0, chipsWidth() - (span[1] - span[0]));
  }

  private boolean overChips(int mx, int my) {
    return Draw.inside(mx, my, layout.panelX + 6, layout.panelY + layout.chipY, layout.panelWidth - 12, layout.chipHeight);
  }

  /** Left edge of chip {@code index} (scrolled). */
  private int chipX(int index) {
    int x = chipSpan()[0] - Math.round(chipScroll);
    for (int i = 0; i < index; i++) x += chipWidth(categories.get(i)) + CHIP_GAP;
    return x;
  }

  private void drawCategoryBar(int mx, int my) {
    chipScroll = clamp(chipScroll, 0, maxChipScroll());
    int[] span = chipSpan();
    int y = layout.panelY + layout.chipY, h = layout.chipHeight;
    boolean scrolls = maxChipScroll() > 0;
    if (scrolls) {
      UiWidgets.glassButton("<", layout.panelX + 7, y, CHIP_ARROW, h, Draw.inside(mx, my, layout.panelX + 7, y, CHIP_ARROW, h), false, false);
      UiWidgets.glassButton(">", span[1] + 2, y, CHIP_ARROW, h, Draw.inside(mx, my, span[1] + 2, y, CHIP_ARROW, h), false, false);
      UiWidgets.beginClipPx(span[0], y - 1, span[1] - span[0], h + 2);
    }
    for (int i = 0; i < categories.size(); i++) {
      String item = categories.get(i);
      int x = chipX(i), w = chipWidth(item);
      if (x + w < span[0] || x > span[1]) continue;
      boolean on = item.equals(category), hover = Draw.inside(mx, my, x, y, w, h) && mx >= span[0] && mx < span[1];
      drawTab(item, x, y, w, h, on, hover);
    }
    if (scrolls) UiWidgets.endClip();
  }

  /**
   * One category tab: flat and sharp-cornered. The selected tab has a faint accent tint and a 2 px accent underline,
   * a hovered one a faint plate and a thin light underline; inactive labels stay a light grey.
   */
  private void drawTab(String item, int x, int y, int w, int h, boolean on, boolean hover) {
    boolean batch = Draw.beginBatch();
    if (on) {
      Draw.rect(x, y, x + w, y + h, 0x2E9655F5);
      Draw.rect(x, y + h - 2, x + w, y + h, 0xFF9655F5);
    } else if (hover) {
      Draw.rect(x, y, x + w, y + h, 0x14FFFFFF);
      Draw.rect(x, y + h - 1, x + w, y + h, 0x59FFFFFF);
    }
    Draw.endBatch(batch);
    Fonts.screen().drawCentered(item, x + w / 2f, y + (layout.compact ? 2 : 3), on || hover ? 0xFFFFFFFF : 0xFFB0B7C3);
  }

  /** A click on the chip row; true when it was used. */
  private boolean chipsClick(int mx, int my) {
    if (!overChips(mx, my)) return false;
    int[] span = chipSpan();
    int y = layout.panelY + layout.chipY, h = layout.chipHeight;
    if (maxChipScroll() > 0) {
      if (Draw.inside(mx, my, layout.panelX + 7, y, CHIP_ARROW, h)) {
        chipScroll = clamp(chipScroll - 60, 0, maxChipScroll());
        return true;
      }
      if (Draw.inside(mx, my, span[1] + 2, y, CHIP_ARROW, h)) {
        chipScroll = clamp(chipScroll + 60, 0, maxChipScroll());
        return true;
      }
    }
    if (mx < span[0] || mx >= span[1]) return true;
    for (int i = 0; i < categories.size(); i++) {
      int x = chipX(i), w = chipWidth(categories.get(i));
      if (!Draw.inside(mx, my, x, y, w, h)) continue;
      category = categories.get(i);
      // bring a chip that was half under an edge fully into view
      if (x < span[0]) chipScroll -= span[0] - x;
      else if (x + w > span[1]) chipScroll += x + w - span[1];
      chipScroll = clamp(chipScroll, 0, maxChipScroll());
      filterCards();
      return true;
    }
    return true;
  }

  // ---- search results below the cards: card options, settings tab rows and Video Settings rows ----

  private int shownResults() {
    return Math.min(MAX_RESULTS, searchResults.size());
  }

  private int resultsHeight() {
    if (searchResults.isEmpty()) return 0;
    return 4 + RESULT_HEAD + shownResults() * RESULT_ROW + (searchResults.size() > MAX_RESULTS ? 14 : 0);
  }

  /** Top of the results list (below the card rows, or above them when a setting's name matched), scrolled. */
  private int resultsTop() {
    if (resultsFirst) return layout.panelY + layout.strip + 4 - (int) scroll;
    int rows = visibleCards.isEmpty() ? 0 : layout.contentHeight(visibleCards.size());
    return layout.panelY + layout.strip + rows + 4 - (int) scroll;
  }

  /** Top of card {@code i}, scrolled (below the results when they come first). */
  private int cardTop(int i) {
    return layout.panelY + layout.strip + 4 + (resultsFirst ? resultsHeight() : 0) + (i / layout.columns) * layout.cardPitchY - (int) scroll;
  }

  /**
   * No card matches the search: the "In settings" rows are all there is, so they head the list (with cards they follow them)
   */
  private boolean resultsFirst;

  /** The search box text in the luka font (the field itself only takes the keys), with its cursor and selection. */
  private void drawSearchText() {
    LukaFontRenderer font = Fonts.screen();
    int bx = layout.panelX + 11, by = layout.panelY + 10, bw = layout.panelWidth - 24;
    String text = search.getText();
    if (text.isEmpty() && !search.isFocused()) {
      font.drawString("Search modules and settings...", bx, by, 0xFF737D8D);
      return;
    }
    int cursor = Math.max(0, Math.min(text.length(), search.getCursorPosition()));
    int mark = Math.max(0, Math.min(text.length(), search.getSelectionEnd()));
    // a long text shows the part around the cursor
    int start = 0;
    while (start < cursor && font.getStringWidth(text.substring(start, cursor)) > bw - 4) start++;
    int end = text.length();
    while (end > cursor && font.getStringWidth(text.substring(start, end)) > bw) end--;
    if (mark != cursor) {
      int a = Math.max(start, Math.min(cursor, mark)), b = Math.min(end, Math.max(cursor, mark));
      if (b > a) {
        float ax = bx + font.getStringWidth(text.substring(start, a)), bx2 = bx + font.getStringWidth(text.substring(start, b));
        Draw.rect(ax, by - 1, bx2, by + 9, 0x806C36A9);
      }
    }
    font.drawString(text.substring(start, end), bx, by, 0xFFFFFFFF);
    if (search.isFocused() && (System.currentTimeMillis() / 500) % 2 == 0) {
      float cx = bx + font.getStringWidth(text.substring(start, cursor));
      Draw.rect(cx, by - 1, cx + 1, by + 9, 0xFFE0E0E0);
    }
  }

  private void drawResults(int mx, int my) {
    if (searchResults.isEmpty()) return;
    int x = layout.panelX + 8, w = layout.panelWidth - 16;
    int y = resultsTop();
    Fonts.screenBold().drawString(resultsFirst ? "IN SETTINGS" : "ALSO IN SETTINGS", x, y + 4, 0xFFB57BFF);
    y += RESULT_HEAD;
    boolean inView = my >= clipY && my < clipY + clipH;
    for (int i = 0; i < shownResults(); i++) {
      Found found = searchResults.get(i);
      boolean hover = inView && Draw.inside(mx, my, x - 2, y, w + 4, RESULT_ROW - 2);
      UiWidgets.glass(x - 2, y, x + w + 2, y + RESULT_ROW - 2, 0, hover ? 0x40FFFFFF : 0x14FFFFFF);
      int whereW = Math.min(w / 2, Fonts.screen().getStringWidth(found.where));
      String where = ellipsize(found.where, whereW);
      Fonts.screen().drawString(where, x + w - 3 - Fonts.screen().getStringWidth(where), y + 3, MUTED);
      Fonts.screen().drawString(ellipsize(found.label, w - whereW - 16), x + 3, y + 3, 0xFFF4F4F4);
      if (hover) hintText = found.kind == Found.VIDEO ? "Opens Video Settings on this page" : found.tooltip.isEmpty() ? null : found.tooltip;
      y += RESULT_ROW;
    }
    if (searchResults.size() > MAX_RESULTS)
      Fonts.screen().drawString("+" + (searchResults.size() - MAX_RESULTS) + " MORE - TYPE MORE TO NARROW IT DOWN", x, y + 2, MUTED);
  }

  /** A click on a search result; true when it was used. */
  private boolean resultsClick(int mx, int my) {
    if (searchResults.isEmpty()) return false;
    int x = layout.panelX + 8, w = layout.panelWidth - 16;
    int y = resultsTop() + RESULT_HEAD;
    for (int i = 0; i < shownResults(); i++) {
      if (Draw.inside(mx, my, x - 2, y, w + 4, RESULT_ROW - 2)) {
        jumpTo(searchResults.get(i));
        return true;
      }
      y += RESULT_ROW;
    }
    return false;
  }

  /** Something a search finds that is not a card itself. */
  private static final class Found implements ModuleSearch.Entry {
    static final int CARD_ROW = 0, TAB_ROW = 1, VIDEO = 2;
    final int kind;
    final String label, where, tooltip, text, group;
    /** CARD_ROW: the card, the row's name/section, whether it is behind "More options". */
    final Card card;
    final boolean advanced;
    /** TAB_ROW: the settings tab. */
    final int tab;

    Found(int kind, String label, String where, String tooltip, String extra, String group, Card card, boolean advanced, int tab) {
      this.kind = kind;
      this.label = label == null ? "" : label;
      this.where = where;
      this.tooltip = tooltip == null ? "" : tooltip;
      this.text = this.label + ' ' + this.tooltip + ' ' + (extra == null ? "" : extra);
      this.group = group == null ? "" : group;
      this.card = card;
      this.advanced = advanced;
      this.tab = tab;
    }

    public String searchText() {
      return text;
    }

    public String name() {
      return label;
    }

    public String category() {
      return "ALL";
    }
  }

  private List<Found> buildSearchIndex() {
    List<Found> out = new ArrayList<>();
    // a box row every HUD module shares (Text shadow, Background...) that the STYLE tab also has is listed once, as the
    // STYLE row, not once per card (UI review 2026-12-03: "shadow" listed 28 copies)
    java.util.Set<String> styleNames = new java.util.HashSet<>();
    for (Setting<?> s : tabRows(0, false)) styleNames.add(s.name());
    // the options of every card (the folded ones too)
    for (Card card : allCards) {
      if (card.nativeModule != null) {
        AbstractHudModule m = card.nativeModule;
        for (Setting<?> s : m.basicSettings())
          if (!(m.isCommon(s) && styleNames.contains(s.name())))
            out.add(new Found(Found.CARD_ROW, s.name(), card.name, s.tooltip(), s.group(), s.group(), card, false, -1));
        for (Setting<?> s : m.advancedSettings())
          if (!(m.isCommon(s) && styleNames.contains(s.name())))
            out.add(new Found(Found.CARD_ROW, s.name(), card.name, s.tooltip(), s.group(), s.group(), card, true, -1));
      } else if (card.bridgeMod != null) {
        for (ConfigSnapshot.Section section : card.bridgeMod.sections)
          for (ConfigSnapshot.Row row : supportedRows(section))
            if (row.kind != ConfigSnapshot.Kind.INFO)
              out.add(new Found(Found.CARD_ROW, row.label, card.name, row.tooltip, section.name, section.name, card, false, -1));
      }
    }
    // the settings tabs: STYLE, GENERAL (and the modules that live there instead of on a card). Performance is a link on
    // GENERAL to Video Settings > Performance; its rows are found as Video rows below
    out.add(new Found(Found.VIDEO, "Performance settings", "VIDEO SETTINGS > PERFORMANCE", "Frame rate, distances and particle options",
        "performance fps speed lag video", "Frame rate", null, false, -1));
    for (int tab = 0; tab < SETTINGS_TABS.length; tab++) {
      if (!tabShown(tab)) continue;
      String where = "SETTINGS > " + SETTINGS_TABS[tab];
      if (tab == 4) {
        out.add(new Found(Found.TAB_ROW, "Capes", where, "Pick a cape from the library", "cosmetics cape wings hats", "", null, false, tab));
        continue;
      }
      for (String[] home : SETTINGS_HOME) {
        if (Integer.parseInt(home[1]) != tab) continue;
        String words = home[0];
        for (AbstractHudModule m : Cbui.hud().modules())
          if (m.name().equals(home[0]) && m instanceof dev.cbui.feature.FeatureModule)
            words += ' ' + ((dev.cbui.feature.FeatureModule) m).searchWords();
        // the module itself: its name finds the "Enabled" row under its heading
        out.add(new Found(Found.TAB_ROW, home[2], where, "", words, home[2], null, false, tab));
      }
      for (Setting<?> s : tabRows(tab, false)) {
        if (s.name().equals("Enabled") && homeHeading(s.group())) continue; // listed above under the module's name
        out.add(new Found(Found.TAB_ROW, s.name(), where, s.tooltip(), s.group(), s.group(), null, false, tab));
      }
    }
    // Video Settings (its own screen): the row's group is the page it is on. Its Performance page also shows PerfOptions'
    // rows (the same merge as VideoSettingsScreen.initGui), which have no other home since 2026-12-02
    try {
      List<Setting<?>> video = new ArrayList<>(dev.cbui.config.VideoOptions.build());
      java.util.Set<String> names = new java.util.HashSet<>();
      for (Setting<?> s : video) names.add(s.name());
      for (Setting<?> s : dev.cbui.config.PerfOptions.build()) if (names.add(s.name())) video.add(s);
      for (Setting<?> s : video) {
        String page = videoPage(s.group());
        out.add(new Found(Found.VIDEO, s.name(), "VIDEO SETTINGS" + (page == null ? "" : " > " + page.toUpperCase(Locale.ROOT)),
            s.tooltip(), "video graphics " + (page == null ? "" : page.toLowerCase(Locale.ROOT) + ' ') + s.group(), s.group(), null, false, -1));
      }
    } catch (Throwable error) {
      Cbui.reportOnce("menu search video rows", error);
    }
    return out;
  }

  private static boolean homeHeading(String group) {
    for (String[] home : SETTINGS_HOME) if (home[2].equals(group)) return true;
    return false;
  }

  /** The Video Settings page title that shows rows of this group, or null for the first page (Main). */
  private static String videoPage(String group) {
    return VideoSettingsScreen.pageTitleFor(group);
  }

  /** Opens Video Settings (luka's screen replaces the vanilla one) on the page that shows {@code group}. */
  private void openVideoSettings(String group) {
    saveCurrent();
    mc.displayGuiScreen(new net.minecraft.client.gui.GuiVideoSettings(this, mc.gameSettings));
    if (mc.currentScreen instanceof VideoSettingsScreen) ((VideoSettingsScreen) mc.currentScreen).openPageFor(group);
  }

  private void jumpTo(Found found) {
    if (found.kind == Found.VIDEO) {
      openVideoSettings(found.group);
      return;
    }
    if (found.kind == Found.TAB_ROW) {
      dev.cbui.config.PerfOptions.flush();
      settingsTab = found.tab;
      navigate(View.SETTINGS, null);
      highlight(found.label.equals(found.group) && homeHeading(found.group) ? "Enabled" : found.label, found.group);
      return;
    }
    Card card = found.card;
    navigate(View.SETTINGS, card);
    resetPage(card);
    if (found.advanced) openGroups.add(found.group); // a folded row: its group's fold opens
    if (card.bridgeMod != null) {
      for (ConfigSnapshot.Section section : card.bridgeMod.sections) {
        if (!section.name.equals(found.group)) continue;
        openSections.add(section.name);
        List<ConfigSnapshot.Row> rows = supportedRows(section);
        for (int i = 0; i < rows.size(); i++)
          if (rows.get(i).label.equals(found.label) && i >= ROW_LIMIT) openSections.add(section.name + "#more");
      }
    }
    highlight(found.label, found.group);
  }

  private void highlight(String name, String group) {
    highlightName = name;
    highlightGroup = group;
    highlightUntil = System.currentTimeMillis() + 2200;
    highlightScroll = true;
  }

  /** Outlines the row a search result jumped to (and scrolls it into view the first time it is drawn). */
  private void drawHighlight(String name, String group, int x, float y, int w, int h) {
    if (highlightName == null || !highlightName.equals(name) || !highlightGroup.equals(group == null ? "" : group)) return;
    long left = highlightUntil - System.currentTimeMillis();
    if (left <= 0) {
      highlightName = null;
      return;
    }
    if (highlightScroll) {
      highlightScroll = false;
      settingsTarget = Math.max(0, settingsScroll + (y - (highlightViewTop + highlightViewH / 3f)));
    }
    int a = (int) (Math.min(1f, left / 700f) * 255);
    Draw.rounded(x - 4, y - 1, x + w + 4, y + h - 2, 3, (a * 0x50 / 255) << 24 | 0x8942DA);
    UiWidgets.outline(x - 4, y - 1, x + w + 4, y + h - 2, a << 24 | 0xB57BFF);
  }

  // glass card tints: green while a module is on, red while it is off, neutral for cards with no switch
  private static final int CARD_ON = 0x8C3B5A34, CARD_ON_HOVER = 0xA6486C40;
  private static final int CARD_OFF = 0x8C642A29, CARD_OFF_HOVER = 0xA6773634;
  private static final int CARD_PLAIN = 0x73201C26, CARD_PLAIN_HOVER = 0x8C2C2733;

  /** A HUD card's buttons: PLACE (left) and the switch (right) share its one button row. */
  private static boolean hudCard(Card card) {
    return card.nativeModule != null && card.nativeModule.hasHud() && card.toggleable();
  }

  /** Top of a card's button row (14 high), from the card's top. */
  private static int cardButtonsY(int cardHeight) {
    return cardHeight - 18;
  }

  /**
   * A card (UI review 2026-12-03: smaller, four columns): the module live or its icon, the name, one row of buttons.
   * A click anywhere else on the card opens its options.
   */
  private void drawCard(Card card, int index, int x, int y, int mx, int my, long now) {
    int w = layout.cardWidth, h = layout.cardHeight;
    boolean hover = Draw.inside(mx, my, x, y, w, h);
    float fade = cardFades.get(index).update(hover, now);
    boolean on = card.enabled();
    int base = !card.toggleable() ? CARD_PLAIN : on ? CARD_ON : CARD_OFF;
    int lit = !card.toggleable() ? CARD_PLAIN_HOVER : on ? CARD_ON_HOVER : CARD_OFF_HOVER;
    UiWidgets.glass(x, y, x + w, y + h, 0, Draw.lerpColor(base, lit, fade));
    if (!drawPreview(card, x, y, w)) {
      int[] icon = card.nativeModule == null ? null : MODULE_ICON_SIZE.get(card.name);
      if (icon != null) {
        float scale = Math.min(40f / icon[0], 24f / icon[1]);
        float iw = icon[0] * scale, ih = icon[1] * scale;
        Draw.texture(
            new ResourceLocation("cbui", "icons/mods/" + MODULE_ICON_FILE.get(card.name)),
            x + (w - iw) / 2f, y + 4 + (28 - ih) / 2f, iw, ih, on ? 1f : .7f);
      } else {
        String modId = card.bridgeMod != null ? card.bridgeMod.id : null;
        ResourceLocation tile = ModIcons.get(modId, card.name);
        Draw.texture(tile, x + w / 2f - 13, y + 5, 26, 26, on || !card.toggleable() ? 1f : .7f);
      }
    }
    Fonts.screen().drawCentered(ellipsize(card.name, w - 8), x + w / 2f, y + 36, 0xFFF4F4F4);
    if (card.serverBlocked()) {
      String blocked = "DISABLED BY SERVER";
      float bw = Math.min(w - 6, Fonts.regular(8f).getStringWidth(blocked) + 6);
      Draw.rounded(x + (w - bw) / 2f, y + 24, x + (w + bw) / 2f, y + 34, 2, 0xE05A1414);
      Fonts.regular(8f).drawCentered(blocked, x + w / 2f, y + 25, 0xFFFF9A9A);
    }
    int row = y + cardButtonsY(h);
    if (hudCard(card)) {
      int half = (w - 8 - 3) / 2;
      UiWidgets.glassButton("PLACE", x + 4, row, half, 14, Draw.inside(mx, my, x + 4, row, half, 14), false, false);
      UiWidgets.glassButton(on ? "DISABLE" : "ENABLE", x + 4 + half + 3, row, w - 8 - half - 3, 14,
          Draw.inside(mx, my, x + 4 + half + 3, row, w - 8 - half - 3, 14), false, false);
    } else if (card.toggleable()) {
      UiWidgets.glassButton(on ? "DISABLE" : "ENABLE", x + 4, row, w - 8, 14, Draw.inside(mx, my, x + 4, row, w - 8, 14), false, false);
    } else {
      UiWidgets.glassButton("OPTIONS", x + 4, row, w - 8, 14, Draw.inside(mx, my, x + 4, row, w - 8, 14), false, false);
    }
    if (hudCard(card) && my >= clipY && Draw.inside(mx, my, x + 4, row, (w - 11) / 2, 14)) {
      hintText = "Opens the HUD editor to put it on screen";
      hintRowY = row;
    }
  }

  /** Draws a HUD module's own box, scaled to fit the top of its card. False when there is nothing to draw. */
  private boolean drawPreview(Card card, int x, int y, int w) {
    AbstractHudModule m = card.nativeModule;
    // Armour status reports a smaller box than the column of items it draws: icon only
    if (m == null || !m.hasHud() || previewFailed.contains(card.name) || "Armour status".equals(card.name)) return false;
    try {
      float bw = m.width(), bh = m.height();
      if (bw <= 0 || bh <= 0) return false;
      float scale = Math.min(Math.min((w - 14) / bw, 28f / bh), 1.25f);
      // only compact boxes (one or two lines) read well at card size; taller ones (lists, armour, scoreboard) show
      // the icon instead
      if (scale < .7f || bh > 24) return false;
      float px = x + (w - bw * scale) / 2f, py = y + 4 + (28 - bh * scale) / 2f;
      // keep it inside the card's top area even if the module draws more than its box says
      int clipTop = Math.max(y + 2, clipY), clipBottom = Math.min(y + 34, clipY + clipH);
      if (clipBottom <= clipTop) return true;
      UiWidgets.beginClipPx(x + 2, clipTop, w - 4, clipBottom - clipTop);
      try {
        dev.cbui.font.LukaFontRenderer.menuText = false;
        try { m.renderAt(px, py, scale, 0f, true); } finally { dev.cbui.font.LukaFontRenderer.menuText = true; }
      } finally {
        UiWidgets.beginClipPx(clipX, clipY, clipW, clipH); // the card grid's own clip again
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.enableBlend();
      }
      return true;
    } catch (Throwable error) {
      // one broken preview must not take the menu down: that card shows its icon from now on
      previewFailed.add(card.name);
      Cbui.reportOnce("module preview " + card.name, error);
      return false;
    }
  }

  private final java.util.Set<String> previewFailed = new java.util.HashSet<>();
  /** The card grid's clip rectangle (drawCards), restored after each preview's own clip. */
  private int clipX, clipY, clipW, clipH;

  private void drawSettings(int mx, int my) {
    if (selected == null) {
      drawSettingsList(mx, my);
      return;
    }
    int wheel = takeWheel();
    if (wheel != 0 && editField == null && picker == null) settingsTarget -= wheel / 6f;
    int max = Math.max(0, settingsHeight() - layout.panelHeight + 8);
    settingsTarget = clamp(settingsTarget, 0, max);
    settingsScroll += (settingsTarget - settingsScroll) * .32f;
    Draw.rect(
        layout.panelX + 32,
        layout.panelY + 4,
        layout.panelX + 33,
        layout.panelY + layout.panelHeight - 4,
        0x2F9A9A9A);
    UiWidgets.cbButton(
        "<",
        layout.panelX + 3,
        layout.panelY + 4,
        27,
        27,
        Draw.inside(mx, my, layout.panelX + 3, layout.panelY + 4, 27, 27),
        false);
    Fonts.screenBold()
        .drawString(
            (selected.name + " SETTINGS").toUpperCase(Locale.ROOT),
            layout.panelX + 39,
            layout.panelY + 8,
            0xFFFFFFFF);
    Draw.rect(
        layout.panelX + 39,
        layout.panelY + 20,
        layout.panelX + layout.panelWidth - 8,
        layout.panelY + 21,
        0x2F9A9A9A);
    UiWidgets.beginClipPx(
        layout.panelX + 34, layout.panelY + 22, layout.panelWidth - 36, layout.panelHeight - 24);
    highlightViewTop = layout.panelY + 22;
    highlightViewH = layout.panelHeight - 24;
    float y = layout.panelY + 27 - settingsScroll;
    if (selected.nativeModule != null) drawNativeSettings(selected.nativeModule, mx, my, y);
    else drawBridgeSettings(selected.bridgeMod, mx, my, y);
    UiWidgets.endClip();
    drawScrollbar(max, settingsScroll, layout.panelY + 24, layout.panelHeight - 28);
    if (bar.held()) settingsScroll = settingsTarget = barAt;
  }

  private Setting.Toggle achievementsToggle, textShadowToggle, menuAnimationsToggle;
  private Setting.Choice fontChoice;

  private static <S extends Setting<?>> S withGroup(String group, S setting) {
    setting.setGroup(group);
    return setting;
  }

  /**
   * Modules that live on a settings tab (STYLE 0, GENERAL 3; PERFORMANCE 2 has no rows any more) instead of having a card in the mods grid:
   * module name, tab, heading. Each gets a box on its tab: an on/off row, then its own options. The module itself is
   * unchanged (same saved settings, server rules and Lunar import). Chat and FPS Profiler were moved to cards
   * (mods and tools belong in the mods list, not in Settings).
   */
  private static final String[][] SETTINGS_HOME = {
      {"Numerical Enchantments", "3", "Numerical Enchantments"},
      {"Raw Input", "3", "Raw Input"},
      {"Scroll Tweaks", "3", "Scroll Tweaks"},
      {"SoundTweaks", "3", "Sound Tweaks"},
      {"Auto Reconnect", "3", "Auto Reconnect"},
      {"Confirm Disconnect", "3", "Confirm Disconnect"},
      {"Auto Center Inventory", "3", "Auto center inventory"},
      {"Screenshot Message Enhancer", "3", "Screenshots"},
      {"Discord Status", "3", "Discord Status"},
      {"Luka Online", "3", "Luka Online"},
  };

  /** True when the module is listed on a settings tab, so it gets no card. */
  private static boolean livesInSettings(AbstractHudModule module) {
    for (String[] home : SETTINGS_HOME) if (home[0].equals(module.name())) return true;
    return false;
  }

  /** The on/off rows of the modules on the current settings tab, and the module each one switches. */
  private final java.util.Map<Setting<?>, AbstractHudModule> homeSwitches = new java.util.IdentityHashMap<>();
  /** Every row that belongs to a module on the current settings tab (its own settings, not client-wide ones). */
  private final java.util.Set<Setting<?>> homeRows = Collections.newSetFromMap(new java.util.IdentityHashMap<>());

  /** {@code live}: the rows are the ones shown now (their switches are wired up); false only lists them for the search. */
  private void addHomedModules(List<Setting<?>> list, int tab, boolean live) {
    if (live) {
      homeSwitches.clear();
      homeRows.clear();
    }
    for (String[] home : SETTINGS_HOME) {
      if (Integer.parseInt(home[1]) != tab) continue;
      AbstractHudModule module = null;
      for (AbstractHudModule m : Cbui.hud().modules()) if (m.name().equals(home[0])) module = m;
      if (module == null) continue;
      Setting.Toggle on = new Setting.Toggle("Enabled", true, ""); // the label says it all (UI review: no hint that repeats it)
      on.set(module.userEnabled());
      list.add(withGroup(home[2], on));
      if (live) {
        homeSwitches.put(on, module);
        homeRows.add(on);
      }
      List<Setting<?>> own = new ArrayList<>(module.basicSettings());
      if (!module.hasHud()) own.addAll(module.advancedSettings());
      for (Setting<?> s : own) {
        list.add(withGroup(home[2], s));
        if (live) homeRows.add(s);
      }
    }
  }

  private static final String[] SETTINGS_TABS = dev.cbui.Release.COSMETICS
      ? new String[] {"STYLE", "VIDEO", "PERFORMANCE", "GENERAL", "COSMETICS"}
      : new String[] {"STYLE", "VIDEO", "PERFORMANCE", "GENERAL"};
  private int settingsTab;

  /** The rows of the current settings tab (style copies apply to every module; the rest are client-wide switches). */
  private List<Setting<?>> buildGlobalSettings() {
    return tabRows(settingsTab, true);
  }

  /** The rows of one tab; {@code live} = they are about to be shown (the switches they change are remembered). */
  private List<Setting<?>> tabRows(int tab, boolean live) {
    List<Setting<?>> list = new ArrayList<>();
    switch (tab) {
      case 0:
        if (live) presetNames = dev.cbui.config.StylePresets.list();
        list.addAll(dev.cbui.hud.GlobalStyle.build(Cbui.hud().modules()));
        Setting.Toggle shadow = new Setting.Toggle("Text shadow", true, "Shadow on all text: chat, hotbar, tooltips and every HUD module");
        shadow.set(dev.cbui.config.GlobalOptions.textShadow);
        list.add(withGroup("Text", shadow));
        if (live) textShadowToggle = shadow;
        // luka V2: the font of luka's menus and HUD (asked once on the title screen too)
        Setting.Choice font = Setting.tip(new Setting.Choice("Font", dev.cbui.config.GlobalOptions.uiFont == 0 ? "luka" : "Minecraft", "luka", "Minecraft"),
            "Menus and HUD. A module's own Minecraft font switch still wins");
        list.add(withGroup("Text", font));
        if (live) fontChoice = font;
        Setting.Toggle animations = new Setting.Toggle("Menu animations", true, "Fades and the opening animation of this menu");
        animations.set(dev.cbui.config.GlobalOptions.menuAnimations);
        list.add(withGroup("Menu", animations));
        if (live) menuAnimationsToggle = animations;
        addHomedModules(list, 0, live);
        break;
      case 1:
        // the VIDEO tab is not shown (tabShown)
        break;
      case 2:
        // no rows: Video Settings > Performance is the only home of the performance options (2026-12-02); the tab
        // shows one button that opens that page (drawSettingsList)
        break;
      case 3:
        // Borderless fullscreen is in Video Settings, next to Fullscreen
        Setting.Toggle achievements = new Setting.Toggle("Hide achievement popups", false, "Never show the achievement toast");
        achievements.set(dev.cbui.config.GlobalOptions.hideAchievements);
        list.add(withGroup("Popups", achievements));
        if (live) achievementsToggle = achievements;
        addHomedModules(list, 3, live);
        break;
      default:
        break;
    }
    return mergeGroups(list);
  }

  /** Rows of one group next to each other, groups in the order they first appear: no heading shows twice (UI review 2026-12-03). */
  private static List<Setting<?>> mergeGroups(List<Setting<?>> list) {
    java.util.Map<String, List<Setting<?>>> byGroup = new java.util.LinkedHashMap<>();
    for (Setting<?> s : list) {
      List<Setting<?>> rows = byGroup.get(s.group());
      if (rows == null) byGroup.put(s.group(), rows = new ArrayList<>());
      rows.add(s);
    }
    List<Setting<?>> out = new ArrayList<>(list.size());
    for (List<Setting<?>> rows : byGroup.values()) out.addAll(rows);
    return out;
  }

  private static final int TAB_Y = 38, ROWS_Y = 62;

  /**
   * The VIDEO tab (index 1) is not shown: the game's video options live on the Video Settings screen only. PERFORMANCE
   * (2) was one link to Video Settings > Performance; that link is now the first box on GENERAL (UI review 2026-12-03).
   */
  private static boolean tabShown(int i) {
    return i != 1 && i != 2;
  }

  /** GENERAL's first box: a heading and one button that opens Video Settings > Performance. */
  private static final int PERF_LINK_H = 17 + 19 + 5 + 7;

  private float drawPerfLink(int x, float y, int w, int mx, int my) {
    Draw.rounded(x - 6, y + GROUP_HEAD - 3, x + w + 6, y + GROUP_HEAD + 19 + 3, 4, 0xFF130F19);
    Fonts.screenBold().drawString("PERFORMANCE", x, y + 3, 0xFFB57BFF);
    y += GROUP_HEAD;
    hint("Frame rate, distances and particles", mx, my, x, y, w, 19);
    UiWidgets.cbButton("VIDEO SETTINGS > PERFORMANCE", x, y, w, 19, Draw.inside(mx, my, x, y, w, 19), false);
    return y + 19 + 5 + GROUP_GAP;
  }

  private int tabW(int i) {
    int gap = 3, total = layout.panelWidth - 24, sum = 0, n = 0;
    for (int k = 0; k < SETTINGS_TABS.length; k++) {
      if (!tabShown(k)) continue;
      sum += Fonts.screenBold().getStringWidth(SETTINGS_TABS[k]) + 22;
      n++;
    }
    int extra = (total - sum - gap * (n - 1)) / n;
    return Fonts.screenBold().getStringWidth(SETTINGS_TABS[i]) + 22 + Math.max(0, extra);
  }

  private int tabX(int i) {
    int x = layout.panelX + 12;
    for (int k = 0; k < i; k++) if (tabShown(k)) x += tabW(k) + 3;
    return x;
  }

  /** The settings tab: tabs along the top, the rows of the chosen one below (scrolls, clipped to the panel). */
  private void drawSettingsList(int mx, int my) {
    if (globalSettings == null) globalSettings = buildGlobalSettings();
    Fonts.screenBold().drawString("SETTINGS", layout.panelX + 12, layout.panelY + 10, 0xFFFFFFFF);
    Fonts.screen()
        .drawString(settingsTab == 0 ? "STYLE CHANGES APPLY TO EVERY HUD MODULE" : "CLIENT-WIDE", layout.panelX + 12, layout.panelY + 23, MUTED);
    for (int i = 0; i < SETTINGS_TABS.length; i++)
      if (tabShown(i)) UiWidgets.cbButton(
          SETTINGS_TABS[i], tabX(i), layout.panelY + TAB_Y, tabW(i), 16,
          Draw.inside(mx, my, tabX(i), layout.panelY + TAB_Y, tabW(i), 16), i == settingsTab);
    int wheel = takeWheel();
    if (wheel != 0 && editField == null && picker == null) settingsTarget -= wheel / 6f;
    int content = (int) rowsHeight(globalSettings) + 12 + (settingsTab == 0 ? presetsHeight() : settingsTab == 3 ? PERF_LINK_H : 0);
    int viewport = layout.panelHeight - ROWS_Y - 4;
    settingsTarget = clamp(settingsTarget, 0, Math.max(0, content - viewport));
    settingsScroll += (settingsTarget - settingsScroll) * .32f;
    UiWidgets.beginClipPx(layout.panelX + 4, layout.panelY + ROWS_Y - 2, layout.panelWidth - 8, viewport + 2);
    highlightViewTop = layout.panelY + ROWS_Y;
    highlightViewH = viewport;
    int x = layout.panelX + 12, w = layout.panelWidth - 24;
    if (settingsTab == 4) {
      Fonts.screenBold().drawString("COSMETICS", x, layout.panelY + ROWS_Y + 4 - settingsScroll, 0xFFFFFFFF);
      Fonts.screen().drawString("CAPES: PICK ONE WITH THE SHIRT BUTTON NEXT TO MODS. WINGS AND HATS COME LATER.", x, layout.panelY + ROWS_Y + 20 - settingsScroll, MUTED);
      float by = layout.panelY + ROWS_Y + 40 - settingsScroll;
      UiWidgets.cbButton("OPEN CAPE SELECTION", x, by, w, 19, Draw.inside(mx, my, x, by, w, 19), false);
    } else {
      float top = layout.panelY + ROWS_Y - settingsScroll;
      if (settingsTab == 0) top = drawPresets(x, top, w, mx, my);
      else if (settingsTab == 3) top = drawPerfLink(x, top, w, mx, my);
      drawSettingRows(globalSettings, x, top, w, mx, my);
    }
    UiWidgets.endClip();
    drawScrollbar(Math.max(0, content - viewport), settingsScroll, layout.panelY + ROWS_Y, viewport);
    if (bar.held()) settingsScroll = settingsTarget = barAt;
  }

  // ---- a module page (fix 6, UI review 2026-12-03): one list per group. A group's basic and fine-tuning rows sit under
  // one heading; the fine-tuning ones fold behind a small "+ N MORE" line at the bottom of that group (no page-wide MORE
  // OPTIONS button, no heading twice). pageLines lays the page out once; drawing, clicks and the scroll height all walk
  // the same lines, so they cannot drift apart. ----

  private static final int L_ENABLED = 0, L_SCALE = 1, L_HEAD = 2, L_ROW = 3, L_ANCHOR = 4, L_FOLD = 5, L_RESET = 6;
  private static final int FOLD_H = 16;
  /** A group whose rows are all folded is one closed dropdown line (2026-12-09): heading, the names it holds, "+". */
  private static final int DROP_H = 19, DROP_GAP = 4;
  private static final String LOOK = "Look";

  /** One laid-out line of a module page. */
  private static final class Line {
    final int kind;
    final float y, h;
    final Setting<?> setting;
    final String group;
    /** L_HEAD: bottom of the group's box. L_FOLD: how many rows it folds, their names, whether they are shown. */
    float boxBottom;
    int folded;
    String names = "";
    boolean open;
    /** L_HEAD of a group whose rows are all folded: the heading itself opens and closes it. */
    boolean dropdown;

    Line(int kind, float y, float h, Setting<?> setting, String group) {
      this.kind = kind;
      this.y = y;
      this.h = h;
      this.setting = setting;
      this.group = group;
    }
  }

  /** The rows of one group of a module page. */
  private static final class PageGroup {
    final List<Setting<?>> basic = new ArrayList<>(), more = new ArrayList<>();
    boolean anchor;
  }

  /** Lays out a module page from {@code y} down: ENABLED, SCALE, the groups (ungrouped first), RESET MODULE. */
  private List<Line> pageLines(AbstractHudModule module, float y) {
    List<Line> out = new ArrayList<>();
    boolean hud = module.hasHud();
    out.add(new Line(L_ENABLED, y, 23, null, ""));
    y += 23;
    if (hud) {
      out.add(new Line(L_SCALE, y, 22, null, ""));
      y += 22;
    }
    java.util.Map<String, PageGroup> groups = new java.util.LinkedHashMap<>();
    groups.put("", new PageGroup()); // the ungrouped rows (hold key) stay at the top, under SCALE
    // the box look every HUD module shares (background, border, text colour...) is one closed LOOK dropdown at the end
    // (2026-12-09): Settings > HUD look sets it for every box at once, so most players never open it per box
    PageGroup look = new PageGroup();
    for (Setting<?> s : module.basicSettings()) {
      if (module.isCommon(s) && !s.group().isEmpty()) look.more.add(s);
      else pageGroup(groups, s.group()).basic.add(s);
    }
    for (Setting<?> s : module.advancedSettings()) {
      if (module.isCommon(s) && !s.group().isEmpty()) look.more.add(s);
      else pageGroup(groups, s.group()).more.add(s);
    }
    if (!look.more.isEmpty()) {
      PageGroup own = groups.get(LOOK);
      if (own == null) groups.put(LOOK, look);
      else own.more.addAll(look.more);
    }
    if (hud) groups.get("").anchor = true;
    for (java.util.Map.Entry<String, PageGroup> entry : groups.entrySet()) {
      String name = entry.getKey();
      PageGroup g = entry.getValue();
      int folded = g.more.size() + (g.anchor ? 1 : 0);
      if (g.basic.isEmpty() && folded == 0) continue;
      boolean open = openGroups.contains(name);
      Line head = null;
      if (!name.isEmpty() && g.basic.isEmpty() && !g.anchor) {
        // every row of this group is folded: one dropdown line, opened by clicking it
        head = new Line(L_HEAD, y, DROP_H, null, name);
        head.dropdown = true;
        head.open = open;
        head.folded = g.more.size();
        StringBuilder held = new StringBuilder();
        for (Setting<?> s : g.more) held.append(held.length() == 0 ? "" : ", ").append(s.name());
        head.names = held.toString();
        out.add(head);
        y += DROP_H;
        if (open) {
          for (Setting<?> s : g.more) {
            out.add(new Line(L_ROW, y, rowHeight(s), s, name));
            y += rowHeight(s);
          }
          y += 3;
        }
        head.boxBottom = y;
        y += DROP_GAP;
        continue;
      }
      if (!name.isEmpty()) {
        out.add(head = new Line(L_HEAD, y, GROUP_HEAD, null, name));
        y += GROUP_HEAD;
      }
      for (Setting<?> s : g.basic) {
        out.add(new Line(L_ROW, y, rowHeight(s), s, name));
        y += rowHeight(s);
      }
      if (open) {
        if (g.anchor) {
          out.add(new Line(L_ANCHOR, y, 23, null, name));
          y += 23;
        }
        for (Setting<?> s : g.more) {
          out.add(new Line(L_ROW, y, rowHeight(s), s, name));
          y += rowHeight(s);
        }
      }
      if (folded > 0) {
        Line fold = new Line(L_FOLD, y, FOLD_H, null, name);
        fold.folded = folded;
        fold.open = open;
        StringBuilder names = new StringBuilder(g.anchor ? "Anchor" : "");
        for (Setting<?> s : g.more) names.append(names.length() == 0 ? "" : ", ").append(s.name());
        fold.names = names.toString();
        out.add(fold);
        y += FOLD_H;
      }
      if (head != null) {
        head.boxBottom = y + 1;
        y += GROUP_GAP;
      } else y += 4;
    }
    out.add(new Line(L_RESET, y, 24, null, ""));
    return out;
  }

  private static PageGroup pageGroup(java.util.Map<String, PageGroup> groups, String name) {
    PageGroup g = groups.get(name);
    if (g == null) groups.put(name, g = new PageGroup());
    return g;
  }

  /** "BOTTOM_CENTER" as "Bottom centre". */
  private static String anchorName(Anchor anchor) {
    String s = anchor.name().toLowerCase(Locale.ROOT).replace('_', ' ').replace("center", "centre");
    return Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }

  private float drawNativeSettings(AbstractHudModule module, int mx, int my, float y) {
    int x = layout.panelX + 42, w = layout.panelWidth - 54;
    List<Line> lines = pageLines(module, y);
    // group boxes and headings first, so the rows draw over them
    for (Line line : lines) {
      if (line.kind != L_HEAD) continue;
      if (line.dropdown) {
        drawDropdownHead(line, x, w, mx, my);
        continue;
      }
      Draw.rounded(x - 6, line.y + GROUP_HEAD - 3, x + w + 6, line.boxBottom, 4, 0xFF130F19);
      Fonts.screenBold().drawString(line.group.toUpperCase(Locale.ROOT), x, line.y + 3, 0xFFB57BFF);
    }
    for (Line line : lines) {
      switch (line.kind) {
        case L_ENABLED:
          drawToggleRow("ENABLED", module.userEnabled(), x, line.y, w, mx, my);
          break;
        case L_SCALE:
          hint("Tip: you can also drag a box corner in the HUD editor", mx, my, x, line.y, w, 21);
          drawSliderRow("SCALE", module.scale(), AbstractHudModule.MIN_SCALE, AbstractHudModule.MAX_SCALE, x, line.y, w, mx, my);
          break;
        case L_ROW:
          drawRow(line.setting, x, line.y, w, mx, my);
          break;
        case L_ANCHOR:
          hint("The screen corner it keeps its place from when the window resizes", mx, my, x, line.y, w, 21);
          drawChoiceRow("Anchor", anchorName(module.anchor()), x, line.y, w, mx, my);
          break;
        case L_FOLD:
          drawFold(line, x, w, mx, my);
          break;
        case L_RESET:
          boolean sure = isArmed("module:" + module.name());
          hint(sure ? "It cannot be undone" : "Position, size and every setting back to default (asks first)", mx, my, x, line.y, w, 19);
          if (sure) dangerButton("SURE? CLICK AGAIN TO RESET", x, line.y, w, 19, Draw.inside(mx, my, x, line.y, w, 19));
          else UiWidgets.cbButton("RESET MODULE", x, line.y, w, 19, Draw.inside(mx, my, x, line.y, w, 19), false);
          break;
        default:
          break;
      }
    }
    Line last = lines.get(lines.size() - 1);
    return last.y + last.h;
  }

  /** A dropdown group's heading line: its box (down to its last row while open), the name, "+"/"-", and what it holds while closed. */
  private void drawDropdownHead(Line line, int x, int w, int mx, int my) {
    boolean hover = Draw.inside(mx, my, x - 6, line.y, w + 12, DROP_H);
    Draw.rounded(x - 6, line.y, x + w + 6, line.boxBottom, 4, 0xFF130F19);
    if (hover) Draw.rounded(x - 6, line.y, x + w + 6, line.y + DROP_H, 4, 0x1AFFFFFF);
    String title = line.group.toUpperCase(Locale.ROOT);
    Fonts.screenBold().drawString(title, x, line.y + 6, hover ? 0xFFFFFFFF : 0xFFB57BFF);
    String sign = line.open ? "-" : "+";
    int signW = Fonts.screenBold().getStringWidth(sign);
    Fonts.screenBold().drawString(sign, x + w - signW, line.y + 6, hover ? 0xFFFFFFFF : 0xFFB57BFF);
    if (!line.open) {
      int tw = Fonts.screenBold().getStringWidth(title) + 8;
      Fonts.screen().drawString(ellipsize(line.names, Math.max(0, w - tw - signW - 10)), x + tw, line.y + 6, MUTED);
    }
  }

  /** A group's fold: "+ 3 MORE" and the names it hides, or "- LESS" while they are shown. */
  private void drawFold(Line line, int x, int w, int mx, int my) {
    boolean hover = Draw.inside(mx, my, x - 4, line.y, w + 8, line.h);
    if (hover) Draw.rounded(x - 3, line.y + 1, x + w + 3, line.y + line.h - 1, 2, 0x26FFFFFF);
    String label = line.open ? "- LESS" : "+ " + line.folded + " MORE";
    Fonts.screenBold().drawString(label, x + 2, line.y + 4, hover ? 0xFFFFFFFF : 0xFFB57BFF);
    if (!line.open) {
      int lw = Fonts.screenBold().getStringWidth(label) + 8;
      Fonts.screen().drawString(ellipsize(line.names, w - lw - 4), x + 2 + lw, line.y + 4, MUTED);
    }
  }

  private static final int GROUP_HEAD = 17, GROUP_GAP = 7;

  /** A row widget (the crosshair canvas) that got the last click, until the button goes up. */
  private Setting.Widget widgetDrag;

  private static int rowHeight(Setting<?> setting) {
    if (setting.widget() != null) return setting.widget().height();
    return setting instanceof Setting.Slider ? 22 : 23;
  }

  /** Extra space above row {@code i}: the heading of the group it starts. */
  private static int groupBefore(List<Setting<?>> list, int i) {
    String g = list.get(i).group();
    return !g.isEmpty() && (i == 0 || !list.get(i - 1).group().equals(g)) ? GROUP_HEAD : 0;
  }

  /** Extra space below row {@code i}: the gap after the last row of a group. */
  private static int groupAfter(List<Setting<?>> list, int i) {
    String g = list.get(i).group();
    return !g.isEmpty() && (i == list.size() - 1 || !list.get(i + 1).group().equals(g)) ? GROUP_GAP : 0;
  }

  private static float rowsHeight(List<Setting<?>> list) {
    float h = 0;
    for (int i = 0; i < list.size(); i++) h += groupBefore(list, i) + rowHeight(list.get(i)) + groupAfter(list, i);
    return h;
  }

  private String hintText;
  /** Hover delay (2026-12-03, UI review: hints popped up on every row the mouse crossed): a hint shows after the mouse
   *  has rested on the same row for HINT_DELAY_MS, like Video Settings. */
  private static final long HINT_DELAY_MS = 450;
  private String hintShown;
  private float hintRowY;
  private long hintSince;

  /** Remembers a hover hint for this frame when the mouse is on the row (drawn last, on top). */
  private void hint(String tip, int mx, int my, int x, float y, int w, float h) {
    if (tip == null || tip.isEmpty() || picker != null || editField != null) return;
    if (my < layout.panelY + 22 || my > layout.panelY + layout.panelHeight - 2) return;
    if (Draw.inside(mx, my, x - 4, y, w + 8, h)) {
      hintText = tip;
      hintRowY = y;
    }
  }

  private float drawSettingRows(List<Setting<?>> list, int x, float y, int w, int mx, int my) {
    for (int i = 0; i < list.size(); i++) {
      Setting<?> setting = list.get(i);
      if (groupBefore(list, i) > 0) {
        int j = i;
        float run = 0;
        while (j < list.size() && list.get(j).group().equals(setting.group())) run += rowHeight(list.get(j++));
        Draw.rounded(x - 6, y + GROUP_HEAD - 3, x + w + 6, y + GROUP_HEAD + run + 1, 4, 0xFF130F19);
        Fonts.screenBold().drawString(setting.group().toUpperCase(Locale.ROOT), x, y + 3, 0xFFB57BFF);
        y += GROUP_HEAD;
      }
      drawRow(setting, x, y, w, mx, my);
      y += rowHeight(setting) + groupAfter(list, i);
    }
    return y;
  }

  /** One setting row at {@code y} (its control, reset button, highlight and hint). */
  private void drawRow(Setting<?> setting, int x, float y, int w, int mx, int my) {
    cutLabel = null;
    if (setting.widget() != null) { // a row with its own drawing (the crosshair canvas)
      setting.widget().draw(x, Math.round(y), w, mx, my);
      return;
    }
    drawHighlight(setting.name(), setting.group(), x, y, w, rowHeight(setting));
    if (setting instanceof Setting.Toggle)
      drawToggleRow(setting.name(), ((Setting.Toggle) setting).get(), x, y, w, mx, my);
    else if (setting instanceof Setting.Slider) {
      Setting.Slider sl = (Setting.Slider) setting;
      drawSliderRow(sl.name(), sl.get(), sl.min(), sl.max(), x, y, w, mx, my);
    } else if (setting instanceof Setting.Color)
      drawColorRow(setting.name(), ((Setting.Color) setting).get(), x, y, w, mx, my);
    else if (setting instanceof Setting.Choice)
      drawChoiceRow(setting.name(), ((Setting.Choice) setting).get(), x, y, w, mx, my);
    else if (setting instanceof Setting.Text)
      drawTextRow(setting.name(), ((Setting.Text) setting).get(), x, y, w, mx, my);
    else if (setting instanceof Setting.Key)
      drawKeyRow(setting.name(), editing == setting, keyName(((Setting.Key) setting).code()), x, y, w, mx, my);
    boolean onReset = changed(setting) && drawReset(resetX(setting, x, w), y, mx, my);
    hint(onReset ? "Reset to default" : withCut(setting instanceof Setting.Key && editing == setting ? LISTEN_HINT : setting.tooltip()),
        mx, my, x, y, w, rowHeight(setting));
  }

  private static final String LISTEN_HINT = "Press the key to use. Escape cancels, Backspace or Delete clears it";

  /** The row's hint, led by its whole label when the label was cut short. */
  private String withCut(String tip) {
    if (cutLabel == null) return tip;
    return tip == null || tip.isEmpty() ? cutLabel : cutLabel + ": " + tip;
  }

  // ---- row geometry: the control sits at the right, the reset button just left of it, the label takes the rest ----

  private static final int TOGGLE_W = 30, FIELD_W = 110, COLOR_W = 92, RESET_GAP = 13;

  /** Left edge of a slider (relative to the row's x): wider rows give the label more room. */
  private static int sliderOff(int w) {
    return Math.max(124, Math.min(w - 150, 160));
  }

  private static float resetX(Setting<?> setting, int x, int w) {
    if (setting instanceof Setting.Toggle) return x + w - TOGGLE_W - RESET_GAP;
    if (setting instanceof Setting.Slider) return x + sliderOff(w) - RESET_GAP;
    if (setting instanceof Setting.Color) return x + w - COLOR_W - RESET_GAP;
    return x + w - FIELD_W - RESET_GAP;
  }

  private static float resetX(ConfigSnapshot.Row row, int x, int w) {
    switch (row.kind) {
      case TOGGLE:
        return x + w - TOGGLE_W - RESET_GAP;
      case SLIDER:
      case NUMBER:
        return x + sliderOff(w) - RESET_GAP;
      case COLOR:
        return x + w - COLOR_W - RESET_GAP;
      default:
        return x + w - FIELD_W - RESET_GAP;
    }
  }

  /** Draws a row's label in at most {@code max} pixels; a cut label is remembered for the hover hint. */
  private void drawLabel(String label, int x, float y, int max, int mx, int my) {
    String shown = ellipsize(label, max);
    Fonts.screen().drawString(shown, x + 2, y + 5, 0xFFDCE1E9);
    if (!shown.equals(label) && Draw.inside(mx, my, x, y, max + 4, 19)) cutLabel = label;
  }

  private static final int ROW_LIMIT = 7;

  private static boolean changed(Setting<?> setting) {
    return !java.util.Objects.equals(setting.get(), setting.defaultValue());
  }

  private static boolean changed(ConfigSnapshot.Row row) {
    if (row.defaultValue == null) return false;
    Object now = row.get();
    return !java.util.Objects.equals(now, row.defaultValue)
        && !(now instanceof Number
            && row.defaultValue instanceof Number
            && ((Number) now).doubleValue() == ((Number) row.defaultValue).doubleValue());
  }

  /** Rows that work in this menu (not hidden, not unsupported), without the part folded behind "show more". */
  private List<ConfigSnapshot.Row> rowsOf(ConfigSnapshot.Section section) {
    List<ConfigSnapshot.Row> all = supportedRows(section);
    if (all.size() <= ROW_LIMIT + 1 || openSections.contains(section.name + "#more")) return all;
    return all.subList(0, ROW_LIMIT);
  }

  private static List<ConfigSnapshot.Row> supportedRows(ConfigSnapshot.Section section) {
    List<ConfigSnapshot.Row> out = new ArrayList<>();
    for (ConfigSnapshot.Row row : section.rows)
      if (row.display() != ConfigSnapshot.Display.HIDDEN && row.kind != ConfigSnapshot.Kind.UNSUPPORTED) out.add(row);
    return out;
  }

  private int foldedRows(ConfigSnapshot.Section section) {
    return supportedRows(section).size() - rowsOf(section).size();
  }

  private float drawBridgeSettings(ConfigSnapshot.Mod mod, int mx, int my, float y) {
    int x = layout.panelX + 42, w = layout.panelWidth - 54;
    for (ConfigSnapshot.Section section : mod.sections) {
      boolean open = openSections.contains(section.name);
      boolean hover = Draw.inside(mx, my, x, y, w, 15);
      Fonts.screenBold()
          .drawString(
              (open ? "- " : "+ ") + section.name.toUpperCase(Locale.ROOT) + "  (" + supportedRows(section).size() + ")",
              x,
              y + 3,
              hover ? 0xFFDCE1E9 : MUTED);
      y += 16;
      if (!open) continue;
      for (ConfigSnapshot.Row row : rowsOf(section)) {
        Object value = row.get();
        float rowY = y;
        cutLabel = null;
        drawHighlight(row.label, section.name, x, rowY, w, bridgeRowHeight(row));
        boolean listening = row.kind == ConfigSnapshot.Kind.KEYBIND && editing == row && editField == null;
        switch (row.kind) {
          case TOGGLE:
            y = drawToggleRow(row.label, Boolean.TRUE.equals(value), x, y, w, mx, my);
            break;
          case SLIDER:
          case NUMBER:
            y = drawSliderRow(row.label, number(value), row.min, row.max, x, y, w, mx, my);
            break;
          case COLOR:
            y = drawColorRow(row.label, color(value), x, y, w, mx, my);
            break;
          case DROPDOWN:
            y = drawChoiceRow(row.label, valueText(value), x, y, w, mx, my);
            break;
          case KEYBIND:
            y = drawKeyRow(row.label, listening, keyName(value), x, y, w, mx, my);
            break;
          case TEXT:
            y = drawTextRow(row.label, valueText(value), x, y, w, mx, my);
            break;
          case BUTTON:
            UiWidgets.cbButton(row.label, x, y, w, 18, Draw.inside(mx, my, x, y, w, 18), false);
            y += 22;
            break;
          case INFO:
            Fonts.screen()
                .drawString(ellipsize(row.label + ": " + valueText(value), w), x, y + 4, MUTED);
            y += 18;
            break;
          case UNSUPPORTED:
            break;
        }
        boolean onReset = row.kind != ConfigSnapshot.Kind.INFO
            && row.kind != ConfigSnapshot.Kind.BUTTON
            && changed(row) && drawReset(resetX(row, x, w), rowY, mx, my);
        hint(onReset ? "Reset to default" : withCut(listening ? LISTEN_HINT : row.tooltip), mx, my, x, rowY, w, y - rowY);
      }
      int folded = foldedRows(section);
      if (folded > 0) {
        UiWidgets.cbButton(
            "SHOW " + folded + " MORE", x, y, w, 19, Draw.inside(mx, my, x, y, w, 19), false);
        y += 24;
      } else if (open && supportedRows(section).size() > ROW_LIMIT + 1) {
        UiWidgets.cbButton("SHOW LESS", x, y, w, 19, Draw.inside(mx, my, x, y, w, 19), false);
        y += 24;
      }
    }
    return y;
  }

  private static int bridgeRowHeight(ConfigSnapshot.Row row) {
    switch (row.kind) {
      case SLIDER:
      case NUMBER:
        return 22;
      case BUTTON:
        return 22;
      case INFO:
        return 18;
      default:
        return 23;
    }
  }

  /**
   * The per-setting reset button: a small circular arrow (drawn, the pixel font has no such glyph) with a hover plate.
   * Returns true while the mouse is on it.
   */
  private boolean drawReset(float x, float y, int mx, int my) {
    boolean hover = Draw.inside(mx, my, x - 1, y + 3, 12, 13);
    if (hover) Draw.rounded(x - 1, y + 3, x + 11, y + 16, 2, 0x40FFFFFF);
    int c = hover ? 0xFFFFFFFF : 0xFFB57BFF;
    float cx = x + 5, cy = y + 9.5f, r = 3.5f;
    // a ring from the top round to just short of where it started, open at the top right
    for (int deg = 60; deg <= 350; deg += 10) {
      double a = Math.toRadians(deg);
      float px = cx + (float) (Math.sin(a) * r), py = cy - (float) (Math.cos(a) * r);
      Draw.rect(px - .5f, py - .5f, px + .5f, py + .5f, c);
    }
    // a small filled arrow head at the open end, pointing on round the circle (right, at the top)
    float hx = cx, hy = cy - r;
    Draw.rect(hx - 1, hy - 2, hx, hy + 2, c);
    Draw.rect(hx, hy - 1.5f, hx + 1, hy + 1.5f, c);
    Draw.rect(hx + 1, hy - .5f, hx + 2, hy + .5f, c);
    return hover;
  }

  private float drawToggleRow(String label, boolean on, int x, float y, int w, int mx, int my) {
    drawLabel(label, x, y, w - TOGGLE_W - RESET_GAP - 6, mx, my);
    // the switch is drawn small at the right edge; the whole row toggles it (rowClick / bridgeSettingsClick), so it lights on row hover
    UiWidgets.toggleSwitch(x + w - TOGGLE_W, y + 3, TOGGLE_W - 4, 14, on, Draw.inside(mx, my, x, y, w, 21));
    return y + 23;
  }

  private float drawSliderRow(
      String label, double value, double min, double max, int x, float y, int w, int mx, int my) {
    String text = format(value);
    int off = sliderOff(w), tw = Fonts.screen().getStringWidth(text);
    drawLabel(label, x, y, off - RESET_GAP - 6 - tw - 6, mx, my);
    Fonts.screen().drawString(text, x + off - RESET_GAP - 4 - tw, y + 5, MUTED);
    float sx = x + off, sw = w - off - 4, p = max == min ? 0 : (float) ((value - min) / (max - min));
    UiWidgets.slider(sx, y + 8, sw, p, Draw.inside(mx, my, sx, y, sw, 16));
    return y + 22;
  }

  private float drawColorRow(String label, int color, int x, float y, int w, int mx, int my) {
    drawLabel(label, x, y, w - COLOR_W - RESET_GAP - 6, mx, my);
    Draw.rounded(x + w - 92, y + 2, x + w - 60, y + 18, 3, color);
    UiWidgets.field(String.format("#%08X", color), x + w - 56, y, 54, 19, false);
    return y + 23;
  }

  private float drawChoiceRow(String label, String value, int x, float y, int w, int mx, int my) {
    drawLabel(label, x, y, w - FIELD_W - RESET_GAP - 6, mx, my);
    UiWidgets.choice(
        ellipsize(value, 80),
        x + w - 110,
        y,
        106,
        19,
        Draw.inside(mx, my, x + w - 110, y, 106, 19));
    return y + 23;
  }

  /** A keybind: a key cap with the key's name (not a choice picker); while it waits for a key it says so. */
  private float drawKeyRow(String label, boolean listening, String key, int x, float y, int w, int mx, int my) {
    drawLabel(label, x, y, w - FIELD_W - RESET_GAP - 6, mx, my);
    String text = listening ? "PRESS A KEY..." : key == null || key.isEmpty() ? "NONE" : key.toUpperCase(Locale.ROOT);
    int capW = Math.min(106, Math.max(34, Fonts.screenBold().getStringWidth(text) + 16));
    float kx = x + w - 4 - capW;
    boolean hover = Draw.inside(mx, my, kx, y, capW, 19);
    // the cap: a darker base showing under the face, like a real key
    Draw.rounded(kx, y + 1, kx + capW, y + 19, 3, listening ? 0xFF4A2475 : 0xFF0D0A11);
    Draw.rounded(kx, y, kx + capW, y + 16, 3, listening ? 0xFF8942DA : hover ? 0xFF3A3244 : 0xFF2A2431);
    UiWidgets.outline(kx, y, kx + capW, y + 16, listening ? 0xC0D9C2FF : hover ? 0x80FFFFFF : 0x40FFFFFF);
    boolean none = !listening && "NONE".equals(text);
    Fonts.screenBold().drawCentered(text, kx + capW / 2f, y + 4, none ? MUTED : 0xFFFFFFFF);
    return y + 23;
  }

  private float drawTextRow(String label, String value, int x, float y, int w, int mx, int my) {
    drawLabel(label, x, y, w - FIELD_W - RESET_GAP - 6, mx, my);
    UiWidgets.field(ellipsize(value, 92), x + w - 110, y, 106, 19, false);
    return y + 23;
  }

  // ---- style presets (top of the STYLE tab) ----

  private static final int PRESET_ROW = 23;

  /** Height of the presets box: heading, one row per preset, the save button, the gap below. */
  private int presetsHeight() {
    return GROUP_HEAD + presetNames.size() * PRESET_ROW + 24 + GROUP_GAP;
  }

  /** The presets box, drawn like a settings group; returns the y below it. */
  private float drawPresets(int x, float y, int w, int mx, int my) {
    float inner = presetNames.size() * PRESET_ROW + 22;
    Draw.rounded(x - 6, y + GROUP_HEAD - 3, x + w + 6, y + GROUP_HEAD + inner + 1, 4, 0xFF130F19);
    Fonts.screenBold().drawString("PRESETS", x, y + 3, 0xFFB57BFF);
    y += GROUP_HEAD;
    String active = dev.cbui.config.StylePresets.active();
    for (int i = 0; i < presetNames.size(); i++) {
      String name = presetNames.get(i);
      boolean on = name.equals(active), hover = Draw.inside(mx, my, x - 2, y, w + 4, 20);
      Draw.rounded(x - 2, y, x + w + 2, y + 20, 2, on ? 0xFF49286E : hover ? 0xFF221D28 : 0xCC1A151F);
      Fonts.screen().drawString(ellipsize(name, w - 130), x + 4, y + 6, 0xFFFFFFFF);
      if (on) Fonts.screenBold().drawString("ACTIVE", x + w - 106, y + 6, 0xFFD9C2FF);
      if (isArmed("preset:" + name)) {
        dangerButton("SURE?", x + w - 60, y + 2, 62, 16, Draw.inside(mx, my, x + w - 60, y, 62, 20));
      } else {
        Fonts.screen().drawString("RENAME", x + w - 56, y + 6, Draw.inside(mx, my, x + w - 60, y, 40, 20) ? 0xFFFFFFFF : MUTED);
        Fonts.screenBold().drawString("X", x + w - 10, y + 6, Draw.inside(mx, my, x + w - 16, y, 18, 20) ? 0xFFFF6F8A : 0xFFA271DA);
        hint("Delete this preset (asks first)", mx, my, x + w - 12, y, 14, 20);
      }
      hint("Use this look on every HUD module", mx, my, x, y, w - 64, 20);
      y += PRESET_ROW;
    }
    UiWidgets.cbButton("SAVE CURRENT LOOK AS PRESET", x, y, w, 19, Draw.inside(mx, my, x, y, w, 19), false);
    return y + 24 + GROUP_GAP;
  }

  /** A click in the presets box; true when it was used. Same layout as {@link #drawPresets}. */
  private boolean presetsClick(int mx, int my, int x, float y, int w) {
    y += GROUP_HEAD;
    for (int i = 0; i < presetNames.size(); i++) {
      String name = presetNames.get(i);
      boolean sure = isArmed("preset:" + name);
      if (sure ? Draw.inside(mx, my, x + w - 60, y, 62, 20) : Draw.inside(mx, my, x + w - 16, y, 18, 20)) {
        if (confirm("preset:" + name)) deletePreset(name);
        return true;
      }
      if (Draw.inside(mx, my, x + w - 60, y, 40, 20)) {
        beginPresetEdit(name, true);
        return true;
      }
      if (Draw.inside(mx, my, x - 2, y, w + 4, 20)) {
        applyPreset(name);
        return true;
      }
      y += PRESET_ROW;
    }
    if (Draw.inside(mx, my, x, y, w, 19)) {
      beginPresetEdit(null, false);
      return true;
    }
    return false;
  }

  private void beginPresetEdit(String name, boolean rename) {
    beginProfileEdit(name, rename);
    presetModal = true;
  }

  private void commitPresetEdit() {
    String name = profileField.getText().trim();
    try {
      ProfileFiles.ensureName(name, "Preset");
      if (renameProfile) dev.cbui.config.StylePresets.rename((String) editing, name);
      else dev.cbui.config.StylePresets.create(name, Cbui.hud().modules());
      profileField = null;
      presetModal = false;
      editing = null;
      globalSettings = buildGlobalSettings();
    } catch (Exception error) {
      profileError = error.getMessage() == null ? "Could not save preset" : error.getMessage();
    }
  }

  private void applyPreset(String name) {
    try {
      dev.cbui.config.StylePresets.apply(name, Cbui.hud().modules());
      saveCurrent();
    } catch (Exception error) {
      Cbui.reportOnce("style preset apply", error);
    }
    globalSettings = buildGlobalSettings();
  }

  private void deletePreset(String name) {
    try {
      dev.cbui.config.StylePresets.delete(name);
    } catch (Exception error) {
      Cbui.reportOnce("style preset delete", error);
    }
    globalSettings = buildGlobalSettings();
  }

  private void drawProfiles(int mx, int my) {
    // profiles are files: one dropped into the folder (a shared one) shows up within a moment
    long now = System.currentTimeMillis();
    if (profiles != null && now - lastProfileScan > 1500L) {
      lastProfileScan = now;
      if (profiles.fixNames() > 0) lunarStatus = "A SHARED PROFILE WAS RENAMED TO FIT";
      profileNames = profiles.list();
    }
    int right = layout.panelX + layout.panelWidth;
    if (layout.panelWidth >= 270) Fonts.screenBold().drawString("LOCAL PROFILES", layout.panelX + 10, layout.panelY + 11, 0xFFFFFFFF);
    boolean onNew = Draw.inside(mx, my, right - 57, layout.panelY + 6, 48, 19);
    boolean onImport = Draw.inside(mx, my, right - 109, layout.panelY + 6, 48, 19);
    boolean onFolder = Draw.inside(mx, my, right - 161, layout.panelY + 6, 48, 19);
    UiWidgets.cbButton("+ NEW", right - 57, layout.panelY + 6, 48, 19, onNew, false);
    UiWidgets.cbButton("IMPORT", right - 109, layout.panelY + 6, 48, 19, onImport, false);
    UiWidgets.cbButton("FOLDER", right - 161, layout.panelY + 6, 48, 19, onFolder, false);
    if (onImport) hintText = "Opens the profiles folder: drop a shared profile file in and it shows up here";
    if (onFolder) hintText = "Opens the folder your profiles are saved in";
    // the list (profiles, then the Lunar ones) scrolls under the heading, like the settings list
    int wheel = takeWheel();
    if (wheel != 0 && profileField == null) profileTarget -= wheel / 6f;
    int top = profilesTop(), viewport = profilesBottom() - top;
    int content = profilesContent();
    int max = Math.max(0, content - viewport);
    profileTarget = clamp(profileTarget, 0, max);
    profileScroll += (profileTarget - profileScroll) * .32f;
    boolean inList = my >= top && my < top + viewport;
    int hmx = inList ? mx : -1, hmy = inList ? my : -1;
    UiWidgets.beginClipPx(layout.panelX + 2, top, layout.panelWidth - 4, viewport);
    int y = top + 4 - (int) profileScroll;
    drawProfileRow("Default", y, hmx, hmy, false);
    y += 25;
    for (String name : profileNames) {
      drawProfileRow(name, y, hmx, hmy, true);
      y += 25;
    }
    if (profileNames.isEmpty() && lunarProfiles.isEmpty())
      Fonts.screen().drawCentered("CREATE A LOCAL PROFILE TO SAVE THIS LAYOUT", width / 2f, y + 8, MUTED);
    // Lunar Client profiles on this PC: a click copies one into a new local profile
    if (!lunarProfiles.isEmpty()) {
      y += 4;
      Fonts.screenBold().drawString("COPY FROM ANOTHER CLIENT", layout.panelX + 10, y, MUTED);
      y += 13;
      for (String[] lunar : lunarProfiles) {
        boolean hover = Draw.inside(hmx, hmy, layout.panelX + 6, y, layout.panelWidth - 12, 21);
        Draw.rounded(layout.panelX + 6, y, layout.panelX + layout.panelWidth - 6, y + 21, 2, hover ? 0xFF221D28 : 0xCC1A151F);
        Fonts.screen().drawString(ellipsize(lunar[2] + ": " + lunar[1], layout.panelWidth - 100), layout.panelX + 13, y + 7, 0xFFFFFFFF);
        Fonts.screenBold().drawString("COPY", layout.panelX + layout.panelWidth - 40, y + 7, hover ? RED : MUTED);
        if (hover) hintText = "Copy this " + lunar[2] + " profile into a new luka profile";
        y += 25;
      }
    }
    UiWidgets.endClip();
    drawScrollbar(max, profileScroll, top, viewport);
    if (bar.held()) profileScroll = profileTarget = barAt;
    if (!lunarStatus.isEmpty())
      Fonts.screen().drawString(ellipsize(lunarStatus, layout.panelWidth - 20), layout.panelX + 10,
          layout.panelY + layout.panelHeight - 14, 0xFFD9C2FF);
  }

  /** The profiles list area: below the heading, above the Lunar status line. */
  private int profilesTop() {
    return layout.panelY + 30;
  }

  private int profilesBottom() {
    return layout.panelY + layout.panelHeight - (lunarStatus.isEmpty() ? 4 : 18);
  }

  private int profilesContent() {
    int h = 4 + 25 * (1 + profileNames.size());
    if (profileNames.isEmpty() && lunarProfiles.isEmpty()) h += 20;
    if (!lunarProfiles.isEmpty()) h += 17 + 25 * lunarProfiles.size();
    return h;
  }

  private void drawProfileRow(String name, int y, int mx, int my, boolean editable) {
    boolean active = name.equals(activeProfile),
        hover = Draw.inside(mx, my, layout.panelX + 6, y, layout.panelWidth - 12, 21);
    Draw.rounded(
        layout.panelX + 6,
        y,
        layout.panelX + layout.panelWidth - 6,
        y + 21,
        2,
        active ? 0xFF49286E : hover ? 0xFF221D28 : 0xCC1A151F);
    Fonts.screen()
        .drawString(
            ellipsize(name, Math.max(40, layout.panelWidth - (editable ? 190 : 100))), layout.panelX + 13, y + 7, 0xFFFFFFFF);
    if (active && (!editable || layout.panelWidth >= 300))
      Fonts.screenBold().drawString("ACTIVE", layout.panelX + layout.panelWidth - (editable ? 160 : 100), y + 7, RED);
    if (editable) {
      int right = layout.panelX + layout.panelWidth;
      if (isArmed("profile:" + name)) {
        dangerButton("SURE?", right - 72, y + 2, 64, 17, Draw.inside(mx, my, right - 72, y, 66, 21));
        if (Draw.inside(mx, my, right - 72, y, 66, 21)) hintText = "Click again to delete this profile. It cannot be undone";
      } else {
        boolean onShare = Draw.inside(mx, my, right - 114, y, 40, 21);
        Fonts.screen().drawString("SHARE", right - 110, y + 7, onShare ? 0xFFFFFFFF : MUTED);
        if (onShare) hintText = "Shows this profile's file so you can send it to someone";
        Fonts.screen().drawString("RENAME", right - 66, y + 7, Draw.inside(mx, my, right - 72, y, 47, 21) ? 0xFFFFFFFF : MUTED);
        boolean onX = Draw.inside(mx, my, right - 24, y, 18, 21);
        Fonts.screenBold().drawString("X", right - 18, y + 7, onX ? 0xFFFF6F8A : 0xFFA271DA);
        if (onX) hintText = "Delete this profile (asks first)";
      }
    }
  }

  private void drawProfileModal() {
    drawRect(0, 0, width, height, 0xA0000000);
    int x = width / 2 - 78, y = height / 2 - 24;
    Draw.rounded(x, y, x + 156, y + 55, 4, 0xFF201B27);
    Fonts.screenBold()
        .drawString(presetModal ? (renameProfile ? "RENAME PRESET" : "SAVE STYLE PRESET") : renameProfile ? "RENAME PROFILE" : "CREATE PROFILE", x + 8, y + 8, 0xFFFFFFFF);
    profileField.drawTextBox();
    if (!profileError.isEmpty())
      Fonts.screen().drawString(ellipsize(profileError, 145), x + 7, y + 42, 0xFFAB71EE);
  }

  /**
   * The HUD layout editor. It edits every HUD box in one place; each box is drawn here with its
   * sample content. Drag to move, scroll to scale, right click to switch on/off.
   */
  private void drawHudEditor(int mx, int my, float partial) {
    boolean peek = Mouse.isButtonDown(1); // hold right click to see the real HUD without guides or buttons
    drawGradientRect(0, 0, width, height, peek ? 0x18000000 : 0x38000000, peek ? 0x28000000 : 0x58000000);
    int thirdW = width / 3, thirdH = height / 3;
    if (!peek && (!home || dragging != null)) { // the thirds: help while a box moves, noise on the menu key's screen
      Draw.rect(thirdW, 0, thirdW + 1, height, 0x22FFFFFF);
      Draw.rect(thirdW * 2, 0, thirdW * 2 + 1, height, 0x22FFFFFF);
      Draw.rect(0, thirdH, width, thirdH + 1, 0x22FFFFFF);
      Draw.rect(0, thirdH * 2, width, thirdH * 2 + 1, 0x22FFFFFF);
    }
    List<HudElement> elements = Cbui.hud().editorElements();
    HudElement hover = dragging != null ? dragging : overHudControls(mx, my) ? null : hoveredElement(elements, mx, my);
    int wheel = takeWheel();
    if (wheel != 0 && hover != null && dragging == null) {
      history.push(Cbui.hud().modules());
      hover.scale(hover.scale() + (wheel > 0 ? .05f : -.05f));
      hover.dragEnd();
      saveCurrent();
    }
    ScaledResolution resolution = new ScaledResolution(mc);
    GlStateManager.pushMatrix();
    GlStateManager.scale(sf, sf, 1f);
    for (HudElement e : elements) {
      AbstractHudModule m = e.module();
      if (m == null || e.width() <= 0) continue;
      try {
        dev.cbui.font.LukaFontRenderer.menuText = false; // HUD boxes keep their in-game spot
        try { m.render(resolution, partial, true); } finally { dev.cbui.font.LukaFontRenderer.menuText = true; }
      } catch (Throwable error) {
        Cbui.reportOnce("HUD editor preview: " + m.name(), error);
      }
    }
    GlStateManager.popMatrix();
    if (peek) return;
    if (dragging != null) drawSnapGuides(dragging, elements);
    GlStateManager.pushMatrix();
    GlStateManager.scale(sf, sf, 1f);
    Onyx.begin(Onyx.SCREEN);
    try {
      drawHudControls(elements, hover, mx, my);
    } finally {
      Onyx.end();
      GlStateManager.popMatrix();
    }
  }

  /** The editor's own controls in units: the boxes' frames, the strip, the button bar, the library and the help card. */
  private void drawHudControls(List<HudElement> elements, HudElement hover, int pmx, int pmy) {
    Onyx.Theme th = Onyx.theme();
    float u = ui(), mx = pmx / u, my = pmy / u, sw = Onyx.width(), sh = Onyx.height();
    int plate = hudPlate(th);
    drawHudBoxes(th, plate, elements, hover, pmx, pmy);
    if (home && (dragging != null || resizing != null)) return; // nothing in the way of a box on the move
    float[] bar = hudBar();
    float bx = bar[0], by = bar[1], barW = hudBarW();
    if (home) {
      if (!libraryOpen) drawHome(th, mx, my);
      Onyx.plate(th, bx - 8, by - 2, barW + 16, HUD_BAR_H + 4, th.rs, false, 0);
    } else {
      Onyx.panel(th, bx - 10, by - 10, barW + 20, HUD_BAR_H + 20, 14);
      Onyx.round(bx - 10, by - 10, barW + 20, HUD_BAR_H + 20, 14, plate);
    }
    boolean sure = isArmed("hudreset"), onHelp = false, onReset = false;
    for (int i = 0; i < hudBarButtons(); i++) {
      float x = bx + HUD_BAR[i][0], w = HUD_BAR[i][1];
      boolean over = Onyx.inside(mx, my, x, by, w, HUD_BAR_H);
      if (i == BAR_RESET) onReset = over;
      if (i == BAR_HELP) onHelp = over;
      String label = i == BAR_UNDO ? "Undo" : i == BAR_RESET ? sure ? "Sure?" : "Reset" : i == BAR_ADD ? libraryOpen ? "Close" : "Add a mod" : i == BAR_HELP ? "?" : "Done";
      if (home) { // quiet: the three buttons above are what this screen is for
        if (over) Onyx.round(x, by + 2, w, HUD_BAR_H - 4, Math.min(th.rs, 4), th.selected);
        Onyx.label(label, x, by, w, HUD_BAR_H, 14, false, over ? th.text : th.muted);
      } else Onyx.button(th, x, by, w, HUD_BAR_H, label, i == BAR_DONE, over);
      if (i == BAR_RESET && sure) Onyx.outline(x, by, w, HUD_BAR_H, th.rs, 1.5f, REMOVE_RED);
      if (i == BAR_ADD && libraryOpen) Onyx.outline(x, by, w, HUD_BAR_H, th.rs, 1.5f, th.text);
    }
    if (libraryOpen) drawLibrary(th, plate, mx, my);
    else if (onReset || sure) {
      String tip = sure ? "Click again to put every box back. Ctrl+Z undoes it." : "Puts every box back to its first place. Ctrl+Z undoes it.";
      float tw = Onyx.width(tip, 13, false) + 24;
      float ty = by + HUD_BAR_H + (home ? 12 : 18);
      Onyx.round(bx + barW / 2f - tw / 2, ty, tw, 28, 9, plate);
      Onyx.centred(tip, bx + barW / 2f, ty + 6.5f, 13, false, th.text);
    }
    // the help card (bottom left) shows by itself until the player has used the editor once; then only while the mouse is
    // on "?"
    if (!home && !dev.cbui.config.GlobalOptions.hudHelpSeen || onHelp) drawHudHelp(th, plate, sh);
  }

  private static int hudPlate(Onyx.Theme th) {
    return th.light ? 0xF0000000 | th.panel & 0xFFFFFF : 0xE60B0B0D;
  }

  /** The frames of the HUD boxes, the button strip of the one under the mouse and its name (inside {@link Onyx#begin()}). */
  private void drawHudBoxes(Onyx.Theme th, int plate, List<HudElement> elements, HudElement hover, int pmx, int pmy) {
    float u = ui(), sw = Onyx.width(), sh = Onyx.height();
    for (HudElement e : elements) {
      if (e.width() <= 0 || e.height() <= 0) continue;
      float x = e.x() * sf / u, y = e.y() * sf / u, w = e.width() * sf / u, h = e.height() * sf / u;
      boolean visible = e.hudVisible(), hot = e == hover, chosen = e == hudSelected && e.module() != null;
      if (!visible) Onyx.round(x, y, w, h, 4, 0xA0080709);
      if (hot && !chosen) Onyx.round(x, y, w, h, 4, 0x1CFFFFFF);
      Onyx.outline(x, y, w, h, 4, chosen ? 2 : 1, chosen ? 0xFFFFFFFF : hot ? 0xD0FFFFFF : e.locked() ? 0x408A93A3 : home ? 0x30FFFFFF : visible ? 0x70FFFFFF : 0x38FFFFFF);
    }
    if (hudSelected != null && hudSelected.module() != null && !hudSelected.locked() && hudSelected.width() > 0 && elements.contains(hudSelected)) {
      float r = handleRadius(hudSelected);
      for (int corner = 0; corner < 4; corner++) {
        float[] at = handleAt(hudSelected, corner);
        Onyx.circle(at[0] / u, at[1] / u, r, 0xFF0B0B0D);
        Onyx.circle(at[0] / u, at[1] / u, r * 0.75f, 0xFFFFFFFF);
      }
    }
    // the strip and the name go over every frame, so a neighbour's line never runs through them
    for (HudElement e : elements) {
      if (e.width() <= 0 || e.height() <= 0) continue;
      String action = e == stripOwner ? drawBoxButtons(th, plate, e, pmx, pmy) : null;
      if (e != hover) continue;
      float x = e.x() * sf / u, y = e.y() * sf / u, h = e.height() * sf / u;
      String tag = e.name(), more = action != null ? action : e.locked() ? "Locked" : e.hudVisible() ? Math.round(e.scale() * 100) + "%" : "Hidden";
      float nameW = Onyx.width(tag, 13, true), tw = nameW + 8 + Onyx.width(more, 13, false) + 20;
      boolean stripAbove = hudButton(e, 0)[1] / u < y;
      float ty = y + h + (stripAbove ? 8 : 36);
      if (ty + 26 > sh) ty = y - (stripAbove ? 58 : 30);
      float tx = Math.max(4, Math.min(sw - tw - 4, x));
      Onyx.round(tx, ty, tw, 24, 8, plate);
      Onyx.text(tag, tx + 10, ty + 4.5f, 13, true, th.text);
      Onyx.text(more, tx + 18 + nameW, ty + 4.5f, 13, false, th.muted);
    }
  }

  private static final String[][] HUD_HELP = {
    {"Drag", "Move a box"}, {"Corners, wheel", "Make it bigger or smaller"}, {"Arrow keys", "Nudge it (Shift: 5 at a time)"},
    {"Ctrl + Z", "Undo"}, {"Delete", "Turn it off"}, {"Hold right click", "See the HUD without all this"},
  };

  private static void drawHudHelp(Onyx.Theme th, int plate, float sh) {
    float keys = 0, rows = 0;
    for (String[] row : HUD_HELP) {
      keys = Math.max(keys, Onyx.width(row[0], 12, true) + 16);
      rows = Math.max(rows, Onyx.width(row[1], 13, false));
    }
    float w = 16 + keys + 12 + rows + 18, h = 46 + HUD_HELP.length * 28 + 6, x = 16, y = sh - 16 - h;
    Onyx.round(x, y, w, h, th.r, plate);
    Onyx.outline(x, y, w, h, th.r, 1, th.line);
    Onyx.text("HUD layout", x + 16, y + 14, 16, true, th.text);
    for (int i = 0; i < HUD_HELP.length; i++) {
      float ry = y + 44 + i * 28;
      Onyx.round(x + 16, ry, Onyx.width(HUD_HELP[i][0], 12, true) + 16, 22, 6, th.selected);
      Onyx.text(HUD_HELP[i][0], x + 24, ry + 4, 12, true, th.text);
      Onyx.text(HUD_HELP[i][1], x + 16 + keys + 12, ry + 3.5f, 13, false, th.muted);
    }
  }

  /** The HUD editor's button bar: {left, width} of Undo, Reset, Add, "?" and Done, in units from the bar's left. */
  private static final int[][] HUD_BAR = {{0, 88}, {96, 88}, {192, 132}, {332, 48}, {388, 96}};
  private static final int BAR_UNDO = 0, BAR_RESET = 1, BAR_ADD = 2, BAR_HELP = 3, BAR_DONE = 4;
  private static final int HUD_BAR_W = 484, HUD_BAR_H = 40;

  /** Top left of the button bar in units: centred, a little under the screen centre (the crosshair), where no box sits. */
  private float[] hudBar() {
    float u = ui();
    if (home) {
      float[] at = homeAt();
      return new float[] {Math.round(at[0] + (HOME_W - hudBarW()) / 2f), at[1] + HOME_BAR_Y};
    }
    return new float[] {Math.round(width / u / 2f - HUD_BAR_W / 2f), Math.round(height / u / 2f + 34)};
  }

  /** The buttons of the bar: without Done where Mods, Cosmetics and Settings are (Escape or the menu key closes there). */
  private int hudBarButtons() {
    return home ? BAR_DONE : HUD_BAR.length;
  }

  private float hudBarW() {
    int[] last = HUD_BAR[hudBarButtons() - 1];
    return last[0] + last[1];
  }

  // ---- the menu key's screen ----

  private static final int HOME_MODS = 0, HOME_COSMETICS = 1, HOME_SETTINGS = 2;
  private static final String[] HOME_NAMES = {"Mods", "Cosmetics", "Settings"};
  private static final int HOME_W = 400, HOME_H = 224, HOME_BAR_Y = 182, HOME_ROW_Y = 74, HOME_ROW_H = 40, HOME_GAP = 8;

  /** Top left of the logo, the buttons and the tools in units: in the middle of the screen. */
  private float[] homeAt() {
    float u = ui();
    return new float[] {Math.round(width / u / 2f - HOME_W / 2f), Math.round(height / u / 2f - HOME_H / 2f)};
  }

  /** {x, y, w, h} of one of the three buttons, null for Cosmetics where there are none. */
  private float[] homeButton(int which) {
    boolean cosmetics = dev.cbui.gui.onyx.OnyxModMenu.cosmeticsShown();
    if (which == HOME_COSMETICS && !cosmetics) return null;
    float[] at = homeAt();
    float x = at[0], y = at[1] + HOME_ROW_Y, half = (HOME_W - HOME_GAP) / 2f, below = y + HOME_ROW_H + HOME_GAP;
    if (which == HOME_COSMETICS) return new float[] {x, below, half, HOME_ROW_H};
    if (which == HOME_SETTINGS) return cosmetics ? new float[] {x + half + HOME_GAP, below, half, HOME_ROW_H} : new float[] {x, below, HOME_W, HOME_ROW_H};
    return new float[] {x, y, HOME_W, HOME_ROW_H};
  }

  /** The button at a unit position, -1 for none (also while the library lies over them). */
  private int homeButtonAt(float mx, float my) {
    for (int i = HOME_MODS; home && !libraryOpen && i <= HOME_SETTINGS; i++) {
      float[] b = homeButton(i);
      if (b != null && Onyx.inside(mx, my, b[0], b[1], b[2], b[3])) return i;
    }
    return -1;
  }

  private static final String[] HOME_GLYPHS = {"list", "sparkle", "gear"};

  private void drawHome(Onyx.Theme th, float mx, float my) {
    float[] at = homeAt();
    float cx = at[0] + HOME_W / 2f, mark = 44, size = 40, name = Onyx.width("luka", size, true), left = cx - (mark + 12 + name) / 2;
    Onyx.image(new net.minecraft.util.ResourceLocation("cbui", "logo_mark.png"), left, at[1], mark, mark, 0, 0, 1, 1);
    Onyx.text("luka", left + mark + 12, at[1] + (mark - size * 1.15f) / 2 - size * 0.09f, size, true, 0xFFFFFFFF);
    int over = homeButtonAt(mx, my);
    for (int i = HOME_MODS; i <= HOME_SETTINGS; i++) {
      float[] b = homeButton(i);
      if (b == null) continue;
      boolean main = i == HOME_MODS;
      Onyx.plate(th, b[0], b[1], b[2], b[3], th.rs, main, i == over ? 1 : 0);
      Onyx.iconLabel(HOME_GLYPHS[i], HOME_NAMES[i], b[0], b[1], b[2], b[3], 15, main ? th.primaryText : th.text);
    }
  }

  /** A click on one of the three buttons; false when it was elsewhere. */
  private boolean homeClick(float mx, float my, int button) {
    int on = homeButtonAt(mx, my);
    if (on < 0) return false;
    if (button != 0) return true;
    saveCurrent();
    mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.create(
        new net.minecraft.util.ResourceLocation("gui.button.press"), 1.0f));
    if (on == HOME_COSMETICS) mc.displayGuiScreen(new dev.cbui.gui.CosmeticsScreen(this));
    else mc.displayGuiScreen(dev.cbui.gui.onyx.OnyxModMenu.fromHome(this, on == HOME_SETTINGS));
    return true;
  }

  /** The bar's button at a unit position, -1 for its plate, -2 outside. */
  private int hudBarAt(float mx, float my) {
    float[] bar = hudBar();
    for (int i = 0; i < hudBarButtons(); i++) if (Onyx.inside(mx, my, bar[0] + HUD_BAR[i][0], bar[1], HUD_BAR[i][1], HUD_BAR_H)) return i;
    return Onyx.inside(mx, my, bar[0] - 10, bar[1] - 10, hudBarW() + 20, HUD_BAR_H + 20) ? -1 : -2;
  }

  /** Whether the mouse (framebuffer pixels) is on the bar or the open library, so nothing under them lights up. */
  private boolean overHudControls(int mx, int my) {
    float x = mx / ui(), y = my / ui();
    if (hudBarAt(x, y) != -2) return true;
    if (homeButtonAt(x, y) >= 0) return true;
    if (!libraryOpen) return false;
    float[] at = libraryAt(libraryModules().size());
    return Onyx.inside(x, y, at[0], at[1], at[2], at[3]);
  }

  /** A hint made of "  -  " separated parts, split into lines no wider than maxWidth (at least one part per line). */
  private static List<String> hintLines(String hint, float maxWidth) {
    List<String> lines = new ArrayList<String>();
    StringBuilder line = new StringBuilder();
    for (String part : hint.split("  -  ")) {
      String trial = line.length() == 0 ? part : line + "  -  " + part;
      if (line.length() > 0 && Fonts.screen().getStringWidth(trial) > maxWidth) {
        lines.add(line.toString());
        line = new StringBuilder(part);
      } else {
        line = new StringBuilder(trial);
      }
    }
    if (line.length() > 0) lines.add(line.toString());
    return lines;
  }

  // ---- HUD editor helpers (resize handles, snap guides, library, undo) ----

  private static final int GUIDE = 0xCCB26FFF;

  private float[] cornerRect(HudElement e, int corner) {
    float x = e.x() * sf, y = e.y() * sf, w = e.width() * sf, h = e.height() * sf;
    float cx = (corner & 1) == 0 ? x : x + w, cy = corner < 2 ? y : y + h, u = ui();
    // outside the box always easy to hit; inside only its very corner, so a small box can still be grabbed
    float out = (7 + handleOut(e)) * u, in = Math.min(7, shortSide(e) * 0.2f) * u;
    return new float[] {(corner & 1) == 0 ? cx - out : cx - in, corner < 2 ? cy - out : cy - in, out + in, out + in};
  }

  /** The shorter side of a box, in units of the menus. */
  private float shortSide(HudElement e) {
    return Math.min(e.width(), e.height()) * sf / ui();
  }

  /** The corner handles follow the box: small on a small one, where they also stand a little outside it. */
  private float handleRadius(HudElement e) {
    return Math.max(2.4f, Math.min(6, shortSide(e) * 0.2f));
  }

  private float handleOut(HudElement e) {
    float r = handleRadius(e);
    return r < 6 ? r * 0.7f : 0;
  }

  /** The middle of a corner handle, framebuffer pixels. */
  private float[] handleAt(HudElement e, int corner) {
    float out = handleOut(e) * ui();
    float x = e.x() * sf, y = e.y() * sf, w = e.width() * sf, h = e.height() * sf;
    return new float[] {(corner & 1) == 0 ? x - out : x + w + out, corner < 2 ? y - out : y + h + out};
  }

  /** How big the buttons above a box are: three quarters on a small one. */
  private float stripSize(HudElement e) {
    return Math.max(0.75f, Math.min(1, shortSide(e) / 34));
  }

  private boolean onBox(HudElement e, int mx, int my) {
    return e.width() > 0 && Draw.inside(mx, my, e.x() * sf, e.y() * sf, e.width() * sf, e.height() * sf);
  }

  /** Whether a press near a handle is meant for another box: it is on that one, not on the selected one and beside the handle's dot. */
  private boolean onAnother(List<HudElement> elements, HudElement selected, int corner, int mx, int my) {
    if (onBox(selected, mx, my)) return false;
    float[] dot = handleAt(selected, corner);
    if (Math.hypot(mx - dot[0], my - dot[1]) <= (handleRadius(selected) + 1) * ui()) return false;
    for (HudElement e : elements) if (e != selected && onBox(e, mx, my)) return true;
    return false;
  }

  private int cornerAt(HudElement e, int mx, int my) {
    for (int c = 0; c < 4; c++) {
      float[] r = cornerRect(e, c);
      if (Draw.inside(mx, my, r[0], r[1], r[2], r[3])) return c;
    }
    return -1;
  }

  /** Lines where the dragged box lines up with the screen centre or with another box's edges/centre. */
  private void drawSnapGuides(HudElement d, List<HudElement> elements) {
    float x = d.x() * sf, y = d.y() * sf, w = d.width() * sf, h = d.height() * sf;
    float[] xs = {x, x + w / 2, x + w}, ys = {y, y + h / 2, y + h};
    for (float v : xs) if (Math.abs(v - baseW / 2f) < 1.5f) Draw.rect(baseW / 2f, 0, baseW / 2f + 1, baseH, GUIDE);
    for (float v : ys) if (Math.abs(v - baseH / 2f) < 1.5f) Draw.rect(0, baseH / 2f, baseW, baseH / 2f + 1, GUIDE);
    for (HudElement o : elements) {
      if (o == d || o.width() <= 0) continue;
      float ox = o.x() * sf, oy = o.y() * sf, ow = o.width() * sf, oh = o.height() * sf;
      float[] oxs = {ox, ox + ow / 2, ox + ow}, oys = {oy, oy + oh / 2, oy + oh};
      for (float a : xs)
        for (float b : oxs)
          if (Math.abs(a - b) < 1.5f) Draw.rect(b, Math.min(y, oy), b + 1, Math.max(y + h, oy + oh), GUIDE);
      for (float a : ys)
        for (float b : oys)
          if (Math.abs(a - b) < 1.5f) Draw.rect(Math.min(x, ox), b, Math.max(x + w, ox + ow), b + 1, GUIDE);
    }
  }

  private List<AbstractHudModule> libraryModules() {
    List<AbstractHudModule> out = new ArrayList<>();
    for (AbstractHudModule m : Cbui.hud().modules()) if (m.hasHud() && !m.enabled()) out.add(m);
    return out;
  }

  private static final int LIBRARY_CELL_W = 172, LIBRARY_CELL_H = 36;

  /** The HUD library in units {x, y, w, h, columns}: above the button bar, centred on it, wider when it would not fit. */
  private float[] libraryAt(int count) {
    float[] bar = hudBar();
    float room = bar[1] - 18, sw = width / ui();
    int columns = 3;
    while (columns < 6 && 54 + rowsOf(count, columns) * LIBRARY_CELL_H + 10 > room && (columns + 1) * LIBRARY_CELL_W + 24 < sw - 16) columns++;
    float w = columns * LIBRARY_CELL_W + 24, h = 54 + rowsOf(count, columns) * LIBRARY_CELL_H + 10;
    return new float[] {bar[0] + hudBarW() / 2f - w / 2, Math.max(6, bar[1] - 22 - h), w, h, columns};
  }

  private static int rowsOf(int count, int columns) {
    return Math.max(1, (count + columns - 1) / columns);
  }

  private void drawLibrary(Onyx.Theme th, int plate, float mx, float my) {
    List<AbstractHudModule> mods = libraryModules();
    float[] at = libraryAt(mods.size());
    Onyx.panel(th, at[0], at[1], at[2], at[3], th.r);
    Onyx.round(at[0], at[1], at[2], at[3], th.r, 0xF0000000 | plate & 0xFFFFFF);
    Onyx.text("Add to your HUD", at[0] + 18, at[1] + 16, 16, true, th.text);
    if (mods.isEmpty()) {
      Onyx.text("Every HUD mod is already on.", at[0] + 18, at[1] + 56, 13, false, th.muted);
      return;
    }
    int columns = (int) at[4];
    for (int i = 0; i < mods.size(); i++) {
      float x = at[0] + 12 + i % columns * LIBRARY_CELL_W, y = at[1] + 48 + i / columns * LIBRARY_CELL_H;
      boolean over = Onyx.inside(mx, my, x, y, LIBRARY_CELL_W, LIBRARY_CELL_H);
      if (over) Onyx.round(x, y + 1, LIBRARY_CELL_W, LIBRARY_CELL_H - 2, 8, th.selected);
      int ink = over ? th.text : th.muted;
      Onyx.rect(x + 13, y + 17.2f, 10, 1.6f, ink);
      Onyx.rect(x + 17.2f, y + 13, 1.6f, 10, ink);
      Onyx.text(Onyx.fit(mods.get(i).label(), 13.5f, true, LIBRARY_CELL_W - 42), x + 32, y + 10, 13.5f, true, th.text);
    }
  }

  /** Click inside the library: turns a module on and puts it back on the HUD. Returns true when the click was in it. */
  private boolean libraryClick(int mx, int my) {
    if (!libraryOpen) return false;
    float x = mx / ui(), y = my / ui();
    List<AbstractHudModule> mods = libraryModules();
    float[] at = libraryAt(mods.size());
    if (!Onyx.inside(x, y, at[0], at[1], at[2], at[3])) return false;
    int columns = (int) at[4];
    for (int i = 0; i < mods.size(); i++) {
      if (Onyx.inside(x, y, at[0] + 12 + i % columns * LIBRARY_CELL_W, at[1] + 48 + i / columns * LIBRARY_CELL_H, LIBRARY_CELL_W, LIBRARY_CELL_H)) {
        history.push(Cbui.hud().modules());
        mods.get(i).enabled(true);
        mods.get(i).hudVisible(true);
        saveCurrent();
        break;
      }
    }
    return true;
  }

  private void undoHud(boolean redo) {
    List<AbstractHudModule> modules = Cbui.hud().modules();
    if (!(redo ? history.redo(modules) : history.undo(modules))) return;
    if (hudSelected != null && !hudSelected.enabled()) hudSelected = null;
    saveCurrent();
  }

  /** Keyboard shortcuts of the HUD editor; true when the key was used. */
  private boolean handleHudKey(int key) {
    boolean ctrl = Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL);
    boolean shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
    List<AbstractHudModule> modules = Cbui.hud().modules();
    if (ctrl && (key == Keyboard.KEY_Z || key == Keyboard.KEY_Y)) {
      undoHud(key == Keyboard.KEY_Y || shift);
      return true;
    }
    HudElement e = hudSelected;
    if (e == null || e.locked()) return false;
    float step = shift ? 5 : 1;
    float dx = 0, dy = 0;
    if (key == Keyboard.KEY_LEFT) dx = -step;
    else if (key == Keyboard.KEY_RIGHT) dx = step;
    else if (key == Keyboard.KEY_UP) dy = -step;
    else if (key == Keyboard.KEY_DOWN) dy = step;
    else if (key == Keyboard.KEY_DELETE) {
      history.push(modules);
      e.enabled(false);
      hudSelected = null;
      saveCurrent();
      return true;
    } else return false;
    history.push(modules);
    e.moveTo(e.x() + dx, e.y() + dy);
    e.dragEnd();
    saveCurrent();
    return true;
  }

  /** The buttons above a box's top-right corner (below it when the box is at the top edge): 0 = cog (settings), 1 = eye (hide), 2 = red X (turn off). */
  private float[] hudButton(HudElement e, int index) {
    float u = ui(), s = stripSize(e) * u;
    float x = e.x() * sf, y = e.y() * sf, w = e.width() * sf, h = e.height() * sf;
    float bx = Math.max(4 * u, x + w - 80 * s) + index * 28 * s, by = y >= 30 * u ? y - 24 * s - 5 * u : y + h + 5 * u;
    return new float[] {bx, by, 24 * s, 24 * s};
  }

  /** Draws a box's settings, hide and turn-off buttons; returns what the one under the mouse does, or null. */
  private String drawBoxButtons(Onyx.Theme th, int plate, HudElement e, int mx, int my) {
    boolean visible = e.hudVisible();
    String action = null;
    float u = ui();
    for (int b = e.module() == null ? 1 : 0; b < 3; b++) {
      float[] r = hudButton(e, b);
      boolean over = Draw.inside(mx, my, r[0], r[1], r[2], r[3]);
      float x = r[0] / u, y = r[1] / u, s = stripSize(e);
      Onyx.round(x, y, 24 * s, 24 * s, 7 * s, over ? b == 2 ? 0xFFC42B2B : th.primary : plate);
      int ink = over ? b == 2 ? 0xFFFFFFFF : th.primaryText : b == 2 ? REMOVE_RED : th.text;
      if (b == 2) {
        Onyx.line(x + 8 * s, y + 8 * s, x + 16 * s, y + 16 * s, 1.8f * s, ink);
        Onyx.line(x + 16 * s, y + 8 * s, x + 8 * s, y + 16 * s, 1.8f * s, ink);
      } else Onyx.image(b == 0 ? COG_ICON : visible ? EYE_ICON : EYE_OFF_ICON, x + 5 * s, y + 5 * s, 14 * s, 14 * s, 0, 0, 1, 1, ink);
      if (over) action = b == 0 ? "Settings" : b == 1 ? visible ? "Hide from the HUD" : "Show on the HUD"
          : "Scoreboard".equals(e.name()) ? "Turn off (hides the scoreboard)" : "Turn off";
    }
    return action;
  }

  /** Runs the box button under the mouse, if there is one. Takes framebuffer pixels. */
  private boolean boxButtonClick(List<HudElement> elements, int mx, int my) {
    Object[] clicked = hudButtonAt(elements, mx, my);
    if (clicked == null) return false;
    HudElement target = (HudElement) clicked[0];
    int which = (Integer) clicked[1];
    if (which == 0) {
      openModuleSettings(target);
      return true;
    }
    history.push(Cbui.hud().modules());
    if (which == 1) target.hudVisible(!target.hudVisible());
    else {
      target.enabled(false);
      if (hudSelected == target) hudSelected = null;
    }
    saveCurrent();
    return true;
  }

  /** Framebuffer pixels a unit of the menus (Onyx): the editor's own controls grow with the window like every other menu. */
  private float ui() {
    return Onyx.scaleFor(Math.max(1, baseW), Math.max(1, baseH), Onyx.SCREEN);
  }

  /** Opens the settings page of the module behind a HUD box; Back returns to the editor. */
  private void openModuleSettings(HudElement element) {
    AbstractHudModule module = element.module();
    if (module == null) return;
    saveCurrent();
    if (Onyx.on()) {
      mc.displayGuiScreen(dev.cbui.gui.onyx.OnyxModMenu.cardOf(this, module instanceof dev.cbui.feature.chat.ChatPlaceModule ? dev.cbui.feature.Features.get(dev.cbui.feature.chat.ChatModule.class) : module));
      return;
    }
    for (Card card : allCards) {
      if (card.nativeModule != module) continue;
      navigate(View.SETTINGS, card); // Back returns to the editor (or the hub) it was opened from
      resetPage(card);
      return;
    }
  }

  /**
   * The one box whose button strip (cog, eye, X) shows: the box last under the mouse, kept while the mouse is on the box
   * or on its strip (UI review 2026-12-03: every box drew its strip, which covered the box above, e.g. FPS and
   * Coordinates).
   */
  private HudElement stripOwner;

  /** Which button (0 = cog, 1 = I, 2 = X) of the box showing its strip is under the mouse, or null. */
  private Object[] hudButtonAt(List<HudElement> elements, int mx, int my) {
    HudElement e = stripOwner;
    if (e == null || e.width() <= 0 || !elements.contains(e)) return null;
    for (int b = 0; b < 3; b++) {
      if (b == 0 && e.module() == null) continue; // another mod's HUD has no CBUI settings page
      float[] r = hudButton(e, b);
      if (Draw.inside(mx, my, r[0], r[1], r[2], r[3])) return new Object[] {e, b};
    }
    return null;
  }

  /** On the box, or on its button strip and the gap between the two (never beside the box: that is a neighbour's place). */
  private boolean inStripZone(HudElement e, int mx, int my) {
    if (onBox(e, mx, my)) return true;
    float y = e.y() * sf, h = e.height() * sf;
    float[] first = hudButton(e, 0), last = hudButton(e, 2);
    float top = first[1] < y ? first[1] : y + h, bottom = first[1] < y ? y : first[1] + first[3];
    return Draw.inside(mx, my, first[0], top, last[0] + last[2] - first[0], bottom - top);
  }

  /** Topmost box under the mouse, or the one whose buttons the mouse is on (drawn last = on top). */
  private HudElement hoveredElement(List<HudElement> elements, int mx, int my) {
    Object[] button = hudButtonAt(elements, mx, my);
    if (button != null) return (HudElement) button[0];
    for (int i = elements.size() - 1; i >= 0; i--) {
      HudElement e = elements.get(i);
      if (e.width() > 0 && Draw.inside(mx, my, e.x() * sf, e.y() * sf, e.width() * sf, e.height() * sf)) {
        // moving from a box up to its strip crosses the box above: the strip stays with the box it belongs to
        if (stripOwner != null && stripOwner != e && elements.contains(stripOwner) && inStripZone(stripOwner, mx, my))
          return stripOwner;
        stripOwner = e;
        return e;
      }
    }
    if (stripOwner != null && !(elements.contains(stripOwner) && inStripZone(stripOwner, mx, my))) stripOwner = null;
    return stripOwner;
  }

  @Override
  protected void mouseClicked(int mx, int my, int button) {
    armedTouched = false;
    widgetDrag = null; // a release that never came (another screen was open)
    if (sliderDrag != null) { // the release of the last drag never came (screen closed while held): finish it first
      Runnable end = sliderDragEnd;
      sliderDrag = null;
      sliderDragEnd = null;
      if (end != null) end.run();
    }
    try {
      clickAt(mx, my, button);
    } finally {
      // a click anywhere else takes back a "SURE?" that was waiting for its second click
      if (!armedTouched) armed = null;
    }
  }

  private void clickAt(int mx, int my, int button) {
    try {
      if (button >= 2 && editing instanceof Setting.Key && editField == null) {
        ((Setting.Key) editing).set(button - 100);
        editing = null;
        saveCurrent();
        return;
      }
      // a keybind waiting for its key: middle, back, forward and the other extra mouse buttons can be the key (stored as -100 + button, as in Controls)
      if (button >= 2 && editing instanceof ConfigSnapshot.Row && editField == null && ((ConfigSnapshot.Row) editing).kind == ConfigSnapshot.Kind.KEYBIND) {
        setKey((ConfigSnapshot.Row) editing, editOriginal, button - 100);
        editing = null;
        editOriginal = null;
        return;
      }
      if (profileField != null) {
        profileField.mouseClicked(mx, my, button);
        return;
      }
      if (view == View.HUD) {
        hudClick(mx, my, button);
        return;
      }
      if (view == View.HUB) {
        hubClick(mx, my, button);
        return;
      }
      if (picker != null) {
        if (button == 0 && picker.press(dev.cbui.gui.onyx.Onyx.units(mx), dev.cbui.gui.onyx.Onyx.units(my))) return;
        if (button == 0) closePicker();
        return;
      }
      if (button != 0 || bar.press(mx, my)) return;
      int center = width / 2;
      if (Draw.inside(mx, my, center - 82, layout.toolbarY, 28, 28)) {
        toolbar(View.PROFILES);
        return;
      }
      if (Draw.inside(mx, my, center - 50, layout.toolbarY, 100, 28)) {
        toolbar(View.CARDS);
        return;
      }
      if (Draw.inside(mx, my, center + 54, layout.toolbarY, 28, 28)) {
        toolbar(View.SETTINGS);
        return;
      }
      if (Draw.inside(mx, my, width / 2 + 90, layout.toolbarY, 42, 28)) {
        toolbar(View.HUD);
        return;
      }
      if (view == View.CARDS) cardsClick(mx, my);
      else if (view == View.SETTINGS) settingsClick(mx, my);
      else profilesClick(mx, my);
    } catch (Throwable error) {
      Cbui.reportOnce("module menu input", error);
    }
  }

  private void cardsClick(int mx, int my) {
    // the whole search box is clickable, not just the 8 px the text field itself occupies
    boolean inSearchBox = Draw.inside(mx, my, layout.panelX + 6, layout.panelY + 5, layout.panelWidth - 12, 18);
    search.mouseClicked(mx, inSearchBox ? layout.panelY + 12 : my, 0);
    if (inSearchBox) search.setCursorPositionEnd(); // the field measures in the Minecraft font; the box draws the luka font
    if (chipsClick(mx, my)) return;
    // the search bar and category chips sit over the top of the scrolled grid: a click there must not reach a card behind them
    if (my < layout.panelY + layout.strip || my > layout.panelY + layout.panelHeight) return;
    if (resultsClick(mx, my)) return;
    for (int i = 0; i < visibleCards.size(); i++) {
      Card card = visibleCards.get(i);
      int cx = layout.cardX(i), cy = cardTop(i);
      if (!Draw.inside(mx, my, cx, cy, layout.cardWidth, layout.cardHeight)) continue;
      int row = cy + cardButtonsY(layout.cardHeight), w = layout.cardWidth;
      if (hudCard(card)) {
        int half = (w - 8 - 3) / 2;
        if (Draw.inside(mx, my, cx + 4, row, half, 14)) {
          // PLACE: switch it on if needed and open the HUD editor to place it
          if (!card.enabled()) card.toggle();
          saveCurrent();
          navigate(View.HUD, null);
          return;
        }
        if (Draw.inside(mx, my, cx + 4 + half + 3, row, w - 8 - half - 3, 14)) {
          card.toggle();
          saveCurrent();
          return;
        }
      } else if (card.toggleable() && Draw.inside(mx, my, cx + 4, row, w - 8, 14)) {
        card.toggle();
        saveCurrent();
        return;
      }
      navigate(View.SETTINGS, card);
      resetPage(card);
      return;
    }
  }

  /**
   * A freshly opened settings page starts simple: shared options folded away. Another mod's sections open from the
   * first one down as far as they fit on the page (the first always opens), so the page is not a list of closed headings.
   */
  private void resetPage(Card card) {
    openGroups.clear();
    openSections.clear();
    if (card.bridgeMod == null) return;
    int room = layout.panelHeight - 32, used = 0;
    for (ConfigSnapshot.Section section : card.bridgeMod.sections) {
      used += 16;
      int rows = rowsOf(section).size() * 23 + (supportedRows(section).size() > ROW_LIMIT + 1 ? 24 : 0);
      if (!openSections.isEmpty() && used + rows > room) break;
      openSections.add(section.name);
      used += rows;
    }
  }

  private void settingsClick(int mx, int my) {
    if (selected == null) {
      for (int i = 0; i < SETTINGS_TABS.length; i++)
        if (tabShown(i) && Draw.inside(mx, my, tabX(i), layout.panelY + TAB_Y, tabW(i), 16)) {
          if (i != settingsTab) {
            dev.cbui.config.PerfOptions.flush();
            settingsTab = i;
            settingsScroll = settingsTarget = 0;
            globalSettings = buildGlobalSettings();
          }
          return;
        }
      if (settingsTab == 4 && hit(mx, my, layout.panelX + 12, layout.panelY + ROWS_Y + 40 - settingsScroll, layout.panelWidth - 24, 19)) {
        mc.displayGuiScreen(new CosmeticsScreen(this));
        return;
      }
      if (globalSettings != null && settingsTab != 4 && my >= layout.panelY + ROWS_Y - 2 && my < layout.panelY + layout.panelHeight - 2) {
        float top = layout.panelY + ROWS_Y - settingsScroll;
        if (settingsTab == 0) {
          if (presetsClick(mx, my, layout.panelX + 12, top, layout.panelWidth - 24)) return;
          top += presetsHeight();
        } else if (settingsTab == 3) {
          if (hit(mx, my, layout.panelX + 12, top + GROUP_HEAD, layout.panelWidth - 24, 19)) {
            openVideoSettings("Frame rate");
            return;
          }
          top += PERF_LINK_H;
        }
        nativeRowsClick(globalSettings, mx, my, layout.panelX + 12, top, layout.panelWidth - 24);
      }
      return;
    }
    if (Draw.inside(mx, my, layout.panelX + 3, layout.panelY + 4, 27, 27)) {
      back();
      return;
    }
    float y = layout.panelY + 27 - settingsScroll;
    int x = layout.panelX + 42, w = layout.panelWidth - 54;
    if (selected.nativeModule != null) nativeSettingsClick(selected.nativeModule, mx, my, x, y, w);
    else bridgeSettingsClick(selected.bridgeMod, mx, my, x, y, w);
  }

  private void nativeSettingsClick(
      AbstractHudModule module, int mx, int my, int x, float y, int w) {
    // only the visible part of the list: a row scrolled under the page title or past the panel bottom takes no click
    if (my < layout.panelY + 22 || my >= layout.panelY + layout.panelHeight - 2) return;
    for (Line line : pageLines(module, y)) {
      switch (line.kind) {
        case L_ENABLED:
          if (hit(mx, my, x, line.y, w, 21)) {
            module.enabled(!module.userEnabled());
            saveCurrent();
            return;
          }
          break;
        case L_SCALE:
          if (hit(mx, my, x, line.y, w, 20)) {
            module.scale((float) sliderValue(mx, x + sliderOff(w), w - sliderOff(w) - 4, AbstractHudModule.MIN_SCALE, AbstractHudModule.MAX_SCALE));
            saveCurrent();
            final AbstractHudModule scaled = module;
            final int sliderX = x + sliderOff(w), sliderW = w - sliderOff(w) - 4;
            startSliderDrag(m -> scaled.scale((float) sliderValue(m, sliderX, sliderW, AbstractHudModule.MIN_SCALE, AbstractHudModule.MAX_SCALE)), this::saveCurrent);
            return;
          }
          break;
        case L_ROW:
          if (rowClick(line.setting, mx, my, x, line.y, w)) return;
          break;
        case L_ANCHOR:
          if (hit(mx, my, x, line.y, w, 21)) {
            Anchor[] values = Anchor.values();
            module.anchor(values[(module.anchor().ordinal() + 1) % values.length]);
            saveCurrent();
            return;
          }
          break;
        case L_FOLD:
          if (hit(mx, my, x - 4, line.y, w + 8, (int) line.h)) {
            if (!openGroups.remove(line.group)) openGroups.add(line.group);
            return;
          }
          break;
        case L_HEAD:
          if (line.dropdown && hit(mx, my, x - 6, line.y, w + 12, DROP_H)) {
            if (!openGroups.remove(line.group)) openGroups.add(line.group);
            return;
          }
          break;
        case L_RESET:
          if (hit(mx, my, x, line.y, w, 21)) {
            if (confirm("module:" + module.name())) {
              module.resetLayout();
              module.resetSettings();
              saveCurrent();
            }
            return;
          }
          break;
        default:
          break;
      }
    }
  }

  /** A change on the global style page is written to every module. */
  private void afterChange(Setting<?> setting) {
    AbstractHudModule switched = homeSwitches.get(setting);
    if (switched != null) {
      switched.enabled(((Setting.Toggle) setting).get());
      return;
    }
    if (homeRows.contains(setting)) return; // a module's own option: the module reads it itself
    if ((settingsTab == 1 || settingsTab == 2) && globalSettings != null && globalSettings.contains(setting)) {
      dev.cbui.config.PerfOptions.apply(setting);
      return;
    }
    if (setting == achievementsToggle) {
      dev.cbui.config.GlobalOptions.hideAchievements = achievementsToggle.get();
      return;
    }
    if (setting == textShadowToggle) {
      dev.cbui.config.StylePresets.textShadow(textShadowToggle.get(), Cbui.hud().modules());
      return;
    }
    if (setting == fontChoice) {
      dev.cbui.config.GlobalOptions.uiFont = "luka".equals(fontChoice.get()) ? 0 : 1;
      dev.cbui.config.GlobalOptions.applyFont();
      dev.cbui.config.GlobalOptions.fontChosenForHud();
      return;
    }
    if (setting == menuAnimationsToggle) {
      dev.cbui.config.GlobalOptions.menuAnimations = menuAnimationsToggle.get();
      return;
    }
    if (globalSettings != null && globalSettings.contains(setting))
      dev.cbui.hud.GlobalStyle.apply(setting, Cbui.hud().modules());
  }

  /** Handles a click on one of the setting rows; returns the y below them, or -1 when the click was consumed. */
  /**
   * nativeRowsClick's "the click was used" (2026-12-03: was -1, which is also a valid y once the page is scrolled down,
   * so clicks on rows below a scrolled-off MORE OPTIONS were thrown away).
   */
  private static final float USED = Float.NaN;

  private float nativeRowsClick(List<Setting<?>> list, int mx, int my, int x, float y, int w) {
    for (int i = 0; i < list.size(); i++) {
      Setting<?> setting = list.get(i);
      y += groupBefore(list, i);
      if (rowClick(setting, mx, my, x, y, w)) return USED;
      y += rowHeight(setting) + groupAfter(list, i);
    }
    return y;
  }

  /** A click on one setting row at {@code y} (or its reset button); true when it was used. Same geometry as drawRow. */
  private boolean rowClick(Setting<?> setting, int mx, int my, int x, float y, int w) {
    if (setting.widget() != null) {
      if (!hit(mx, my, x, y, w, setting.widget().height())) return false;
      if (setting.widget().click(x, Math.round(y), w, mx, my)) widgetDrag = setting.widget();
      saveCurrent();
      return true;
    }
    if (changed(setting) && Draw.inside(mx, my, resetX(setting, x, w) - 1, y + 3, 12, 13)) {
      setting.reset();
      afterChange(setting);
      saveCurrent();
      return true;
    }
    if (!hit(mx, my, x, y, w, 21)) return false;
    if (setting instanceof Setting.Key) {
      editing = setting;
      editField = null;
      return true;
    }
    if (setting instanceof Setting.Text) {
      beginNativeTextEdit((Setting.Text) setting, x + w - 110, y);
      return true;
    }
    if (setting instanceof Setting.Slider && mx < x + sliderOff(w)) {
      beginNativeEdit((Setting.Slider) setting, x + w - 110, y);
      return true;
    }
    if (setting instanceof Setting.Color) {
      if (mx > x + w - 58) beginColorEdit(setting, setting.get(), x + w - 110, y);
      else openPicker((Setting.Color) setting);
      return true;
    }
    changeNative(setting, mx, x, w);
    afterChange(setting);
    saveCurrent();
    if (setting instanceof Setting.Slider) {
      final Setting.Slider slider = (Setting.Slider) setting;
      final int sliderX = x + sliderOff(w), sliderW = w - sliderOff(w) - 4;
      startSliderDrag(m -> {
        float before = slider.get();
        slider.slide((float) sliderValue(m, sliderX, sliderW, slider.min(), slider.max()));
        if (slider.get() != before) afterChange(slider);
      }, this::saveCurrent);
    }
    return true;
  }

  // ---- colour palette popup ----

  private static final int[] PALETTE = {
    0xFFFFFFFF, 0xFFD0D0D0, 0xFF909090, 0xFF505050, 0xFF202020, 0xFF000000, 0xFFFF5555, 0xFFFF8A3D,
    0xFFFFD23F, 0xFFB6E34A, 0xFF55D65A, 0xFF2FBF9B, 0xFF3DD5F3, 0xFF4F9DFF, 0xFF4F5BFF, 0xFF9D4EDD,
    0xFFB57BFF, 0xFFE05CFF, 0xFFFF6FB5, 0xFFFF4D6D, 0xFF8B5A2B, 0xFFE0B04A, 0xFF9AF2C8, 0xFFFFA8A0
  };
  /** The colour wheel while a colour row has it open (drawn and pressed in Onyx units). */
  private dev.cbui.gui.onyx.ColourWheel picker;
  /**
   * luka (sliders drag, not only jump to the clicked point): the slider grabbed by the last
   * click. Every mouse move while the button is held sets its value again; the settings are saved once on release.
   */
  private java.util.function.IntConsumer sliderDrag;
  private Runnable sliderDragEnd;

  private void startSliderDrag(java.util.function.IntConsumer move, Runnable end) {
    sliderDrag = move;
    sliderDragEnd = end;
  }
  /** Opens the colour wheel on a setting: each move shows at once, the save comes when a press or drag ends. */
  private void openPicker(final Setting.Color target) {
    closePicker();
    picker = new dev.cbui.gui.onyx.ColourWheel(target.name(), target::get, argb -> {
      target.set(argb);
      afterChange(target);
    }, this::saveCurrent).presets(PALETTE);
  }

  /** The colour wheel on another mod's colour (a java.awt.Color or an ARGB number); that mod saves on release. */
  private void openPicker(final ConfigSnapshot.Row row, Object old) {
    closePicker();
    final boolean awt = old instanceof Color;
    picker = new dev.cbui.gui.onyx.ColourWheel(row.label, () -> color(row.get()),
        argb -> row.setLive(awt ? new Color(argb, true) : (Object) argb), row::save).presets(PALETTE);
  }

  private void closePicker() {
    if (picker != null) picker.close();
    picker = null;
  }

  private void drawPicker(int mx, int my) {
    dev.cbui.gui.onyx.Onyx.begin();
    try {
      picker.draw(dev.cbui.gui.onyx.Onyx.units(mx), dev.cbui.gui.onyx.Onyx.units(my));
    } finally {
      dev.cbui.gui.onyx.Onyx.end();
    }
  }

  private void drawHint(int mx, int my) {
    if (hintText == null || picker != null || editField != null) {
      hintShown = null;
      return;
    }
    long now = net.minecraft.client.Minecraft.getSystemTime();
    String key = hintText + '@' + (int) hintRowY;
    if (!key.equals(hintShown)) {
      hintShown = key;
      hintSince = now;
    }
    if (now - hintSince < HINT_DELAY_MS) return;
    int maxW = 190;
    List<String> lines = new ArrayList<>();
    StringBuilder cur = new StringBuilder();
    for (String word : hintText.split(" ")) {
      String next = cur.length() == 0 ? word : cur + " " + word;
      if (Fonts.screen().getStringWidth(next) > maxW && cur.length() > 0) {
        lines.add(cur.toString());
        cur = new StringBuilder(word);
      } else cur = new StringBuilder(next);
    }
    if (cur.length() > 0) lines.add(cur.toString());
    int w = 0;
    for (String l : lines) w = Math.max(w, Fonts.screen().getStringWidth(l));
    int h = lines.size() * 11 + 8;
    int x = Math.min(mx + 12, width - w - 14), y = Math.min(my + 14, height - h - 4);
    Draw.rounded(x - 1, y - 1, x + w + 11, y + h + 1, 4, 0xFF6C36A9);
    Draw.rounded(x, y, x + w + 10, y + h, 4, 0xFF0E0B13);
    for (int i = 0; i < lines.size(); i++) Fonts.screen().drawString(lines.get(i), x + 5, y + 5 + i * 11, 0xFFE9E3F2);
  }

  private void changeNative(Setting<?> setting, int mx, int x, int w) {
    if (setting instanceof Setting.Toggle) {
      Setting.Toggle s = (Setting.Toggle) setting;
      s.set(!s.get());
    } else if (setting instanceof Setting.Slider) {
      Setting.Slider s = (Setting.Slider) setting;
      s.slide((float) sliderValue(mx, x + sliderOff(w), w - sliderOff(w) - 4, s.min(), s.max()));
    } else if (setting instanceof Setting.Choice) ((Setting.Choice) setting).next();
  }

  private void bridgeSettingsClick(ConfigSnapshot.Mod mod, int mx, int my, int x, float y, int w) {
    for (ConfigSnapshot.Section section : mod.sections) {
      if (hit(mx, my, x, y, w, 15)) {
        if (!openSections.remove(section.name)) openSections.add(section.name);
        return;
      }
      y += 16;
      if (!openSections.contains(section.name)) continue;
      for (ConfigSnapshot.Row row : rowsOf(section)) {
        int h =
            row.kind == ConfigSnapshot.Kind.BUTTON
                ? 22
                : row.kind == ConfigSnapshot.Kind.INFO ? 18 : 20;
        if (row.kind != ConfigSnapshot.Kind.INFO && row.kind != ConfigSnapshot.Kind.BUTTON
            && changed(row) && Draw.inside(mx, my, resetX(row, x, w) - 1, y + 3, 12, 13)) {
          row.reset();
          return;
        }
        if (hit(mx, my, x, y, w, h)) {
          Object old = row.get();
          switch (row.kind) {
            case TOGGLE:
              row.set(!Boolean.TRUE.equals(old));
              break;
            case SLIDER:
            case NUMBER:
              if (mx < x + sliderOff(w)) beginEdit(row, valueText(old), x + w - 110, y);
              else {
                row.set(typed(sliderValue(mx, x + sliderOff(w), w - sliderOff(w) - 4, row.min, row.max), old));
                final ConfigSnapshot.Row dragged = row;
                final int sliderX = x + sliderOff(w), sliderW = w - sliderOff(w) - 4;
                // the other mod's own save runs once, on release
                startSliderDrag(m -> dragged.setLive(typed(sliderValue(m, sliderX, sliderW, dragged.min, dragged.max), dragged.get())), dragged::save);
              }
              break;
            case DROPDOWN:
              cycle(row, old);
              break;
            case COLOR:
              if (mx > x + w - 58) beginColorEdit(row, old, x + w - 110, y);
              else openPicker(row, old);
              break;
            case KEYBIND:
              editing = row;
              editOriginal = old;
              break;
            case TEXT:
              beginEdit(row, valueText(old), x + w - 110, y);
              break;
            case BUTTON:
              row.set(null);
              break;
            case UNSUPPORTED:
              row.openFallback();
              break;
            default:
              break;
          }
          return;
        }
        y += bridgeRowHeight(row); // the same steps as drawBridgeSettings (buttons 22, info lines 18)
      }
      boolean canFold = supportedRows(section).size() > ROW_LIMIT + 1;
      if (canFold) {
        if (hit(mx, my, x, y, w, 21)) {
          String key = section.name + "#more";
          if (!openSections.remove(key)) openSections.add(key);
          return;
        }
        y += 24;
      }
    }
  }

  private void profilesClick(int mx, int my) {
    if (Draw.inside(mx, my, layout.panelX + layout.panelWidth - 57, layout.panelY + 6, 48, 19)) {
      beginProfileEdit(null, false);
      return;
    }
    boolean importing = Draw.inside(mx, my, layout.panelX + layout.panelWidth - 109, layout.panelY + 6, 48, 19);
    if (importing || Draw.inside(mx, my, layout.panelX + layout.panelWidth - 161, layout.panelY + 6, 48, 19)) {
      openProfilesFolder(importing);
      return;
    }
    if (my < profilesTop() || my >= profilesBottom()) return; // outside the scrolled list
    int y = profilesTop() + 4 - (int) profileScroll;
    if (Draw.inside(mx, my, layout.panelX + 6, y, layout.panelWidth - 12, 21)) {
      switchProfile("Default");
      return;
    }
    y += 25;
    int right = layout.panelX + layout.panelWidth;
    for (String name : profileNames) {
      boolean sure = isArmed("profile:" + name);
      if (sure ? Draw.inside(mx, my, right - 72, y, 66, 21) : Draw.inside(mx, my, right - 24, y, 18, 21)) {
        if (confirm("profile:" + name)) deleteProfile(name);
        return;
      }
      if (Draw.inside(mx, my, right - 72, y, 47, 21)) {
        beginProfileEdit(name, true);
        return;
      }
      if (!sure && Draw.inside(mx, my, right - 114, y, 40, 21)) {
        shareProfile(name);
        return;
      }
      if (Draw.inside(mx, my, layout.panelX + 6, y, layout.panelWidth - 12, 21)) {
        switchProfile(name);
        return;
      }
      y += 25;
    }
    if (profileNames.isEmpty() && lunarProfiles.isEmpty()) y += 20;
    // the Lunar rows, laid out exactly as drawProfiles draws them
    if (!lunarProfiles.isEmpty()) {
      y += 17;
      for (String[] lunar : lunarProfiles) {
        if (Draw.inside(mx, my, layout.panelX + 6, y, layout.panelWidth - 12, 21)) {
          importLunar(lunar);
          return;
        }
        y += 25;
      }
    }
  }

  // ---- the live HUD behind the card list: drag a box right there, no separate editor needed ----

  private boolean overPanel(int mx, int my) {
    return view == View.HUB && Draw.inside(mx, my, hubX, hubY, hubW, hubH);
  }

  private static final ResourceLocation HUB_FRIENDS = new ResourceLocation("cbui", "icons/hub_friends.png");
  private static final ResourceLocation HUB_SHIRT = new ResourceLocation("cbui", "icons/hub_cosmetics.png");

  /**
   * A solid dark plate under a hub element with a soft drop shadow around it (four widening low-alpha layers, shifted
   * down a little), so the translucent buttons and the logo stay readable over a bright world. {@code radius} rounds
   * plate and shadow (half the size gives a disc); {@code alpha} fades both with the intro.
   */
  private static void hubPlate(float x, float y, float x2, float y2, float radius, float alpha) {
    int shadow = Math.round(0x16 * alpha) << 24, plate = Math.round(0xE0 * alpha) << 24 | 0x0E0C12;
    boolean batch = Draw.beginBatch();
    for (int i = 4; i >= 1; i--) Draw.rounded(x - i, y - i + 1.5f, x2 + i, y2 + i + 1.5f, radius + i, shadow);
    Draw.rounded(x, y, x2, y2, radius, plate);
    Draw.endBatch(batch);
  }

  /** The transparent hub: the HUD live behind it (drag to move, wheel to resize), the logo and three buttons. */
  private void drawHub(int mx, int my, float partial) {
    drawGradientRect(0, 0, width, height, 0x38000000, 0x58000000);
    drawHudGhost(mx, my, partial);
    float cx = width / 2f;
    hubW = 170; // the MODS button and the two icon buttons beside it
    hubX = cx - hubW / 2f;
    if (dragging == null) placeHub(); // not while a box is dragged: the block would jump away from it
    float intro = introProgress(240f);
    GlStateManager.pushMatrix();
    GlStateManager.translate(0, (1 - intro) * 6, 0);
    float logo = hubLogo;
    // a dark disc with a soft shadow inside the logo's ring, so the mark reads over bright worlds
    float disc = logo * .47f;
    hubPlate(cx - disc, hubY + logo / 2f - disc, cx + disc, hubY + logo / 2f + disc, disc, intro);
    Draw.texture(LOGO, cx - logo / 2f, hubY, logo, logo, intro);
    int brand = Fonts.bold(14).getStringWidth("luka");
    Fonts.bold(14).drawStringWithShadow("luka", cx - brand / 2f, hubY + logo + 3, ((int) (intro * 255) << 24) | 0xD9C2FF);
    float by = hubY + logo + 22;
    // the icon buttons say what they are (UI review 2026-12-03: two icons with no label)
    if (dev.cbui.Release.SOCIAL) {
      int ix = (int) (cx - 50 - 4 - 28), iy = (int) by; // the plate matches iconButton's whole-pixel position
      hubPlate(ix, iy, ix + 28, iy + 28, 0, intro);
      iconButton(HUB_FRIENDS, ix, iy, 28, mx, my, false);
      Fonts.regular(8f).drawCenteredWithShadow("FRIENDS", cx - 50 - 4 - 14, by + 31, 0xFFD0D5DE);
    }
    hubPlate(cx - 50, by, cx + 50, by + 28, 0, intro);
    UiWidgets.cbButton("MODS", cx - 50, by, 100, 28, Draw.inside(mx, my, cx - 50, by, 100, 28), false);
    if (dev.cbui.Release.COSMETICS) {
      int ix = (int) (cx + 50 + 4), iy = (int) by;
      hubPlate(ix, iy, ix + 28, iy + 28, 0, intro);
      iconButton(HUB_SHIRT, ix, iy, 28, mx, my, false);
      Fonts.regular(8f).drawCenteredWithShadow("CAPES", cx + 50 + 4 + 14, by + 31, 0xFFD0D5DE);
    }
    GlStateManager.popMatrix();
    String hint = "DRAG A HUD BOX TO MOVE IT  -  SCROLL OVER IT TO RESIZE  -  EYE HIDES  -  RED X TURNS OFF  -  ESC CLOSES";
    // luka V2: in the bottom left corner, like other clients. UI review 2026-12-03: by itself only until the player has
    // used the hub once, then behind a small "?" (shown while the mouse is on it)
    boolean onHelp = Draw.inside(mx, my, 6, height - 20, 14, 14);
    if (dev.cbui.config.GlobalOptions.hubHelpSeen && !onHelp) {
      Draw.rounded(6, height - 20, 20, height - 6, 3, 0xC00E0C10);
      Fonts.screenBold().drawCentered("?", 13, height - 17, 0xD0FFFFFF);
      return;
    }
    // narrow and on a plate: it sits over HUD boxes (boss bar, top-corner boxes) on smaller windows
    List<String> rows = hintLines(hint, Math.min(width - 24, 240));
    float rowW = 0;
    for (String row : rows) rowW = Math.max(rowW, Fonts.screen().getStringWidth(row));
    float plateTop = height - 6 - (4 + 11 * rows.size());
    Draw.rounded(6, plateTop, 6 + rowW + 16, height - 6, 3, 0xC00E0C10);
    float hy = plateTop + 3;
    for (String row : rows) {
      Fonts.screen().drawString(row, 14, hy, 0xD0FFFFFF);
      hy += 11;
    }
  }

  /** Size of the hub's logo: 72, or smaller where a HUD box would be under the big one. */
  private float hubLogo = 72;

  /**
   * Places the hub's logo and buttons (UI review 2026-12-03: the logo sat on the Alerts sample): centred when that covers
   * no HUD box, else at the free spot nearest the centre (just below or above a box), with a smaller logo when the big
   * one fits nowhere. Stays centred when nothing fits.
   */
  private void placeHub() {
    float centred = height / 2f - 84;
    List<float[]> boxes = new ArrayList<>();
    if (Cbui.hud() != null) {
      float scale = sf / zoom; // HUD units to menu units
      for (HudElement e : Cbui.hud().editorElements()) {
        if (e.width() <= 0 || e.height() <= 0) continue;
        float ex = e.x() * scale, ew = e.width() * scale;
        if (ex < hubX + hubW + 3 && ex + ew > hubX - 3) boxes.add(new float[] {e.y() * scale, (e.y() + e.height()) * scale});
      }
    }
    for (float logo : new float[] {72, 48, 32}) {
      float h = logo + 62; // logo, "luka", the buttons and their labels
      List<Float> tries = new ArrayList<>();
      tries.add(centred);
      for (float[] b : boxes) {
        tries.add(b[1] + 4);
        tries.add(b[0] - 4 - h);
      }
      float best = Float.NaN;
      for (float y : tries) {
        if (y < 4 || y + h > height - 22) continue;
        boolean free = true;
        for (float[] b : boxes) if (b[0] < y + h + 3 && b[1] > y - 3) free = false;
        if (free && (Float.isNaN(best) || Math.abs(y - centred) < Math.abs(best - centred))) best = y;
      }
      if (!Float.isNaN(best)) {
        hubLogo = logo;
        hubH = h;
        hubY = best;
        return;
      }
    }
    hubLogo = 72;
    hubH = 134;
    hubY = centred;
  }

  private void hubClick(int mx, int my, int button) {
    if (button == 0) {
      float cx = width / 2f, by = hubY + hubLogo + 22;
      if (dev.cbui.Release.SOCIAL && Draw.inside(mx, my, cx - 50 - 4 - 28, by, 28, 28)) { mc.displayGuiScreen(new FriendsScreen(this)); return; }
      if (Draw.inside(mx, my, cx - 50, by, 100, 28)) {
        navigate(View.CARDS, null); // Escape on the card list comes back here
        return;
      }
      if (dev.cbui.Release.COSMETICS && Draw.inside(mx, my, cx + 50 + 4, by, 28, 28)) { mc.displayGuiScreen(new CosmeticsScreen(this)); return; }
    }
    if (button != 0) return;
    if (!overPanel(mx, my) && boxButtonClick(Cbui.hud().editorElements(), (int) (mx * zoom), (int) (my * zoom))) return;
    ghostClick(mx, my);
  }

  /**
   * The HUD boxes drawn (with their sample content) behind the card list, with a thin outline; the one under the mouse lights up and can
   * be dragged (mouse wheel resizes it). Positions are in framebuffer pixels, like the HUD editor, whatever the menu's zoom is.
   */
  private void drawHudGhost(int mx, int my, float partial) {
    float z = zoom;
    int rx = (int) (mx * z), ry = (int) (my * z);
    List<HudElement> elements = Cbui.hud().editorElements();
    if (dragging == null && overPanel(mx, my)) stripOwner = null;
    HudElement hover = dragging != null ? dragging : overPanel(mx, my) ? null : hoveredElement(elements, rx, ry);
    if (hover != null && dragging == null) {
      int wheel = takeWheel();
      if (wheel != 0) {
        history.push(Cbui.hud().modules());
        hover.scale(hover.scale() + (wheel > 0 ? .05f : -.05f));
        hover.dragEnd();
        saveCurrent();
      }
    }
    ScaledResolution resolution = new ScaledResolution(mc);
    GlStateManager.pushMatrix();
    GlStateManager.scale(1f / z, 1f / z, 1f);
    GlStateManager.pushMatrix();
    GlStateManager.scale(sf, sf, 1f);
    for (HudElement e : elements) {
      AbstractHudModule m = e.module();
      if (m == null || e.width() <= 0) continue;
      try {
        dev.cbui.font.LukaFontRenderer.menuText = false; // HUD boxes keep their in-game spot
        try { m.render(resolution, partial, true); } finally { dev.cbui.font.LukaFontRenderer.menuText = true; }
      } catch (Throwable error) {
        Cbui.reportOnce("HUD preview: " + m.name(), error);
      }
    }
    GlStateManager.popMatrix();
    GlStateManager.pushMatrix();
    GlStateManager.scale(sf, sf, 1f);
    Onyx.begin(Onyx.SCREEN);
    try {
      boolean panel = overPanel(mx, my);
      drawHudBoxes(Onyx.theme(), hudPlate(Onyx.theme()), elements, hover, panel ? -1 : rx, panel ? -1 : ry);
    } finally {
      Onyx.end();
      GlStateManager.popMatrix();
    }
    if (dragging != null) drawSnapGuides(dragging, elements);
    GlStateManager.popMatrix();
  }

  /** A press on a HUD box outside the panel starts dragging it. */
  private boolean ghostClick(int mx, int my) {
    if (overPanel(mx, my)) return false;
    List<HudElement> elements = Cbui.hud().editorElements();
    HudElement e = hoveredElement(elements, (int) (mx * zoom), (int) (my * zoom));
    hudSelected = e;
    if (e == null || e.locked()) return false;
    dragging = e;
    e.dragStart();
    dragX = mx;
    dragY = my;
    dragGrabX = mx * zoom / (float) sf - e.x();
    dragGrabY = my * zoom / (float) sf - e.y();
    pendingSnapshot = HudHistory.take(Cbui.hud().modules());
    dragMoved = false;
    return true;
  }

  private void hudClick(int mx, int my, int button) {
    List<HudElement> elements = Cbui.hud().editorElements();
    int on = hudBarAt(mx / ui(), my / ui());
    if (on != -2) {
      if (button != 0) return;
      if (on == BAR_DONE) {
        // back to where the editor was opened from (the card list, or close when the menu opened straight into it)
        saveCurrent();
        back();
      } else if (on == BAR_RESET) {
        if (!confirm("hudreset")) return; // first click: "Sure?"
        history.push(Cbui.hud().modules());
        for (HudElement e : elements) e.resetLayout();
        saveCurrent();
      } else if (on == BAR_ADD) libraryOpen = !libraryOpen;
      else if (on == BAR_UNDO) undoHud(false);
      return;
    }
    if (button == 0 && libraryClick(mx, my)) return;
    if (homeClick(mx / ui(), my / ui(), button)) return;
    if (button != 0) return;
    if (boxButtonClick(elements, mx, my)) return;
    // a corner handle of the selected box starts a resize (the opposite corner stays where it is)
    if (hudSelected != null && hudSelected.module() != null) {
      int corner = cornerAt(hudSelected, mx, my);
      if (corner >= 0 && !onAnother(elements, hudSelected, corner, mx, my)) {
        resizing = hudSelected;
        resizeS0 = resizing.scale();
        int opposite = 3 - corner;
        resizeFx = (opposite & 1) == 0 ? resizing.x() : resizing.x() + resizing.width();
        resizeFy = opposite < 2 ? resizing.y() : resizing.y() + resizing.height();
        resizeLeft = (corner & 1) == 0;
        resizeTop = corner < 2;
        resizeD0 = Math.max(4f, (float) Math.hypot(mx / (float) sf - resizeFx, my / (float) sf - resizeFy));
        pendingSnapshot = HudHistory.take(Cbui.hud().modules());
        dragMoved = false;
        return;
      }
    }
    HudElement e = hoveredElement(elements, mx, my);
    hudSelected = e;
    if (e == null || e.locked()) return;
    dragging = e;
    e.dragStart();
    dragX = mx;
    dragY = my;
    dragGrabX = mx / (float) sf - e.x();
    dragGrabY = my / (float) sf - e.y();
    pendingSnapshot = HudHistory.take(Cbui.hud().modules());
    dragMoved = false;
  }

  @Override
  protected void mouseClickMove(int mx, int my, int button, long elapsed) {
    bar.drag(my);
    if (widgetDrag != null) {
      widgetDrag.drag(mx, my);
      return;
    }
    if (sliderDrag != null) {
      sliderDrag.accept(mx);
      return;
    }
    if (picker != null) {
      picker.drag(dev.cbui.gui.onyx.Onyx.units(mx), dev.cbui.gui.onyx.Onyx.units(my));
      return;
    }
    if (view == View.HUD && resizing != null) {
      float d = (float) Math.hypot(mx / (float) sf - resizeFx, my / (float) sf - resizeFy);
      resizing.scale(resizeS0 * d / resizeD0);
      float w = resizing.width(), h = resizing.height();
      resizing.moveTo(resizeLeft ? resizeFx - w : resizeFx, resizeTop ? resizeFy - h : resizeFy);
      dragMoved = true;
    } else if ((view == View.HUD || view == View.HUB) && dragging != null) {
      // absolute: the box keeps the point you grabbed under the cursor (no drift when the box is clamped at an edge)
      dragging.moveTo(mx * zoom / (float) sf - dragGrabX, my * zoom / (float) sf - dragGrabY);
      snapAndClamp(dragging);
      dragMoved = true;
    }
  }

  @Override
  protected void mouseReleased(int mx, int my, int state) {
    if (state >= 0) bar.release();
    if (widgetDrag != null) {
      widgetDrag.release();
      widgetDrag = null;
    }
    if (sliderDrag != null) {
      Runnable end = sliderDragEnd;
      sliderDrag = null;
      sliderDragEnd = null;
      if (end != null) end.run();
      return;
    }
    if (picker != null) {
      picker.release();
      return;
    }
    if (dragging != null || resizing != null) {
      HudElement done = dragging != null ? dragging : resizing;
      dragging = null;
      resizing = null;
      done.dragEnd();
      dev.cbui.config.PerfOptions.flush();
      if (dragMoved && pendingSnapshot != null) history.pushSnapshot(pendingSnapshot);
      pendingSnapshot = null;
      dragMoved = false;
      saveCurrent();
    }
  }

  @Override
  protected void keyTyped(char c, int key) {
    try {
      if (picker != null) {
        if (!picker.key(c, key)) closePicker();
        return;
      }
      if (view == View.HUD && profileField == null && editField == null && handleHudKey(key)) return;
      if (profileField != null) {
        if (key == Keyboard.KEY_ESCAPE) {
          profileField = null;
          return;
        }
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
          commitProfileEdit();
          return;
        }
        profileField.textboxKeyTyped(c, key);
        return;
      }
      // a keybind waiting for its key: Escape cancels (the key stays), Backspace or Delete clears it to NONE
      boolean clearKey = key == Keyboard.KEY_BACK || key == Keyboard.KEY_DELETE;
      if (editing instanceof Setting.Key && editField == null) {
        if (key != Keyboard.KEY_ESCAPE) {
          ((Setting.Key) editing).set(clearKey ? 0 : key);
          saveCurrent();
        }
        editing = null;
        return;
      }
      if (editing instanceof ConfigSnapshot.Row && editField == null) {
        ConfigSnapshot.Row row = (ConfigSnapshot.Row) editing;
        if (row.kind == ConfigSnapshot.Kind.KEYBIND) {
          if (key != Keyboard.KEY_ESCAPE) setKey(row, editOriginal, clearKey ? 0 : key);
          editing = null;
          editOriginal = null;
          return;
        }
      }
      if (editField != null && editField.isFocused()) {
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
          commitEditField();
          return;
        }
        if (key == Keyboard.KEY_ESCAPE) {
          editField = null;
          editing = null;
          editOriginal = null;
          return;
        }
        editField.textboxKeyTyped(c, key);
        return;
      }
      boolean typing = view == View.CARDS && search.isFocused();
      if (view == View.CARDS && search.textboxKeyTyped(c, key)) {
        filterCards();
        return;
      }
      if (key == Keyboard.KEY_ESCAPE) {
        if (armed != null) {
          armed = null; // a waiting "SURE?" is taken back first
          return;
        }
        back(); // one level up; closes only from the top
        return;
      }
      // the key that opens the menu (Right Shift unless rebound) closes it again, from any page; not while typing,
      // where Shift is just Shift
      if (!typing && key != 0 && key == menuKeyCode() && !heldFromOpening()) {
        close();
        return;
      }
      super.keyTyped(c, key);
    } catch (Throwable error) {
      Cbui.reportOnce("module menu keyboard", error);
    }
  }

  private void beginProfileEdit(String name, boolean rename) {
    presetModal = false;
    renameProfile = rename;
    editing = name;
    profileError = "";
    profileField = new GuiTextField(31, fontRendererObj, width / 2 - 70, height / 2 - 4, 140, 16);
    profileField.setText(name == null ? "" : name);
    profileField.setFocused(true);
  }

  private void commitProfileEdit() {
    if (presetModal) {
      commitPresetEdit();
      return;
    }
    String name = profileField.getText().trim();
    try {
      ProfileFiles.ensureName(name);
      JsonObject state = Cbui.config().snapshot(Cbui.hud());
      if (renameProfile) {
        profiles.rename((String) editing, name);
        if (activeProfile.equals(editing)) setActive(name);
      } else {
        profiles.create(name, state);
        setActive(name);
      }
      profileField = null;
      editing = null;
      refreshProfiles();
    } catch (Exception error) {
      profileError = error.getMessage() == null ? "Could not save profile" : error.getMessage();
    }
  }

  private void switchProfile(String name) {
    try {
      saveCurrent();
      if (name.equals("Default")) Cbui.config().load(Cbui.hud());
      else Cbui.config().apply(Cbui.hud(), profiles.load(name));
      setActive(name);
    } catch (Exception error) {
      Cbui.reportOnce("profile switch", error);
    }
  }

  private void deleteProfile(String name) {
    try {
      profiles.delete(name);
      if (activeProfile.equals(name)) {
        setActive("Default");
        Cbui.config().load(Cbui.hud());
      }
      refreshProfiles();
    } catch (Exception error) {
      Cbui.reportOnce("profile delete", error);
    }
  }

  /** FOLDER / IMPORT: the profiles folder in the system's file browser (made first, so it can always open). */
  private void openProfilesFolder(boolean importing) {
    try {
      File dir = profiles.directory();
      if (!dir.isDirectory()) dir.mkdirs();
      dev.cbui.feature.shotchat.ShotDesktop.open(dir);
      lunarStatus = importing ? "DROP A SHARED PROFILE (.JSON) INTO THAT FOLDER, IT SHOWS UP HERE" : "OPENED YOUR PROFILES FOLDER";
    } catch (Exception error) {
      lunarStatus = "COULD NOT OPEN THE FOLDER: " + profiles.directory().getAbsolutePath();
      Cbui.reportOnce("profiles folder", error);
    }
  }

  /** SHARE: saves the latest state of the active one first, then shows the file, ready to drag into a chat. */
  private void shareProfile(String name) {
    try {
      if (name.equals(activeProfile)) saveCurrent();
      dev.cbui.feature.shotchat.ShotDesktop.reveal(profiles.file(name));
      lunarStatus = "SEND \"" + name.toUpperCase(java.util.Locale.ROOT) + ".JSON\" TO SHARE IT";
    } catch (Exception error) {
      lunarStatus = "COULD NOT OPEN THE FOLDER: " + profiles.directory().getAbsolutePath();
      Cbui.reportOnce("profile share", error);
    }
  }

  private void refreshProfiles() {
    profileNames = profiles == null ? Collections.<String>emptyList() : profiles.list();
    try {
      lunarProfiles = dev.cbui.config.ClientImport.profiles();
    } catch (Throwable error) {
      lunarProfiles = Collections.emptyList();
    }
  }

  /** Copies a Lunar profile into a new local profile and switches to it; the layout that was active stays as it was. */
  private void importLunar(String[] lunar) {
    String name = lunarProfileName(lunar[2] + " " + lunar[1]);
    try {
      saveCurrent();
      int changed = dev.cbui.config.ClientImport.apply(lunar, Cbui.hud(), Cbui.config()).changed;
      profiles.save(name, Cbui.config().snapshot(Cbui.hud()));
      setActive(name);
      refreshProfiles();
      lunarStatus = "COPIED " + changed + " MODULES INTO \"" + name.toUpperCase(java.util.Locale.ROOT) + "\"";
    } catch (Exception error) {
      lunarStatus = "COULD NOT READ THAT PROFILE";
      Cbui.reportOnce("lunar import", error);
    }
  }

  private String lunarProfileName(String display) {
    String clean = display.replaceAll("[^a-zA-Z0-9 _\\-\\[\\]]", "").trim();
    if (clean.length() > 34) clean = clean.substring(0, 34).trim();
    String name = clean;
    for (int n = 2; profileNames.contains(name); n++) name = clean + " " + n;
    return name;
  }

  /** Saves into the active profile (ConfigStore sends it to cbui.json for Default, else to the profile's file). */
  private void saveCurrent() {
    dev.cbui.feature.chat.ChatPlaceModule.save();
    if (Cbui.config() == null || Cbui.hud() == null) return;
    Cbui.config().save(Cbui.hud());
  }

  private void setActive(String name) {
    activeProfile = name;
    if (Cbui.config() != null) Cbui.config().setActiveProfile(name);
  }

  private void beginEdit(ConfigSnapshot.Row row, String text, int fx, float fy) {
    editing = row;
    editField = new GuiTextField(41, fontRendererObj, fx, (int) fy, 106, 19);
    editField.setText(text);
    editField.setFocused(true);
  }

  private void beginNativeEdit(Setting.Slider setting, int fx, float fy) {
    editing = setting;
    editField = new GuiTextField(42, fontRendererObj, fx, (int) fy, 106, 19);
    editField.setText(format(setting.get()));
    editField.setFocused(true);
  }

  private void beginNativeTextEdit(Setting.Text setting, int fx, float fy) {
    editing = setting;
    editField = new GuiTextField(44, fontRendererObj, fx, (int) fy, 106, 19);
    editField.setMaxStringLength(256);
    editField.setText(setting.get());
    editField.setFocused(true);
  }

  private void beginColorEdit(Object target, Object old, int fx, float fy) {
    editing = target;
    editOriginal = old;
    editField = new GuiTextField(43, fontRendererObj, fx, (int) fy, 106, 19);
    editField.setText(String.format("#%08X", color(old)));
    editField.setFocused(true);
  }

  private void commitEditField() {
    try {
      if (editing instanceof Setting.Slider)
        ((Setting.Slider) editing).set(Float.parseFloat(editField.getText()));
      else if (editing instanceof Setting.Text)
        ((Setting.Text) editing).set(editField.getText());
      else if (editing instanceof Setting.Color) {
        int typed = parseColor(editField.getText());
        ((Setting.Color) editing).set(typed);
        dev.cbui.config.GlobalOptions.pushRecentColor(typed);
      }
      else if (editing instanceof ConfigSnapshot.Row) {
        ConfigSnapshot.Row row = (ConfigSnapshot.Row) editing;
        Object old = editOriginal == null ? row.get() : editOriginal;
        if (row.kind == ConfigSnapshot.Kind.SLIDER || row.kind == ConfigSnapshot.Kind.NUMBER)
          row.set(typed(Double.parseDouble(editField.getText()), old));
        else if (row.kind == ConfigSnapshot.Kind.COLOR) {
          int argb = parseColor(editField.getText());
          row.set(old instanceof Color ? new Color(argb, true) : argb);
        } else row.set(editField.getText());
      }
      if (editing instanceof Setting<?>) afterChange((Setting<?>) editing);
      saveCurrent();
    } finally {
      editField = null;
      editing = null;
      editOriginal = null;
    }
  }

  /** Keeps the dragged box 3 units inside the screen and snaps its edges to other enabled boxes. */
  private void snapAndClamp(HudElement element) {
    float[] box = {element.x(), element.y(), element.width(), element.height()};
    List<float[]> others = new ArrayList<>();
    for (HudElement other : Cbui.hud().editorElements()) {
      if (other == element || !other.enabled() || other.width() <= 0) continue;
      others.add(new float[] {other.x(), other.y(), other.width(), other.height()});
    }
    float[] d = LayoutMath.snap(box, others, baseW / (float) sf, baseH / (float) sf, 3, 4);
    if (d[0] != 0 || d[1] != 0) element.moveTo(box[0] + d[0], box[1] + d[1]);
  }

  /** The press is the key that opened the menu still held down (key repeat is on here): it must not close it again. */
  private boolean heldFromOpening() {
    if (System.currentTimeMillis() - openedAt < 300) return true;
    try {
      return Keyboard.isRepeatEvent();
    } catch (Throwable ignored) {
      return false;
    }
  }

  /** The key bound to "Open luka module menu" (Right Shift by default), or 0. */
  private int menuKeyCode() {
    try {
      for (net.minecraft.client.settings.KeyBinding binding : mc.gameSettings.keyBindings)
        if ("Open luka module menu".equals(binding.getKeyDescription())) return binding.getKeyCode();
    } catch (Throwable ignored) {
    }
    return 0;
  }

  private void close() {
    dev.cbui.config.PerfOptions.flush();
    saveCurrent();
    mc.displayGuiScreen(parent);
  }

  private void fallback(String area, Throwable error) {
    Cbui.reportOnce("module menu " + area, error);
    mc.displayGuiScreen(parent);
  }

  @Override
  public boolean doesGuiPauseGame() {
    return false;
  }

  private int settingsHeight() {
    if (selected == null) return visibleCards.size() * 20 + 30;
    if (selected.nativeModule != null) {
      // the same lines drawNativeSettings draws, from the list top (panelY + 27) to below RESET MODULE
      List<Line> lines = pageLines(selected.nativeModule, 0);
      Line last = lines.get(lines.size() - 1);
      return 27 + (int) Math.ceil(last.y + last.h);
    }
    int h = 30;
    if (selected.bridgeMod == null) return h + 18;
    for (ConfigSnapshot.Section s : selected.bridgeMod.sections) {
      h += 16;
      if (!openSections.contains(s.name)) continue;
      h += rowsOf(s).size() * 23;
      if (supportedRows(s).size() > ROW_LIMIT + 1) h += 24;
    }
    return h;
  }

  /** Where the bar just drawn stands. */
  private float barAt;

  private void drawScrollbar(int max, float value, int y, int h) {
    float thumb = Math.max(18, h * h / (float) (h + max));
    value = barAt = bar.place(layout.panelX + layout.panelWidth - 9, y, 9, h, thumb, value, max);
    if (max <= 0) return;
    float top = y + (h - thumb) * (value / max);
    Draw.rounded(
        layout.panelX + layout.panelWidth - 5,
        y + 3,
        layout.panelX + layout.panelWidth - 3,
        y + h - 3,
        1,
        0x40342D3B);
    Draw.rounded(
        layout.panelX + layout.panelWidth - 6,
        top,
        layout.panelX + layout.panelWidth - 2,
        top + thumb,
        2,
        RED);
  }

  private static boolean hit(int mx, int my, int x, float y, int w, int h) {
    return Draw.inside(mx, my, x, y, w, h);
  }

  private static float clamp(float v, float min, float max) {
    return Math.max(min, Math.min(max, v));
  }

  private static double sliderValue(int mx, float x, float w, double min, double max) {
    return min + Math.max(0, Math.min(1, (mx - x) / w)) * (max - min);
  }

  private static String format(double v) {
    return Math.abs(v - Math.rint(v)) < .0001
        ? String.valueOf((int) v)
        : String.format(Locale.ROOT, "%.2f", v);
  }

  private static double number(Object v) {
    return v instanceof Number ? ((Number) v).doubleValue() : 0;
  }

  private static int color(Object v) {
    return v instanceof Color
        ? ((Color) v).getRGB()
        : v instanceof Number ? ((Number) v).intValue() : 0xFFFFFFFF;
  }

  private static int hue(int old, float position) {
    int alpha = old >>> 24;
    return alpha << 24 | (Color.HSBtoRGB(clamp(position, 0, 1), .78f, 1f) & 0xFFFFFF);
  }

  private static Object typed(double value, Object old) {
    if (old instanceof Integer) return (int) Math.round(value);
    if (old instanceof Float) return (float) value;
    if (old instanceof Long) return Math.round(value);
    return value;
  }

  private static String valueText(Object v) {
    return v == null ? "NONE" : String.valueOf(v);
  }

  private static int parseColor(String text) {
    String clean = text.trim().replace("#", "");
    if (clean.length() == 6) clean = "FF" + clean;
    if (clean.length() != 8) throw new IllegalArgumentException("Use #RRGGBB or #AARRGGBB");
    return (int) Long.parseLong(clean, 16);
  }

  private static String keyName(Object value) {
    try {
      if (value instanceof Number) {
        int key = ((Number) value).intValue();
        if (key < 0) return net.minecraft.client.resources.I18n.format("key.mouseButton", key + 101);
        return key == 0 ? "NONE" : Keyboard.getKeyName(key);
      }
      Method getter = value.getClass().getMethod("getKeyCodes");
      int[] keys = (int[]) getter.invoke(value);
      return keys.length == 0 ? "NONE" : Keyboard.getKeyName(keys[0]);
    } catch (Throwable ignored) {
      return valueText(value);
    }
  }

  private static void setKey(ConfigSnapshot.Row row, Object old, int key) throws Exception {
    if (old instanceof Number) {
      row.set(typed(key, old));
      return;
    }
    try {
      Method setter = old.getClass().getMethod("setKeyCodes", int[].class);
      setter.invoke(old, (Object) (key == 0 ? new int[0] : new int[] {key}));
      row.set(old);
      return;
    } catch (NoSuchMethodException ignored) {
    }
    int[] mouse = (int[]) old.getClass().getMethod("getMouseBtns").invoke(old);
    byte mods = ((Number) old.getClass().getMethod("getMods").invoke(old)).byteValue();
    long duration = ((Number) old.getClass().getMethod("getDurationNanos").invoke(old)).longValue();
    for (Constructor<?> constructor : old.getClass().getConstructors()) {
      Class<?>[] p = constructor.getParameterTypes();
      if (p.length == 5 && p[0] == int[].class && p[1] == int[].class) {
        row.set(
            constructor.newInstance(
                key == 0 ? new int[0] : new int[] {key}, mouse, mods, duration, null));
        return;
      }
    }
  }

  private static void cycle(ConfigSnapshot.Row row, Object old) {
    if (row.options.isEmpty()) return;
    int i = old instanceof Number ? ((Number) old).intValue() : row.options.indexOf(valueText(old));
    i = (i + 1) % row.options.size();
    row.set(old instanceof Number ? typed(i, old) : row.options.get(i));
  }

  private static String ellipsize(String text, int width) {
    if (text == null) return "";
    if (Fonts.screen().getStringWidth(text) <= width) return text;
    String out = text;
    while (out.length() > 1 && Fonts.screen().getStringWidth(out + "...") > width)
      out = out.substring(0, out.length() - 1);
    return out + "...";
  }

  private static final class Card implements ModuleSearch.Entry {
    final String name, category, search, initials;
    final AbstractHudModule nativeModule;
    final ConfigSnapshot.Mod bridgeMod;

    Card(AbstractHudModule module, String category) {
      nativeModule = module;
      bridgeMod = null;
      name = module.name();
      this.category = category;
      StringBuilder s = new StringBuilder(name);
      // the names of the module's own rows (UI review 2026-12-03: not the box rows every HUD card shares, like Text
      // shadow, and not hints, which made "shadow" bring up 28 cards; those rows are found in the list under "In
      // settings" instead)
      List<Setting<?>> shown = new ArrayList<>(module.basicSettings());
      shown.addAll(module.advancedSettings());
      for (Setting<?> setting : shown)
        if (!module.isCommon(setting)) s.append(' ').append(setting.name());
      if (module instanceof dev.cbui.feature.FeatureModule) s.append(' ').append(((dev.cbui.feature.FeatureModule) module).searchWords());
      search = s.toString();
      initials = initials(name);
    }

    Card(ConfigSnapshot.Mod mod) {
      nativeModule = null;
      bridgeMod = mod;
      name = mod.name;
      category = "MODS";
      StringBuilder s = new StringBuilder(name).append(' ').append(mod.category);
      for (ConfigSnapshot.Section section : mod.sections) {
        s.append(' ').append(section.name);
        for (ConfigSnapshot.Row row : section.rows)
          if (row.display() != ConfigSnapshot.Display.HIDDEN) s.append(' ').append(row.label);
      }
      search = s.toString();
      initials = initials(name);
    }

    public String searchText() {
      return search;
    }

    public String category() {
      return category;
    }

    public String name() {
      return name;
    }

    boolean toggleable() {
      return nativeModule != null;
    }

    void toggle() {
      try {
        if (nativeModule != null) nativeModule.enabled(!nativeModule.userEnabled());
      } catch (Throwable error) {
        Cbui.reportOnce("HUD toggle: " + name, error);
      }
    }

    /** The server has switched this mod off: the card shows the player's own switch but says so. */
    boolean serverBlocked() {
      return nativeModule != null && nativeModule.serverBlocked();
    }

    boolean enabled() {
      if (nativeModule != null) return nativeModule.userEnabled();
      for (ConfigSnapshot.Section s : bridgeMod.sections)
        for (ConfigSnapshot.Row r : s.rows)
          if (r.kind == ConfigSnapshot.Kind.TOGGLE
              && (r.id.toLowerCase(Locale.ROOT).contains("enable")
                  || r.label.toLowerCase(Locale.ROOT).contains("enable")))
            return Boolean.TRUE.equals(r.get());
      return false;
    }

    private static String initials(String name) {
      StringBuilder out = new StringBuilder();
      for (String word : name.split("\\s+"))
        if (!word.isEmpty() && out.length() < 2) out.append(Character.toUpperCase(word.charAt(0)));
      return out.length() == 0 ? "?" : out.toString();
    }
  }
}
