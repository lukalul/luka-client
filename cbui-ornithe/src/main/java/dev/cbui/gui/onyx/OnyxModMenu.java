package dev.cbui.gui.onyx;

import dev.cbui.Cbui;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Setting;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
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
  private static final int PRESET = 1, PROFILE = 2, LUNAR = 3, SERVERS = 4;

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
  private static final String[] TABS = {"Style", "Appearance", "General"};
  /** The Appearance tab's names for {@link Onyx#THEMES} and for the background blur strengths. */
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
    /** A style preset, profile or Lunar profile ({@link #PRESET}...): its name, or null for a setting row. */
    final String entry;
    final int kind;
    /** A Lunar profile: {folder, display name}. */
    final String[] lunar;

    Row(Setting<?> s, String group, boolean folded, AbstractHudModule switches) {
      this.s = s; this.group = group == null ? "" : group; this.folded = folded; this.switches = switches; this.button = null; this.action = null;
      this.entry = null; this.kind = 0; this.lunar = null;
    }

    Row(String label, String button, String group, Runnable action) {
      this.s = new Setting.Toggle(label, false); this.group = group; this.folded = false; this.switches = null; this.button = button; this.action = action;
      this.entry = null; this.kind = 0; this.lunar = null;
    }

    Row(String entry, int kind, String group, String[] lunar) {
      this.s = new Setting.Toggle(entry, false); this.group = group; this.folded = false; this.switches = null; this.button = null; this.action = null;
      this.entry = entry; this.kind = kind; this.lunar = lunar;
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
  private boolean modsOpen = true;
  private float fold = 1;
  /** 0 All, 1 Enabled, then {@link #CATEGORIES} (those with cards). */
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
  private final Set<String> openGroups = new HashSet<>();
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

  /** The Style tab's rows that are not module copies. */
  private static final class Style {
    Setting.Toggle shadow, animations, expert;
    Setting.Choice font, look;
    Setting.Toggle achievements, shiftTab;
    List<Setting<?>> copies = Collections.emptyList();
    /** The Appearance tab (saved in config/cbui/onyx.json, see {@link Onyx#theme()}). */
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
   * Opens the menu on a Settings tab ("Style", "Appearance", "General" or its number), over the current screen. Test
   * aid: {@code callstatic dev.cbui.gui.onyx.OnyxModMenu openSettings Appearance}.
   */
  public static String openSettings(String which) {
    int n = -1;
    for (int i = 0; i < TABS.length; i++) if (TABS[i].equalsIgnoreCase(String.valueOf(which).trim())) n = i;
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
    // by name: a card is where the eye expects it, and it never moves when it is switched
    Collections.sort(out, (a, b) -> a.name().compareToIgnoreCase(b.name()));
    return out;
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
    for (AbstractHudModule m : allCards()) {
      if (category == 1 && !m.userEnabled()) continue;
      if (category >= 2 && (category - 2 >= cats.size() || !categoryOf(m).equals(cats.get(category - 2)))) continue;
      if (!q.isEmpty() && !matches(m, q)) continue;
      out.add(m);
    }
    return out;
  }

  private static boolean matches(AbstractHudModule m, String q) {
    if (m.name().toLowerCase(Locale.ROOT).contains(q)) return true;
    if (m instanceof dev.cbui.hud.SearchWords && ((dev.cbui.hud.SearchWords) m).searchWords().toLowerCase(Locale.ROOT).contains(q)) return true;
    for (Setting<?> s : m.settings()) if (s.name().toLowerCase(Locale.ROOT).contains(q)) return true;
    return false;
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
      if (s.isAdvanced() && (m.hasHud() || !m.isCommon(s))) out.add(new Row(s, s.group().isEmpty() ? "More options" : s.group(), true, null));
    return out;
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

  /** Settings > Appearance, the rows of idek's tab (plus the menu animations): every Onyx screen follows them. */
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
    out.add(new Row(style.size, "Size", false, null));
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

  /** The Profiles page: Default and the saved profiles, then the Lunar Client ones that can be copied. */
  private List<Row> profileRows() {
    List<Row> out = new ArrayList<>();
    profileNames = profiles().list();
    profileScan = System.currentTimeMillis();
    codeReady = dev.cbui.config.ProfileCode.in(GuiScreen.getClipboardString());
    out.add(new Row("Default", PROFILE, "Your profiles", null));
    for (String name : profileNames) out.add(new Row(name, PROFILE, "Your profiles", null));
    List<String[]> lunar;
    try {
      lunar = dev.cbui.config.LunarImport.profiles();
    } catch (Throwable error) {
      lunar = Collections.emptyList();
    }
    for (String[] l : lunar) out.add(new Row(l[1], LUNAR, "Copy from Lunar Client", l));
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

  /** Copies a Lunar profile into a new profile and switches to it; the one that was active stays as it was. */
  private void importLunar(String[] lunar) {
    String clean = ("Lunar " + lunar[1]).replaceAll("[^a-zA-Z0-9 _\\-\\[\\]]", "").trim();
    if (clean.length() > 34) clean = clean.substring(0, 34).trim();
    String name = clean;
    for (int n = 2; profileNames.contains(name); n++) name = clean + " " + n;
    try {
      save();
      int changed = dev.cbui.config.LunarImport.apply(lunar[0], Cbui.hud());
      profiles().save(name, Cbui.config().snapshot(Cbui.hud()));
      setActive(name);
      status = "Copied " + changed + " mods from Lunar into \"" + name + "\"";
    } catch (Exception error) {
      status = "Could not read that Lunar profile";
      Cbui.reportOnce("lunar import", error);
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
    drag = listening = typing = palette = -1;
    resetArmed = 0;
    armed = status = "";
    naming = 0;
    openGroups.clear();
    reload();
  }

  // ---- drawing ----

  @Override public void initGui() {
    Keyboard.enableRepeatEvents(true);
    if (opened != 0) return;
    opened = System.currentTimeMillis();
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
    return Onyx.inside(px, py, x, y, w, h);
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
    float goal = modsOpen ? 1 : 0;
    fold += (goal - fold) * Math.min(1, dt * 14);
    if (Math.abs(fold - goal) < 0.002f) fold = goal;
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
    boxes.clear();
    float x = (sw - pw) / 2 + offX, y = (sh - ph) / 2 + offY + (1 - appear) * 12;
    Onyx.panel(th, x, y, pw, ph, th.r);
    hit(x, y, pw, ph, null);
    panelHit = hits.isEmpty() ? null : hits.get(hits.size() - 1);
    sidebar(th, x, y, ph);
    Onyx.rect(x + 210, y + 1, 1, ph - 2, th.line);
    float cx = x + 232, cy = y + 22, cw = pw - 232 - 30, ch = ph - 44;
    if (view == View.MODS) modsView(th, cx, cy, cw, ch, blink);
    else rowsView(th, cx, cy, cw, ch, blink);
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
    float w = 186, bh = itemH - 2, ty = ny + bh / 2 - 8;
    boolean hover = over(nx, ny, w, itemH);
    if (on) {
      Onyx.round(nx, ny, w, bh, th.rs, Onyx.alpha(th.accent, 0x2E));
      Onyx.round(nx, ny + bh / 4, 3, bh / 2, 1.5f, th.accent);
    } else if (hover) Onyx.round(nx, ny, w, bh, th.rs, Onyx.fade(th.selected, 0.7f));
    Onyx.text(Onyx.fit(label, 14, on, w - 48 - indent), nx + 12 + indent, ty, 14, on, on || hover ? th.text : th.muted);
    if (!count.isEmpty()) Onyx.right(count, nx + w - 12, ty + 1, 12, false, on ? th.text : th.muted);
    hit(nx, ny, w, itemH, action);
  }

  private void sidebar(Onyx.Theme th, float x, float y, float h) {
    Onyx.image(LOGO, x + 19, y + 21, 21, 21, 0, 0, 1, 1);
    Onyx.text("luka", x + 47, y + 21, 18, true, th.text);
    float nx = x + 12, ny = y + 68, w = 186;
    boolean inMods = view == View.MODS || view == View.CARD;
    List<String> names = new ArrayList<>(), counts = new ArrayList<>();
    List<AbstractHudModule> cards = allCards();
    int enabled = 0;
    for (AbstractHudModule m : cards) if (m.userEnabled()) enabled++;
    names.add("All");
    counts.add(String.valueOf(cards.size()));
    names.add("Enabled");
    counts.add(String.valueOf(enabled));
    for (String c : categories()) {
      int n = 0;
      for (AbstractHudModule m : cards) if (categoryOf(m).equals(c)) n++;
      names.add(title(c));
      counts.add(String.valueOf(n));
    }
    int pages = 4 + (expert() ? 1 : 0) + (OnyxMainMenu.replaysInstalled() ? 1 : 0);
    float need = names.size() * 34 * ease(fold) + pages * 36 + 10, have = h - 68 - (cosmeticsShown() ? 96 : 40);
    itemH = 34 * Math.max(0.55f, Math.min(1, have / need));
    float step = itemH * 36 / 34;
    item(th, nx, ny, "Mods", false, () -> {
      if (view != View.MODS) { go(View.MODS); modsOpen = true; } else modsOpen = !modsOpen;
    }, 0);
    if (inMods) Onyx.text("Mods", nx + 12, ny + itemH / 2 - 9, 14, false, th.text);
    Onyx.chevron(nx + w - 16, ny + itemH / 2, fold, th.muted);
    ny += step;
    float full = names.size() * itemH, shown = full * ease(fold);
    if (shown > 0.5f) {
      Onyx.clip(nx, ny, w, shown);
      for (int i = 0; i < names.size(); i++) {
        final int n = i;
        float iy = ny + i * itemH - (full - shown) * 0.25f;
        item(th, nx, iy, names.get(i), counts.get(i), inMods && category == i, () -> { category = n; go(View.MODS); }, 14);
      }
      Onyx.unclip();
    }
    ny += shown + 2;
    Onyx.rect(nx + 8, ny + 2, w - 16, 1, th.line);
    ny += 8;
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

  /** Whether the menus show their Cosmetics buttons (Settings > Appearance). */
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
    float top = y + 60;
    room = h - 60;
    int cols = w >= 640 ? 4 : 3;
    float gap = 12, cw = (w - gap * (cols - 1)) / cols, ch = 104;
    List<AbstractHudModule> cards = cards();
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
      Onyx.text(Onyx.fit(m.name(), 14.5f, true, cw - 28), cx + 16, cy + 55, 14.5f, true, th.text);
      String sub = m.serverBlocked() ? "Off on this server" : title(categoryOf(m));
      Onyx.text(Onyx.fit(sub, 12, false, cw - 46), cx + 16, cy + 76, 12, false, m.serverBlocked() ? 0xFFFFB347 : th.muted);
      if (hover) Onyx.gear(cx + cw - 22, cy + 83, th.text);
    }
    if (cards.isEmpty()) Onyx.centred(search.isEmpty() ? "Nothing here yet." : "No mod matches the search.", x + w / 2, top + 40, 14, false, th.muted);
    Onyx.unclip();
    hitBottom = -1;
    scrollbar(th, x + w + 10, top, room);
  }

  private void openMod(AbstractHudModule m) {
    if (m instanceof dev.cbui.feature.ScreenCard) {
      GuiScreen own = ((dev.cbui.feature.ScreenCard) m).open(this);
      if (own != null) mc.displayGuiScreen(own);
      return;
    }
    card = m;
    go(View.CARD);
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
    side = (view == View.CARD && card != null || view == View.SETTINGS) && w >= 700 && !hasWidget();
    final float full = w;
    if (view == View.CARD && card != null) {
      boolean hover = over(x - 4, y - 2, 80, 24);
      Onyx.backArrow(x + 4, y + 9, hover ? th.text : th.muted);
      Onyx.text("Mods", x + 14, y + 1, 13.5f, false, hover ? th.text : th.muted);
      hit(x - 4, y - 2, 80, 24, () -> go(View.MODS));
      Onyx.text(Onyx.fit(card.name(), 24, true, w - 60), x, y + 30, 24, true, th.text);
      Float t = switches.get(card.name());
      Onyx.toggle(th, x + w - 38, y + 36, t == null ? 0 : t);
      final AbstractHudModule m = card;
      hit(x + w - 46, y + 28, 54, 38, () -> toggle(m));
      float sy = y + 66;
      String about = card.serverBlocked() ? "This server has switched it off; your own switch is kept." : title(categoryOf(card)) + (card.hasHud() ? " · shown on the HUD" : "");
      String cost = card.serverBlocked() ? "" : dev.cbui.hud.HudCosts.text(card);
      if (!cost.isEmpty()) about += " · " + cost;
      Onyx.text(Onyx.fit(about, 13, false, w), x, sy, 13, false, card.serverBlocked() ? 0xFFFFB347 : th.muted);
      top = sy + 28;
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
      float tx = x, ty = y + 42;
      for (int i = 0; i < TABS.length; i++) {
        final int n = i;
        float tw = Onyx.width(TABS[i], 13.5f, false) + 28;
        boolean on = i == tab, hover = over(tx, ty, tw, 30);
        Onyx.round(tx, ty, tw, 30, 15, on ? Onyx.alpha(th.accent, 0x3C) : hover ? th.selected : th.button);
        Onyx.outline(tx, ty, tw, 30, 15, 1, on ? Onyx.alpha(th.accent, 0xA0) : th.line);
        Onyx.centred(TABS[i], tx + tw / 2, ty + 7, 13.5f, false, th.text);
        hit(tx, ty, tw, 30, () -> { tab = n; go(View.SETTINGS); });
        tx += tw + 8;
      }
      top = ty + 46;
    }
    if (side) w -= SIDE_W + 34;
    room = y + h - top - (view == View.CARD && !side ? 52 : view == View.PROFILES && !status.isEmpty() ? 28 : 0);
    Onyx.clip(x - 6, top, w + 12, room);
    hitTop = top;
    hitBottom = top + room;
    float ry = top - scroll;
    String hint = null;
    float hintY = 0;
    // groups in order: heading, open rows, "+ N more" / the folded rows and "Show less"
    List<String> order = new ArrayList<>();
    for (Row r : rows) if (r.s.shown() && !order.contains(r.group)) order.add(r.group);
    boolean first = true, all = expert();
    groupAt.clear();
    for (String g : order) {
      groupAt.put(g, ry + scroll - top);
      List<Integer> basic = new ArrayList<>(), folded = new ArrayList<>();
      for (int i = 0; i < rows.size(); i++) if (rows.get(i).group.equals(g) && rows.get(i).s.shown()) (rows.get(i).folded ? folded : basic).add(i);
      boolean opened = all || openGroups.contains(g);
      if (basic.isEmpty() && !folded.isEmpty() && !g.isEmpty() && !opened) {
        ry += first ? 2 : 10;
        foldLine(th, x, ry, w, g, folded.size(), true);
        ry += 36;
        first = false;
        continue;
      }
      if (!g.isEmpty()) {
        ry += first ? 2 : 14;
        Onyx.text(g.toUpperCase(Locale.ROOT), x, ry, 12, true, th.muted);
        ry += 24;
      } else if (first) ry += 4;
      first = false;
      List<Integer> shown = new ArrayList<>(basic);
      if (opened) shown.addAll(folded);
      // the group's rows sit on one block
      float block = 0;
      for (int i : shown) block += (rows.get(i).s.widget() != null ? rows.get(i).s.widget().height() * guiScale() / Onyx.k() + 8 : 40) + 2;
      if (!folded.isEmpty() && !all) block += opened ? 32 : 36;
      if (ry + block >= top && ry <= top + room) Onyx.round(x - 6, ry - 3, w + 12, block + 4, th.rs, th.card);
      for (int i : shown) {
        Row row = rows.get(i);
        Setting.Widget widget = row.s.widget();
        float rh = widget != null ? widget.height() * guiScale() / Onyx.k() + 8 : 40;
        if (ry + rh >= top && ry <= top + room) {
          boolean hover = over(x - 6, ry, w + 12, rh) && py >= top && py <= top + room;
          if (hover && widget == null) {
            Onyx.round(x - 6, ry, w + 12, rh, th.rs, Onyx.fade(th.selected, 0.7f));
            if (row.s.tooltip() != null && !row.s.tooltip().isEmpty()) { hint = row.s.tooltip(); hintY = ry + rh; }
          }
          if (widget != null) widgetRow(widget, x, ry + 4, w);
          else row(th, i, row, x, ry, w, blink);
        }
        ry += rh + 2;
      }
      if (!folded.isEmpty() && !all) {
        if (opened) {
          boolean hover = over(x - 6, ry, w + 12, 30);
          Onyx.text("Show less", x + 6, ry + 7, 13, false, hover ? th.text : th.muted);
          Onyx.chevron(x + w - 10, ry + 15, 1, th.muted);
          hit(x - 6, ry, w + 12, 30, () -> openGroups.remove(g));
          ry += 32;
        } else {
          StringBuilder inside = new StringBuilder();
          for (int i : folded) inside.append(inside.length() == 0 ? "" : ", ").append(label(rows.get(i)));
          foldLine(th, x, ry, w, g, folded.size(), false, inside.toString());
          ry += 36;
        }
      }
    }
    if (order.isEmpty()) Onyx.text(view == View.CHANGED ? "Everything is as luka sets it." : "Nothing to set here.", x, top + 8, 13.5f, false, th.muted);
    listH = ry + scroll - top;
    Onyx.unclip();
    hitBottom = -1;
    scrollbar(th, x + w + 10, top, room);
    if (view == View.PROFILES && !status.isEmpty()) Onyx.text(Onyx.fit(status, 13, false, w), x, y + h - 18, 13, false, th.muted);
    if (side) sideColumn(th, x + full - SIDE_W, top, SIDE_W, y + h - top, order);
    if (view == View.CARD && card != null) {
      boolean armed = System.currentTimeMillis() - resetArmed < 3000;
      String label = armed ? "Sure? Press again to reset" : "Reset mod";
      final float bw = side ? SIDE_W : Onyx.width(label, 14, true) + 36, by = y + h - 40, bx = side ? x + full - SIDE_W : x;
      Onyx.button(th, bx, by, bw, 38, label, false, over(bx, by, bw, 38));
      final AbstractHudModule m = card;
      hit(bx, by, bw, 38, () -> {
        if (System.currentTimeMillis() - resetArmed < 3000) {
          m.resetSettings();
          save();
          resetArmed = 0;
          rows = cardRows(m);
        } else resetArmed = System.currentTimeMillis();
      });
    }
    if (hint != null && palette < 0 && System.currentTimeMillis() - restSince > 450) tooltip(th, hint, px, hintY);
  }

  private static final float SIDE_W = 250, STAGE_H = 164;
  /** Whether the page has its right column (a live picture and the list of sections). */
  private boolean side;
  /** Where each group starts in the list. */
  private final Map<String, Float> groupAt = new HashMap<>();
  /** What is behind the live picture: dark, sky, grass or snow. */
  private static int stage;
  private static final int[] STAGES = {0xFF191B23, 0xFF7FA6DC, 0xFF56803A, 0xFFE9EEF2};

  /** A row the mod draws itself (the crosshair canvas) needs the whole width. */
  private boolean hasWidget() {
    for (Row r : rows) if (r.s.widget() != null && r.s.shown()) return true;
    return false;
  }

  /** Right of a page's rows: the HUD box as it looks now, then the page's sections (a press scrolls there). */
  private void sideColumn(Onyx.Theme th, float x, float y, float w, float h, List<String> order) {
    float sy = y;
    if (view == View.CARD && card.hasHud()) {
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
      sy += 52;
    }
    List<String> named = new ArrayList<>();
    for (String g : order) if (!g.isEmpty()) named.add(g);
    if (named.size() < 2) return;
    float bottom = y + h - (view == View.CARD ? 52 : 0);
    Onyx.text("ON THIS PAGE", x + 10, sy, 11.5f, true, th.muted);
    sy += 22;
    String now = "";
    for (String g : named) if (now.isEmpty() || groupAt.get(g) <= scroll + 30) now = g;
    if (scroll > 0 && scroll >= listH - room - 1) now = named.get(named.size() - 1);
    for (final String g : named) {
      if (sy + 28 > bottom) break;
      boolean here = g.equals(now) && listH > room + 1, hover = over(x, sy, w, 28);
      if (hover) Onyx.round(x, sy, w, 28, th.rs, Onyx.fade(th.selected, 0.7f));
      if (here) Onyx.round(x, sy + 7, 3, 14, 1.5f, th.accent);
      Onyx.text(Onyx.fit(g, 13.5f, false, w - 20), x + 10, sy + 6, 13.5f, false, here || hover ? th.text : th.muted);
      hit(x, sy, w, 28, () -> { openGroups.add(g); scrollTo = groupAt.get(g); });
      sy += 30;
    }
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

  private void foldLine(Onyx.Theme th, float x, float ry, float w, String g, int count, boolean whole) {
    foldLine(th, x, ry, w, g, count, whole, "");
  }

  /** A closed group (or the rest of one): {@code inside} names what it holds. */
  private void foldLine(Onyx.Theme th, float x, float ry, float w, String g, int count, boolean whole, String inside) {
    float rh = 34;
    boolean hover = over(x - 6, ry, w + 12, rh);
    if (hover || whole) Onyx.round(x - 6, ry, w + 12, rh, th.rs, Onyx.fade(th.selected, hover ? 0.9f : 0.45f));
    String many = count == 1 ? "1 setting" : count + " settings";
    float countW = whole ? Onyx.width(many, 12.5f, false) + 40 : 30;
    Onyx.text(Onyx.fit(whole ? g : "Show " + count + " more: " + inside, whole ? 14 : 13, whole, w - 6 - countW), x + 6, ry + 9, whole ? 14 : 13, whole, hover || whole ? th.text : th.muted);
    if (whole) Onyx.right(many, x + w - 26, ry + 10, 12.5f, false, th.muted);
    Onyx.chevron(x + w - 10, ry + rh / 2, 0, th.muted);
    hit(x - 6, ry, w + 12, rh, () -> openGroups.add(g));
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
  private static String label(Row row) {
    String name = row.s.name(), start = row.group + " - ";
    if (row.group.isEmpty() || !name.startsWith(start) || name.length() == start.length()) return name;
    String rest = name.substring(start.length());
    return rest.equals("on") ? "Enabled" : Character.toUpperCase(rest.charAt(0)) + rest.substring(1);
  }

  @SuppressWarnings("unchecked")
  private void row(Onyx.Theme th, int i, Row row, float x, float y, float w, boolean blink) {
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
      Onyx.text(row.button, bx + 12, y + 12, 13.5f, false, th.text);
      Onyx.chevron(bx + tw - 12, cy, 0, th.muted);
      hit(x - 6, y, w + 12, 40, row.action);
      controlW = tw;
    } else if (s instanceof Setting.Toggle && ((Setting.Toggle) s).button() != null) {
      String word = ((Setting.Toggle) s).button();
      float tw = Math.max(72, Onyx.width(word, 13.5f, false) + 30), bx = right - tw;
      Onyx.round(bx, y + 6, tw, 28, 14, over(bx, y + 6, tw, 28) ? th.selected : th.button);
      Onyx.outline(bx, y + 6, tw, 28, 14, 1, th.line);
      Onyx.centred(word, bx + tw / 2, y + 12, 13.5f, false, th.text);
      hit(bx, y + 6, tw, 28, () -> { ((Setting.Toggle) s).set(true); changed(row); });
      controlW = tw;
    } else if (s instanceof Setting.Toggle) {
      boolean on = Boolean.TRUE.equals(s.get());
      Onyx.toggle(th, right - 38, cy - 11, on ? 1 : 0);
      hit(x - 6, y, w + 12, 40, () -> { ((Setting.Toggle) s).set(!Boolean.TRUE.equals(s.get())); changed(row); });
      controlW = 40;
    } else if (s instanceof Setting.Slider) {
      Setting.Slider sl = (Setting.Slider) s;
      float v = sl.get(), f = sl.max() > sl.min() ? (v - sl.min()) / (sl.max() - sl.min()) : 0;
      float tw = Math.max(120, Math.min(220, w * 0.32f)), vw = ValueBox.W + 16, tx = right - vw - tw, bx = right - ValueBox.W;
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
      String text = c.get();
      float tw = Math.max(40, Onyx.width(text, 13.5f, false)) + 44, bx = right - tw;
      boolean hover = over(bx, y + 6, tw, 28);
      Onyx.round(bx, y + 6, tw, 28, 14, hover ? th.selected : th.button);
      Onyx.outline(bx, y + 6, tw, 28, 14, 1, th.line);
      Onyx.centred(text, bx + tw / 2, y + 12, 13.5f, false, th.text);
      Onyx.chevron(bx + tw - 14, cy, 0, th.muted);
      Onyx.backArrow(bx + 13, cy, th.muted);
      hit(bx, y + 6, tw, 28, () -> { step(c, px < bx + tw / 2 ? -1 : 1); changed(row); });
      controlW = tw;
    } else if (s instanceof Setting.Color) {
      int col = ((Setting.Color) s).get();
      String hex = String.format("#%08X", col);
      float hw = Onyx.width(hex, 12.5f, false);
      Onyx.round(right - 30, y + 9, 30, 22, 6, 0xFF808080);
      Onyx.round(right - 30, y + 9, 30, 22, 6, col);
      Onyx.outline(right - 30, y + 9, 30, 22, 6, 1, th.line);
      Onyx.right(hex, right - 40, y + 12, 12.5f, false, th.muted);
      hit(right - 46 - hw, y, hw + 50, 40, () -> openPicker(i));
      controlW = hw + 46;
    } else if (s instanceof Setting.Key) {
      boolean waiting = listening == i;
      String text = waiting ? "Press a key..." : keyText(((Setting.Key) s).code());
      float tw = Math.max(30, Onyx.width(text, 13, true)) + 28, bx = right - tw;
      Onyx.round(bx, y + 6, tw, 28, 8, waiting ? th.primary : th.button);
      String clash = waiting ? null : dev.cbui.gui.KeyClash.with((Setting.Key) s);
      Onyx.outline(bx, y + 6, tw, 28, 8, 1, th.line);
      Onyx.centred(text, bx + tw / 2, y + 12, 13, true, waiting ? th.primaryText : th.text);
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
    float lw = Math.max(60, w - controlW - 40), lx = x + 6;
    float labelW = Onyx.text(Onyx.fit(label(row), 14, false, lw), lx, y + 11, 14, false, th.text);
    // a dot after the label when the row differs from its default (a press resets it)
    if (row.button == null && row.switches == null && s.get() != null && !s.get().equals(s.defaultValue())) {
      float rx = lx + labelW + 12;
      boolean hover = over(rx - 7, cy - 7, 14, 14);
      Onyx.circle(rx, cy, 3, hover ? th.text : th.muted);
      hit(rx - 8, cy - 8, 16, 16, () -> { s.reset(); changed(row); });
    }
  }

  /** A preset, profile or Lunar profile: a press on the row uses it, the small buttons on the right do the rest. */
  private void entryRow(Onyx.Theme th, Row row, float x, float y, float w) {
    final String name = row.entry;
    boolean active = row.kind == PRESET ? name.equals(dev.cbui.config.StylePresets.active()) : row.kind == PROFILE && name.equals(activeProfile());
    List<String> buttons = new ArrayList<>();
    if (row.kind == LUNAR) buttons.add("Copy");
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
      else importLunar(row.lunar);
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
      Onyx.centred(label, bx + bw / 2, y + 12, 13, false, danger ? 0xFFFFD0D0 : hover ? th.text : th.muted);
      hit(bx, y + 6, bw, 28, () -> {
        if (label.equals("Copy")) importLunar(row.lunar);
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
    searching = false;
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
    if (wheel != 0 && palette < 0 && naming == 0) scrollTo -= Math.signum(wheel) * 60;
  }

  @Override protected void keyTyped(char c, int key) {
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
    if (key != 0 && key == menuKey() && (search.isEmpty() || !searching) && !Keyboard.isRepeatEvent()
        && System.currentTimeMillis() - opened > 300) {
      mc.displayGuiScreen(mc.theWorld != null ? null : parent);
      return;
    }
    if (view == View.PROFILES && key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown()) { pasteProfile(); return; }
    // page keys scroll the list (Home and End to its ends)
    if (key == Keyboard.KEY_NEXT || key == Keyboard.KEY_PRIOR) { scrollTo += (key == Keyboard.KEY_NEXT ? 1 : -1) * room * 0.8f; return; }
    if (key == Keyboard.KEY_HOME || key == Keyboard.KEY_END) { scrollTo = key == Keyboard.KEY_HOME ? 0 : listH; return; }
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
