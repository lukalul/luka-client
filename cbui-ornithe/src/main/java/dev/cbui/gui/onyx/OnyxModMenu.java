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
  private enum View { MODS, CARD, SETTINGS, PROFILES }

  /** Kinds of list entries that are not settings. */
  private static final int PRESET = 1, PROFILE = 2, LUNAR = 3;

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

  /** Most useful first: timers and status, then movement, then readouts, then looks. */
  private static final String[] USEFULNESS = {
      "Instant Replay", "Cooldowns", "Potion status", "Armour status", "Alerts", "Team HUD", "Potion counter", "Scoreboard", "Coordinates",
      "Toggle sprint", "Keystrokes", "CPS", "Combo", "Reach", "FPS", "Ping", "Menu Blur"
  };

  private static final String[] CATEGORIES = {"HUD", "UTILITY", "VISUALS", "MODS"};
  private static final String[] TABS = {"Style", "Appearance", "General"};
  /** The Appearance tab's names for {@link Onyx#THEMES} and for the background blur strengths. */
  private static final String[] THEME_NAMES = {"Onyx", "Midnight", "Ocean", "Rose", "Forest", "Sunset", "Paper"};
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
    Setting.Toggle shadow, animations;
    Setting.Choice font, look;
    Setting.Toggle achievements, shiftTab;
    List<Setting<?>> copies = Collections.emptyList();
    /** The Appearance tab (saved in config/cbui/onyx.json, see {@link Onyx#theme()}). */
    Setting.Choice theme, blur;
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

  // ---- data ----

  private static List<AbstractHudModule> modules() {
    return Cbui.hud() == null ? Collections.<AbstractHudModule>emptyList() : Cbui.hud().modules();
  }

  private static boolean livesInSettings(AbstractHudModule m) {
    for (String[] home : SETTINGS_HOME) if (home[0].equals(m.name())) return true;
    return false;
  }

  private static int usefulness(String name) {
    for (int i = 0; i < USEFULNESS.length; i++) if (USEFULNESS[i].equalsIgnoreCase(name)) return i;
    return USEFULNESS.length;
  }

  private static String categoryOf(AbstractHudModule m) {
    if (m instanceof dev.cbui.feature.FeatureModule) return ((dev.cbui.feature.FeatureModule) m).category();
    if (m.name().equals("Toggle sprint")) return "UTILITY";
    if (m.name().equals("Menu Blur")) return "VISUALS";
    return "HUD";
  }

  private static String title(String s) {
    if (s.equals("HUD")) return s;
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
    Collections.sort(out, (a, b) -> Integer.compare(usefulness(a.name()), usefulness(b.name())));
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
    if (m instanceof dev.cbui.feature.FeatureModule && ((dev.cbui.feature.FeatureModule) m).searchWords().toLowerCase(Locale.ROOT).contains(q)) return true;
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
      style.font = Setting.tip(new Setting.Choice("Font", dev.cbui.config.GlobalOptions.uiFont == 0 ? "luka" : "Minecraft", "luka", "Minecraft"),
          "Menus and HUD. A module's own Minecraft font switch still wins");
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
      @Override public void set(int code) {
        key.setKeyCode(code);
        net.minecraft.client.settings.KeyBinding.resetKeyBindingArrayAndHash();
        mc.gameSettings.saveOptions();
      }
    });
    return row;
  }

  /** Settings > Appearance, the rows of idek's tab (plus the menu animations): every Onyx screen follows them. */
  private void appearanceRows(List<Row> out) {
    style.look = Setting.tip(new Setting.Choice("Menu look", Onyx.glass() ? "Glass" : "Solid", "Glass", "Solid"),
        "Glass lets the game show through the menus; Solid is a plain dark panel");
    style.look.set(Onyx.glass() ? "Glass" : "Solid");
    out.add(new Row(style.look, "Menu", false, null));
    style.theme = Setting.tip(new Setting.Choice("Theme", THEME_NAMES[0], THEME_NAMES), "The menus' colours. Onyx is black and white; Paper is light");
    String chosen = OnyxOptions.text("menuTheme", "onyx");
    for (int i = 0; i < Onyx.THEMES.length; i++) if (Onyx.THEMES[i].equalsIgnoreCase(chosen)) style.theme.set(THEME_NAMES[i]);
    out.add(new Row(style.theme, "Menu", false, null));
    style.animations = new Setting.Toggle("Menu animations", true, "Fades and the opening animation of this menu");
    style.animations.set(dev.cbui.config.GlobalOptions.menuAnimations);
    out.add(new Row(style.animations, "Menu", false, null));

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
    else if (s == style.theme) OnyxOptions.set("menuTheme", Onyx.THEMES[Math.max(0, java.util.Arrays.asList(THEME_NAMES).indexOf(style.theme.get()))]);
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

  private static void put(String key, String value, boolean live) {
    if (live) OnyxOptions.setLive(key, value);
    else OnyxOptions.set(key, value);
  }

  private dev.cbui.config.ProfileFiles profiles() {
    if (profiles == null) profiles = new dev.cbui.config.ProfileFiles(new java.io.File(mc.mcDataDir, "config/cbui/profiles"));
    return profiles;
  }

  /** The Profiles page: Default and the saved profiles, then the Lunar Client ones that can be copied. */
  private List<Row> profileRows() {
    List<Row> out = new ArrayList<>();
    profileNames = profiles().list();
    profileScan = System.currentTimeMillis();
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

  /** The current page's rows again (after a preset, profile or list change), keeping the scroll. */
  private void reload() {
    rows = view == View.CARD && card != null ? cardRows(card) : view == View.SETTINGS ? tabRows(tab) : view == View.PROFILES ? profileRows() : new ArrayList<Row>();
    drag = listening = typing = palette = -1;
  }

  // ---- presets and profiles ----

  private void startNaming(int kind, String name) {
    naming = kind;
    renaming = name;
    nameText = name == null ? "" : name;
    nameError = "";
    searching = false;
  }

  private void commitName() {
    String name = nameText.trim();
    try {
      if (naming == PRESET) {
        dev.cbui.config.ProfileFiles.ensureName(name, "Preset");
        if (renaming != null) dev.cbui.config.StylePresets.rename(renaming, name);
        else dev.cbui.config.StylePresets.create(name, modules());
      } else {
        dev.cbui.config.ProfileFiles.ensureName(name);
        if (renaming != null) {
          profiles().rename(renaming, name);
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
      save();
      if (name.equals("Default")) Cbui.config().load(Cbui.hud());
      else Cbui.config().apply(Cbui.hud(), profiles().load(name));
      setActive(name);
      status = "Switched to " + name;
    } catch (Exception error) {
      status = "Could not load " + name;
      Cbui.reportOnce("profile switch", error);
    }
  }

  private void deleteProfile(String name) {
    try {
      profiles().delete(name);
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

  /** The latest state of the profile is saved first, then its file is shown, ready to drag into a chat. */
  private void shareProfile(String name) {
    try {
      if (name.equals(activeProfile())) save();
      dev.cbui.feature.shotchat.ShotDesktop.reveal(profiles().file(name));
      status = "Send \"" + name + ".json\" to share it";
    } catch (Exception error) {
      status = "Could not open " + profiles().directory().getAbsolutePath();
      Cbui.reportOnce("profile share", error);
    }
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
    if (opened == 0) opened = System.currentTimeMillis();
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
    float pw = Math.max(520, Math.min(980, sw - 60)), ph = Math.max(320, Math.min(580, sh - 60));
    // a moved panel stays reachable: at least 160 wide and its top 60 on the screen
    offX = Math.max(-(sw + pw) / 2 + 160, Math.min((sw + pw) / 2 - 160, offX));
    offY = Math.max(-(sh - ph) / 2, Math.min((sh + ph) / 2 - 60, offY));
    boolean moved = offX != 0 || offY != 0;
    // moved aside, the world and HUD behind are barely darkened, so changes show as they really look
    if (mc.theWorld != null) Onyx.rect(0, 0, sw, sh, Onyx.fade(th.dim, appear * (moved ? 0.3f : 1f)));
    else Onyx.rect(0, 0, sw, sh, 0xFF050505);
    hits = new ArrayList<>();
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
    float w = 186;
    boolean hover = over(nx, ny, w, 34);
    if (on) Onyx.round(nx, ny, w, 34, th.rs, th.selected);
    else if (hover) Onyx.round(nx, ny, w, 34, th.rs, Onyx.fade(th.selected, 0.6f));
    Onyx.text(Onyx.fit(label, 14, false, w - 36 - indent), nx + 12 + indent, ny + 9, 14, false, on || hover ? th.text : th.muted);
    hit(nx, ny, w, 34, action);
  }

  private void sidebar(Onyx.Theme th, float x, float y, float h) {
    Onyx.image(LOGO, x + 19, y + 21, 21, 21, 0, 0, 1, 1);
    Onyx.text("luka", x + 47, y + 21, 18, true, th.text);
    float nx = x + 12, ny = y + 68, w = 186;
    boolean inMods = view == View.MODS || view == View.CARD;
    item(th, nx, ny, "Mods", false, () -> {
      if (view != View.MODS) { go(View.MODS); modsOpen = true; } else modsOpen = !modsOpen;
    }, 0);
    if (inMods) {
      Onyx.text("Mods", nx + 12, ny + 9, 14, false, th.text);
      Onyx.round(nx + 2, ny + 10, 3, 14, 1.5f, th.accent);
    }
    Onyx.chevron(nx + w - 16, ny + 17, fold, th.muted);
    ny += 36;
    List<String> names = new ArrayList<>();
    names.add("All");
    names.add("Enabled");
    for (String c : categories()) names.add(title(c));
    float full = names.size() * 34, shown = full * ease(fold);
    if (shown > 0.5f) {
      Onyx.clip(nx, ny, w, shown);
      for (int i = 0; i < names.size(); i++) {
        final int n = i;
        float iy = ny + i * 34 - (full - shown) * 0.25f;
        item(th, nx, iy, names.get(i), inMods && category == i, () -> { category = n; go(View.MODS); }, 14);
      }
      Onyx.unclip();
    }
    ny += shown + 2;
    Onyx.rect(nx + 8, ny + 2, w - 16, 1, th.line);
    ny += 8;
    item(th, nx, ny, "Settings", view == View.SETTINGS, () -> { tab = 0; go(View.SETTINGS); }, 0);
    ny += 36;
    item(th, nx, ny, "HUD editor", false, this::openHudEditor, 0);
    ny += 36;
    item(th, nx, ny, "Profiles", view == View.PROFILES, () -> go(View.PROFILES), 0);
    ny += 36;
    if (OnyxMainMenu.replaysInstalled()) {
      item(th, nx, ny, "Replays", false, () -> OnyxMainMenu.open("dev.subframe.ReplayManagerScreen", this), 0);
      ny += 36;
    }
    if (dev.cbui.Release.COSMETICS) cosmeticsButton(th, nx, Math.max(ny + 4, y + h - 92), w);
    Onyx.text("luka " + OnyxMainMenu.version(), nx + 12, y + h - 34, 12.5f, false, th.muted);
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
    mc.displayGuiScreen(new dev.cbui.gui.ModuleMenu(this).inHud());
  }

  private void modsView(Onyx.Theme th, float x, float y, float w, float h, boolean blink) {
    float bw = 150, fw = w - bw - 12;
    int count = allCards().size();
    if (search.isEmpty() || !searching) searchAll = false;
    Onyx.field(th, x, y, fw, 42, search, "Search " + count + " mods and their settings", searching, blink, searchAll);
    hit(x, y, fw, 42, () -> { searching = true; searchAll = false; });
    Onyx.button(th, x + fw + 12, y, bw, 42, "Edit HUD layout", true, over(x + fw + 12, y, bw, 42));
    hit(x + fw + 12, y, bw, 42, this::openHudEditor);
    float top = y + 60;
    room = h - 60;
    int cols = w >= 640 ? 4 : 3;
    float gap = 12, cw = (w - gap * (cols - 1)) / cols, ch = 112;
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
      float alpha = on ? 1 : 0.75f;
      Onyx.round(cx, cy, cw, ch, th.rs + 2, hover ? Onyx.mix(th.card, th.text, 0.05f) : th.card);
      Onyx.outline(cx, cy, cw, ch, th.rs + 2, 1, on ? th.cardOn : th.line);
      net.minecraft.util.ResourceLocation pic = designedIcon(m.name());
      if (pic != null) {
        Onyx.round(cx + 14, cy + 14, 34, 34, th.rs, Onyx.alpha(th.text, on ? 0x24 : 0x14));
        smooth(pic);
        Onyx.image(pic, cx + 21, cy + 21, 20, 20, 0, 0, 1, 1, on ? th.ink() : Onyx.alpha(th.ink(), 0x80));
      } else {
        Onyx.icon(th, cx + 14, cy + 14, 34, initials(m.name()), on);
      }
      hit(cx, cy, cw, ch, () -> { card = m; go(View.CARD); });
      hit(cx + cw - 58, cy + 12, 50, 38, () -> toggle(m));
      Onyx.toggle(th, cx + cw - 52, cy + 20, t == null ? (on ? 1 : 0) : t);
      Onyx.text(Onyx.fit(m.name(), 14.5f, true, cw - 28), cx + 14, cy + 60, 14.5f, true, Onyx.fade(th.text, alpha));
      String sub = m.serverBlocked() ? "Off on this server" : title(categoryOf(m));
      Onyx.text(Onyx.fit(sub, 12, false, cw - 46), cx + 14, cy + 82, 12, false, m.serverBlocked() ? 0xFFFFB347 : Onyx.fade(th.muted, alpha));
      Onyx.gear(cx + cw - 22, cy + 89, Onyx.fade(hover ? th.text : th.muted, alpha));
    }
    if (cards.isEmpty()) Onyx.centred(search.isEmpty() ? "Nothing here yet." : "No mod matches the search.", x + w / 2, top + 40, 14, false, th.muted);
    Onyx.unclip();
    hitBottom = -1;
    scrollbar(th, x + w + 10, top, room);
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
    Onyx.round(hover ? x - 1 : x, by, hover ? 5 : 3, h, hover ? 2.5f : 1.5f, Onyx.fade(hover ? th.text : th.muted, hover ? 0.7f : 0.6f));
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
      Onyx.text(Onyx.fit("Each profile keeps its own HUD layout and mod settings.", 13, false, w), x, y + 38, 13, false, th.muted);
      float nw = Onyx.width("New profile", 13.5f, true) + 32, fw = Onyx.width("Open folder", 13.5f, false) + 32;
      Onyx.button(th, x + w - nw, y, nw, 34, "New profile", true, over(x + w - nw, y, nw, 34));
      hit(x + w - nw, y, nw, 34, () -> startNaming(PROFILE, null));
      boolean onFolder = over(x + w - nw - 8 - fw, y, fw, 34);
      Onyx.button(th, x + w - nw - 8 - fw, y, fw, 34, "Open folder", false, onFolder);
      hit(x + w - nw - 8 - fw, y, fw, 34, this::openProfilesFolder);
      top = y + 80;
    } else {
      Onyx.text("Settings", x, y + 2, 24, true, th.text);
      float tx = x, ty = y + 42;
      for (int i = 0; i < TABS.length; i++) {
        final int n = i;
        float tw = Onyx.width(TABS[i], 13.5f, false) + 28;
        boolean on = i == tab, hover = over(tx, ty, tw, 30);
        Onyx.round(tx, ty, tw, 30, 15, on ? th.primary : hover ? th.selected : th.button);
        if (!on) Onyx.outline(tx, ty, tw, 30, 15, 1, th.line);
        Onyx.centred(TABS[i], tx + tw / 2, ty + 7, 13.5f, false, on ? th.primaryText : th.text);
        hit(tx, ty, tw, 30, () -> { tab = n; go(View.SETTINGS); });
        tx += tw + 8;
      }
      top = ty + 46;
    }
    room = y + h - top - (view == View.CARD ? 52 : view == View.PROFILES && !status.isEmpty() ? 28 : 0);
    Onyx.clip(x - 6, top, w + 12, room);
    hitTop = top;
    hitBottom = top + room;
    float ry = top - scroll;
    String hint = null;
    float hintY = 0;
    // groups in order: heading, open rows, "+ N more" / the folded rows and "Show less"
    List<String> order = new ArrayList<>();
    for (Row r : rows) if (r.s.shown() && !order.contains(r.group)) order.add(r.group);
    boolean first = true;
    for (String g : order) {
      List<Integer> basic = new ArrayList<>(), folded = new ArrayList<>();
      for (int i = 0; i < rows.size(); i++) if (rows.get(i).group.equals(g) && rows.get(i).s.shown()) (rows.get(i).folded ? folded : basic).add(i);
      boolean opened = openGroups.contains(g);
      if (basic.isEmpty() && !folded.isEmpty() && !g.isEmpty() && !opened) {
        ry += first ? 2 : 10;
        foldLine(th, x, ry, w, g, folded.size(), true);
        ry += 36;
        first = false;
        continue;
      }
      if (!g.isEmpty()) {
        ry += first ? 2 : 14;
        Onyx.text(g.toUpperCase(Locale.ROOT), x, ry, 11.5f, true, th.muted);
        ry += 24;
      }
      first = false;
      List<Integer> shown = new ArrayList<>(basic);
      if (opened) shown.addAll(folded);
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
      if (!folded.isEmpty()) {
        if (opened) {
          boolean hover = over(x - 6, ry, w + 12, 30);
          Onyx.text("Show less", x + 6, ry + 7, 13, false, hover ? th.text : th.muted);
          Onyx.chevron(x + w - 10, ry + 15, 1, th.muted);
          hit(x - 6, ry, w + 12, 30, () -> openGroups.remove(g));
          ry += 32;
        } else {
          foldLine(th, x, ry, w, g, folded.size(), false);
          ry += 36;
        }
      }
    }
    if (rows.isEmpty()) Onyx.text("Nothing to set here.", x, top + 8, 13.5f, false, th.muted);
    listH = ry + scroll - top;
    Onyx.unclip();
    hitBottom = -1;
    scrollbar(th, x + w + 10, top, room);
    if (view == View.PROFILES && !status.isEmpty()) Onyx.text(Onyx.fit(status, 13, false, w), x, y + h - 18, 13, false, th.muted);
    if (view == View.CARD && card != null) {
      boolean armed = System.currentTimeMillis() - resetArmed < 3000;
      String label = armed ? "Sure? Press again to reset" : "Reset mod";
      float bw = Onyx.width(label, 14, true) + 36, by = y + h - 40;
      Onyx.button(th, x, by, bw, 38, label, false, over(x, by, bw, 38));
      final AbstractHudModule m = card;
      hit(x, by, bw, 38, () -> {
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

  private void foldLine(Onyx.Theme th, float x, float ry, float w, String g, int count, boolean whole) {
    float rh = 34;
    boolean hover = over(x - 6, ry, w + 12, rh);
    if (hover || whole) Onyx.round(x - 6, ry, w + 12, rh, th.rs, Onyx.fade(th.selected, hover ? 0.9f : 0.45f));
    float countW = whole ? Onyx.width(count + " settings", 12.5f, false) + 40 : 30;
    Onyx.text(Onyx.fit(whole ? g : "+ " + count + " more", whole ? 14 : 13, whole, w - 6 - countW), x + 6, ry + 9, whole ? 14 : 13, whole, hover || whole ? th.text : th.muted);
    if (whole) Onyx.right(count + " settings", x + w - 26, ry + 10, 12.5f, false, th.muted);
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
      if (widget.click(gx, gy, gw, mx, my)) { widgetAt = widget; widgetX = gx; widgetY = gy; widgetW = gw; }
      save();
    });
  }

  private static String keyText(int code) {
    if (code == 0) return "None";
    try {
      String name = GameSettings.getKeyDisplayString(code);
      if (name != null && !name.trim().isEmpty()) return name;
    } catch (Throwable ignored) {
      // the number below
    }
    return "Key " + code;
  }

  private static String numberText(Setting.Slider s, float v) {
    if (s.step() >= 1) return String.valueOf(Math.round(v));
    String t = String.format(Locale.ROOT, "%.2f", v);
    while (t.contains(".") && (t.endsWith("0") || t.endsWith("."))) t = t.substring(0, t.length() - 1);
    return t;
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
    } else if (s instanceof Setting.Toggle) {
      boolean on = Boolean.TRUE.equals(s.get());
      Onyx.toggle(th, right - 38, cy - 11, on ? 1 : 0);
      hit(x - 6, y, w + 12, 40, () -> { ((Setting.Toggle) s).set(!Boolean.TRUE.equals(s.get())); changed(row); });
      controlW = 40;
    } else if (s instanceof Setting.Slider) {
      Setting.Slider sl = (Setting.Slider) s;
      float v = sl.get(), f = sl.max() > sl.min() ? (v - sl.min()) / (sl.max() - sl.min()) : 0;
      float tw = Math.max(120, Math.min(220, w * 0.32f)), vw = 56, tx = right - vw - tw;
      boolean dragging = drag == i;
      Onyx.slider(th, tx, cy - 11, tw, f, dragging || over(tx - 8, y, tw + 16, 40));
      Onyx.right(numberText(sl, v), right, y + 11, 13.5f, false, th.text);
      hit(tx - 8, y, tw + 16, 40, () -> { drag = i; dragX = tx; dragW = tw; slide(); });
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
      Onyx.outline(bx, y + 6, tw, 28, 8, 1, th.line);
      Onyx.centred(text, bx + tw / 2, y + 12, 13, true, waiting ? th.primaryText : th.text);
      hit(bx, y + 6, tw, 28, () -> listening = i);
      controlW = tw;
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
    float labelW = Onyx.text(Onyx.fit(s.name(), 14, false, lw), lx, y + 11, 14, false, th.text);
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
      if (row.kind == PROFILE && !name.equals("Default")) buttons.add("Share");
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
    Onyx.text(Onyx.fit(renaming != null ? "Rename " + what : naming == PRESET ? "Save style preset" : "New profile", 17, true, bw - 40), bx + 20, by + 18, 17, true, th.text);
    Onyx.field(th, bx + 20, by + 52, bw - 40, 38, nameText, "Name", true, blink);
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

  private void slide() {
    if (drag < 0 || drag >= rows.size() || dragW <= 0) return;
    Row row = rows.get(drag);
    if (!(row.s instanceof Setting.Slider)) return;
    Setting.Slider s = (Setting.Slider) row.s;
    float f = Math.max(0, Math.min(1, (px - dragX) / dragW));
    float v = s.min() + (s.max() - s.min()) * f;
    if (Math.abs(v - s.get()) > 1e-6f) {
      s.set(v);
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
      if (nameText.length() > 40) nameText = nameText.substring(0, 40);
      return;
    }
    if (listening >= 0) {
      if (listening < rows.size() && rows.get(listening).s instanceof Setting.Key) {
        ((Setting.Key) rows.get(listening).s).set(key == Keyboard.KEY_ESCAPE ? 0 : key);
        changed(rows.get(listening));
      }
      listening = -1;
      return;
    }
    if (typing >= 0) {
      if (key == Keyboard.KEY_ESCAPE || key == Keyboard.KEY_RETURN) commitText();
      else if (key == Keyboard.KEY_BACK) { if (!typed.isEmpty()) typed = typed.substring(0, typed.length() - 1); }
      else if ((key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown())) typed += GuiScreen.getClipboardString();
      else if (c >= 32 && c != 127) typed += c;
      return;
    }
    // page keys scroll the list (Home and End to its ends)
    if (key == Keyboard.KEY_NEXT || key == Keyboard.KEY_PRIOR) { scrollTo += (key == Keyboard.KEY_NEXT ? 1 : -1) * room * 0.8f; return; }
    if (key == Keyboard.KEY_HOME || key == Keyboard.KEY_END) { scrollTo = key == Keyboard.KEY_HOME ? 0 : listH; return; }
    if (key == Keyboard.KEY_ESCAPE) {
      if (palette >= 0) palette = -1;
      else if (searching && !search.isEmpty()) search = "";
      else if (view != View.MODS) go(View.MODS);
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
    if (typing >= 0 && typing < rows.size() && rows.get(typing).s instanceof Setting.Text) {
      ((Setting.Text) rows.get(typing).s).set(typed);
      changed(rows.get(typing));
    }
    typing = -1;
  }

  private void close() {
    mc.displayGuiScreen(parent);
  }
}
