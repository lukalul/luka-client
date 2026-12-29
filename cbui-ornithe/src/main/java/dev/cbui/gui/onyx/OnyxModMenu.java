package dev.cbui.gui.onyx;

import dev.cbui.Cbui;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Setting;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.GameSettings;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * The luka menu (right shift) in the Onyx look, as idek draws it: one panel; on its left the logo and the sections
 * ("Mods" folding open and shut over its categories, then Settings and the HUD editor), on its right the search and the
 * cards, a card's settings or the client settings. The values are the HUD modules' own settings, saved as before.
 */
public final class OnyxModMenu extends GuiScreen {
  private static final net.minecraft.util.ResourceLocation LOGO = new net.minecraft.util.ResourceLocation("cbui", "logo_mark.png");
  private enum View { MODS, CARD, SETTINGS, PROFILES, CHANGED }

  /** Kinds of list entries that are not settings. */
  private static final int PRESET = 1, PROFILE = 2, IMPORT = 3, SERVERS = 4;

  /** Modules kept on the General tab instead of having a card (name, heading). */
  private static final String[][] SETTINGS_HOME = {
      {"Numerical Enchantments", "Numerical Enchantments"},
      {"Raw Input", "Raw Input"},
      {"Scroll Tweaks", "Scroll Tweaks"},
      {"SoundTweaks", "Sound Tweaks"},
      {"Auto Reconnect", "Auto Reconnect"},
      {"Confirm Disconnect", "Confirm Disconnect"},
      {"Auto Center Inventory", "Auto center inventory"},
      {"Screenshot Message Enhancer", "Screenshots"},
      {"Discord Status", "Discord Status"},
      {"Luka Online", "Luka Online"},
  };

  private static final String[] CATEGORIES = {"HUD", "UTILITY", "VISUALS", "MODS"};
  private static final String[] TABS = {"HUD look", "Menus", "General"};
  /** The Menus tab's names for {@link Onyx#THEMES} and for the background blur strengths. */
  private static final String[] KEY_OPENS = {"HUD and buttons", "Mod list"};
  private static final String[] THEME_NAMES = {"luka", "Onyx", "Midnight", "Ocean", "Rose", "Forest", "Sunset", "Paper"};
  private static final String[] BLUR_NAMES = {"Off", "Light", "Medium", "Strong"};

  /** A line of a page: a setting with the heading it is shown under. */
  private static final class Row {
    final Setting<?> s;
    final String group;
    final boolean folded;
    /** The module this row switches on and off (a module kept on the General tab), or null. */
    final AbstractHudModule switches;
    /** A row that is a button (label, what it does). */
    final String button;
    final Runnable action;
    /** A style preset, profile or another client's profile ({@link #PRESET}...): its name, or null for a setting row. */
    final String entry;
    final int kind;
    /** Another client's profile: {file, name, client}. */
    final String[] other;

    Row(Setting<?> s, String group, boolean folded, AbstractHudModule switches) {
      this.s = s; this.group = group == null ? "" : group; this.folded = folded; this.switches = switches; this.button = null; this.action = null;
      this.entry = null; this.kind = 0; this.other = null;
    }

    Row(String label, String button, String group, Runnable action) {
      this.s = new Setting.Toggle(label, false); this.group = group; this.folded = false; this.switches = null; this.button = button; this.action = action;
      this.entry = null; this.kind = 0; this.other = null;
    }

    Row(String entry, int kind, String group, String[] other) {
      this.s = new Setting.Toggle(entry, false); this.group = group; this.folded = false; this.switches = null; this.button = null; this.action = null;
      this.entry = entry; this.kind = kind; this.other = other;
    }
  }

  private static final class Hit {
    final float x, y, w, h;
    final Runnable action;
    /** The mod whose card this is, or null. */
    AbstractHudModule mod;
    Hit(float x, float y, float w, float h, Runnable action) { this.x = x; this.y = y; this.w = w; this.h = h; this.action = action; }
  }

  private final GuiScreen parent;
  /** -1 Favourites, 0 All, 1 Enabled, then {@link #CATEGORIES} (those with cards). */
  private int category;
  private View view = View.MODS;
  private AbstractHudModule card;
  private int tab;
  private String search = "";
  private boolean searching;
  /** The whole search text is selected (Ctrl+A): the next key replaces or clears it. */
  private boolean searchAll;
  private float scroll, scrollTo, listH, room = 1;
  /** The scroll bar while held: where on the bar it was taken ({@code -1}: not held), and the bar as last drawn. */
  private float barGrab = -1, barY, barRoom, barH;
  private List<Hit> hits = new ArrayList<>();
  private List<Row> rows = new ArrayList<>();
  /** A slider being dragged: its row and track. */
  private int drag = -1;
  private float dragX, dragW;
  private int listening = -1, typing = -1, palette = -1;
  /** The colour wheel of row {@link #palette} while it is open. */
  private ColourWheel picker;
  private String typed = "";
  /** The number box of row {@link #typing} when that is a slider, the value it had, and the boxes on screen (Tab). */
  private final ValueBox box = new ValueBox();
  private float boxWas;
  private final List<Integer> boxes = new ArrayList<>();
  private long resetArmed;
  /** What was opened (true) or closed (false) by hand on this page: sections by title, switches by name. */
  private final Map<String, Boolean> openState = new HashMap<>();
  /** The page's rows in their places ({@link PageLayout}); {@code could}: rows listed at all (a card's page only). */
  private List<PageLayout.Section> page = PageLayout.none();
  private boolean[] could;
  /** The chosen group of a page that shows one at a time (which hitbox, which crosshair). */
  private String pageTab = "";
  /** "Find a setting" on a mod's page. */
  private String find = "";
  private boolean finding;
  private final Map<String, Float> switches = new HashMap<>();
  private float px, py, restX, restY;
  /**
   * Where the panel was moved to (drag any empty part of it), from the centre. Kept until the game closes, so the
   * menu opens where it was left; a double click on an empty part puts it back in the middle.
   */
  private static float offX, offY;
  private boolean moving;
  private float moveFromX, moveFromY, offFromX, offFromY;
  private long lastGrab;
  private Hit panelHit;
  private long restSince, opened, last;
  private Style style;
  /** The name box: {@link #PRESET} or {@link #PROFILE} while open, 0 when closed. */
  private int naming;
  /** The entry being renamed, or null for a new one. */
  private String renaming;
  private String nameText = "", nameError = "";
  /** A delete waiting for its second press ("kind:name") and when it was armed. */
  private String armed = "";
  private long armedAt;
  /** A line under the profiles list (what the last action did). */
  private String status = "";
  private dev.cbui.config.ProfileFiles profiles;
  private List<String> profileNames = Collections.emptyList();
  private long profileScan;

  /** The HUD look tab's rows that are not module copies. */
  private static final class Style {
    Setting.Toggle shadow, animations, expert;
    Setting.Choice font, look;
    Setting.Toggle achievements, shiftTab;
    List<Setting<?>> copies = Collections.emptyList();
    /** The Menus tab (saved in config/cbui/onyx.json, see {@link Onyx#theme()}). */
    Setting.Choice theme, blur, gameMenus, pauseMenu, pause, key, home, titleButtons, titleScene;
    Setting.Toggle titleServers, cosmetics;
    Setting.Toggle ownAccent;
    Setting.Color accent;
    Setting.Slider opacity, radius, size;
  }

  public OnyxModMenu(GuiScreen parent) {
    this.parent = parent;
  }

  /**
   * Opens the menu on a Settings tab ("HUD_look", "Menus", "General" or its number), over the current screen. Test
   * aid: {@code callstatic dev.cbui.gui.onyx.OnyxModMenu openSettings Menus}.
   */
  public static String openSettings(String which) {
    int n = -1;
    for (int i = 0; i < TABS.length; i++) if (TABS[i].equalsIgnoreCase(String.valueOf(which).trim().replace('_', ' '))) n = i;
    if (n < 0) {
      try { n = Integer.parseInt(String.valueOf(which).trim()); } catch (NumberFormatException ignored) { n = 0; }
    }
    n = Math.max(0, Math.min(TABS.length - 1, n));
    net.minecraft.client.Minecraft game = net.minecraft.client.Minecraft.getMinecraft();
    OnyxModMenu menu = new OnyxModMenu(game.currentScreen);
    game.displayGuiScreen(menu);
    menu.tab = n;
    menu.go(View.SETTINGS);
    return "settings tab " + TABS[n];
  }

  /** Opened from the menu key's screen: closing goes to the game, "HUD editor" back to that screen. */
  private boolean toGame;
  /** The page the menu was opened on; Escape there closes it. */
  private View first = View.MODS;

  /** The mods or the settings, from the menu key's screen. */
  public static OnyxModMenu fromHome(GuiScreen home, boolean settings) {
    OnyxModMenu menu = new OnyxModMenu(home);
    menu.toGame = true;
    if (settings) menu.first = View.SETTINGS;
    return menu;
  }

  /** A mod's own page, from its box in the HUD editor; Escape goes back there. */
  public static GuiScreen cardOf(GuiScreen editor, AbstractHudModule m) {
    OnyxModMenu menu = new OnyxModMenu(editor);
    menu.openFirst = m;
    menu.first = View.CARD;
    return menu;
  }

  private AbstractHudModule openFirst;

  /** Opens the menu on a card's page by the card's name. Test aid: {@code callstatic dev.cbui.gui.onyx.OnyxModMenu openCard Jump_Reset} (underscores stand for spaces). */
  public static String openCard(String name) {
    for (AbstractHudModule m : modules()) {
      if (!m.name().equalsIgnoreCase(String.valueOf(name).replace('_', ' ').trim())) continue;
      net.minecraft.client.Minecraft game = net.minecraft.client.Minecraft.getMinecraft();
      OnyxModMenu menu = new OnyxModMenu(game.currentScreen);
      game.displayGuiScreen(menu);
      menu.openMod(m);
      return "card " + m.name();
    }
    return "no card " + name;
  }

  // ---- data ----

  private static List<AbstractHudModule> modules() {
    return Cbui.hud() == null ? Collections.<AbstractHudModule>emptyList() : Cbui.hud().modules();
  }

  private static boolean livesInSettings(AbstractHudModule m) {
    for (String[] home : SETTINGS_HOME) if (home[0].equals(m.name())) return true;
    return false;
  }

  public static String categoryOf(AbstractHudModule m) {
    if (m instanceof dev.cbui.feature.FeatureModule) return ((dev.cbui.feature.FeatureModule) m).category();
    if (m.name().equals("Toggle sprint")) return "UTILITY";
    if (m.name().equals("Menu Blur")) return "VISUALS";
    return "HUD";
  }

  private static String title(String s) {
    if (s.equals("HUD")) return s;
    if (s.equals("MODS")) return "Server"; // what the servers themselves switch (waypoints, cooldowns, team marks)
    String lower = s.toLowerCase(Locale.ROOT);
    return lower.isEmpty() ? lower : Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
  }

  private static final java.util.Map<String, net.minecraft.util.ResourceLocation> ICONS = new java.util.HashMap<>();

  /** The mod's designed icon (assets/cbui/icons/onyx/<name>.png, white on clear) when there is one, else null (initials). */
  private static net.minecraft.util.ResourceLocation designedIcon(String name) {
    if (ICONS.containsKey(name)) return ICONS.get(name);
    String slug = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
    String path = "icons/onyx/" + slug + ".png";
    net.minecraft.util.ResourceLocation loc = null;
    try (java.io.InputStream in = OnyxModMenu.class.getResourceAsStream("/assets/cbui/" + path)) {
      if (in != null) loc = new net.minecraft.util.ResourceLocation("cbui", path);
    } catch (Throwable ignored) {
      // no icon: the initials
    }
    ICONS.put(name, loc);
    return loc;
  }

  private static final java.util.Set<net.minecraft.util.ResourceLocation> SMOOTHED = new java.util.HashSet<>();

  /** Icons are drawn smaller than their pictures: linear filtering instead of the game's blocky one, set once per texture. */
  private static void smooth(net.minecraft.util.ResourceLocation pic) {
    if (!SMOOTHED.add(pic)) return;
    net.minecraft.client.Minecraft.getMinecraft().getTextureManager().bindTexture(pic);
    org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER, org.lwjgl.opengl.GL11.GL_LINEAR);
    org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER, org.lwjgl.opengl.GL11.GL_LINEAR);
  }

  private static String initials(String name) {
    StringBuilder out = new StringBuilder();
    for (String word : name.split("\\s+")) if (!word.isEmpty() && out.length() < 2) out.append(Character.toUpperCase(word.charAt(0)));
    return out.length() == 0 ? "?" : out.toString();
  }

  private List<AbstractHudModule> allCards() {
    List<AbstractHudModule> out = new ArrayList<>();
    for (AbstractHudModule m : modules()) if (m.visible() && !livesInSettings(m)) out.add(m);
    // a card only moves when its star is pressed: the rest of the order is worked out when the list opens or another one is picked
    List<String> stars = names("favouriteMods");
    Collections.sort(out, (a, b) -> {
      boolean s = stars.contains(a.name());
      if (s != stars.contains(b.name())) return s ? -1 : 1;
      int x = place(a), y = place(b);
      return x != y ? Integer.compare(x, y) : a.name().compareToIgnoreCase(b.name());
    });
    return out;
  }

  private static final String[] SORTS = {"A to Z", "Enabled first", "Recently used"};
  private final Map<String, Integer> places = new HashMap<>();

  private int place(AbstractHudModule m) {
    Integer at = places.get(m.name());
    return at == null ? 1000 : at;
  }

  private static int sort() {
    return Math.max(0, Math.min(SORTS.length - 1, (int) OnyxOptions.number("modSort", 0)));
  }

  /** Works out where the cards stand. */
  private void rank() {
    places.clear();
    int by = sort();
    if (by == 1) for (AbstractHudModule m : modules()) places.put(m.name(), m.userEnabled() ? 0 : 1);
    else if (by == 2) for (String name : names("recentMods")) places.put(name, places.size());
  }

  private static List<String> names(String option) {
    List<String> out = new ArrayList<>();
    for (String n : OnyxOptions.text(option, "").split("\\|")) if (!n.isEmpty()) out.add(n);
    return out;
  }

  private static void used(AbstractHudModule m) {
    List<String> list = names("recentMods");
    if (!list.isEmpty() && list.get(0).equals(m.name())) return;
    list.remove(m.name());
    list.add(0, m.name());
    OnyxOptions.set("recentMods", String.join("|", list.subList(0, Math.min(40, list.size()))));
  }

  private static void favourite(AbstractHudModule m) {
    List<String> list = names("favouriteMods");
    if (!list.remove(m.name())) list.add(m.name());
    OnyxOptions.set("favouriteMods", String.join("|", list));
  }

  /** The categories that have cards. */
  private List<String> categories() {
    List<String> out = new ArrayList<>();
    List<AbstractHudModule> all = allCards();
    for (String c : CATEGORIES)
      for (AbstractHudModule m : all) if (categoryOf(m).equals(c)) { out.add(c); break; }
    return out;
  }

  private List<AbstractHudModule> cards() {
    List<String> cats = categories();
    String q = search.trim().toLowerCase(Locale.ROOT);
    List<AbstractHudModule> out = new ArrayList<>();
    List<String> stars = names("favouriteMods");
    for (AbstractHudModule m : allCards()) {
      if (category == -1 && !stars.contains(m.name())) continue;
      if (category == 1 && !m.userEnabled()) continue;
      if (category >= 2 && (category - 2 >= cats.size() || !categoryOf(m).equals(cats.get(category - 2)))) continue;
      if (!q.isEmpty() && !matches(m, q)) continue;
      out.add(m);
    }
    // what lives on the Settings page is found by its name too, with its switch on the card
    if (!q.isEmpty() && category == 0) for (AbstractHudModule m : modules()) if (m.visible() && livesInSettings(m) && (byName(m, q) || otherWords(m, q))) out.add(m);
    return out;
  }

  private static boolean otherWords(AbstractHudModule m, String q) {
    return m instanceof dev.cbui.hud.SearchWords && ((dev.cbui.hud.SearchWords) m).searchWords().toLowerCase(Locale.ROOT).contains(q);
  }

  private static boolean byName(AbstractHudModule m, String q) {
    return m.name().toLowerCase(Locale.ROOT).contains(q) || PageLayout.title(m.name()).toLowerCase(Locale.ROOT).contains(q);
  }

  private static boolean matches(AbstractHudModule m, String q) {
    if (byName(m, q) || otherWords(m, q)) return true;
    return aSetting(m, q) != null || PageLayout.plan(m.name()).about.toLowerCase(Locale.ROOT).contains(q);
  }

  /** The first setting of the mod whose name (as shown, or as it was called) has these words, or null. */
  private static String aSetting(AbstractHudModule m, String q) {
    Map<String, String> labels = PageLayout.plan(m.name()).labels;
    for (String key : PageLayout.plan(m.name()).keys.keySet()) if (key.toLowerCase(Locale.ROOT).contains(q)) return key;
    for (Setting<?> s : m.settings()) {
      if (m.isCommon(s) && !m.hasHud()) continue;
      String shown = labels.get(s.name().toLowerCase(Locale.ROOT));
      if (shown != null && shown.toLowerCase(Locale.ROOT).contains(q)) return shown;
      if (s.name().toLowerCase(Locale.ROOT).contains(q)) return shown == null ? spell(s.name()) : shown;
    }
    return null;
  }

  private List<Row> cardRows(AbstractHudModule m) {
    List<Row> out = new ArrayList<>();
    // every row; which are shown is asked each frame (a row can depend on another row's value)
    // the same order as basicSettings / advancedSettings, but hidden rows too (those leave them out)
    Setting<?> hold = m.hasHud() && !m.basicSettings().isEmpty() ? m.basicSettings().get(0) : null;
    if (hold != null) out.add(new Row(hold, hold.group(), false, null));
    for (Setting<?> s : m.settings()) if (!s.isAdvanced() && !m.isCommon(s)) out.add(new Row(s, s.group(), false, null));
    if (m.hasHud()) for (Setting<?> s : m.settings()) if (!s.isAdvanced() && m.isCommon(s) && s != hold) out.add(new Row(s, s.group(), false, null));
    for (Setting<?> s : m.settings())
      if (s.isAdvanced() && (m.hasHud() || !m.isCommon(s))) out.add(new Row(s, s.group(), true, null));
    if (m.hasHud()) out.add(new Row(new SizeSlider(m), "", false, null));
    for (Map.Entry<String, String> key : PageLayout.plan(m.name()).keys.entrySet()) {
      Setting.Key row = gameKey(key.getKey(), key.getValue(), "Also in Options > Controls");
      if (row.control() != null) out.add(new Row(row, "", false, null));
    }
    return out;
  }

  /** The size of a mod's box, as the HUD editor sets it. */
  private static final class SizeSlider extends Setting.Slider {
    private final AbstractHudModule of;

    SizeSlider(AbstractHudModule of) {
      super("Size (%)", 100, AbstractHudModule.MIN_SCALE * 100, AbstractHudModule.MAX_SCALE * 100, 5, "How big it is on your screen");
      this.of = of;
      super.set(of.scale() * 100);
    }

    @Override public void set(Float value) {
      super.set(value);
      if (of != null) of.scale(get() / 100f);
    }
  }

  /** Puts the page's rows in their places. */
  private void arrange() {
    could = null;
    if (view != View.CARD || card == null) {
      List<String> groups = new ArrayList<>();
      for (Row r : rows) groups.add(r.group);
      page = PageLayout.plain(groups);
      return;
    }
    PageLayout.Plan plan = PageLayout.plan(card.name());
    if (!plan.tabs.isEmpty() && !plan.tabs.contains(pageTab)) pageTab = plan.tabs.get(0);
    List<Setting<?>> all = new ArrayList<>();
    List<String> labels = new ArrayList<>(), groups = new ArrayList<>();
    boolean[] folded = new boolean[rows.size()], common = new boolean[rows.size()];
    Setting<?> size = null;
    for (int i = 0; i < rows.size(); i++) {
      Row r = rows.get(i);
      all.add(r.s);
      labels.add(plainLabel(r));
      groups.add(r.group);
      folded[i] = r.folded;
      common[i] = card.isCommon(r.s) || r.s instanceof SizeSlider;
      if (r.s instanceof SizeSlider) size = r.s;
    }
    PageLayout.Builder b = new PageLayout.Builder(plan, all, labels, groups, folded, common);
    page = b.build(pageTab, size);
    could = b.could;
  }

  private List<Row> tabRows(int tab) {
    List<Row> out = new ArrayList<>();
    style = new Style();
    if (tab == 0) {
      for (String name : dev.cbui.config.StylePresets.list()) out.add(new Row(name, PRESET, "Presets", null));
      out.add(new Row("Save the current style to switch back to later", "Save preset", "Presets", () -> startNaming(PRESET, null)));
      style.copies = dev.cbui.hud.GlobalStyle.build(modules());
      for (Setting<?> s : style.copies) out.add(new Row(s, s.group(), false, null));
      style.shadow = new Setting.Toggle("Text shadow", true, "Shadow on all text: chat, hotbar, tooltips and every HUD module");
      style.shadow.set(dev.cbui.config.GlobalOptions.textShadow);
      out.add(new Row(style.shadow, "Text", false, null));
      style.font = fontChoice();
      out.add(new Row(style.font, "Text", false, null));
    } else if (tab == 1) {
      appearanceRows(out);
    } else {
      out.add(new Row("Frame rate, distances and particles", "Video Settings", "Performance",
          () -> mc.displayGuiScreen(new net.minecraft.client.gui.GuiVideoSettings(this, mc.gameSettings))));
      style.achievements = new Setting.Toggle("Hide achievement popups", false, "Never show the achievement toast");
      style.achievements.set(dev.cbui.config.GlobalOptions.hideAchievements);
      out.add(new Row(style.achievements, "Popups", false, null));
      out.add(new Row(gameKey("Open this menu", "Open luka module menu", "The key for this menu (also in Options > Controls)"), "Keys", false, null));
      out.add(new Row(gameKey("Open friends", "Open friends", "A key of its own for the friends panel (also in Options > Controls)"), "Keys", false, null));
      style.shiftTab = new Setting.Toggle("Shift+Tab opens friends", true, "Shift+Tab opens the friends panel, besides the key above");
      style.shiftTab.set(OnyxFriends.shiftTab());
      out.add(new Row(style.shiftTab, "Keys", false, null));
      for (String[] home : SETTINGS_HOME) {
        AbstractHudModule module = null;
        for (AbstractHudModule m : modules()) if (m.name().equals(home[0])) module = m;
        if (module == null) continue;
        Setting.Toggle on = new Setting.Toggle("Enabled", true, "");
        on.set(module.userEnabled());
        out.add(new Row(on, home[1], false, module));
        List<Setting<?>> own = new ArrayList<>(module.basicSettings());
        if (!module.hasHud()) own.addAll(module.advancedSettings());
        for (Setting<?> s : own) out.add(new Row(s, home[1], false, null));
      }
    }
    // groups kept together, in the order they first appear
    Map<String, List<Row>> by = new LinkedHashMap<>();
    for (Row r : out) by.computeIfAbsent(r.group, g -> new ArrayList<>()).add(r);
    List<Row> merged = new ArrayList<>();
    for (List<Row> g : by.values()) merged.addAll(g);
    return merged;
  }

  /** A row for one of the game's own keys (kept in options.txt, the same key as in Options > Controls). */
  private Setting.Key gameKey(String label, String description, String tip) {
    net.minecraft.client.settings.KeyBinding found = null;
    if (mc.gameSettings != null) for (net.minecraft.client.settings.KeyBinding b : mc.gameSettings.keyBindings) if (description.equals(b.getKeyDescription())) found = b;
    final net.minecraft.client.settings.KeyBinding key = found;
    Setting.Key row = new Setting.Key(label, key == null ? 0 : key.getKeyCodeDefault(), tip);
    if (key != null) row.bind(new Setting.Key.Binding() {
      @Override public int get() { return key.getKeyCode(); }
      @Override public Object control() { return key; }
      @Override public void set(int code) {
        key.setKeyCode(code);
        net.minecraft.client.settings.KeyBinding.resetKeyBindingArrayAndHash();
        mc.gameSettings.saveOptions();
      }
    });
    return row;
  }

  private static final String[] SCENES = {"Valley", "Night", "Snow", "Canyon", "Minecraft", "Violet"};

  /** Settings > Menus, the rows of idek's tab (plus the menu animations): every Onyx screen follows them. */
  private void appearanceRows(List<Row> out) {
    out.add(new Row(style.font = fontChoice(), "Menu", false, null));
    style.look = Setting.tip(new Setting.Choice("Menu look", Onyx.glass() ? "Glass" : "Solid", "Glass", "Solid"),
        "Glass lets the game show through the menus; Solid is a plain dark panel");
    style.look.set(Onyx.glass() ? "Glass" : "Solid");
    out.add(new Row(style.look, "Menu", false, null));
    style.theme = Setting.tip(new Setting.Choice("Theme", THEME_NAMES[0], THEME_NAMES), "The menus' colours. luka is violet, Onyx black and white, Paper light");
    String chosen = OnyxOptions.text("menuTheme", "luka");
    for (int i = 0; i < Onyx.THEMES.length; i++) if (Onyx.THEMES[i].equalsIgnoreCase(chosen)) style.theme.set(THEME_NAMES[i]);
    out.add(new Row(style.theme, "Menu", false, null));
    style.gameMenus = Setting.tip(new Setting.Choice("Game menus", "luka", "luka", "Minecraft"),
        "Options, worlds, servers and the other menus of the game: luka's buttons, or the resource pack's");
    style.gameMenus.set(OnyxOptions.flag("gameMenus", true) ? "luka" : "Minecraft");
    out.add(new Row(style.gameMenus, "Menu", false, null));
    style.pauseMenu = Setting.tip(new Setting.Choice("Pause menu", "Minecraft", "Minecraft", "luka"),
        "Escape in a world: Minecraft's own menu with a Mods button, or luka's with Friends, Rejoin and the server");
    style.pauseMenu.set(dev.cbui.gui.LukaPauseMenu.plain() ? "Minecraft" : "luka");
    out.add(new Row(style.pauseMenu, "Menu", false, null));
    style.pause = Setting.tip(new Setting.Choice("Pause menu buttons", "Centre", "Centre", "Minecraft"),
        "One column in the middle, or the places Minecraft puts them");
    style.pause.set("minecraft".equalsIgnoreCase(OnyxOptions.text("pauseButtons", "luka")) ? "Minecraft" : "Centre");
    final Setting.Choice skin = style.gameMenus, pauseMenu = style.pauseMenu;
    Setting.showWhen(style.pauseMenu, () -> "luka".equals(skin.get()));
    Setting.showWhen(style.pause, () -> "luka".equals(skin.get()) && "luka".equals(pauseMenu.get()));
    out.add(new Row(style.pause, "Menu", false, null));
    style.key = Setting.tip(new Setting.Choice("Menu key opens", KEY_OPENS[0], KEY_OPENS),
        "What Right Shift (or your own key) shows in a world: your HUD to move around with Mods, Cosmetics and Settings on it, or the list of mods");
    style.key.set(KEY_OPENS[OnyxOptions.flag("menuHome", true) ? 0 : 1]);
    out.add(new Row(style.key, "Menu", false, null));
    if (dev.cbui.Release.COSMETICS) {
      style.cosmetics = new Setting.Toggle("Cosmetics button", true, "On the menu key's screen and in this menu. Hidden, the cosmetics you wear stay on");
      style.cosmetics.set(cosmeticsShown());
      out.add(new Row(style.cosmetics, "Menu", false, null));
    }
    style.animations = new Setting.Toggle("Menu animations", true, "Fades and the opening animation of this menu");
    style.animations.set(dev.cbui.config.GlobalOptions.menuAnimations);
    out.add(new Row(style.animations, "Menu", false, null));
    style.expert = new Setting.Toggle("Expert mode", false, "Opens every hidden setting, adds a page with everything you changed, and shows what each HUD box costs");
    style.expert.set(expert());
    out.add(new Row(style.expert, "Menu", false, null));

    style.home = Setting.tip(new Setting.Choice("Home screen", "luka", "luka", "Minecraft"),
        "Minecraft: the game's own title screen, with luka's mark in the corner. Click the mark for mods, accounts and replays");
    style.home.set(dev.cbui.gui.VanillaHome.on() ? "Minecraft" : "luka");
    out.add(new Row(style.home, "Title screen", false, null));
    final Setting.Choice home = style.home;
    style.titleButtons = new Setting.Choice("Buttons", "Centre", "Centre", "Left");
    Setting.showWhen(style.titleButtons, () -> "luka".equals(home.get()));
    style.titleButtons.set("left".equalsIgnoreCase(OnyxOptions.text("titleButtons", "centre")) ? "Left" : "Centre");
    out.add(new Row(style.titleButtons, "Title screen", false, null));
    style.titleServers = new Setting.Toggle("Servers", true, "The first three of your server list under the buttons");
    style.titleServers.set(OnyxOptions.flag("titleServers", true));
    Setting.showWhen(style.titleServers, () -> "luka".equals(home.get()));
    out.add(new Row(style.titleServers, "Title screen", false, null));
    style.titleScene = Setting.tip(new Setting.Choice("Background", SCENES[0], SCENES), "Also behind the game's menus while you are in no world. Minecraft shows the game's own, or your resource pack's");
    for (String scene : SCENES) if (scene.equalsIgnoreCase(OnyxOptions.text("titleScene", SCENES[0]))) style.titleScene.set(scene);
    out.add(new Row(style.titleScene, "Title screen", false, null));

    style.ownAccent = new Setting.Toggle("Own accent colour", false, "Use the colour below for buttons, switches and highlights instead of the theme's");
    style.ownAccent.set(OnyxOptions.flag("menuOwnAccent", false));
    out.add(new Row(style.ownAccent, "Accent", false, null));
    style.accent = new Setting.Color("Accent colour", Onyx.DEFAULT_ACCENT);
    style.accent.set(0xFF000000 | OnyxOptions.colour("menuAccent", Onyx.DEFAULT_ACCENT));
    final Setting.Toggle own = style.ownAccent;
    Setting.showWhen(style.accent, own::get);
    out.add(new Row(style.accent, "Accent", false, null));

    style.opacity = new Setting.Slider("Panel opacity", 100, 20, 100, 5, "How see-through the panels are (percent of the theme's own)");
    style.opacity.set(OnyxOptions.number("menuOpacity", 100));
    out.add(new Row(style.opacity, "Panels", false, null));
    style.radius = new Setting.Slider("Corner roundness", 14, 0, 24, 1, "The corner radius of panels, cards and buttons");
    style.radius.set(OnyxOptions.number("menuRadius", 14));
    out.add(new Row(style.radius, "Panels", false, null));
    style.blur = Setting.tip(new Setting.Choice("Background blur", BLUR_NAMES[0], BLUR_NAMES),
        "How much the game behind menus is blurred (the Menu Blur mod)");
    AbstractHudModule blurMod = Cbui.hud() == null ? null : Cbui.hud().find("Menu Blur");
    style.blur.set(blurMod == null || !blurMod.userEnabled() ? BLUR_NAMES[0] : BLUR_NAMES[dev.cbui.render.GuiBlur.level() - 1]);
    out.add(new Row(style.blur, "Panels", false, null));

    style.size = new Setting.Slider("Menu size", 100, 70, 150, 5, "The size of these menus, in percent");
    style.size.set(OnyxOptions.number("menuScale", 100));
    out.add(new Row(style.size, "Panels", false, null));
  }

  /** An Appearance row's change, kept in onyx.json ({@code live}: shown at once, written when the drag ends). */
  private boolean appearance(Setting<?> s, boolean live) {
    if (style == null || view != View.SETTINGS || tab != 1) return false;
    if (s == style.opacity) put("menuOpacity", String.valueOf(Math.round(style.opacity.get())), live);
    else if (s == style.radius) put("menuRadius", String.valueOf(Math.round(style.radius.get())), live);
    else if (s == style.accent) put("menuAccent", String.format("#%08X", style.accent.get()), live);
    else if (live) return false;
    else if (s == style.look) OnyxOptions.set("menuLook", style.look.get().toLowerCase(Locale.ROOT));
    else if (s == style.gameMenus) OnyxOptions.set("gameMenus", String.valueOf("luka".equals(style.gameMenus.get())));
    else if (s == style.pauseMenu) OnyxOptions.set("pauseMenu", "luka".equals(style.pauseMenu.get()) ? "luka" : "minecraft");
    else if (s == style.pause) OnyxOptions.set("pauseButtons", "Minecraft".equals(style.pause.get()) ? "minecraft" : "luka");
    else if (s == style.key) OnyxOptions.set("menuHome", String.valueOf(KEY_OPENS[0].equals(style.key.get())));
    else if (s == style.theme) OnyxOptions.set("menuTheme", Onyx.THEMES[Math.max(0, java.util.Arrays.asList(THEME_NAMES).indexOf(style.theme.get()))]);
    else if (s == style.cosmetics) OnyxOptions.set("cosmeticsButton", String.valueOf(style.cosmetics.get()));
    else if (s == style.home) OnyxOptions.set("homeScreen", "Minecraft".equals(style.home.get()) ? "minecraft" : "luka");
    else if (s == style.titleButtons) OnyxOptions.set("titleButtons", style.titleButtons.get().toLowerCase(Locale.ROOT));
    else if (s == style.titleServers) OnyxOptions.set("titleServers", String.valueOf(style.titleServers.get()));
    else if (s == style.titleScene) OnyxOptions.set("titleScene", style.titleScene.get().toLowerCase(Locale.ROOT));
    else if (s == style.expert) OnyxOptions.set("expert", String.valueOf(style.expert.get()));
    else if (s == style.animations) dev.cbui.config.GlobalOptions.menuAnimations = style.animations.get();
    else if (s == style.ownAccent) OnyxOptions.set("menuOwnAccent", String.valueOf(style.ownAccent.get()));
    else if (s == style.size) OnyxOptions.set("menuScale", String.valueOf(Math.round(style.size.get())));
    else if (s == style.blur) {
      int level = java.util.Arrays.asList(BLUR_NAMES).indexOf(style.blur.get());
      AbstractHudModule blurMod = Cbui.hud() == null ? null : Cbui.hud().find("Menu Blur");
      if (level > 0) OnyxOptions.set("menuBlur", String.valueOf(level + 1));
      if (blurMod != null && blurMod.userEnabled() != level > 0) blurMod.enabled(level > 0);
      dev.cbui.render.GuiBlur.restart();
    } else return false;
    return true;
  }

  private static Setting.Choice fontChoice() {
    return Setting.tip(new Setting.Choice("Font", dev.cbui.config.GlobalOptions.uiFont == 0 ? "luka" : "Minecraft", "luka", "Minecraft"),
        "Menus and HUD. A module's own Minecraft font switch still wins");
  }

  private static void put(String key, String value, boolean live) {
    if (live) OnyxOptions.setLive(key, value);
    else OnyxOptions.set(key, value);
  }

  private dev.cbui.config.ProfileFiles profiles() {
    if (profiles == null) profiles = new dev.cbui.config.ProfileFiles(new java.io.File(mc.mcDataDir, "config/cbui/profiles"));
    return profiles;
  }

  /** A profile code was on the clipboard when the page opened: "Paste code" is the main button then. */
  private boolean codeReady;

  /** The Profiles page: Default and the saved profiles, then the other clients' ones that can be copied. */
  private List<Row> profileRows() {
    List<Row> out = new ArrayList<>();
    profileNames = profiles().list();
    profileScan = System.currentTimeMillis();
    codeReady = dev.cbui.config.ProfileCode.in(GuiScreen.getClipboardString());
    out.add(new Row("Default", PROFILE, "Your profiles", null));
    for (String name : profileNames) out.add(new Row(name, PROFILE, "Your profiles", null));
    List<String[]> others;
    try {
      others = dev.cbui.config.ClientImport.profiles();
    } catch (Throwable error) {
      others = Collections.emptyList();
    }
    for (String[] o : others) out.add(new Row(o[1], IMPORT, "Copy from " + o[2], o));
    return out;
  }

  /** Expert mode: every hidden row open, the Changed page, what each HUD box costs. */
  private static boolean expert() {
    return OnyxOptions.flag("expert", false);
  }

  /** The Changed page: every setting that differs from luka's own value, under its mod. */
  private List<Row> changedRows() {
    List<Row> out = new ArrayList<>();
    for (AbstractHudModule m : modules())
      for (Setting<?> s : m.settings())
        if (s.widget() == null && s.get() != null && !s.get().equals(s.defaultValue())) out.add(new Row(s, m.name(), false, null));
    return out;
  }

  /** The Changed page as text, for a message or a note. */
  private void copyChanged() {
    StringBuilder out = new StringBuilder("luka " + OnyxMainMenu.version() + ", profile " + activeProfile());
    String group = null;
    for (Row r : changedRows()) {
      if (!r.group.equals(group)) out.append("\n\n").append(group = r.group);
      Object v = r.s.get();
      out.append("\n  ").append(r.s.name()).append(": ").append(r.s instanceof Setting.Slider ? numberText((Setting.Slider) r.s, (Float) v)
          : r.s instanceof Setting.Color ? String.format("#%08X", (Integer) v) : r.s instanceof Setting.Key ? keyText(((Setting.Key) r.s).code()) : String.valueOf(v));
    }
    GuiScreen.setClipboardString(out.toString());
    status = "Copied";
  }

  /** The current page's rows again (after a preset, profile or list change), keeping the scroll. */
  private void reload() {
    rows = view == View.CARD && card != null ? cardRows(card) : view == View.SETTINGS ? tabRows(tab) : view == View.PROFILES ? profileRows() : view == View.CHANGED ? changedRows() : new ArrayList<Row>();
    arrange();
    drag = listening = typing = palette = -1;
  }

  // ---- presets and profiles ----

  private void startNaming(int kind, String name) {
    naming = kind;
    renaming = name;
    nameText = name == null ? "" : name;
    if (kind == SERVERS) {
      nameText = dev.cbui.config.ServerProfiles.of(name);
      if (nameText.isEmpty()) nameText = dev.cbui.config.ServerProfiles.here();
    }
    nameError = "";
    searching = false;
  }

  private void commitName() {
    String name = nameText.trim();
    try {
      if (naming == SERVERS) {
        dev.cbui.config.ServerProfiles.set(renaming, name);
      } else if (naming == PRESET) {
        dev.cbui.config.ProfileFiles.ensureName(name, "Preset");
        if (renaming != null) dev.cbui.config.StylePresets.rename(renaming, name);
        else dev.cbui.config.StylePresets.create(name, modules());
      } else {
        dev.cbui.config.ProfileFiles.ensureName(name);
        if (renaming != null) {
          profiles().rename(renaming, name);
          dev.cbui.config.ServerProfiles.renamed(renaming, name);
          if (renaming.equals(activeProfile())) setActive(name);
        } else {
          save();
          profiles().create(name, Cbui.config().snapshot(Cbui.hud()));
          setActive(name);
        }
      }
      naming = 0;
      reload();
    } catch (Exception error) {
      nameError = error.getMessage() == null ? "Could not save that name" : error.getMessage();
    }
  }

  private static String activeProfile() {
    String a = dev.cbui.config.ConfigStore.activeProfile();
    return a == null || a.isEmpty() ? "Default" : a;
  }

  private static void setActive(String name) {
    if (Cbui.config() != null) Cbui.config().setActiveProfile(name);
  }

  private void applyPreset(String name) {
    try {
      dev.cbui.config.StylePresets.apply(name, modules());
      save();
    } catch (Throwable error) {
      Cbui.reportOnce("style preset apply", error);
    }
    reload();
  }

  private void deletePreset(String name) {
    try {
      dev.cbui.config.StylePresets.delete(name);
    } catch (Throwable error) {
      Cbui.reportOnce("style preset delete", error);
    }
    reload();
  }

  private void switchProfile(String name) {
    if (name.equals(activeProfile()) || Cbui.config() == null || Cbui.hud() == null) return;
    try {
      dev.cbui.config.ServerProfiles.switchTo(name);
      dev.cbui.config.ServerProfiles.chosen();
      status = "Switched to " + name;
    } catch (Exception error) {
      status = "Could not load " + name;
      Cbui.reportOnce("profile switch", error);
    }
  }

  private void deleteProfile(String name) {
    try {
      profiles().delete(name);
      dev.cbui.config.ServerProfiles.deleted(name);
      if (name.equals(activeProfile())) {
        setActive("Default");
        Cbui.config().load(Cbui.hud());
      }
      status = "Deleted " + name;
    } catch (Exception error) {
      Cbui.reportOnce("profile delete", error);
    }
    reload();
  }

  /** The profile as a code on the clipboard, to paste into a chat. */
  private void shareProfile(String name) {
    try {
      if (name.equals(activeProfile())) save();
      com.google.gson.JsonObject saved = name.equals("Default")
          ? dev.cbui.config.JsonFiles.read(new java.io.File(mc.mcDataDir, "config/cbui.json")) : profiles().load(name);
      String code = dev.cbui.config.ProfileCode.write(name, saved, modules());
      GuiScreen.setClipboardString(code);
      status = code.length() <= dev.cbui.config.ProfileCode.ONE_MESSAGE ? "Code copied. Send it to a friend, they press Paste code here"
          : "Code copied. It is too long for one Discord message, so Discord sends it as a text file";
    } catch (Exception error) {
      status = "Could not make a code of " + name;
      Cbui.reportOnce("profile share", error);
    }
  }

  /** The code on the clipboard becomes a new profile and is switched to; the one that was active stays as it was. */
  private void pasteProfile() {
    try {
      com.google.gson.JsonObject code = dev.cbui.config.ProfileCode.read(GuiScreen.getClipboardString());
      String clean = dev.cbui.config.ProfileCode.name(code), name = clean, before = activeProfile();
      for (int n = 2; profiles().existing(name) != null; n++) name = clean + " " + n;
      save();
      profiles().create(name, dev.cbui.config.ProfileCode.profile(code, Cbui.config().snapshot(Cbui.hud()), modules()));
      switchProfile(name);
      if (name.equals(activeProfile())) status = "Added " + name + ". Your own setup is still there: " + before;
    } catch (java.io.IOException told) {
      status = told.getMessage();
    } catch (Exception error) {
      status = "Could not read that code";
      Cbui.reportOnce("profile paste", error);
    }
    reload();
  }

  private void openProfilesFolder() {
    try {
      java.io.File dir = profiles().directory();
      if (!dir.isDirectory()) dir.mkdirs();
      dev.cbui.feature.shotchat.ShotDesktop.open(dir);
      status = "Drop a shared profile (.json) into that folder and it shows up here";
    } catch (Exception error) {
      status = "Could not open " + profiles().directory().getAbsolutePath();
      Cbui.reportOnce("profiles folder", error);
    }
  }

  /** Copies another client's profile into a new profile and switches to it; the one that was active stays as it was. */
  private void importOther(String[] other) {
    String clean = (other[2] + " " + other[1]).replaceAll("[^a-zA-Z0-9 _\\-\\[\\]]", "").trim();
    if (clean.length() > 34) clean = clean.substring(0, 34).trim();
    String name = clean;
    for (int n = 2; profileNames.contains(name); n++) name = clean + " " + n;
    try {
      save();
      dev.cbui.config.ClientImport.Result done = dev.cbui.config.ClientImport.apply(other, Cbui.hud(), Cbui.config());
      profiles().save(name, Cbui.config().snapshot(Cbui.hud()));
      setActive(name);
      status = "Copied " + done.changed + " mods from " + other[2] + " into \"" + name + "\"" + done.missingLine();
    } catch (Exception error) {
      status = "Could not read that " + other[2] + " profile";
      Cbui.reportOnce("client import", error);
    }
    reload();
  }

  /** A delete needs a second press within 3 seconds. */
  private boolean sure(String key) {
    if (key.equals(armed) && System.currentTimeMillis() - armedAt < 3000) {
      armed = "";
      return true;
    }
    armed = key;
    armedAt = System.currentTimeMillis();
    return false;
  }

  private boolean isArmed(String key) {
    return key.equals(armed) && System.currentTimeMillis() - armedAt < 3000;
  }

  /** After a change: what the row changes besides itself, then the save. */
  private void changed(Row row) {
    try {
      Setting<?> s = row.s;
      if (row.switches != null) row.switches.enabled(((Setting.Toggle) s).get());
      else if (appearance(s, false)) {
        // kept in onyx.json
      } else if (style != null && view == View.SETTINGS) {
        if (s == style.achievements) dev.cbui.config.GlobalOptions.hideAchievements = style.achievements.get();
        else if (s == style.shiftTab) OnyxOptions.set("friendsShiftTab", String.valueOf(style.shiftTab.get()));
        else if (s == style.shadow) dev.cbui.config.StylePresets.textShadow(style.shadow.get(), modules());
        else if (s == style.font) {
          dev.cbui.config.GlobalOptions.uiFont = "luka".equals(style.font.get()) ? 0 : 1;
          dev.cbui.config.GlobalOptions.applyFont();
          dev.cbui.config.GlobalOptions.fontChosenForHud();
        } else if (style.copies.contains(s)) dev.cbui.hud.GlobalStyle.apply(s, modules());
      }
    } catch (Throwable error) {
      Cbui.reportOnce("onyx menu change", error);
    }
    save();
  }

  private static void save() {
    if (Cbui.config() != null && Cbui.hud() != null) Cbui.config().save(Cbui.hud());
  }

  private void go(View v) {
    view = v;
    scroll = scrollTo = 0;
    barGrab = -1;
    drag = listening = typing = palette = menu = -1;
    resetArmed = 0;
    armed = status = "";
    naming = 0;
    openState.clear();
    pageTab = find = "";
    finding = false;
    if (v == View.MODS) rank();
    reload();
  }

  // ---- drawing ----

  @Override public void initGui() {
    Keyboard.enableRepeatEvents(true);
    if (opened != 0) return;
    opened = System.currentTimeMillis();
    rank();
    if (openFirst != null) openMod(openFirst);
    else if (first != View.MODS) go(first);
  }

  @Override public void onGuiClosed() {
    Keyboard.enableRepeatEvents(false);
    if (typing >= 0) commitText();
    if (drag >= 0) save();
    closePicker();
  }

  @Override public boolean doesGuiPauseGame() {
    return false;
  }

  private static float ease(float t) {
    t = Math.max(0, Math.min(1, t));
    return t * t * (3 - 2 * t);
  }

  /** While set (top below bottom), places are cut to that band: what is scrolled out of the list takes no press. */
  private float hitTop = 0, hitBottom = -1;

  private void hit(float x, float y, float w, float h, Runnable action) {
    if (hitBottom > hitTop) {
      float y0 = Math.max(y, hitTop), y1 = Math.min(y + h, hitBottom);
      if (y1 <= y0) return;
      y = y0;
      h = y1 - y0;
    }
    hits.add(new Hit(x, y, w, h, action));
  }

  private boolean over(float x, float y, float w, float h) {
    return !covered && Onyx.inside(px, py, x, y, w, h);
  }

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    try {
      draw(mouseX, mouseY);
    } catch (Throwable error) {
      Onyx.recover();
      Cbui.reportOnce("onyx mod menu", error);
    }
  }

  private void draw(int mouseX, int mouseY) {
    long now = System.currentTimeMillis();
    float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f);
    last = now;
    px = Onyx.units(mouseX);
    py = Onyx.units(mouseY);
    if (Math.abs(px - restX) > 2 || Math.abs(py - restY) > 2) { restX = px; restY = py; restSince = now; }
    if (drag >= 0) slide();
    if (barGrab >= 0) barDrag();
    for (AbstractHudModule m : modules()) {
      Float t = switches.get(m.name());
      float g = m.userEnabled() ? 1 : 0;
      switches.put(m.name(), t == null ? g : t + (g - t) * Math.min(1, dt * 16));
    }
    float max = Math.max(0, listH - room);
    scrollTo = Math.max(0, Math.min(max, scrollTo));
    scroll += (scrollTo - scroll) * Math.min(1, dt * 16);
    if (Math.abs(scroll - scrollTo) < 0.3f) scroll = scrollTo;
    boolean blink = (now / 500) % 2 == 0;
    float appear = dev.cbui.config.GlobalOptions.menuAnimations ? ease((now - opened) / 180f) : 1;

    Onyx.begin();
    Onyx.Theme th = Onyx.theme();
    float sw = Onyx.width(), sh = Onyx.height();
    float pw = Math.max(520, Math.min(1040, sw - 60)), ph = Math.max(320, Math.min(608, sh - 60));
    // a moved panel stays reachable: at least 160 wide and its top 60 on the screen
    offX = Math.max(-(sw + pw) / 2 + 160, Math.min((sw + pw) / 2 - 160, offX));
    offY = Math.max(-(sh - ph) / 2, Math.min((sh + ph) / 2 - 60, offY));
    boolean moved = offX != 0 || offY != 0;
    // moved aside, the world and HUD behind are barely darkened, so changes show as they really look
    if (mc.theWorld != null) Onyx.rect(0, 0, sw, sh, Onyx.fade(th.dim, appear * (moved ? 0.3f : 1f)));
    else Onyx.rect(0, 0, sw, sh, 0xFF050505);
    hits = new ArrayList<>();
    covered = menu >= 0;
    boxes.clear();
    float x = (sw - pw) / 2 + offX, y = (sh - ph) / 2 + offY + (1 - appear) * 12;
    Onyx.panel(th, x, y, pw, ph, th.r);
    hit(x, y, pw, ph, null);
    panelHit = hits.isEmpty() ? null : hits.get(hits.size() - 1);
    sidebar(th, x, y, ph);
    Onyx.rect(x + SIDEBAR, y + 1, 1, ph - 2, th.line);
    float cx = x + SIDEBAR + 20, cy = y + 20, cw = pw - SIDEBAR - 20 - 28, ch = ph - 40;
    if (view == View.MODS) modsView(th, cx, cy, cw, ch, blink);
    else rowsView(th, cx, cy, cw, ch, blink);
    covered = false;
    choiceList(th, sw, sh);
    palettePopup(th, sw, sh);
    namePopup(th, sw, sh, blink);
    Onyx.end();
  }

  private void item(Onyx.Theme th, float nx, float ny, String label, boolean on, Runnable action, float indent) {
    item(th, nx, ny, label, "", on, action, indent);
  }

  /** The height of a sidebar row: 34, less when a big menu size leaves too little room for all of them. */
  private float itemH = 34;

  /** A row of the sidebar; the chosen one is lit in the accent colour. {@code count}: a small number at its right. */
  private void item(Onyx.Theme th, float nx, float ny, String label, String count, boolean on, Runnable action, float indent) {
    float w = SIDEBAR - 24, bh = itemH - 2, ty = ny + bh / 2 - 8;
    boolean hover = over(nx, ny, w, itemH);
    if (on) {
      Onyx.round(nx, ny, w, bh, th.rs, Onyx.alpha(th.accent, 0x2E));
      Onyx.round(nx, ny + bh / 4, 3, bh / 2, 1.5f, th.accent);
    } else if (hover) Onyx.round(nx, ny, w, bh, th.rs, Onyx.fade(th.selected, 0.7f));
    Onyx.text(Onyx.fit(label, 14, on, w - 48 - indent), nx + 12 + indent, ty, 14, on, on || hover ? th.text : th.muted);
    if (!count.isEmpty()) Onyx.right(count, nx + w - 12, ty + 1, 12, false, on ? th.text : th.muted);
    hit(nx, ny, w, itemH, action);
  }

  /** The width of the left column. */
  private static final float SIDEBAR = 166;

  private void sidebar(Onyx.Theme th, float x, float y, float h) {
    Onyx.image(LOGO, x + 19, y + 21, 21, 21, 0, 0, 1, 1);
    Onyx.text("luka", x + 47, y + 21, 18, true, th.text);
    float nx = x + 12, ny = y + 68, w = SIDEBAR - 24;
    int pages = 4 + (expert() ? 1 : 0) + (OnyxMainMenu.replaysInstalled() ? 1 : 0);
    float have = h - 68 - (cosmeticsShown() ? 96 : 40);
    itemH = 34 * Math.max(0.55f, Math.min(1, have / (pages * 36 + 10)));
    float step = itemH * 36 / 34;
    item(th, nx, ny, "Mods", view == View.MODS || view == View.CARD, () -> go(View.MODS), 0);
    ny += step;
    item(th, nx, ny, "Settings", view == View.SETTINGS, () -> { tab = 0; go(View.SETTINGS); }, 0);
    ny += step;
    item(th, nx, ny, "HUD editor", false, this::openHudEditor, 0);
    ny += step;
    item(th, nx, ny, "Profiles", view == View.PROFILES, () -> go(View.PROFILES), 0);
    ny += step;
    if (expert()) {
      item(th, nx, ny, "Changed", view == View.CHANGED, () -> go(View.CHANGED), 0);
      ny += step;
    }
    if (OnyxMainMenu.replaysInstalled()) {
      item(th, nx, ny, "Replays", false, () -> OnyxMainMenu.open("dev.subframe.ReplayManagerScreen", this), 0);
      ny += step;
    }
    if (cosmeticsShown()) cosmeticsButton(th, nx, Math.max(ny + 4, y + h - 92), w);
    Onyx.text("luka " + OnyxMainMenu.version(), nx + 12, y + h - 34, 12.5f, false, th.muted);
  }

  /** Whether the menus show their Cosmetics buttons (Settings > Menus). */
  public static boolean cosmeticsShown() {
    return dev.cbui.Release.COSMETICS && OnyxOptions.flag("cosmeticsButton", true);
  }

  /** The Cosmetics button at the foot of the sidebar: a shirt and the word, opening the cosmetics screen. */
  private void cosmeticsButton(Onyx.Theme th, float x, float y, float w) {
    float bh = 42;
    boolean hover = over(x, y, w, bh);
    Onyx.round(x, y, w, bh, th.rs, hover ? Onyx.mix(th.button, th.text, 0.08f) : th.button);
    Onyx.outline(x, y, w, bh, th.rs, 1, th.line);
    net.minecraft.util.ResourceLocation shirt = designedIcon("Armour status");
    float tx = x + 14;
    if (shirt != null) {
      smooth(shirt);
      Onyx.image(shirt, x + 14, y + 11, 20, 20, 0, 0, 1, 1, th.text);
      tx = x + 44;
    }
    Onyx.text("Cosmetics", tx, y + 13, 14, true, th.text);
    hit(x, y, w, bh, () -> mc.displayGuiScreen(new dev.cbui.gui.CosmeticsScreen(this)));
  }

  private void openHudEditor() {
    if (toGame) {
      mc.displayGuiScreen(parent);
      return;
    }
    mc.displayGuiScreen(new dev.cbui.gui.ModuleMenu(this).inHud());
  }

  private void modsView(Onyx.Theme th, float x, float y, float w, float h, boolean blink) {
    float bw = 150, fw = w - bw - 12;
    int count = allCards().size();
    if (search.isEmpty() || !searching) searchAll = false;
    Onyx.field(th, x, y, fw, 42, search, "Search " + count + " mods and their settings", searching, blink, searchAll);
    hit(x, y, fw, 42, () -> { searching = true; searchAll = false; });
    Onyx.button(th, x + fw + 12, y, bw, 42, "Edit HUD layout", false, over(x + fw + 12, y, bw, 42));
    hit(x + fw + 12, y, bw, 42, this::openHudEditor);
    chips(th, x, y + 54, w);
    float top = y + 98;
    room = h - 98;
    int cols = w >= 640 ? 4 : 3;
    float gap = 12, cw = (w - gap * (cols - 1)) / cols, ch = 104;
    List<AbstractHudModule> cards = cards();
    List<String> stars = names("favouriteMods");
    String words = search.trim().toLowerCase(Locale.ROOT);
    int rowsN = (cards.size() + cols - 1) / cols;
    listH = rowsN * (ch + gap) - gap;
    Onyx.clip(x - 4, top, w + 8, room);
    hitTop = top;
    hitBottom = top + room;
    for (int i = 0; i < cards.size(); i++) {
      AbstractHudModule m = cards.get(i);
      float cx = x + (i % cols) * (cw + gap), cy = top + (i / cols) * (ch + gap) - scroll;
      if (cy + ch < top || cy > top + room) continue;
      boolean on = m.userEnabled();
      Float t = switches.get(m.name());
      boolean hover = over(cx, cy, cw, ch) && py >= top && py <= top + room;
      float lit = t == null ? (on ? 1 : 0) : t;
      // a mod that is on is lit in the accent colour, one that is off is a plain dark tile without an outline
      int fill = th.glass ? Onyx.mix(th.card, Onyx.alpha(th.accent, 0x34), lit) : Onyx.mix(th.card, th.accent, 0.17f * lit);
      Onyx.round(cx, cy, cw, ch, th.rs + 2, hover ? Onyx.mix(fill, th.text, 0.06f) : fill);
      if (hover) Onyx.outline(cx, cy, cw, ch, th.rs + 2, 1, Onyx.mix(th.line, on ? th.accent : th.text, 0.25f));
      if (lit > 0.02f) corner(cx + 7, cy + 7, Onyx.fade(th.accent, lit));
      net.minecraft.util.ResourceLocation pic = designedIcon(m.name());
      if (pic != null) {
        smooth(pic);
        Onyx.image(pic, cx + 17, cy + 17, 25, 25, 0, 0, 1, 1, Onyx.mix(th.muted, iconOn(th), lit));
      } else {
        Onyx.icon(th, cx + 14, cy + 14, 30, initials(m.name()), on);
      }
      hit(cx, cy, cw, ch, () -> openMod(m));
      hits.get(hits.size() - 1).mod = m;
      hit(cx + cw - 60, cy + 8, 56, 40, () -> toggle(m));
      hits.get(hits.size() - 1).mod = m;
      Onyx.toggle(th, cx + cw - 52, cy + 17, lit);
      Onyx.text(Onyx.fit(PageLayout.title(m.name()), 14.5f, true, cw - 28), cx + 16, cy + 55, 14.5f, true, th.text);
      String sub = m.serverBlocked() ? "Off on this server" : title(categoryOf(m));
      if (!words.isEmpty() && !m.serverBlocked() && !byName(m, words)) {
        String found = aSetting(m, words);
        if (found != null) sub = "Has: " + found;
      }
      Onyx.text(Onyx.fit(sub, 12, false, cw - 56), cx + 16, cy + 76, 12, false, m.serverBlocked() ? 0xFFFFB347 : th.muted);
      boolean starred = stars.contains(m.name());
      // always there: one press keeps the mod at the top of the list
      float sx = cx + cw - 22, sy = cy + 83;
      star(sx, sy, starred, starred ? 0xFFFFC94D : over(sx - 11, sy - 11, 22, 22) ? th.text : th.muted);
      hit(sx - 11, sy - 11, 22, 22, () -> favourite(m));
      hits.get(hits.size() - 1).mod = m;
    }
    if (cards.isEmpty()) Onyx.centred(search.isEmpty() ? category == -1 ? "Press the star on a mod to keep it here." : "Nothing here yet." : "No mod matches the search.", x + w / 2, top + 40, 14, false, th.muted);
    Onyx.unclip();
    hitBottom = -1;
    scrollbar(th, x + w + 10, top, room);
  }

  /** The row under the search: which mods are listed, and in which order. */
  private void chips(Onyx.Theme th, float x, float y, float w) {
    List<AbstractHudModule> cards = allCards();
    List<String> cats = categories(), stars = names("favouriteMods");
    String order = SORTS[sort()];
    float sw = Onyx.width("Recently used", 13, false) + 66, sx = x + w - sw, tx = x;
    int on = 0, liked = 0;
    for (AbstractHudModule m : cards) {
      if (m.userEnabled()) on++;
      if (stars.contains(m.name())) liked++;
    }
    for (int i = -1; i < cats.size() + 1; i++) {
      final int n = i < 1 ? i == -1 ? 0 : -1 : i; // All, Favourites, Enabled, then the categories
      String label = n == -1 ? "Favourites" : n == 0 ? "All" : n == 1 ? "Enabled" : title(cats.get(n - 2));
      int count = n == -1 ? liked : n == 0 ? cards.size() : on;
      if (n >= 2) {
        count = 0;
        for (AbstractHudModule m : cards) if (categoryOf(m).equals(cats.get(n - 2))) count++;
      }
      String number = String.valueOf(count);
      float lw = Onyx.width(label, 13, false), tw = lw + Onyx.width(number, 11.5f, false) + 27;
      if (tx + tw > sx - 8) { // no room for the number
        number = "";
        tw = lw + 20;
        if (tx + tw > sx - 8) break;
      }
      chip(th, tx, y, tw, label, number, category == n, () -> { category = n; scroll = scrollTo = 0; });
      tx += tw + 6;
    }
    boolean hover = over(sx, y, sw, 30);
    Onyx.round(sx, y, sw, 30, 15, hover ? th.selected : th.button);
    Onyx.outline(sx, y, sw, 30, 15, 1, th.line);
    for (int i = 0; i < 3; i++) Onyx.round(sx + 13, y + 10 + i * 4.5f, 11 - i * 3.5f, 1.6f, 0.8f, th.muted);
    Onyx.text(order, sx + 32, Onyx.middle(y + 15, 13), 13, false, th.text);
    Onyx.chevron(sx + sw - 14, y + 15, 1, th.muted);
    hit(sx, y, sw, 30, () -> {
      OnyxOptions.set("modSort", String.valueOf((sort() + 1) % SORTS.length));
      rank();
      scroll = scrollTo = 0;
    });
  }

  private void chip(Onyx.Theme th, float x, float y, float w, String label, String number, boolean on, Runnable action) {
    boolean hover = over(x, y, w, 30);
    Onyx.round(x, y, w, 30, 15, on ? Onyx.alpha(th.accent, 0x3C) : hover ? th.selected : th.button);
    Onyx.outline(x, y, w, 30, 15, 1, on ? Onyx.alpha(th.accent, 0xA0) : th.line);
    if (number.isEmpty()) Onyx.centred(label, x + w / 2, Onyx.middle(y + 15, 13), 13, false, on || hover ? th.text : th.muted);
    else {
      Onyx.text(label, x + 11, Onyx.middle(y + 15, 13), 13, false, on || hover ? th.text : th.muted);
      Onyx.right(number, x + w - 11, Onyx.middle(y + 15, 11.5f), 11.5f, false, th.muted);
    }
    hit(x, y, w, 30, action);
  }

  private static void star(float cx, float cy, boolean full, int argb) {
    float[] p = new float[22];
    for (int i = 0; i <= 10; i++) {
      double a = Math.toRadians(i * 36 - 90);
      float r = i % 2 == 0 ? 7.6f : 3.1f;
      p[i * 2] = cx + (float) Math.cos(a) * r;
      p[i * 2 + 1] = cy + (float) Math.sin(a) * r;
    }
    if (full) Onyx.fan(cx, cy, argb, p);
    Onyx.softLine(full ? 0.8f : 1.2f, argb, p);
  }

  private void openMod(AbstractHudModule m) {
    used(m);
    if (m instanceof dev.cbui.feature.ScreenCard) {
      GuiScreen own = ((dev.cbui.feature.ScreenCard) m).open(this);
      if (own != null) mc.displayGuiScreen(own);
      return;
    }
    String words = view == View.MODS ? search.trim().toLowerCase(Locale.ROOT) : "";
    card = m;
    go(View.CARD);
    // found by one of its settings: the page opens on it
    if (!words.isEmpty() && !byName(m, words) && aSetting(m, words) != null) find = words;
  }

  /** The lit corner of a mod that is on. */
  private static void corner(float x, float y, int argb) {
    Onyx.round(x, y, 12, 2.5f, 1.25f, argb);
    Onyx.round(x, y, 2.5f, 18, 1.25f, argb);
  }

  private static int iconOn(Onyx.Theme th) {
    return Onyx.mix(th.accent, th.light ? 0xFF000000 : 0xFFFFFFFF, 0.45f);
  }

  private static void toggle(AbstractHudModule m) {
    used(m);
    try { m.enabled(!m.userEnabled()); } catch (Throwable error) { Cbui.reportOnce("HUD toggle: " + m.name(), error); }
    save();
  }

  /** The scroll bar: drawn at the list's right, and it takes the pointer (drag the bar, or press the track to jump there). */
  private void scrollbar(Onyx.Theme th, float x, float y, float room) {
    if (listH <= room + 1) return;
    float h = Math.max(30, room * room / listH), t = scroll / (listH - room), by = y + (room - h) * t;
    boolean hover = barGrab >= 0 || over(x - 6, y, 15, room);
    Onyx.round(hover ? x - 1 : x, by, hover ? 6 : 4, h, hover ? 3 : 2, Onyx.fade(hover ? th.text : th.muted, hover ? 0.7f : 0.6f));
    barY = y;
    barRoom = room;
    barH = h;
    final float thumb = by;
    hit(x - 6, y, 15, room, () -> {
      // pressed on the bar: keep the grab point; on the track: the bar's middle comes to the pointer
      barGrab = py >= thumb && py <= thumb + barH ? py - thumb : barH / 2;
      barDrag();
    });
  }

  /** The bar follows the pointer while it is held. */
  private void barDrag() {
    if (barGrab < 0 || barRoom <= barH) return;
    float t = Math.max(0, Math.min(1, (py - barGrab - barY) / (barRoom - barH)));
    scroll = scrollTo = t * Math.max(0, listH - barRoom);
  }

  /** A card's page or a Settings tab: a header, then the rows (scrolled). */
  private void rowsView(Onyx.Theme th, float x, float y, float w, float h, boolean blink) {
    float top;
    side = view == View.CARD && card != null && w >= 640;
    final float full = w;
    if (view == View.CARD && card != null) {
      final AbstractHudModule m = card;
      boolean hover = over(x - 6, y - 2, 36, 40);
      Onyx.round(x - 2, y + 1, 32, 34, th.rs, hover ? th.selected : th.button);
      Onyx.backArrow(x + 14, y + 18, th.text);
      hit(x - 6, y - 2, 36, 40, () -> go(View.MODS));
      float tx = x + 44, right = x + w;
      net.minecraft.util.ResourceLocation pic = designedIcon(m.name());
      if (pic != null) {
        smooth(pic);
        Onyx.image(pic, tx, y + 5, 26, 26, 0, 0, 1, 1, th.text);
        tx += 38;
      }
      Float t = switches.get(m.name());
      Onyx.toggle(th, right - 38, y + 7, t == null ? 0 : t);
      hit(right - 46, y - 1, 54, 38, () -> toggle(m));
      right -= 54;
      int many = 0;
      for (int i = 0; i < rows.size(); i++) if (could[i]) many++;
      if (many > 18 + (m.hasHud() ? 8 : 0) || !find.isEmpty()) {
        float fw = 190;
        Onyx.field(th, right - fw, y + 2, fw, 32, find, "Find a setting", finding, blink);
        hit(right - fw, y + 2, fw, 32, () -> finding = true);
        if (!find.isEmpty()) {
          float cx = right - 15, cy = y + 18;
          int c = over(cx - 9, cy - 9, 18, 18) ? th.text : th.muted;
          Onyx.line(cx - 3.5f, cy - 3.5f, cx + 3.5f, cy + 3.5f, 1.5f, c);
          Onyx.line(cx - 3.5f, cy + 3.5f, cx + 3.5f, cy - 3.5f, 1.5f, c);
          hit(cx - 10, cy - 10, 20, 20, () -> { find = ""; scroll = scrollTo = 0; });
        }
        right -= fw + 12;
      }
      Onyx.text(Onyx.fit(PageLayout.title(m.name()), 21, true, right - tx), tx, y - 1, 21, true, th.text);
      String about = m.serverBlocked() ? "This server has switched it off; your own switch is kept." : PageLayout.plan(m.name()).about;
      if (expert() && !m.serverBlocked()) {
        String cost = dev.cbui.hud.HudCosts.text(m);
        if (!cost.isEmpty()) about += " · " + cost;
      }
      Onyx.text(Onyx.fit(about, 13, false, right - tx), tx, y + 24, 13, false, m.serverBlocked() ? 0xFFFFB347 : th.muted);
      top = y + 54;
    } else if (view == View.PROFILES) {
      // a profile file dropped into the folder (a shared one) shows up within a moment
      if (System.currentTimeMillis() - profileScan > 1500 && naming == 0) {
        profileScan = System.currentTimeMillis();
        try {
          if (profiles().fixNames() > 0) status = "A shared profile was renamed to fit";
          if (!profiles().list().equals(profileNames)) reload();
        } catch (Throwable error) {
          Cbui.reportOnce("profiles list", error);
        }
      }
      Onyx.text("Profiles", x, y + 2, 24, true, th.text);
      Onyx.text(Onyx.fit("Each keeps its own HUD and settings. With servers, it switches by itself when you join.", 13, false, w), x, y + 38, 13, false, th.muted);
      float nw = Onyx.width("New profile", 13.5f, true) + 32, fw = Onyx.width("Open folder", 13.5f, false) + 32;
      Onyx.button(th, x + w - nw, y, nw, 34, "New profile", !codeReady, over(x + w - nw, y, nw, 34));
      hit(x + w - nw, y, nw, 34, () -> startNaming(PROFILE, null));
      boolean onFolder = over(x + w - nw - 8 - fw, y, fw, 34);
      Onyx.button(th, x + w - nw - 8 - fw, y, fw, 34, "Open folder", false, onFolder);
      hit(x + w - nw - 8 - fw, y, fw, 34, this::openProfilesFolder);
      float cw = Onyx.width("Paste code", 13.5f, true) + 32, cx = x + w - nw - 16 - fw - cw;
      Onyx.button(th, cx, y, cw, 34, "Paste code", codeReady, over(cx, y, cw, 34));
      hit(cx, y, cw, 34, this::pasteProfile);
      top = y + 80;
    } else if (view == View.CHANGED) {
      Onyx.text("Changed", x, y + 2, 24, true, th.text);
      String about = rows.size() == 1 ? "1 setting differs" : rows.size() + " settings differ";
      Onyx.text(Onyx.fit(about + " from luka's own. The dot after a name sets it back.", 13, false, w), x, y + 38, 13, false, th.muted);
      String label = status.isEmpty() ? "Copy as text" : status;
      float bw = Onyx.width("Copy as text", 13.5f, false) + 32;
      Onyx.button(th, x + w - bw, y, bw, 34, label, false, over(x + w - bw, y, bw, 34));
      hit(x + w - bw, y, bw, 34, this::copyChanged);
      top = y + 80;
    } else {
      Onyx.text("Settings", x, y + 2, 24, true, th.text);
      // the tabs stand beside the title; under it where they do not fit
      float tx = x + Onyx.width("Settings", 24, true) + 22, ty = y + 2, all = 0;
      for (String t : TABS) all += Onyx.width(t, 13.5f, false) + 36;
      if (tx + all > x + w) { tx = x; ty = y + 40; }
      for (int i = 0; i < TABS.length; i++) {
        final int n = i;
        float tw = Onyx.width(TABS[i], 13.5f, false) + 28;
        boolean on = i == tab, hover = over(tx, ty, tw, 30);
        Onyx.round(tx, ty, tw, 30, 15, on ? Onyx.alpha(th.accent, 0x3C) : hover ? th.selected : th.button);
        Onyx.outline(tx, ty, tw, 30, 15, 1, on ? Onyx.alpha(th.accent, 0xA0) : th.line);
        Onyx.centred(TABS[i], tx + tw / 2, Onyx.middle(ty + 15, 13.5f), 13.5f, false, th.text);
        hit(tx, ty, tw, 30, () -> { tab = n; go(View.SETTINGS); });
        tx += tw + 8;
      }
      top = ty + 40;
    }
    if (side) w -= SIDE_W + 32;
    room = y + h - top - (view == View.CARD && !side ? 52 : view == View.PROFILES && !status.isEmpty() ? 28 : 0);
    Onyx.clip(x - 6, top, w + 12, room);
    hitTop = top;
    hitBottom = top + room;
    float ry = top - scroll;
    hint = null;
    List<PageLayout.Section> parts = page;
    boolean onCard = view == View.CARD && card != null, all = expert();
    if (onCard && !find.trim().isEmpty()) {
      PageLayout.Section found = new PageLayout.Section("", true);
      String q = find.trim().toLowerCase(Locale.ROOT);
      for (int i = 0; i < rows.size(); i++) {
        Row r = rows.get(i);
        if (!could[i] && !r.s.shown() || r.s.widget() != null) continue;
        if (label(r).toLowerCase(Locale.ROOT).contains(q) || r.s.name().toLowerCase(Locale.ROOT).contains(q)) found.nodes.add(new PageLayout.Node(i));
      }
      parts = Collections.singletonList(found);
    } else if (onCard && !all) {
      int many = 0;
      for (PageLayout.Section s : parts) many += s.nodes.size();
      all = many <= 12;
    }
    boolean first = true, searched = parts != page;
    for (PageLayout.Section s : parts) {
      List<PageLayout.Node> live = live(s.nodes, searched);
      if (s.tabs && !searched) {
        ry += first ? 2 : 10;
        ry = tabChips(th, x, ry, w) + 4;
      }
      if (live.isEmpty()) continue;
      boolean titled = !s.title.isEmpty(), bar = titled && onCard, open = !bar || open("s:" + s.title, s.open || all);
      ry += first ? 2 : bar || view == View.SETTINGS ? 8 : 14;
      if (titled && !bar) {
        Onyx.text(s.title.toUpperCase(Locale.ROOT), x, ry, 12, true, th.muted);
        ry += view == View.SETTINGS ? 20 : 24;
      }
      first = false;
      float body = open ? lines(th, live, x, 0, w, searched, blink, false) : 0, block = (bar ? 38 : 0) + body + (open ? bar ? 8 : 6 : 0);
      if (ry + block >= top && ry <= top + room) {
        Onyx.round(x - 6, ry - 3, w + 12, block, th.rs, th.card);
        if (bar) sectionBar(th, s, live, x, ry - 3, w, open);
        if (open) lines(th, live, x, ry + (bar ? 38 : 0), w, searched, blink, true);
      }
      ry += block;
    }
    if (first) Onyx.text(searched ? "No setting with these words." : view == View.CHANGED ? "Everything is as luka sets it." : onCard && !card.hasHud() ? "Nothing to set here: it is on or off." : "Nothing to set here.", x, ry + 8, 13.5f, false, th.muted);
    listH = ry + scroll - top;
    Onyx.unclip();
    hitBottom = -1;
    scrollbar(th, x + w + 10, top, room);
    if (view == View.PROFILES && !status.isEmpty()) Onyx.text(Onyx.fit(status, 13, false, w), x, y + h - 18, 13, false, th.muted);
    if (side) sideColumn(th, x + full - SIDE_W, top, SIDE_W);
    if (view == View.CARD && card != null) {
      boolean armed = System.currentTimeMillis() - resetArmed < 3000;
      String label = armed ? "Sure? Press again to reset" : "Reset mod";
      final float bw = side ? SIDE_W : Onyx.width(label, 14, true) + 36, by = y + h - 38, bx = side ? x + full - SIDE_W : x;
      Onyx.button(th, bx, by, bw, 38, label, false, over(bx, by, bw, 38));
      final AbstractHudModule m = card;
      hit(bx, by, bw, 38, () -> {
        if (System.currentTimeMillis() - resetArmed < 3000) {
          m.resetSettings();
          save();
          resetArmed = 0;
          rows = cardRows(m);
          arrange();
        } else resetArmed = System.currentTimeMillis();
      });
    }
    if (hint != null && palette < 0 && System.currentTimeMillis() - restSince > 450) tooltip(th, hint, px, hintY);
  }

  /** What the pointer rests on says this, below {@link #hintY}. */
  private String hint;
  private float hintY;

  private boolean open(String key, boolean otherwise) {
    Boolean by = openState.get(key);
    return by == null ? otherwise : by;
  }

  /** The rows that are listed now; under a switch that is off ({@code free}), those it would show. */
  private List<PageLayout.Node> live(List<PageLayout.Node> nodes, boolean free) {
    List<PageLayout.Node> out = new ArrayList<>();
    for (PageLayout.Node n : nodes) if (rows.get(n.row).s.shown() || free && could != null && could[n.row]) out.add(n);
    return out;
  }

  /** The colour that stands right beside a switch: the first of its own rows, when that is a colour. */
  private PageLayout.Node beside(PageLayout.Node n) {
    if (rows.get(n.row).s instanceof Setting.Toggle)
      for (PageLayout.Node k : n.kids) if (rows.get(k.row).s instanceof Setting.Color && k.kids.isEmpty()) return k;
    return null;
  }

  private List<PageLayout.Node> options(PageLayout.Node n) {
    if (n.kids.isEmpty()) return n.kids;
    List<PageLayout.Node> out = live(n.kids, !Boolean.TRUE.equals(rows.get(n.row).s.get()));
    out.remove(beside(n));
    return out;
  }

  private boolean isOpen(PageLayout.Node n) {
    return !n.kids.isEmpty() && open("k:" + rows.get(n.row).s.name(), expert());
  }

  /** A row as {@link #row} draws it; a lower one is the same with less room above and below. */
  private static final float ROW = 40;

  private float rowHeight(PageLayout.Node n) {
    Setting.Widget widget = rows.get(n.row).s.widget();
    return widget == null ? view == View.SETTINGS ? 34 : ROW : widget.height() * guiScale() / Onyx.k() + 8;
  }

  /** Whether a row fits in half the width, so two stand side by side. */
  private boolean fits(PageLayout.Node n, float w) {
    Row row = rows.get(n.row);
    Setting<?> s = row.s;
    if (row.kind != 0 || row.button != null || s.widget() != null || isOpen(n)) return false;
    float need = Onyx.width(label(row), 14, false) + 30;
    if (s instanceof Setting.Toggle) {
      need += ((Setting.Toggle) s).button() != null ? Onyx.width(((Setting.Toggle) s).button(), 13.5f, false) + 40 : 44;
      if (beside(n) != null) need += 40;
      int more = options(n).size();
      if (more > 0) need += pill(more, false) + 10;
    } else if (s instanceof Setting.Slider) need += 100 + ValueBox.W + 24;
    else if (s instanceof Setting.Choice) {
      float most = 40;
      for (String c : ((Setting.Choice) s).choices()) most = Math.max(most, Onyx.width(c, 13.5f, false));
      need += most + 48;
    } else if (s instanceof Setting.Color) need += 36;
    else if (s instanceof Setting.Text) need += 140;
    else if (s instanceof Setting.Key) {
      need += Math.max(100, Onyx.width(keyText(((Setting.Key) s).code()), 13, true) + 30);
      String clash = dev.cbui.gui.KeyClash.with((Setting.Key) s);
      if (clash != null) need += 10 + Onyx.width("Also: " + clash, 12.5f, false);
    }
    return need <= w;
  }

  /** The width of the "3 options" button of a switch. */
  private static float pill(int count, boolean open) {
    return Onyx.width(pillText(count, open), 12, false) + 32;
  }

  private static String pillText(int count, boolean open) {
    return open ? "Close" : count == 1 ? "1 option" : count + " options";
  }

  /** Rows from {@code ry} down, two side by side where they fit; an open switch has its own rows under it. Returns where they end. */
  private float lines(Onyx.Theme th, List<PageLayout.Node> nodes, float x, float ry, float w, boolean free, boolean blink, boolean draw) {
    List<PageLayout.Node> left = live(nodes, free);
    float half = (w - 24) / 2;
    while (!left.isEmpty()) {
      PageLayout.Node a = left.remove(0), b = null;
      if (fits(a, half)) for (int i = 0; i < Math.min(4, left.size()) && b == null; i++) if (fits(left.get(i), half)) b = left.remove(i);
      float rh = rowHeight(a);
      if (draw) {
        cell(th, a, x, ry, b == null && !fits(a, half) ? w : half, rh, blink);
        if (b != null) cell(th, b, x + half + 24, ry, half, rh, blink);
      }
      ry += rh;
      if (!isOpen(a)) continue;
      List<PageLayout.Node> more = options(a);
      if (more.isEmpty()) continue;
      boolean off = !Boolean.TRUE.equals(rows.get(a.row).s.get());
      float from = ry;
      ry = lines(th, more, x + 22, ry, w - 22, off, blink, draw);
      if (draw) Onyx.round(x + 9, from + 2, 2, ry - from - 6, 1, Onyx.alpha(th.accent, off ? 0x40 : 0xA0));
      ry += 4;
    }
    return ry;
  }

  private void cell(Onyx.Theme th, PageLayout.Node n, float x, float y, float w, float rh, boolean blink) {
    if (y + rh < hitTop || y > hitBottom) return;
    Row row = rows.get(n.row);
    Setting.Widget widget = row.s.widget();
    if (widget != null) {
      widgetRow(widget, x, y + 4, w);
      return;
    }
    if (over(x - 6, y, w + 12, rh) && py >= hitTop && py <= hitBottom) {
      Onyx.round(x - 6, y + 1, w + 12, rh - 2, th.rs, Onyx.fade(th.selected, 0.7f));
      if (row.s.tooltip() != null && !row.s.tooltip().isEmpty()) { hint = row.s.tooltip(); hintY = y + rh; }
    }
    row(th, n, row, x, y - (ROW - rh) / 2, w, blink);
  }

  /** The bar of a section: an arrow, its name and, while it is closed, what is inside. */
  private void sectionBar(Onyx.Theme th, PageLayout.Section s, List<PageLayout.Node> live, float x, float y, float w, boolean open) {
    boolean hover = over(x - 6, y, w + 12, 38) && py >= hitTop && py <= hitBottom;
    if (hover) Onyx.round(x - 6, y, w + 12, 38, th.rs, Onyx.fade(th.selected, 0.9f));
    if (!open) Onyx.outline(x - 6, y, w + 12, 38, th.rs, 1, th.line);
    Onyx.chevron(x + 9, y + 19, open ? 1 : 0, th.text);
    float at = x + 24 + Onyx.text(s.title, x + 24, y + 11, 14, true, th.text) + 14;
    if (!open) {
      StringBuilder inside = new StringBuilder();
      for (PageLayout.Node n : live) inside.append(inside.length() == 0 ? "" : ", ").append(label(rows.get(n.row)));
      Onyx.text(Onyx.fit(inside.toString(), 12.5f, false, x + w - 6 - at), at, y + 12, 12.5f, false, th.muted);
    }
    final boolean was = open;
    hit(x - 6, y, w + 12, 38, () -> openState.put("s:" + s.title, !was));
  }

  /** The groups of a page that shows one at a time. */
  private float tabChips(Onyx.Theme th, float x, float y, float w) {
    PageLayout.Plan plan = PageLayout.plan(card.name());
    float tx = x;
    for (final String g : plan.tabs) {
      String own = plan.labels.get(g.toLowerCase(Locale.ROOT)), label = own == null ? g : own;
      float tw = Onyx.width(label, 13, false) + 24;
      if (tx + tw > x + w && tx > x) { tx = x; y += 36; }
      chip(th, tx, y, tw, label, "", g.equals(pageTab), () -> { pageTab = g; arrange(); });
      tx += tw + 6;
    }
    return y + 36;
  }

  private static final float SIDE_W = 236, STAGE_H = 164;
  /** Whether the page has its right column (a live picture). */
  private boolean side;
  /** What is behind the live picture: dark, sky, grass or snow. */
  private static int stage;
  private static final int[] STAGES = {0xFF191B23, 0xFF7FA6DC, 0xFF56803A, 0xFFE9EEF2};

  /** Right of a mod's rows: its HUD box as it looks now, or its picture. */
  private void sideColumn(Onyx.Theme th, float x, float y, float w) {
    float sy = y;
    if (card.hasHud()) {
      Onyx.round(x, sy, w, STAGE_H, th.rs, STAGES[stage]);
      preview(card, x, sy, w, STAGE_H - 26);
      for (int i = 0; i < STAGES.length; i++) {
        final int n = i;
        float cx = x + w - 16 - (STAGES.length - 1 - i) * 20, cy = sy + STAGE_H - 15;
        Onyx.circle(cx, cy, 7, i == stage ? th.accent : 0x60000000);
        Onyx.circle(cx, cy, 5, STAGES[i]);
        hit(cx - 10, cy - 10, 20, 20, () -> stage = n);
      }
      Onyx.outline(x, sy, w, STAGE_H, th.rs, 1, th.line);
      sy += STAGE_H + 10;
      boolean hover = over(x, sy, w, 34);
      Onyx.button(th, x, sy, w, 34, "Move it on the HUD", false, hover);
      hit(x, sy, w, 34, this::openHudEditor);
    } else ModPreviews.draw(th, card, x, sy, w, px, py, designedIcon(card.name()), pageTab);
  }

  /** The mod's own box with its colours and font, as large as fits. */
  private void preview(AbstractHudModule m, float x, float y, float w, float h) {
    float f = Onyx.k() / guiScale(), gw = w * f, gh = h * f;
    if (m instanceof dev.cbui.hud.Sample && !m.enabled()) {
      try { ((dev.cbui.hud.Sample) m).sample(); } catch (Throwable error) { Cbui.reportOnce("sample: " + m.name(), error); }
    }
    if (m.width() <= 0 || m.height() <= 0) {
      Onyx.centred("Nothing to show right now", x + w / 2, y + h / 2 - 8, 13, false, stage == 3 ? 0xFF404040 : 0xFFD0D0D0);
      try { m.renderAt(-4000, -4000, 1, 1, true); } catch (Throwable error) { Cbui.reportOnce("preview: " + m.name(), error); }
      return;
    }
    float scale = Math.min(2, Math.min(gw * 0.86f / m.width(), gh * 0.84f / m.height()));
    Onyx.clip(x, y, w, h);
    net.minecraft.client.renderer.GlStateManager.pushMatrix();
    net.minecraft.client.renderer.GlStateManager.scale(1 / f, 1 / f, 1);
    boolean was = dev.cbui.font.LukaFontRenderer.menuText;
    dev.cbui.font.LukaFontRenderer.menuText = false;
    try {
      m.renderAt(x * f + (gw - m.width() * scale) / 2, y * f + (gh - m.height() * scale) / 2, scale, 1, true);
    } catch (Throwable error) {
      Cbui.reportOnce("preview: " + m.name(), error);
    } finally {
      dev.cbui.font.LukaFontRenderer.menuText = was;
      net.minecraft.client.renderer.GlStateManager.popMatrix();
      net.minecraft.client.renderer.GlStateManager.disableDepth();
      net.minecraft.client.renderer.GlStateManager.enableBlend();
      Onyx.unclip();
    }
  }

  private void tooltip(Onyx.Theme th, String text, float hx, float hy) {
    List<String> lines = wrap(text, 12.5f, 280);
    float tw = 0;
    for (String l : lines) tw = Math.max(tw, Onyx.width(l, 12.5f, false));
    tw += 20;
    float h = lines.size() * 17 + 12, sw = Onyx.width(), sh = Onyx.height();
    float bx = Math.min(hx + 12, sw - tw - 8), by = hy + h + 4 > sh ? hy - 40 - h : hy + 4;
    Onyx.round(bx, by, tw, h, 8, Onyx.alpha(Onyx.mix(th.panel | 0xFF000000, th.text, 0.06f), 0xF4));
    Onyx.outline(bx, by, tw, h, 8, 1, th.line);
    for (int j = 0; j < lines.size(); j++) Onyx.text(lines.get(j), bx + 10, by + 6 + j * 17, 12.5f, false, th.text);
  }

  private static List<String> wrap(String s, float size, float max) {
    List<String> out = new ArrayList<>();
    StringBuilder line = new StringBuilder();
    for (String word : s.split(" ")) {
      String next = line.length() == 0 ? word : line + " " + word;
      if (line.length() > 0 && Onyx.width(next, size, false) > max) { out.add(line.toString()); line = new StringBuilder(word); }
      else line = new StringBuilder(next);
    }
    if (line.length() > 0) out.add(line.toString());
    return out;
  }

  private int guiScale() {
    return Math.max(1, new net.minecraft.client.gui.ScaledResolution(mc).getScaleFactor());
  }

  /** A row the module draws itself: given its place in GUI units, outside the menu's scaling. */
  private Setting.Widget widgetAt;
  private int widgetX, widgetY, widgetW;

  private void widgetRow(Setting.Widget widget, float x, float y, float w) {
    float f = Onyx.k() / guiScale();
    int gx = Math.round(x * f), gy = Math.round(y * f), gw = Math.round(w * f);
    int mx = Math.round(px * f), my = Math.round(py * f);
    net.minecraft.client.renderer.GlStateManager.pushMatrix();
    net.minecraft.client.renderer.GlStateManager.scale(1 / f, 1 / f, 1);
    widget.draw(gx, gy, gw, mx, my);
    net.minecraft.client.renderer.GlStateManager.popMatrix();
    hit(x, y, w, widget.height() / f, () -> {
      // where the click is now (mouseClicked has just set px, py), not where the pointer was when the row was drawn
      int cx = Math.round(px * f), cy = Math.round(py * f);
      if (widget.click(gx, gy, gw, cx, cy)) { widgetAt = widget; widgetX = gx; widgetY = gy; widgetW = gw; }
      save();
    });
  }

  private static String keyText(int code) {
    if (code == 0) return "None";
    String typed = dev.cbui.input.Keys.name(code);
    if (typed != null) return typed;
    try {
      String name = GameSettings.getKeyDisplayString(code);
      if (name != null && !name.trim().isEmpty()) return name;
    } catch (Throwable ignored) {
      // the number below
    }
    return "Key " + code;
  }

  private static String numberText(Setting.Slider s, float v) {
    if (s.digits() == 0) return String.valueOf(Math.round(v));
    String t = String.format(Locale.ROOT, "%." + s.digits() + "f", v);
    while (t.contains(".") && (t.endsWith("0") || t.endsWith("."))) t = t.substring(0, t.length() - 1);
    return t;
  }

  /** A row's name without the heading it stands under ("Default - shape" under Default is "Shape"). */
  private String label(Row row) {
    String name = plainLabel(row);
    if (view != View.CARD || card == null) return spell(name);
    String own = PageLayout.plan(card.name()).labels.get(name.toLowerCase(Locale.ROOT));
    return own != null ? own : spell(name);
  }

  private static String spell(String name) {
    return name.replace("color", "colour").replace("Color", "Colour").replace("olourr", "olour");
  }

  private static String plainLabel(Row row) {
    String name = row.s.name(), start = row.group + " - ";
    if (row.group.isEmpty() || !name.startsWith(start) || name.length() == start.length()) return name;
    String rest = name.substring(start.length());
    return rest.equals("on") ? "Enabled" : Character.toUpperCase(rest.charAt(0)) + rest.substring(1);
  }

  @SuppressWarnings("unchecked")
  private void row(Onyx.Theme th, PageLayout.Node node, Row row, float x, float y, float w, boolean blink) {
    final int i = node.row;
    if (row.kind != 0) {
      entryRow(th, row, x, y, w);
      return;
    }
    Setting<?> s = row.s;
    float right = x + w - 4, cy = y + 20, controlW;
    if (row.button != null) {
      float tw = Onyx.width(row.button, 13.5f, false) + 30, bx = right - tw;
      boolean hover = over(bx, y + 6, tw, 28);
      Onyx.round(bx, y + 6, tw, 28, 14, hover ? th.selected : th.button);
      Onyx.outline(bx, y + 6, tw, 28, 14, 1, th.line);
      Onyx.text(row.button, bx + 12, Onyx.middle(cy, 13.5f), 13.5f, false, th.text);
      Onyx.chevron(bx + tw - 12, cy, 0, th.muted);
      hit(x - 6, y, w + 12, 40, row.action);
      controlW = tw;
    } else if (s instanceof Setting.Toggle && ((Setting.Toggle) s).button() != null) {
      String word = ((Setting.Toggle) s).button();
      float tw = Math.max(72, Onyx.width(word, 13.5f, false) + 30), bx = right - tw;
      Onyx.round(bx, y + 6, tw, 28, 14, over(bx, y + 6, tw, 28) ? th.selected : th.button);
      Onyx.outline(bx, y + 6, tw, 28, 14, 1, th.line);
      Onyx.centred(word, bx + tw / 2, Onyx.middle(cy, 13.5f), 13.5f, false, th.text);
      hit(bx, y + 6, tw, 28, () -> { ((Setting.Toggle) s).set(true); changed(row); });
      controlW = tw;
    } else if (s instanceof Setting.Toggle) {
      boolean on = Boolean.TRUE.equals(s.get());
      Onyx.toggle(th, right - 38, cy - 11, on ? 1 : 0);
      final int more = options(node).size();
      final String key = "k:" + s.name();
      hit(x - 6, y, w + 12, 40, () -> {
        boolean now = !Boolean.TRUE.equals(s.get());
        ((Setting.Toggle) s).set(now);
        if (more > 0) openState.put(key, now);
        changed(row);
      });
      controlW = 40;
      if (more > 0) {
        final boolean open = isOpen(node);
        float pw = pill(more, open), bx = right - 48 - pw;
        boolean hover = over(bx, y + 8, pw, 24);
        Onyx.round(bx, y + 8, pw, 24, 12, hover ? th.selected : th.button);
        Onyx.outline(bx, y + 8, pw, 24, 12, 1, hover ? th.muted : th.line);
        Onyx.text(pillText(more, open), bx + 11, Onyx.middle(cy, 12), 12, false, on || hover ? th.text : th.muted);
        Onyx.chevron(bx + pw - 11, cy, open ? 1 : 0, th.text);
        hit(bx, y + 5, pw, 30, () -> openState.put(key, !open));
        controlW += pw + 10;
      }
      PageLayout.Node colour = beside(node);
      if (colour != null) {
        swatch(th, colour.row, right - controlW - 38, y);
        controlW += 40;
      }
    } else if (s instanceof Setting.Slider) {
      Setting.Slider sl = (Setting.Slider) s;
      float v = sl.get(), f = sl.max() > sl.min() ? (v - sl.min()) / (sl.max() - sl.min()) : 0;
      float tw = Math.max(100, Math.min(220, w * 0.32f)), vw = ValueBox.W + 16, tx = right - vw - tw, bx = right - ValueBox.W;
      boolean dragging = drag == i;
      Onyx.slider(th, tx, cy - 11, tw, f, dragging || over(tx - 8, y, tw + 16, 40));
      String number = numberText(sl, v);
      boxes.add(i);
      if (typing == i) {
        box.draw(th, bx, y + 6, ValueBox.W, blink);
        box.range(th, tx, cy + 8, tw, numberText(sl, sl.min()), numberText(sl, sl.max()));
      } else ValueBox.rest(th, bx, y + 6, ValueBox.W, number, over(bx, y + 4, ValueBox.W, 32));
      hit(tx - 8, y, tw + 16, 40, () -> { drag = i; dragX = tx; dragW = tw; slide(); });
      hit(bx - 2, y + 4, ValueBox.W + 6, 32, () -> openBox(i));
      if (dragging) { dragX = tx; dragW = tw; }
      controlW = tw + vw + 8;
    } else if (s instanceof Setting.Choice) {
      Setting.Choice c = (Setting.Choice) s;
      boolean list = c.choices().size() > ARROWS;
      String text = c.get();
      float most = Math.max(40, Onyx.width(text, 13.5f, false));
      if (list) for (String one : c.choices()) most = Math.max(most, Onyx.width(one, 13.5f, false)); // as wide for every choice
      float tw = Math.min(most + 44, w * 0.6f), bx = right - tw;
      boolean open = list && menu == i, hover = open || over(bx, y + 6, tw, 28);
      Onyx.round(bx, y + 6, tw, 28, list ? 8 : 14, hover ? th.selected : th.button);
      Onyx.outline(bx, y + 6, tw, 28, list ? 8 : 14, 1, open ? Onyx.alpha(th.accent, 0xA0) : th.line);
      if (list) {
        Onyx.text(Onyx.fit(text, 13.5f, false, tw - 38), bx + 13, Onyx.middle(cy, 13.5f), 13.5f, false, th.text);
        Onyx.chevron(bx + tw - 15, cy, 1, th.muted);
        if (open) { menuX = bx; menuY = y + 6; menuW = tw; }
        hit(bx, y + 6, tw, 28, () -> {
          menu = i;
          menuX = bx; menuY = y + 6; menuW = tw;
          menuScroll = Math.max(0, (c.choices().indexOf(c.get()) - 5) * MENU_ROW);
        });
      } else {
        Onyx.centred(text, bx + tw / 2, Onyx.middle(cy, 13.5f), 13.5f, false, th.text);
        Onyx.chevron(bx + tw - 14, cy, 0, th.muted);
        Onyx.backArrow(bx + 13, cy, th.muted);
        hit(bx, y + 6, tw, 28, () -> { step(c, px < bx + tw / 2 ? -1 : 1); changed(row); });
      }
      controlW = tw;
    } else if (s instanceof Setting.Color) {
      swatch(th, i, right - 30, y);
      controlW = 36;
    } else if (s instanceof Setting.Key) {
      boolean waiting = listening == i;
      String text = waiting ? "Press a key..." : keyText(((Setting.Key) s).code());
      float tw = Math.max(30, Onyx.width(text, 13, true)) + 28, bx = right - tw;
      Onyx.round(bx, y + 6, tw, 28, 8, waiting ? th.primary : th.button);
      String clash = waiting ? null : dev.cbui.gui.KeyClash.with((Setting.Key) s);
      Onyx.outline(bx, y + 6, tw, 28, 8, 1, th.line);
      Onyx.centred(text, bx + tw / 2, Onyx.middle(cy, 13), 13, true, waiting ? th.primaryText : th.text);
      hit(bx, y + 6, tw, 28, () -> listening = i);
      controlW = tw;
      if (clash != null) { // both work, but one press does both; the name of the row keeps its room
        String also = Onyx.fit("Also: " + clash, 12.5f, false, Math.max(60, w - tw - 60 - Onyx.width(label(row), 14, false)));
        Onyx.right(also, bx - 10, y + 13, 12.5f, false, th.muted);
        controlW += 10 + Onyx.width(also, 12.5f, false);
      }
    } else if (s instanceof Setting.Text) {
      float fw = Math.max(140, Math.min(260, w * 0.4f));
      boolean focused = typing == i;
      Onyx.field(th, right - fw, y + 5, fw, 30, focused ? typed : String.valueOf(s.get()), "", focused, blink);
      hit(right - fw, y + 5, fw, 30, () -> { typing = i; typed = String.valueOf(s.get()); });
      controlW = fw;
    } else {
      controlW = 0;
    }
    float lw = Math.max(60, w - controlW - 30), lx = x + 6;
    float labelW = Onyx.text(Onyx.fit(label(row), 14, false, lw), lx, y + 11, 14, false, th.text);
    // a dot after the label when the row differs from its default (a press resets it)
    if (row.button == null && row.switches == null && s.get() != null && !s.get().equals(s.defaultValue())) {
      float rx = lx + labelW + 12;
      boolean hover = over(rx - 7, cy - 7, 14, 14);
      Onyx.circle(rx, cy, 3, hover ? th.text : th.muted);
      hit(rx - 8, cy - 8, 16, 16, () -> { s.reset(); changed(row); });
    }
  }

  /** A colour as a small box; a press opens the wheel. */
  private void swatch(Onyx.Theme th, int i, float x, float y) {
    int col = ((Setting.Color) rows.get(i).s).get();
    boolean hover = over(x - 4, y + 4, 38, 32);
    Onyx.round(x, y + 9, 30, 22, 6, 0xFF808080);
    Onyx.round(x, y + 9, 30, 22, 6, col);
    Onyx.outline(x, y + 9, 30, 22, 6, 1, hover ? th.text : th.line);
    if (hover) { hint = label(rows.get(i)) + ": " + String.format("#%08X", col); hintY = y + 40; }
    hit(x - 4, y + 2, 38, 36, () -> openPicker(i));
  }

  /** A preset, profile or another client's profile: a press on the row uses it, the small buttons on the right do the rest. */
  private void entryRow(Onyx.Theme th, Row row, float x, float y, float w) {
    final String name = row.entry;
    boolean active = row.kind == PRESET ? name.equals(dev.cbui.config.StylePresets.active()) : row.kind == PROFILE && name.equals(activeProfile());
    List<String> buttons = new ArrayList<>();
    if (row.kind == IMPORT) buttons.add("Copy");
    else {
      if (row.kind == PROFILE && !name.equals("Default")) buttons.add("Servers");
      if (row.kind == PROFILE) buttons.add("Share");
      if (!name.equals("Default")) {
        buttons.add("Rename");
        buttons.add(isArmed(row.kind + ":" + name) ? "Sure? Delete" : "Delete");
      }
    }
    // the row first, so the buttons drawn on it win the press
    hit(x - 6, y, w + 12, 40, () -> {
      if (row.kind == PRESET) applyPreset(name);
      else if (row.kind == PROFILE) switchProfile(name);
      else importOther(row.other);
    });
    float bx = x + w - 4;
    for (int j = buttons.size() - 1; j >= 0; j--) {
      final String label = buttons.get(j);
      boolean danger = label.startsWith("Sure");
      float bw = Onyx.width(label, 13, false) + 24;
      bx -= bw;
      boolean hover = over(bx, y + 6, bw, 28);
      Onyx.round(bx, y + 6, bw, 28, 14, danger ? 0xFF5A1E1E : hover ? th.selected : th.button);
      Onyx.outline(bx, y + 6, bw, 28, 14, 1, danger ? 0xFFB04040 : th.line);
      Onyx.centred(label, bx + bw / 2, Onyx.middle(y + 20, 13), 13, false, danger ? 0xFFFFD0D0 : hover ? th.text : th.muted);
      hit(bx, y + 6, bw, 28, () -> {
        if (label.equals("Copy")) importOther(row.other);
        else if (label.equals("Share")) shareProfile(name);
        else if (label.equals("Servers")) startNaming(SERVERS, name);
        else if (label.equals("Rename")) startNaming(row.kind, name);
        else if (sure(row.kind + ":" + name)) {
          if (row.kind == PRESET) deletePreset(name);
          else deleteProfile(name);
        }
      });
      bx -= 8;
    }
    float lw = Math.max(60, bx - x - 90);
    float nw = Onyx.text(Onyx.fit(name, 14, false, lw), x + 6, y + 11, 14, false, th.text);
    if (active) {
      float pw = Onyx.width("Active", 11.5f, true) + 16, ax = x + 6 + nw + 10;
      Onyx.round(ax, y + 10, pw, 20, 10, th.primary);
      Onyx.centred("Active", ax + pw / 2, y + 13.5f, 11.5f, true, th.primaryText);
      nw += pw + 10;
    }
    if (row.kind == PROFILE) {
      String on = dev.cbui.config.ServerProfiles.of(name);
      float sx = x + 6 + nw + 12;
      if (!on.isEmpty() && bx - sx > 40) Onyx.text(Onyx.fit(on, 12.5f, false, bx - sx), sx, y + 12.5f, 12.5f, false, th.muted);
    }
  }

  /** The box asking for a preset's or profile's name. */
  private void namePopup(Onyx.Theme th, float sw, float sh, boolean blink) {
    if (naming == 0) return;
    Onyx.rect(0, 0, sw, sh, 0x60000000);
    hit(0, 0, sw, sh, () -> naming = 0);
    float bw = 380, bh = nameError.isEmpty() ? 160 : 182, bx = (sw - bw) / 2, by = (sh - bh) / 2;
    Onyx.panel(th, bx, by, bw, bh, th.r);
    hit(bx, by, bw, bh, () -> { });
    String what = naming == PRESET ? "style preset" : "profile";
    Onyx.text(Onyx.fit(naming == SERVERS ? "Servers for " + renaming : renaming != null ? "Rename " + what : naming == PRESET ? "Save style preset" : "New profile", 17, true, bw - 40), bx + 20, by + 18, 17, true, th.text);
    Onyx.field(th, bx + 20, by + 52, bw - 40, 38, nameText, naming == SERVERS ? "hypixel.net, minemen.club" : "Name", true, blink);
    float ey = by + 98;
    if (!nameError.isEmpty()) {
      Onyx.text(Onyx.fit(nameError, 12.5f, false, bw - 40), bx + 20, ey, 12.5f, false, 0xFFFF8A8A);
      ey += 22;
    }
    float sw2 = Onyx.width("Save", 13.5f, true) + 36, cw = Onyx.width("Cancel", 13.5f, false) + 36;
    float sx = bx + bw - 20 - sw2, cx = sx - 8 - cw;
    Onyx.button(th, sx, ey + 6, sw2, 34, "Save", true, over(sx, ey + 6, sw2, 34));
    hit(sx, ey + 6, sw2, 34, this::commitName);
    Onyx.button(th, cx, ey + 6, cw, 34, "Cancel", false, over(cx, ey + 6, cw, 34));
    hit(cx, ey + 6, cw, 34, () -> naming = 0);
  }

  /** Up to this many choices are stepped through with arrows; more open as a list. */
  private static final int ARROWS = 3;
  private static final float MENU_ROW = 30;
  /** The row whose choices are open as a list (-1: none), its button's place and how far the list is scrolled. */
  private int menu = -1;
  private float menuX, menuY, menuW, menuScroll;
  /** While the list is drawn over the page, nothing under it lights up. */
  private boolean covered;

  /** The open list of a row with many choices: under its button, above it when there is no room below. */
  private void choiceList(Onyx.Theme th, float sw, float sh) {
    if (menu < 0) return;
    if (menu >= rows.size() || !(rows.get(menu).s instanceof Setting.Choice)) { menu = -1; return; }
    final Row row = rows.get(menu);
    final Setting.Choice c = (Setting.Choice) row.s;
    List<String> list = c.choices();
    float all = list.size() * MENU_ROW, h = Math.min(Math.min(all, 9.5f * MENU_ROW) + 10, sh - 16);
    float y = menuY + 32;
    if (y + h > sh - 8) y = menuY - 4 - h >= 8 ? menuY - 4 - h : sh - 8 - h;
    float shown = h - 10, top = y + 5;
    menuScroll = Math.max(0, Math.min(all - shown, menuScroll));
    hit(0, 0, sw, sh, () -> menu = -1);
    Onyx.round(menuX - 5, y - 1, menuW + 10, h + 8, 13, 0x30000000);
    Onyx.round(menuX, y, menuW, h, 10, Onyx.mix(th.panel | 0xFF000000, th.text, 0.06f));
    Onyx.outline(menuX, y, menuW, h, 10, 1, th.line);
    hit(menuX, y, menuW, h, null);
    Onyx.clip(menuX, top, menuW, shown);
    hitTop = top;
    hitBottom = top + shown;
    for (int i = 0; i < list.size(); i++) {
      final String one = list.get(i);
      float ry = top + i * MENU_ROW - menuScroll;
      if (ry + MENU_ROW < top || ry > top + shown) continue;
      boolean chosen = one.equals(c.get()), hover = over(menuX + 5, ry, menuW - 10, MENU_ROW) && py >= top && py < top + shown;
      if (chosen || hover) Onyx.round(menuX + 5, ry + 1, menuW - 10, MENU_ROW - 2, 7, chosen ? Onyx.alpha(th.accent, 0x3C) : th.selected);
      Onyx.text(Onyx.fit(one, 13.5f, false, menuW - 26), menuX + 13, Onyx.middle(ry + MENU_ROW / 2, 13.5f), 13.5f, false, th.text);
      hit(menuX + 5, ry, menuW - 10, MENU_ROW, () -> { menu = -1; c.set(one); changed(row); });
    }
    Onyx.unclip();
    hitBottom = -1;
    if (all > shown) {
      float bar = Math.max(24, shown * shown / all);
      Onyx.round(menuX + menuW - 5, top + (shown - bar) * (menuScroll / (all - shown)), 3, bar, 1.5f, Onyx.alpha(th.text, 0x40));
    }
  }

  private static void step(Setting.Choice c, int by) {
    List<String> list = c.choices();
    if (list.isEmpty()) return;
    int i = Math.max(0, list.indexOf(c.get()));
    c.set(list.get(((i + by) % list.size() + list.size()) % list.size()));
  }

  /** Opens the colour wheel on a colour row: every move shows at once, the save comes when a press or drag ends. */
  private void openPicker(int i) {
    if (i < 0 || i >= rows.size() || !(rows.get(i).s instanceof Setting.Color)) return;
    closePicker();
    final Row row = rows.get(i);
    final Setting.Color s = (Setting.Color) row.s;
    final boolean styleCopy = style != null && view == View.SETTINGS && style.copies.contains(s);
    palette = i;
    picker = new ColourWheel(s.name(), s::get, argb -> {
      s.set(argb);
      if (styleCopy) dev.cbui.hud.GlobalStyle.apply(s, modules());
      appearance(s, true);
    }, () -> changed(row), style == null || s != style.accent);
  }

  private void closePicker() {
    if (picker != null) picker.close();
    picker = null;
    palette = -1;
  }

  private void palettePopup(Onyx.Theme th, float sw, float sh) {
    if (palette < 0 || palette >= rows.size() || picker == null) {
      if (picker != null || palette >= 0) closePicker();
      return;
    }
    hit(0, 0, sw, sh, null);
    picker.draw(px, py);
  }

  private void openBox(int i) {
    Setting.Slider s = (Setting.Slider) rows.get(i).s;
    typing = i;
    boxWas = s.get();
    box.open(numberText(s, boxWas), s.min(), s.max());
  }

  private void boxKey(Row row, char c, int key) {
    Setting.Slider s = (Setting.Slider) row.s;
    switch (box.key(c, key)) {
      case DONE: commitText(); break;
      case CANCEL:
        typing = -1;
        if (s.get() != boxWas) { s.set(boxWas); changed(row); }
        break;
      case NEXT: case PREVIOUS: {
        int at = boxes.indexOf(typing), n = boxes.size(), to = GuiScreen.isShiftKeyDown() ? at + n - 1 : at + 1;
        commitText();
        if (at >= 0 && boxes.get(to % n) < rows.size() && rows.get(boxes.get(to % n)).s instanceof Setting.Slider) openBox(boxes.get(to % n));
        break;
      }
      case UP: case DOWN: {
        float from = Float.isNaN(box.value()) ? s.get() : box.value(), by = s.step() * (GuiScreen.isShiftKeyDown() ? 10 : 1);
        s.set(key == Keyboard.KEY_UP ? from + by : from - by);
        appearance(s, true);
        box.show(numberText(s, s.get()));
        break;
      }
      default:
    }
  }

  private void slide() {
    if (drag < 0 || drag >= rows.size() || dragW <= 0) return;
    Row row = rows.get(drag);
    if (!(row.s instanceof Setting.Slider)) return;
    Setting.Slider s = (Setting.Slider) row.s;
    float f = Math.max(0, Math.min(1, (px - dragX) / dragW));
    float v = s.min() + (s.max() - s.min()) * f;
    if (Math.abs(v - s.get()) > 1e-6f) {
      s.slide(v);
      // panel opacity and roundness show while dragging (the menu size waits for the release: the slider would move under the pointer)
      appearance(s, true);
    }
  }

  // ---- input ----

  private Hit at(float x, float y) {
    for (int i = hits.size() - 1; i >= 0; i--) {
      Hit h = hits.get(i);
      if (Onyx.inside(x, y, h.x, h.y, h.w, h.h)) return h;
    }
    return null;
  }

  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    px = Onyx.units(mouseX);
    py = Onyx.units(mouseY);
    if (listening >= 0) {
      // a mouse button while waiting binds it
      if (button != 0 && listening < rows.size() && rows.get(listening).s instanceof Setting.Key) {
        ((Setting.Key) rows.get(listening).s).set(-100 + button);
        changed(rows.get(listening));
      }
      listening = -1;
      return;
    }
    if (picker != null) {
      if (button == 0 && picker.press(px, py)) return;
      if (button == 0) closePicker();
      return;
    }
    Hit h = at(px, py);
    if (typing >= 0) commitText();
    searching = finding = false;
    if (button == 1 && view == View.MODS && h != null) {
      // the right button switches a mod anywhere on its card
      for (AbstractHudModule m : modules()) if (h.mod == m) { toggle(m); return; }
    }
    if (button != 0) return;
    if (h == null) { close(); return; }
    if (h == panelHit && h.action == null) {
      // an empty part of the panel: drag to move it, double click to centre it again
      long now = System.currentTimeMillis();
      if (now - lastGrab < 350) { offX = offY = 0; lastGrab = 0; return; }
      lastGrab = now;
      moving = true;
      moveFromX = px; moveFromY = py; offFromX = offX; offFromY = offY;
      return;
    }
    if (h.action != null) {
      mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.create(new net.minecraft.util.ResourceLocation("gui.button.press"), 1.0f));
      h.action.run();
    }
  }

  @Override protected void mouseClickMove(int mouseX, int mouseY, int button, long held) {
    px = Onyx.units(mouseX);
    py = Onyx.units(mouseY);
    if (picker != null) { picker.drag(px, py); return; }
    if (moving) { offX = offFromX + px - moveFromX; offY = offFromY + py - moveFromY; return; }
    if (drag >= 0) slide();
    if (barGrab >= 0) barDrag();
    if (widgetAt != null) widgetAt.drag(Math.round(px * Onyx.k() / guiScale()), Math.round(py * Onyx.k() / guiScale()));
  }

  @Override protected void mouseReleased(int mouseX, int mouseY, int state) {
    if (picker != null) picker.release();
    moving = false;
    barGrab = -1;
    if (drag >= 0) { Row r = drag < rows.size() ? rows.get(drag) : null; drag = -1; if (r != null) changed(r); }
    if (widgetAt != null) { widgetAt.release(); widgetAt = null; save(); }
  }

  @Override public void handleMouseInput() {
    super.handleMouseInput();
    int wheel = Mouse.getEventDWheel();
    if (wheel != 0 && menu >= 0) menuScroll -= Math.signum(wheel) * MENU_ROW * 2;
    else if (wheel != 0 && palette < 0 && naming == 0) scrollTo -= Math.signum(wheel) * 60;
  }

  @Override protected void keyTyped(char c, int key) {
    if (menu >= 0) {
      if (key == Keyboard.KEY_ESCAPE || key == Keyboard.KEY_RETURN) menu = -1;
      else if ((key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN) && menu < rows.size() && rows.get(menu).s instanceof Setting.Choice) {
        Setting.Choice list = (Setting.Choice) rows.get(menu).s;
        step(list, key == Keyboard.KEY_UP ? -1 : 1);
        changed(rows.get(menu));
        menuScroll = Math.max(0, (list.choices().indexOf(list.get()) - 5) * MENU_ROW);
      }
      return;
    }
    if (picker != null) {
      if (!picker.key(c, key)) closePicker();
      return;
    }
    if (naming != 0) {
      if (key == Keyboard.KEY_ESCAPE) naming = 0;
      else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) commitName();
      else if (key == Keyboard.KEY_BACK) { if (!nameText.isEmpty()) nameText = nameText.substring(0, nameText.length() - 1); }
      else if (key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown()) nameText += GuiScreen.getClipboardString();
      else if (c >= 32 && c != 127) nameText += c;
      int most = naming == SERVERS ? 400 : 40;
      if (nameText.length() > most) nameText = nameText.substring(0, most);
      return;
    }
    if (listening >= 0) {
      int code = key == Keyboard.KEY_ESCAPE ? 0 : dev.cbui.input.Keys.typed(c, key);
      if (code == 0 && key != Keyboard.KEY_ESCAPE) return; // what it types comes next
      if (listening < rows.size() && rows.get(listening).s instanceof Setting.Key) {
        ((Setting.Key) rows.get(listening).s).set(code);
        changed(rows.get(listening));
      }
      listening = -1;
      return;
    }
    if (typing >= 0) {
      if (typing < rows.size() && rows.get(typing).s instanceof Setting.Slider) { boxKey(rows.get(typing), c, key); return; }
      if (key == Keyboard.KEY_ESCAPE || key == Keyboard.KEY_RETURN) commitText();
      else if (key == Keyboard.KEY_BACK) { if (!typed.isEmpty()) typed = typed.substring(0, typed.length() - 1); }
      else if ((key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown())) typed += GuiScreen.getClipboardString();
      else if (c >= 32 && c != 127) typed += c;
      return;
    }
    // the key that opens the menu closes it again, from any page; not while a search is typed, where Shift is just Shift
    if (key != 0 && key == menuKey() && (search.isEmpty() || !searching) && (find.isEmpty() || !finding) && !Keyboard.isRepeatEvent()
        && System.currentTimeMillis() - opened > 300) {
      mc.displayGuiScreen(mc.theWorld != null ? null : parent);
      return;
    }
    if (view == View.PROFILES && key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown()) { pasteProfile(); return; }
    // page keys scroll the list (Home and End to its ends)
    if (key == Keyboard.KEY_NEXT || key == Keyboard.KEY_PRIOR) { scrollTo += (key == Keyboard.KEY_NEXT ? 1 : -1) * room * 0.8f; return; }
    if (key == Keyboard.KEY_HOME || key == Keyboard.KEY_END) { scrollTo = key == Keyboard.KEY_HOME ? 0 : listH; return; }
    if (view == View.CARD && !(key == Keyboard.KEY_ESCAPE && find.isEmpty())) {
      if (key == Keyboard.KEY_ESCAPE) { find = ""; finding = false; scrollTo = 0; return; }
      if (key == Keyboard.KEY_BACK) { if (!find.isEmpty()) find = find.substring(0, find.length() - 1); scrollTo = 0; return; }
      if (key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown()) { find += GuiScreen.getClipboardString(); finding = true; return; }
      if (c >= 32 && c != 127 && (finding || Character.isLetterOrDigit(c))) { find += c; finding = true; scrollTo = 0; }
      return;
    }
    if (key == Keyboard.KEY_ESCAPE) {
      if (palette >= 0) palette = -1;
      else if (searching && !search.isEmpty()) search = "";
      else if (view != View.MODS && view != first) go(View.MODS);
      else close();
      return;
    }
    if (view == View.MODS) {
      boolean ctrl = GuiScreen.isCtrlKeyDown();
      if (ctrl && key == Keyboard.KEY_A) { searching = true; searchAll = !search.isEmpty(); return; }
      if (ctrl && key == Keyboard.KEY_C) { if (searchAll) GuiScreen.setClipboardString(search); return; }
      if (searchAll) {
        // a key on the selected text replaces it (Backspace and Delete just clear it)
        searchAll = false;
        if (key == Keyboard.KEY_BACK || key == Keyboard.KEY_DELETE) { search = ""; scrollTo = 0; searching = true; return; }
        if ((ctrl && key == Keyboard.KEY_V) || (c >= 32 && c != 127)) { search = ""; scrollTo = 0; }
      }
      if (key == Keyboard.KEY_BACK) { if (!search.isEmpty()) { search = search.substring(0, search.length() - 1); scrollTo = 0; } searching = true; }
      else if ((key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown())) { search += GuiScreen.getClipboardString(); searching = true; }
      else if (c >= 32 && c != 127 && (searching || Character.isLetterOrDigit(c))) { search += c; searching = true; scrollTo = 0; }
    }
  }

  private void commitText() {
    if (typing >= 0 && typing < rows.size() && rows.get(typing).s instanceof Setting.Slider) {
      // nothing typed, or not a number: the value stays
      Row row = rows.get(typing);
      Setting.Slider s = (Setting.Slider) row.s;
      if (box.changed()) s.set(box.value());
      typing = -1;
      if (s.get() != boxWas) changed(row);
      return;
    }
    if (typing >= 0 && typing < rows.size() && rows.get(typing).s instanceof Setting.Text) {
      ((Setting.Text) rows.get(typing).s).set(typed);
      changed(rows.get(typing));
    }
    typing = -1;
  }

  private int menuKey() {
    for (net.minecraft.client.settings.KeyBinding b : mc.gameSettings.keyBindings)
      if ("Open luka module menu".equals(b.getKeyDescription())) return b.getKeyCode();
    return 0;
  }

  private void close() {
    mc.displayGuiScreen(toGame ? null : parent);
  }
}
