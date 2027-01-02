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
 * The luka menu (right shift): a window with a title bar, on its left the search and the pages in groups, on its right the
 * mods as cards, a mod's settings, the HUD presets or the client settings. The values are the HUD modules' own settings.
 */
public final class OnyxModMenu extends GuiScreen {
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
  private static final String[] TABS = {"HUD presets", "Menus", "General"};
  /** The first tab has its own place on the left (HUD presets); the other two are the Settings page. */
  private static final int HUD_TAB = 0, MENUS_TAB = 1, GENERAL_TAB = 2;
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
  private int tab = MENUS_TAB;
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
    Setting.Toggle titleServers, cosmetics, menuReturn;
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

  /** The page the menu key closed the menu on, for the next press of it; null once shown again or left with Escape. */
  private static Place left;

  private static final class Place {
    View view;
    AbstractHudModule card;
    int tab, category;
    float scroll;
    String search, pageTab, find;
    Map<String, Boolean> open;
    /** The Pack Maker lay over that page. */
    boolean packMaker;
  }

  private void remember() {
    left = null;
    if (mc.theWorld == null || !OnyxOptions.flag("menuReturn", true)) return;
    Place p = new Place();
    p.view = view;
    p.card = card;
    p.tab = tab;
    p.category = category;
    p.scroll = scrollTo;
    p.search = search;
    p.pageTab = pageTab;
    p.find = find;
    p.open = new HashMap<>(openState);
    left = p;
  }

  /** The Pack Maker opened from this menu closes with the menu key too, and the next press brings it back. False: another key, or opened elsewhere. */
  public static boolean closedWith(int key, GuiScreen over) {
    net.minecraft.client.Minecraft game = net.minecraft.client.Minecraft.getMinecraft();
    if (key == 0 || key != menuKey() || Keyboard.isRepeatEvent() || game.theWorld == null || !(over instanceof OnyxModMenu)) return false;
    ((OnyxModMenu) over).remember();
    if (left != null) left.packMaker = true;
    game.displayGuiScreen(null);
    return true;
  }

  /** The menu as the menu key closed it, over the key's screen {@code home}; null when it was left another way. */
  static GuiScreen whereLeft(GuiScreen home) {
    Place p = left;
    left = null;
    if (p == null || !OnyxOptions.flag("menuReturn", true) || p.view == View.CARD && (!modules().contains(p.card) || !p.card.visible())) return null;
    OnyxModMenu menu = new OnyxModMenu(home);
    menu.toGame = true;
    menu.back = p;
    AbstractHudModule maker = p.packMaker && Cbui.hud() != null ? Cbui.hud().find("Pack Maker") : null;
    GuiScreen own = maker instanceof dev.cbui.feature.ScreenCard ? ((dev.cbui.feature.ScreenCard) maker).open(menu) : null;
    return own != null ? own : menu;
  }

  /** What to show first, and how far its list was scrolled: known only once the list has been drawn. */
  private Place back;
  private float backTo = -1;

  private void goBack() {
    Place p = back;
    back = null;
    card = p.card;
    tab = p.tab;
    category = p.category;
    search = p.search;
    go(p.view);
    pageTab = p.pageTab;
    find = p.find;
    openState.putAll(p.open);
    backTo = p.scroll;
  }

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

  /** The cards, the categories that have some and how many each has: worked out again after a click or a key, else five times a second. */
  private List<AbstractHudModule> allCards;
  private List<String> shownCategories;
  private final Map<String, Integer> inCategory = new HashMap<>();
  private long listedAt;

  private List<AbstractHudModule> allCards() {
    if (allCards == null) allCards = sortedCards();
    return allCards;
  }

  private List<AbstractHudModule> sortedCards() {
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
    if (shownCategories != null) return shownCategories;
    List<String> out = new ArrayList<>();
    List<AbstractHudModule> all = allCards();
    for (String c : CATEGORIES)
      for (AbstractHudModule m : all) if (categoryOf(m).equals(c)) { out.add(c); break; }
    shownCategories = out;
    return out;
  }

  private List<AbstractHudModule> cards() {
    List<String> cats = categories();
    String q = search.trim().toLowerCase(Locale.ROOT);
    List<AbstractHudModule> out = new ArrayList<>(), described = new ArrayList<>();
    for (AbstractHudModule m : allCards()) {
      if (!listed(m, cats)) continue;
      if (q.isEmpty() || byName(m, q) || otherWords(m, q)) out.add(m);
      else if (PageLayout.plan(m.name()).about.toLowerCase(Locale.ROOT).contains(q)) described.add(m);
    }
    // what lives on the Settings page is found by its name too, with its switch on the card
    if (!q.isEmpty() && category == 0) for (AbstractHudModule m : modules()) if (m.visible() && livesInSettings(m) && (byName(m, q) || otherWords(m, q))) out.add(m);
    out.addAll(described);
    return out;
  }

  /** Whether the chosen chip (All, Favourites, Enabled, a category) lists this mod. */
  private boolean listed(AbstractHudModule m, List<String> cats) {
    if (category == -1) return names("favouriteMods").contains(m.name());
    if (category == 1) return m.userEnabled();
    return category < 2 || category - 2 < cats.size() && categoryOf(m).equals(cats.get(category - 2));
  }

  /** The headings of the found settings, in the order they are shown, and how many of each are shown before "Show more". */
  private static final String[] FOUND = {"Minecraft settings", "Mod settings", "Client settings"};
  private static final int FOUND_SHOWN = 8;
  /** The settings the search found, listed under the mods, and the mod each belongs to (none: Minecraft's or the client's own). */
  private final Map<Row, AbstractHudModule> foundIn = new java.util.IdentityHashMap<>();
  /** The found rows that are Minecraft's own options. */
  private final Map<Row, GameOptions.Option> foundGame = new java.util.IdentityHashMap<>();
  /** Where each heading's rows start in {@link #rows} (the last entry: the end), and how many more it has. */
  private final int[] foundFrom = new int[FOUND.length + 1], foundMore = new int[FOUND.length];
  private final boolean[] foundAll = new boolean[FOUND.length];
  private String foundFor = "";

  /** Looks the settings up again when the words or the chip changed. */
  private void findSettings(String q) {
    String key = q.length() < 2 ? "" : category + " " + q;
    if (key.equals(foundFor)) return;
    foundFor = key;
    java.util.Arrays.fill(foundAll, false);
    lookUp(q, key.isEmpty());
  }

  private void lookUp(String q, boolean nothing) {
    foundIn.clear();
    foundGame.clear();
    java.util.Arrays.fill(foundFrom, 0);
    java.util.Arrays.fill(foundMore, 0);
    rows = new ArrayList<>();
    drag = listening = typing = palette = -1;
    drop = null;
    if (nothing) return;
    List<String> cats = categories();
    List<List<List<Row>>> parts = new ArrayList<>();
    for (int i = 0; i < FOUND.length; i++) {
      parts.add(new ArrayList<List<Row>>());
      for (int j = 0; j < 3; j++) parts.get(i).add(new ArrayList<Row>());
    }
    if (category == 0) {
      try {
        for (final GameOptions.Option o : GameOptions.all(this)) {
          int rank = rank(spell(o.s.name()), o.page.equals("Sounds") ? "sound volume music" : o.page, q);
          if (rank < 0 || o.s.widget() != null) continue;
          Row row = o.open != null ? new Row(o.s.name(), "Open", o.page, o.open) : new Row(o.s, o.page, false, null);
          foundGame.put(row, o);
          parts.get(0).get(rank).add(row);
        }
      } catch (Throwable error) {
        Cbui.reportOnce("onyx menu game options", error);
      }
    }
    for (final AbstractHudModule m : allCards()) {
      if (!listed(m, cats)) continue;
      Map<String, String> labels = PageLayout.plan(m.name()).labels;
      for (Row r : cardRows(m)) {
        if (r.s.widget() != null) continue;
        String plain = plainLabel(r), own = labels.get(plain.toLowerCase(Locale.ROOT));
        final String label = own != null ? own : spell(plain);
        int rank = rank(label, r.s.name(), q);
        if (rank < 0) continue;
        // a setting that waits for another one is found too; its own page shows what it needs
        Row row = r.s.shown() ? r : new Row(label, "Open", "", () -> openAt(m, label));
        foundIn.put(row, m);
        parts.get(1).get(rank).add(row);
      }
    }
    if (category == 0) {
      Style kept = style;
      for (int i = 0; i < TABS.length; i++) {
        final int n = i;
        for (Row r : tabRows(i)) {
          int rank = r.kind != 0 || r.s.widget() != null ? -1 : rank(spell(plainLabel(r)), r.group, q);
          if (rank >= 0) parts.get(2).get(rank).add(new Row(spell(plainLabel(r)), "Open", TABS[n], () -> { tab = n; go(View.SETTINGS); jumpTo(null, r.s, label(r)); }));
        }
      }
      style = kept;
    }
    for (int i = 0; i < FOUND.length; i++) {
      foundFrom[i] = rows.size();
      List<Row> part = new ArrayList<>();
      for (List<Row> l : parts.get(i)) part.addAll(l);
      // one or two more are simply shown
      int shown = foundAll[i] || part.size() <= FOUND_SHOWN + 2 ? part.size() : FOUND_SHOWN;
      foundMore[i] = part.size() - shown;
      rows.addAll(part.subList(0, shown));
    }
    foundFrom[FOUND.length] = rows.size();
  }

  /** How tall the found settings are, with their headings. */
  private float foundHeight() {
    float h = 0;
    for (int i = 0; i < FOUND.length; i++) {
      int n = foundFrom[i + 1] - foundFrom[i];
      if (n > 0) h += 50 + (n + (foundMore[i] > 0 ? 1 : 0)) * ROW;
    }
    return h - 12;
  }

  /** 0: the name starts with the words, 1: one of its words does, 2: they are somewhere in it, -1: not at all. */
  private static int rank(String label, String name, String q) {
    String l = label.toLowerCase(Locale.ROOT);
    return l.startsWith(q) ? 0 : l.contains(" " + q) ? 1 : l.contains(q) || name.toLowerCase(Locale.ROOT).contains(q) ? 2 : -1;
  }

  /** The mod's page, with this setting looked up. */
  private void openAt(AbstractHudModule m, String label) {
    openMod(m);
    if (view == View.CARD && card == m) find = label;
  }

  /** The setting a search result led to: its page scrolls there and the row is lit for a moment. */
  private Setting<?> jump;
  private String jumpLabel = "";
  private long jumpAt;
  private boolean jumpSeek;
  /** How far down its page the row was drawn, or negative. */
  private float jumpY;

  /** Opens the page of a found setting with everything unfolded that hides its row. */
  private void jumpTo(AbstractHudModule m, Setting<?> s, String label) {
    if (m != null) {
      openMod(m);
      if (view != View.CARD || card != m) return; // the mod has a screen of its own
      for (Row r : rows) if (r.s == s && PageLayout.plan(m.name()).tabs.contains(r.group)) { pageTab = r.group; arrange(); break; }
    }
    jump = null;
    for (Row r : rows) if (r.s == s) jump = s;
    if (jump == null) for (Row r : rows) if (r.s.name().equals(s.name()) && label(r).equals(label)) jump = r.s;
    for (PageLayout.Section part : page) if (unfold(part.nodes)) openState.put("s:" + part.title, true);
    jumpLabel = label;
    jumpSeek = true;
  }

  private boolean unfold(List<PageLayout.Node> nodes) {
    boolean here = false;
    for (PageLayout.Node n : nodes) {
      Setting<?> s = rows.get(n.row).s;
      if (unfold(n.kids)) {
        openState.put("k:" + s.name(), true);
        here = true;
      }
      if (s == jump) here = true;
    }
    return here;
  }

  /** After the rows were drawn: moves the page to the row, or lists only it when the page does not show it. */
  private void jumped(float room) {
    if (!jumpSeek) return;
    jumpSeek = false;
    if (jumpY >= 0) {
      scroll = scrollTo = Math.max(0, Math.min(Math.max(0, listH - room), jumpY - room / 3));
      jumpAt = System.currentTimeMillis();
    } else if (view == View.CARD) find = jumpLabel;
  }

  /** The light behind the row a search result led to. */
  private void jumpLight(Onyx.Theme th, Setting<?> s, float x, float y, float w, float h) {
    if (s != jump || jump == null) return;
    jumpY = y + scroll - hitTop;
    float left = 1 - (System.currentTimeMillis() - jumpAt) / (float) ShowOption.MS;
    if (jumpSeek || left <= 0) return;
    float lit = Math.min(1, left * 3);
    Onyx.round(x - 6, y + 2, w + 12, h - 4, th.rs, Onyx.alpha(th.accent, Math.round(0x38 * lit)));
    Onyx.outline(x - 6, y + 2, w + 12, h - 4, th.rs, 1, Onyx.alpha(th.accent, Math.round(0xC0 * lit)));
  }

  private static boolean otherWords(AbstractHudModule m, String q) {
    return m instanceof dev.cbui.hud.SearchWords && ((dev.cbui.hud.SearchWords) m).searchWords().toLowerCase(Locale.ROOT).contains(q);
  }

  private static boolean byName(AbstractHudModule m, String q) {
    return m.name().toLowerCase(Locale.ROOT).contains(q) || PageLayout.title(m.name()).toLowerCase(Locale.ROOT).contains(q);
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
    if (m instanceof dev.cbui.feature.chat.ChatModule && dev.cbui.feature.chat.ChatPlaceModule.get() != null)
      for (Setting<?> s : dev.cbui.feature.chat.ChatPlaceModule.get().gameRows()) out.add(new Row(s, s.group(), false, null));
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
    if (tab == HUD_TAB) {
      presetReady = dev.cbui.config.ProfileCode.hudIn(GuiScreen.getClipboardString());
      for (String name : dev.cbui.config.StylePresets.list()) out.add(new Row(name, PRESET, "", null));
      style.copies = dev.cbui.hud.GlobalStyle.build(modules());
      for (Setting<?> s : style.copies) out.add(new Row(s, s.group(), false, null));
      style.shadow = new Setting.Toggle("Text shadow", true, "Shadow on all text: chat, hotbar, tooltips and every HUD module");
      style.shadow.set(dev.cbui.config.GlobalOptions.textShadow);
      out.add(new Row(style.shadow, "Text", false, null));
      style.font = fontChoice();
      out.add(new Row(style.font, "Text", false, null));
    } else if (tab == MENUS_TAB) {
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
    style.pauseMenu = Setting.tip(new Setting.Choice("Pause menu", "luka", "luka", "Minecraft"),
        "Escape in a world: luka's menu with the server, Friends and Rejoin, or Minecraft's own with a Mods button");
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
    style.menuReturn = new Setting.Toggle("Reopen where you left off", true,
        "Closed with the menu key, the menu comes back on the same page the next time you press it. Escape always leaves it for good");
    style.menuReturn.set(OnyxOptions.flag("menuReturn", true));
    out.add(new Row(style.menuReturn, "Menu", false, null));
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

    style.accent = new Setting.Color("Accent colour", Onyx.DEFAULT_ACCENT, "Switches, sliders and main buttons");
    style.accent.set(0xFF000000 | OnyxOptions.colour("menuAccent", Onyx.DEFAULT_ACCENT));
    out.add(new Row(style.accent, "Accent", false, null));

    style.opacity = new Setting.Slider("Panel opacity", 100, 20, 100, 5, "How see-through the panels are (percent of the theme's own)");
    style.opacity.set(OnyxOptions.number("menuOpacity", 100));
    out.add(new Row(style.opacity, "Panels", false, null));
    style.radius = new Setting.Slider("Corner roundness", Onyx.RADIUS, 0, 24, 1, "The corner radius of panels, cards and buttons");
    style.radius.set(OnyxOptions.number("menuRadius", Onyx.RADIUS));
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
    if (style == null || view != View.SETTINGS || tab != MENUS_TAB) return false;
    if (s == style.opacity) put("menuOpacity", String.valueOf(Math.round(style.opacity.get())), live);
    else if (s == style.radius) put("menuRadius", String.valueOf(Math.round(style.radius.get())), live);
    else if (s == style.accent) {
      put("menuOwnAccent", "true", live);
      put("menuAccent", String.format("#%08X", style.accent.get()), live);
    }
    else if (live) return false;
    else if (s == style.look) OnyxOptions.set("menuLook", style.look.get().toLowerCase(Locale.ROOT));
    else if (s == style.gameMenus) OnyxOptions.set("gameMenus", String.valueOf("luka".equals(style.gameMenus.get())));
    else if (s == style.pauseMenu) OnyxOptions.set("pauseMenu", "luka".equals(style.pauseMenu.get()) ? "luka" : "minecraft");
    else if (s == style.pause) OnyxOptions.set("pauseButtons", "Minecraft".equals(style.pause.get()) ? "minecraft" : "luka");
    else if (s == style.key) OnyxOptions.set("menuHome", String.valueOf(KEY_OPENS[0].equals(style.key.get())));
    else if (s == style.menuReturn) OnyxOptions.set("menuReturn", String.valueOf(style.menuReturn.get()));
    else if (s == style.theme) OnyxOptions.set("menuTheme", Onyx.THEMES[Math.max(0, java.util.Arrays.asList(THEME_NAMES).indexOf(style.theme.get()))]);
    else if (s == style.cosmetics) OnyxOptions.set("cosmeticsButton", String.valueOf(style.cosmetics.get()));
    else if (s == style.home) OnyxOptions.set("homeScreen", "Minecraft".equals(style.home.get()) ? "minecraft" : "luka");
    else if (s == style.titleButtons) OnyxOptions.set("titleButtons", style.titleButtons.get().toLowerCase(Locale.ROOT));
    else if (s == style.titleServers) OnyxOptions.set("titleServers", String.valueOf(style.titleServers.get()));
    else if (s == style.titleScene) OnyxOptions.set("titleScene", style.titleScene.get().toLowerCase(Locale.ROOT));
    else if (s == style.expert) OnyxOptions.set("expert", String.valueOf(style.expert.get()));
    else if (s == style.animations) dev.cbui.config.GlobalOptions.menuAnimations = style.animations.get();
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
  private boolean codeReady, presetReady;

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
    foundFor = "";
    foundIn.clear();
    foundGame.clear();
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

  /** The HUD as the preset has it; "Undo" at the top of the page puts back what was there. */
  private void applyPreset(String name) {
    try {
      dev.cbui.config.StylePresets.apply(name, modules());
      save();
      status = "Your HUD is now " + name + ". Undo puts back what you had";
    } catch (Throwable error) {
      status = "Could not load " + name;
      Cbui.reportOnce("hud preset apply", error);
    }
    reload();
  }

  private void undoPreset() {
    try {
      dev.cbui.config.StylePresets.undo(modules());
      save();
      status = "Your HUD is as it was before";
    } catch (Throwable error) {
      Cbui.reportOnce("hud preset undo", error);
    }
    reload();
  }

  /** The HUD of now into a preset that exists. */
  private void updatePreset(String name) {
    try {
      dev.cbui.config.StylePresets.update(name, modules());
      status = name + " now holds your HUD as it is";
    } catch (Exception error) {
      status = "Could not save " + name;
      Cbui.reportOnce("hud preset update", error);
    }
    reload();
  }

  /** The preset as a code on the clipboard. */
  private void sharePreset(String name) {
    try {
      String code = dev.cbui.config.StylePresets.code(name, modules());
      GuiScreen.setClipboardString(code);
      status = code.length() <= dev.cbui.config.ProfileCode.ONE_MESSAGE ? "Code copied. Send it to a friend, they press Import here"
          : "Code copied. It is too long for one Discord message, so Discord sends it as a text file";
    } catch (Exception error) {
      status = "Could not make a code of " + name;
      Cbui.reportOnce("hud preset share", error);
    }
  }

  /** The code on the clipboard becomes a preset and is put on. */
  private void pastePreset() {
    try {
      String name = dev.cbui.config.StylePresets.add(GuiScreen.getClipboardString(), modules());
      applyPreset(name);
      status = "Added " + name + ". Undo puts back what you had";
    } catch (java.io.IOException told) {
      status = told.getMessage();
    } catch (Exception error) {
      status = "Could not read that code";
      Cbui.reportOnce("hud preset import", error);
    }
  }

  private void deletePreset(String name) {
    try {
      dev.cbui.config.StylePresets.delete(name);
      status = "Deleted " + name;
    } catch (Throwable error) {
      Cbui.reportOnce("hud preset delete", error);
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
      status = code.length() <= dev.cbui.config.ProfileCode.ONE_MESSAGE ? "Code copied. Send it to a friend, they press Import here"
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
      GameOptions.Option game = foundGame.get(row);
      if (game != null) {
        game.apply();
        // it moved the rows it stands for
        if (s.name().equals("FPS boost")) foundFor = "";
      } else if (row.switches != null) row.switches.enabled(((Setting.Toggle) s).get());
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
    dev.cbui.feature.chat.ChatPlaceModule.save();
    if (Cbui.config() != null && Cbui.hud() != null) Cbui.config().save(Cbui.hud());
  }

  private void go(View v) {
    view = v;
    scroll = scrollTo = 0;
    barGrab = -1;
    drag = listening = typing = palette = -1;
    drop = null;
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
    listedAt = 0;
    Keyboard.enableRepeatEvents(true);
    foundFor = ""; // back from one of the game's pages: the values may be others now
    if (opened != 0) return;
    opened = System.currentTimeMillis();
    rank();
    if (back != null) goBack();
    else if (openFirst != null) openMod(openFirst);
    else if (first != View.MODS) go(first);
  }

  @Override public void onGuiClosed() {
    Keyboard.enableRepeatEvents(false);
    if (typing >= 0) commitText();
    if (drag >= 0) save();
    closePicker();
    GameOptions.flush();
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

    if (now - listedAt > 200) {
      listedAt = now;
      allCards = null;
      shownCategories = null;
      inCategory.clear();
    }
    Onyx.begin();
    Onyx.steady(true);
    Onyx.Theme th = Onyx.theme();
    float sw = Onyx.width(), sh = Onyx.height();
    boolean blocky = Onyx.minecraftFont();
    float pw = Math.min(blocky ? 1060 : 1096, sw - 32), ph = Math.min(blocky ? 700 : 780, sh - 32);
    // a moved panel stays reachable: at least 160 wide and its top 60 on the screen
    offX = Math.max(-(sw + pw) / 2 + 160, Math.min((sw + pw) / 2 - 160, offX));
    offY = Math.max(-(sh - ph) / 2, Math.min((sh + ph) / 2 - 60, offY));
    boolean moved = offX != 0 || offY != 0;
    // moved aside, the world and HUD behind are barely darkened, so changes show as they really look
    if (mc.theWorld != null) Onyx.rect(0, 0, sw, sh, Onyx.fade(th.dim, appear * (moved ? 0.3f : 1f)));
    else Onyx.rect(0, 0, sw, sh, 0xFF050609);
    hits = new ArrayList<>();
    covered = drop != null;
    boxes.clear();
    float x = Onyx.snap((sw - pw) / 2 + offX), y = Onyx.snap((sh - ph) / 2 + offY + (1 - appear) * 10);
    sideW = pw < 760 ? 172 : 200;
    Onyx.panel(th, x, y, pw, ph, th.r);
    hit(x, y, pw, ph, null);
    panelHit = hits.isEmpty() ? null : hits.get(hits.size() - 1);
    topBar(th, x, y, pw);
    sidebar(th, x, y + TOP, ph - TOP, blink);
    Onyx.hair(x + 1, y + TOP, pw - 2, th.line);
    Onyx.hairDown(x + sideW, y + TOP, ph - TOP - 1, th.line);
    float cx = x + sideW + 20, cy = y + TOP + 16, cw = pw - sideW - 40, ch = ph - TOP - 17;
    if (view == View.MODS) modsView(th, cx, cy, cw, ch, blink);
    else rowsView(th, cx, cy, cw, ch, blink);
    covered = false;
    if (backTo >= 0) {
      scroll = scrollTo = Math.min(backTo, Math.max(0, listH - room));
      backTo = -1;
    }
    dropList(th, sw, sh);
    palettePopup(th, sw, sh);
    namePopup(th, sw, sh, blink);
    Onyx.end();
  }

  /** The height of the title bar, and the width of the left column as last drawn. */
  private static final float TOP = 44;
  private float sideW = 200;

  /** The title bar: the logo and the name, and a cross that closes the menu. */
  private void topBar(Onyx.Theme th, float x, float y, float w) {
    Onyx.mark(x + 16, y + 13, 18);
    Onyx.text("luka", x + 42, Onyx.middle(y + TOP / 2, 14), 14, true, th.text);
    float bx = x + w - 40, by = y + 8;
    boolean hover = over(bx, by, 28, 28);
    if (hover) Onyx.round(bx, by, 28, 28, th.rs, th.selected);
    Onyx.glyph("close", bx + 6, by + 6, 16, hover ? th.text : th.muted);
    hit(bx, by, 28, 28, this::close);
  }

  /** The left column: the search, then the pages in groups. */
  private void sidebar(Onyx.Theme th, float x, float y, float h, boolean blink) {
    float nx = x + 16, w = sideW - 32, ny = y + 16;
    searchField(th, nx, ny, w, 28, blink);
    ny += 40;
    List<Object[]> items = new ArrayList<>();
    items.add(new Object[] {"list", "Mods", view == View.MODS || view == View.CARD, (Runnable) () -> { search = ""; go(View.MODS); }});
    items.add(new Object[] {"pencil", "HUD editor", false, (Runnable) this::openHudEditor});
    items.add(new Object[] {"look", TABS[HUD_TAB], view == View.SETTINGS && tab == HUD_TAB, (Runnable) () -> { tab = HUD_TAB; go(View.SETTINGS); }});
    if (dev.cbui.feature.packmaker.PackMakerModule.there()) items.add(new Object[] {"cube", "Pack Maker", false, (Runnable) this::openPackMaker});
    items.add(null);
    items.add(new Object[] {"bookmark", "Profiles", view == View.PROFILES, (Runnable) () -> go(View.PROFILES)});
    if (OnyxMainMenu.replaysInstalled())
      items.add(new Object[] {"play", "Replays", false, (Runnable) () -> OnyxMainMenu.open("dev.subframe.ReplayManagerScreen", this)});
    items.add(null);
    if (cosmeticsShown()) items.add(new Object[] {"sparkle", "Cosmetics", false, (Runnable) () -> mc.displayGuiScreen(new dev.cbui.gui.CosmeticsScreen(this))});
    items.add(new Object[] {"people", "Friends", false, (Runnable) () -> mc.displayGuiScreen(new dev.cbui.gui.FriendsScreen(this))});
    items.add(null);
    items.add(new Object[] {"gear", "Settings", view == View.SETTINGS && tab != HUD_TAB, (Runnable) () -> { if (tab == HUD_TAB) tab = MENUS_TAB; go(View.SETTINGS); }});
    if (expert()) items.add(new Object[] {"list", "Changed", view == View.CHANGED, (Runnable) () -> go(View.CHANGED)});
    float need = 0;
    for (Object[] item : items) need += item == null ? 23 : 34;
    // a low window: everything closer together
    float tight = Math.max(0.6f, Math.min(1, (h - 56 - 34) / need));
    // the backgrounds, lines and icons as one drawing, then the words
    float top = ny;
    boolean batch = dev.cbui.render.Draw.beginBatch();
    try {
      for (Object[] item : items) {
        if (item == null) {
          Onyx.hair(nx + 11, ny + 11 * tight - 1, w - 22, th.line);
          ny += 23 * tight;
          continue;
        }
        float rowH = 34 * tight - 2;
        boolean on = (Boolean) item[2];
        if (on || over(nx, ny, w, rowH + 2)) Onyx.round(nx, ny, w, rowH, th.rs, on ? th.selected : th.card);
        Onyx.glyph((String) item[0], nx + 10, ny + rowH / 2 - 8, 16, th.text);
        ny += 34 * tight;
      }
    } finally {
      Onyx.endShapes(batch);
    }
    ny = top;
    for (Object[] item : items) {
      if (item == null) {
        ny += 23 * tight;
        continue;
      }
      float rowH = 34 * tight - 2;
      Onyx.text(Onyx.fit((String) item[1], 14, false, w - 44), nx + 37, Onyx.middle(ny + rowH / 2, 14), 14, false, th.text);
      hit(nx, ny, w, rowH + 2, (Runnable) item[3]);
      ny += 34 * tight;
    }
    if (ny < y + h - 28) Onyx.text(Onyx.fit("luka " + OnyxMainMenu.version(), 12, false, w - 12), nx + 10, y + h - 26, 12, false, th.faint);
  }

  /** The search over the mods and every setting; typing on the mods page goes here as well. */
  private void searchField(Onyx.Theme th, float x, float y, float w, float h, boolean blink) {
    boolean focused = searching && view == View.MODS;
    if (search.isEmpty() || !focused) searchAll = false;
    Onyx.round(x, y, w, h, th.rs, focused || over(x, y, w, h) ? th.card : th.field);
    if (focused) Onyx.outline(x, y, w, h, th.rs, 1, th.accent);
    Onyx.glyph("search", x + 9, y + h / 2 - 7.5f, 15, th.faint);
    float size = 13.5f, tx = x + 32, room = w - 40 - (search.isEmpty() ? 0 : 18), ty = Onyx.middle(y + h / 2, size), tw = Onyx.width(search, size, false);
    if (search.isEmpty()) {
      Onyx.text(Onyx.fit("Search", size, false, room), tx, ty, size, false, th.faint);
      if (focused && blink) Onyx.rect(tx - 1, y + 7, 1, h - 14, th.text);
    } else {
      Onyx.clip(tx - 2, y, room + 4, h);
      float at = tw > room ? tx + room - tw : tx;
      if (searchAll) Onyx.rect(at - 1, y + 6, tw + 2, h - 12, Onyx.fade(th.accent, 0.45f));
      Onyx.text(search, at, ty, size, false, th.text);
      if (focused && blink && !searchAll) Onyx.rect(at + tw + 1, y + 7, 1, h - 14, th.text);
      Onyx.unclip();
    }
    hit(x, y, w, h, () -> {
      if (view != View.MODS) go(View.MODS);
      category = 0;
      searching = true;
      searchAll = false;
    });
    if (!search.isEmpty()) {
      boolean hover = over(x + w - 24, y, 24, h);
      Onyx.glyph("close", x + w - 21, y + h / 2 - 7, 14, hover ? th.text : th.faint);
      hit(x + w - 24, y, 24, h, () -> { search = ""; scroll = scrollTo = 0; });
    }
  }

  /** Whether the menus show their Cosmetics buttons (Settings > Menus). */
  public static boolean cosmeticsShown() {
    return dev.cbui.Release.COSMETICS && OnyxOptions.flag("cosmeticsButton", true);
  }

  private void openPackMaker() {
    AbstractHudModule m = Cbui.hud() == null ? null : Cbui.hud().find("Pack Maker");
    GuiScreen own = m instanceof dev.cbui.feature.ScreenCard ? ((dev.cbui.feature.ScreenCard) m).open(this) : null;
    if (own != null) mc.displayGuiScreen(own);
  }

  private void openHudEditor() {
    if (toGame) {
      mc.displayGuiScreen(parent);
      return;
    }
    mc.displayGuiScreen(new dev.cbui.gui.ModuleMenu(this).inHud());
  }

  /** The heading of a page; returns where it ends across. */
  private static float heading(Onyx.Theme th, String title, float x, float y, float w) {
    title = Onyx.fit(title, 18, true, w);
    return x + Onyx.text(title, x, Onyx.middle(y + 14, 18), 18, true, th.text);
  }

  private void modsView(Onyx.Theme th, float x, float y, float w, float h, boolean blink) {
    List<AbstractHudModule> all = allCards();
    int on = 0;
    for (AbstractHudModule m : all) if (m.userEnabled()) on++;
    float tx = heading(th, search.isEmpty() ? "Mods" : "Search", x, y, w);
    String count = on + " of " + all.size() + " on";
    if (tx + 10 + Onyx.width(count, 12.5f, false) < x + w) Onyx.text(count, tx + 10, Onyx.middle(y + 15, 12.5f), 12.5f, false, th.faint);
    chips(th, x, y + 38, w);
    float top = y + 82;
    room = h - 82;
    boolean blocky = Onyx.minecraftFont();
    float gap = 8, ch = 76;
    int cols = Math.max(1, Math.min(4, (int) ((w + gap) / (blocky ? 350 : 264))));
    float cw = (w - gap * (cols - 1)) / cols;
    List<AbstractHudModule> cards = cards();
    List<String> stars = names("favouriteMods");
    findSettings(search.trim().toLowerCase(Locale.ROOT));
    int rowsN = (cards.size() + cols - 1) / cols;
    float cardsH = Math.max(0, rowsN * (ch + gap) - gap), settingsAt = cards.isEmpty() ? 0 : cardsH + 18;
    listH = (rows.isEmpty() ? cardsH : settingsAt + foundHeight()) + 20;
    hint = null;
    Onyx.clip(x - 4, top, w + 8, room);
    hitTop = top;
    hitBottom = top + room;
    // no card lies over another: all their shapes go out in one draw, then the pictures, then the words
    for (int layer = SHAPES; layer <= WORDS; layer++) {
      boolean batch = layer == SHAPES && dev.cbui.render.Draw.beginBatch();
      try {
        for (int i = 0; i < cards.size(); i++) {
          float cx = x + (i % cols) * (cw + gap), cy = top + (i / cols) * (ch + gap) - scroll;
          if (cy + ch < top || cy > top + room) continue;
          modCard(th, cards.get(i), stars.contains(cards.get(i).name()), cx, cy, cw, ch, py >= top && py <= top + room, layer);
        }
      } finally {
        Onyx.endShapes(batch);
      }
    }
    if (cards.isEmpty() && rows.isEmpty()) {
      boolean noStars = search.isEmpty() && category == -1;
      Onyx.centred(Onyx.fit(noStars ? "No favourites yet." : search.isEmpty() ? "Nothing here yet." : "Nothing matches your search.", 16, true, w), x + w / 2, top + 60, 16, true, th.text);
      Onyx.centred(Onyx.fit(noStars ? "Press the star on a mod to keep it here." : "Try another word, or show every mod.", 13, false, w), x + w / 2, top + 86, 13, false, th.faint);
      float bw = Math.min(w, Onyx.width("Show every mod", 14, true) + 28), bx = x + (w - bw) / 2;
      Onyx.button(th, bx, top + 114, bw, 32, "Show every mod", false, over(bx, top + 114, bw, 32));
      hit(bx, top + 114, bw, 32, () -> { search = ""; category = 0; scroll = scrollTo = 0; });
    }
    if (!rows.isEmpty()) foundRows(th, x, top + settingsAt - scroll, w, blink);
    Onyx.unclip();
    hitBottom = -1;
    scrollbar(th, x + w + 9, top, room - 8);
    if (hint != null && palette < 0 && System.currentTimeMillis() - restSince > 450) tooltip(th, hint, px, hintY);
  }

  private static final int SHAPES = 0, PICTURES = 1, WORDS = 2;

  /** A mod: its picture, name, what it does, its switch and its star. A press opens its page. Drawn in three layers. */
  private void modCard(Onyx.Theme th, AbstractHudModule m, boolean starred, float x, float y, float w, float h, boolean listHover, int layer) {
    boolean on = m.userEnabled(), hover = listHover && over(x, y, w, h);
    Float t = switches.get(m.name());
    float lit = t == null ? (on ? 1 : 0) : t, right = x + w - 11, tx = x + 56;
    if (layer == SHAPES) Onyx.round(x, y, w, h, th.r, hover ? th.button : th.card);
    tile(th, m, x + 11, y + 10, 34, lit, hover, layer);
    if (layer == WORDS) {
      Onyx.text(Onyx.fit(PageLayout.title(m.name()), 14, true, right - 44 - tx), tx, Onyx.middle(y + 20, 14), 14, true, Onyx.mix(th.muted, th.text, lit));
      boolean blocked = m.serverBlocked();
      List<String> about = about(blocked ? "Off on this server" : PageLayout.plan(m.name()).about, right - 22 - tx);
      for (int i = 0; i < about.size(); i++) Onyx.text(about.get(i), tx, Onyx.middle(y + 40 + i * 17, 12), 12, false, blocked ? 0xFFF8AE2F : th.faint);
    }
    if (layer != SHAPES) return;
    Onyx.toggle(th, right - 37, y + 9, lit);
    float sx = x + w - 20, sy = y + h - 18;
    boolean onStar = listHover && over(sx - 12, sy - 12, 24, 24);
    if (onStar) Onyx.round(sx - 12, sy - 12, 24, 24, th.rs, th.selected);
    star(sx, sy, starred, starred ? 0xFFF8AE2F : onStar ? th.text : Onyx.mix(th.faint, th.card | 0xFF000000, 0.15f));
    hit(x, y, w, h, () -> openMod(m));
    hits.get(hits.size() - 1).mod = m;
    hit(right - 44, y + 2, 53, 34, () -> toggle(m));
    hits.get(hits.size() - 1).mod = m;
    hit(sx - 12, sy - 12, 24, 24, () -> favourite(m));
    hits.get(hits.size() - 1).mod = m;
  }

  /** A mod's picture on its tile, {@code lit} from 0 (off) to 1 (on). */
  private static void tile(Onyx.Theme th, AbstractHudModule m, float x, float y, float size, float lit, boolean hover) {
    for (int layer = SHAPES; layer <= WORDS; layer++) tile(th, m, x, y, size, lit, hover, layer);
  }

  private static void tile(Onyx.Theme th, AbstractHudModule m, float x, float y, float size, float lit, boolean hover, int layer) {
    net.minecraft.util.ResourceLocation pic = designedIcon(m.name());
    if (pic == null) {
      if (layer == WORDS) Onyx.icon(th, x, y, size, initials(m.name()), lit > 0.5f);
    } else if (layer == SHAPES) {
      Onyx.round(x, y, size, size, size * 0.32f, Onyx.mix(hover ? th.selected : th.button, th.soft(), lit));
    } else if (layer == PICTURES) {
      smooth(pic);
      float s = Onyx.snap(size * 0.56f), px = Onyx.snap(x + (size - s) / 2), py = Onyx.snap(y + (size - s) / 2);
      Onyx.image(pic, px, py, s, s, 0, 0, 1, 1, Onyx.mix(th.faint, th.ink2(), lit));
    }
  }

  /** The description of a card on two lines, kept while the width and the font stay. */
  private final Map<String, List<String>> abouts = new HashMap<>();
  private String aboutsFor = "";

  private List<String> about(String text, float max) {
    String key = Math.round(max * 4) + " " + Onyx.k() + Onyx.minecraftFont();
    if (!key.equals(aboutsFor)) { abouts.clear(); aboutsFor = key; }
    List<String> lines = abouts.get(text);
    if (lines != null) return lines;
    lines = wrap(text, 12, max);
    if (lines.size() > 2) lines = new ArrayList<>(java.util.Arrays.asList(lines.get(0), String.join(" ", lines.subList(1, lines.size()))));
    for (int i = 0; i < lines.size(); i++) lines.set(i, Onyx.fit(lines.get(i), 12, false, max));
    abouts.put(text, lines);
    return lines;
  }

  /** While a found row is drawn: only the switch itself is pressed, the rest of the row leads to the setting's page. */
  private boolean inSearch;

  /** The settings under the found mods, by where they are from: each with its mod or page in front, and it can be changed right there. */
  private void foundRows(Onyx.Theme th, float x, float y, float w, boolean blink) {
    float names = Math.min(170, w * 0.26f);
    for (int part = 0; part < FOUND.length; part++) {
      int from = foundFrom[part], to = Math.min(foundFrom[part + 1], rows.size());
      if (to <= from) continue;
      Onyx.text(Onyx.fit(FOUND[part], 15, true, w), x + 2, Onyx.middle(y + 12, 15), 15, true, th.text);
      y += 30;
      for (int i = from; i < to; i++, y += ROW) {
        if (y + ROW < hitTop || y > hitBottom) continue;
        final Row row = rows.get(i);
        final AbstractHudModule m = foundIn.get(row);
        if (i > from) Onyx.hair(x, y, w, th.line);
        if (over(x, y, w, ROW) && py >= hitTop && py <= hitBottom && row.s.tooltip() != null && !row.s.tooltip().isEmpty()) { hint = row.s.tooltip(); hintY = y + ROW; }
        final GameOptions.Option own = foundGame.get(row);
        // the words lead to the setting's page, the control beside them changes it here
        final Runnable there = m != null ? () -> jumpTo(m, row.s, label(row)) : own != null && own.show != null ? () -> own.show.accept(this) : null;
        boolean onName = there != null && row.button == null && over(x, y, w * 0.55f, ROW) && py >= hitTop && py <= hitBottom;
        if (onName) Onyx.round(x - 6, y + 2, w + 12, ROW - 4, th.rs, Onyx.alpha(th.text, 0x0A));
        if (there != null) hit(x, y, w, ROW, there);
        Onyx.text(Onyx.fit(m != null ? PageLayout.title(m.name()) : own != null ? own.page : row.group, 12.5f, false, names - 14), x + 2, Onyx.middle(y + ROW / 2f, 12.5f), 12.5f, false, onName ? th.text : th.faint);
        inSearch = there != null;
        try {
          row(th, new PageLayout.Node(i), row, x + names, y, w - names, ROW, null, blink);
        } finally {
          inSearch = false;
        }
        if (m != null && row.button != null) hit(x, y, names - 6, ROW, row.action);
      }
      if (foundMore[part] > 0) {
        final int more = part;
        if (y + ROW >= hitTop && y <= hitBottom) {
          boolean hover = over(x, y, w, ROW) && py >= hitTop && py <= hitBottom;
          Onyx.hair(x, y, w, th.line);
          Onyx.text("Show " + foundMore[part] + " more", x + 2, Onyx.middle(y + ROW / 2f, 13), 13, false, hover ? th.text : th.ink2());
          hit(x, y, w, ROW, () -> { foundAll[more] = true; lookUp(search.trim().toLowerCase(Locale.ROOT), false); });
        }
        y += ROW;
      }
      y += 20;
    }
  }

  /** The row under the heading: which mods are listed, and in which order. */
  private void chips(Onyx.Theme th, float x, float y, float w) {
    List<AbstractHudModule> cards = allCards();
    List<String> cats = categories(), stars = names("favouriteMods");
    final List<String> labels = new ArrayList<>(java.util.Arrays.asList("All", "Favourites", "On"));
    final List<Integer> ids = new ArrayList<>(java.util.Arrays.asList(0, -1, 1));
    int on = 0, liked = 0;
    for (AbstractHudModule m : cards) {
      if (m.userEnabled()) on++;
      if (stars.contains(m.name())) liked++;
    }
    List<String> counts = new ArrayList<>(java.util.Arrays.asList(String.valueOf(cards.size()), String.valueOf(liked), String.valueOf(on)));
    for (int i = 0; i < cats.size(); i++) {
      Integer n = inCategory.get(cats.get(i));
      if (n == null) {
        n = 0;
        for (AbstractHudModule m : cards) if (categoryOf(m).equals(cats.get(i))) n++;
        inCategory.put(cats.get(i), n);
      }
      labels.add(title(cats.get(i)));
      ids.add(i + 2);
      counts.add(String.valueOf(n));
    }
    final int chosen = Math.max(0, ids.indexOf(category));
    float sortW = quietWidth(SORTS[sort()]);
    for (String one : SORTS) sortW = Math.max(sortW, quietWidth(one));
    float free = w - sortW - 12;
    java.util.function.IntConsumer pick = i -> { category = ids.get(i); scroll = scrollTo = 0; };
    if (segmentsWidth(labels, counts) <= free) segments(th, x, y, labels, counts, chosen, pick);
    else if (segmentsWidth(labels, null) <= free) segments(th, x, y, labels, null, chosen, pick);
    else { // too narrow for all of them side by side: a list
      String now = labels.get(chosen) + "  " + counts.get(chosen);
      float bw = Math.min(free, quietWidth(now));
      dropButton(th, x, y, bw, now, DROP_LIST, labels, labels.get(chosen), one -> pick.accept(labels.indexOf(one)));
    }
    dropButton(th, x + w - sortW, y, sortW, SORTS[sort()], DROP_SORT, java.util.Arrays.asList(SORTS), SORTS[sort()], one -> {
      OnyxOptions.set("modSort", String.valueOf(java.util.Arrays.asList(SORTS).indexOf(one)));
      rank();
      scroll = scrollTo = 0;
    });
  }

  private static float quietWidth(String text) {
    return Onyx.width(text, 13.5f, false) + 40;
  }

  // ---- a row of choices side by side, the chosen one raised ----

  private static final float SEG_H = 32;

  private static float segmentsWidth(List<String> labels, List<String> counts) {
    float w = 4;
    for (int i = 0; i < labels.size(); i++) w += Onyx.width(labels.get(i), 13, false) + 22 + (counts == null ? 0 : Onyx.width(counts.get(i), 12, false) + 6);
    return w;
  }

  private void segments(Onyx.Theme th, float x, float y, List<String> labels, List<String> counts, int on, java.util.function.IntConsumer pick) {
    segments(th, x, y, SEG_H, labels, counts, on, pick);
  }

  private void segments(Onyx.Theme th, float x, float y, float h, List<String> labels, List<String> counts, int on, java.util.function.IntConsumer pick) {
    Onyx.segment(th, x, y, segmentsWidth(labels, counts), h);
    float at = x + 2;
    for (int i = 0; i < labels.size(); i++) {
      final int n = i;
      float lw = Onyx.width(labels.get(i), 13, false), w = lw + 22 + (counts == null ? 0 : Onyx.width(counts.get(i), 12, false) + 6);
      boolean hover = over(at, y, w, h);
      if (i == on) Onyx.segmentOn(th, at - 2, y, w + 4, h);
      Onyx.text(labels.get(i), at + 11, Onyx.middle(y + h / 2, 13), 13, false, i == on || hover ? th.text : th.muted);
      if (counts != null) Onyx.text(counts.get(i), at + 17 + lw, Onyx.middle(y + h / 2, 12), 12, false, th.faint);
      hit(at, y, w, h, () -> pick.accept(n));
      at += w;
    }
  }

  private static void star(float cx, float cy, boolean full, int argb) {
    float[] p = new float[22];
    for (int i = 0; i <= 10; i++) {
      double a = Math.toRadians(i * 36 - 90);
      float r = i % 2 == 0 ? 7.2f : 3.2f;
      p[i * 2] = cx + (float) Math.cos(a) * r;
      p[i * 2 + 1] = cy + (float) Math.sin(a) * r;
    }
    if (full) Onyx.fan(cx, cy, argb, p);
    Onyx.softLine(full ? 0.8f : 1.3f, argb, p);
  }

  private void openMod(AbstractHudModule m) {
    used(m);
    if (m instanceof dev.cbui.feature.ScreenCard) {
      GuiScreen own = ((dev.cbui.feature.ScreenCard) m).open(this);
      if (own != null) mc.displayGuiScreen(own);
      return;
    }
    card = m;
    go(View.CARD);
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
    Onyx.round(hover ? x - 1 : x, by, hover ? 6 : 4, h, hover ? 3 : 2, hover ? th.off : th.selected);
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

  /** A mod's page, a Settings tab, the presets or the profiles: a header, then flat rows (scrolled). */
  private void rowsView(Onyx.Theme th, float x, float y, float w, float h, boolean blink) {
    float top;
    boolean onCard = view == View.CARD && card != null, presets = view == View.SETTINGS && tab == HUD_TAB;
    side = (onCard || presets) && w >= 600;
    final float full = w, bottom = y + h;
    if (onCard) top = cardHead(th, x, y, w, blink);
    else if (view == View.PROFILES) top = profilesHead(th, x, y, w);
    else if (view == View.CHANGED) top = changedHead(th, x, y, w);
    else if (presets) top = presetsHead(th, x, y, w);
    else top = settingsHead(th, x, y, w);
    if (side) w -= SIDE_W + 30;
    boolean note = (view == View.PROFILES || presets) && !status.isEmpty();
    room = bottom - top - (note ? 34 : 0);
    Onyx.clip(x - 6, top, w + 12, room);
    hitTop = top;
    hitBottom = top + room;
    float ry = top - scroll;
    hint = null;
    List<PageLayout.Section> parts = page;
    boolean all = expert();
    if (onCard && !find.trim().isEmpty()) {
      parts = Collections.singletonList(found());
    } else if (onCard && !all) {
      int many = 0;
      for (PageLayout.Section s : parts) many += s.nodes.size();
      all = many <= 10;
    }
    boolean first = true, searched = parts != page;
    ruled = false;
    jumpY = -1;
    for (PageLayout.Section s : parts) {
      List<PageLayout.Node> live = live(s.nodes, searched);
      if (s.tabs && !searched) {
        ry = tabChips(th, x, ry + (first ? 2 : 10), w) + 4;
        ruled = false;
      }
      if (live.isEmpty()) continue;
      boolean titled = !s.title.isEmpty();
      if (titled && onCard) {
        boolean open = open("s:" + s.title, s.open || all);
        if (ry + ROW >= top && ry <= top + room) sectionBar(th, s, live, x, ry, w, open);
        ry += ROW;
        ruled = false;
        if (open) ry = lines(th, live, x + 22, ry, w - 22, searched, blink) + 6;
        ruled = true;
      } else {
        if (titled) {
          if (!first) ry += 28;
          Onyx.text(Onyx.fit(s.title, 15, true, w), x + 2, Onyx.middle(ry + 10, 15), 15, true, th.text);
          ry += 26;
          ruled = false;
        }
        ry = lines(th, live, x, ry, w, searched, blink);
      }
      first = false;
    }
    if (first) Onyx.text(Onyx.fit(searched ? "No setting with these words." : view == View.CHANGED ? "Everything is as luka sets it." : "Nothing to set here: it is on or off.", 13.5f, false, w), x + 2, ry + 10, 13.5f, false, th.faint);
    listH = ry + scroll - top + 22;
    jumped(room);
    Onyx.unclip();
    hitBottom = -1;
    scrollbar(th, x + w + 9, top, room - 8);
    if (note) Onyx.text(Onyx.fit(status, 13, false, w), x + 2, Onyx.middle(bottom - 18, 13), 13, false, th.muted);
    if (side && onCard) sideColumn(th, x + full - SIDE_W, top, SIDE_W);
    else if (side) hudSamples(th, x + full - SIDE_W, top, SIDE_W, bottom - top - 20);
    if (hint != null && palette < 0 && System.currentTimeMillis() - restSince > 450) tooltip(th, hint, px, hintY);
  }

  /** The top of a card's page: back, picture, name, search, reset and switch. Answers where the rows start. */
  private float cardHead(Onyx.Theme th, float x, float y, float w, boolean blink) {
    final AbstractHudModule m = card;
    boolean hover = over(x, y, 32, 32);
    if (hover) Onyx.round(x, y + 1, 32, 32, th.rs, th.button);
    Onyx.glyph("back", x + 8, y + 9, 16, hover ? th.text : th.muted);
    hit(x - 4, y - 2, 40, 38, () -> go(View.MODS));
    Float t = switches.get(m.name());
    float lit = t == null ? 0 : t, tx = x + 44, right = x + w;
    tile(th, m, tx, y, 34, lit, false);
    tx += 46;
    Onyx.toggle(th, right - 37, y + 6, lit);
    hit(right - 44, y - 2, 48, 38, () -> toggle(m));
    right -= 50;
    boolean armed = System.currentTimeMillis() - resetArmed < 3000;
    String reset = armed ? "Sure?" : "Reset";
    float rw = Math.max(Onyx.width("Reset", 13.5f, false), Onyx.width("Sure?", 13.5f, false)) + 42;
    boolean onReset = over(right - rw, y + 3, rw, 28);
    if (onReset || armed) Onyx.round(right - rw, y + 3, rw, 28, th.rs, armed ? 0xFF4A1F28 : th.selected);
    int ink = armed ? 0xFFFF9AA8 : onReset ? th.text : th.muted;
    Onyx.glyph("reset", right - rw + 10, y + 10, 14, ink);
    Onyx.text(reset, right - rw + 30, Onyx.middle(y + 17, 13.5f), 13.5f, false, ink);
    if (onReset && !armed) { hint = "Puts every setting of this mod back"; hintY = y + 34; }
    hit(right - rw, y, rw, 34, () -> {
      if (System.currentTimeMillis() - resetArmed < 3000) {
        m.resetSettings();
        save();
        resetArmed = 0;
        rows = cardRows(m);
        arrange();
      } else resetArmed = System.currentTimeMillis();
    });
    right -= rw + 8;
    int many = 0;
    for (int i = 0; i < rows.size(); i++) if (could[i]) many++;
    if (many > 18 + (m.hasHud() ? 8 : 0) || !find.isEmpty()) {
      float fw = Math.min(180, (right - tx) * 0.45f);
      Onyx.field(th, right - fw, y + 3, fw, 28, find, "Find a setting", finding, blink);
      hit(right - fw, y + 3, fw, 28, () -> finding = true);
      if (!find.isEmpty()) {
        boolean onX = over(right - 24, y + 3, 24, 28);
        Onyx.glyph("close", right - 20, y + 10, 14, onX ? th.text : th.faint);
        hit(right - 24, y + 3, 24, 28, () -> { find = ""; scroll = scrollTo = 0; });
      }
      right -= fw + 10;
    }
    Onyx.text(Onyx.fit(PageLayout.title(m.name()), 16, true, right - tx), tx, Onyx.middle(y + 9, 16), 16, true, th.text);
    String about = m.serverBlocked() ? "This server has switched it off; your own switch is kept." : PageLayout.plan(m.name()).about;
    if (expert() && !m.serverBlocked()) {
      String cost = dev.cbui.hud.HudCosts.text(m);
      if (!cost.isEmpty()) about += " · " + cost;
    }
    String shown = Onyx.fit(about, 12.5f, false, right - tx);
    Onyx.text(shown, tx, Onyx.middle(y + 27, 12.5f), 12.5f, false, m.serverBlocked() ? 0xFFF8AE2F : th.faint);
    if (!shown.equals(about) && over(tx, y, right - tx, 36)) { hint = about; hintY = y + 38; }
    return y + 54;
  }

  /**
   * Buttons at the right of a heading that ends at {@code from}; a line lower where they do not fit beside it, and all
   * narrower where even that is too little. Returns how much lower the page starts.
   */
  private float headButtons(Onyx.Theme th, float from, float x, float y, float w, String[] labels, int main, Runnable... press) {
    float sum = 8 * (labels.length - 1), wide = w;
    float[] ws = new float[labels.length];
    for (int i = 0; i < labels.length; i++) sum += ws[i] = Onyx.width(labels[i], 14, true) + 28;
    boolean beside = from + 16 + sum <= x + w;
    if (!beside && sum > wide) {
      float each = (wide - 8 * (labels.length - 1)) / labels.length;
      java.util.Arrays.fill(ws, each);
      sum = wide;
    }
    float at = beside ? x + w - sum : x, by = beside ? y - 1 : y + 36;
    for (int i = 0; i < labels.length; i++) {
      Onyx.button(th, at, by, ws[i], 32, labels[i], i == main, over(at, by, ws[i], 32));
      hit(at, by, ws[i], 32, press[i]);
      at += ws[i] + 8;
    }
    return beside ? 0 : 40;
  }

  /** The top of the profiles page, with its three buttons. */
  private float profilesHead(Onyx.Theme th, float x, float y, float w) {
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
    float end = heading(th, "Profiles", x, y, w);
    y += headButtons(th, end, x, y, w, new String[] {"Import", "Open folder", "New profile"}, codeReady ? 0 : 2,
        this::pasteProfile, this::openProfilesFolder, () -> startNaming(PROFILE, null));
    return headText(th, "Every mod and setting, each profile for itself. With servers, it switches by itself when you join.", x, y, w);
  }

  /** What a page is for, under its heading. */
  private static float headText(Onyx.Theme th, String text, float x, float y, float w) {
    List<String> lines = wrap(text, 12.5f, w);
    for (int i = 0; i < lines.size(); i++) Onyx.text(lines.get(i), x, Onyx.middle(y + 42 + i * 17, 12.5f), 12.5f, false, th.faint);
    return y + 48 + lines.size() * 17;
  }

  /** The top of the HUD presets: saving the look of now and taking a shared one. */
  private float presetsHead(Onyx.Theme th, float x, float y, float w) {
    float end = heading(th, TABS[HUD_TAB], x, y, w);
    if (dev.cbui.config.StylePresets.canUndo())
      y += headButtons(th, end, x, y, w, new String[] {"Undo", "Import", "Save as preset"}, presetReady ? 1 : 2, this::undoPreset, this::pastePreset, () -> startNaming(PRESET, null));
    else y += headButtons(th, end, x, y, w, new String[] {"Import", "Save as preset"}, presetReady ? 0 : 1, this::pastePreset, () -> startNaming(PRESET, null));
    return headText(th, "Which boxes are on your HUD, where they stand, how big they are and how they look, with the menus' colours.", x, y, w);
  }

  /** The top of the page that lists what differs from luka's own settings. */
  private float changedHead(Onyx.Theme th, float x, float y, float w) {
    float end = heading(th, "Changed", x, y, w);
    y += headButtons(th, end, x, y, w, new String[] {status.isEmpty() ? "Copy as text" : status}, -1, this::copyChanged);
    return headText(th, (rows.size() == 1 ? "1 setting differs" : rows.size() + " settings differ") + " from luka's own. The dot after a name sets it back.", x, y, w);
  }

  /** The top of the settings page: its title and tabs. */
  private float settingsHead(Onyx.Theme th, float x, float y, float w) {
    float end = heading(th, "Settings", x, y, w);
    List<String> tabs = java.util.Arrays.asList(TABS[MENUS_TAB], TABS[GENERAL_TAB]);
    float tw = segmentsWidth(tabs, null);
    boolean beside = end + 16 + tw <= x + w;
    segments(th, beside ? x + w - tw : x, beside ? y - 1 : y + 36, tabs, null, tab - 1, n -> { tab = n + 1; go(View.SETTINGS); });
    return y + (beside ? 48 : 84);
  }

  /** The rows of the card that hold the words in its search box. */
  private PageLayout.Section found() {
    PageLayout.Section found = new PageLayout.Section("", true);
    String q = find.trim().toLowerCase(Locale.ROOT);
    for (int i = 0; i < rows.size(); i++) {
      Row r = rows.get(i);
      if (!could[i] && !r.s.shown() || r.s.widget() != null) continue;
      if (label(r).toLowerCase(Locale.ROOT).contains(q) || r.s.name().toLowerCase(Locale.ROOT).contains(q)) found.nodes.add(new PageLayout.Node(i));
    }
    return found;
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
    return !n.kids.isEmpty() && open("k:" + rows.get(n.row).s.name(), expert() || n.kids.size() <= 3 && Boolean.TRUE.equals(rows.get(n.row).s.get()));
  }

  /** A row; one with its explanation under the name is higher. */
  private static final float ROW = 44, ROW_TWO = 54;
  /** Whether the next row gets a line above it. */
  private boolean ruled;

  /** The explanation of a setting when it is short enough to stand under its name, else null (it is a tooltip then). */
  private static String under(Setting<?> s, float w) {
    String tip = s.tooltip();
    return tip == null || tip.isEmpty() || Onyx.width(tip, 12, false) > w * 0.6f ? null : tip;
  }

  /** The width of the "3 settings" button of a switch. */
  private static float pill(int count) {
    return Onyx.width(pillText(count), 12.5f, false) + 32;
  }

  private static String pillText(int count) {
    return count == 1 ? "1 setting" : count + " settings";
  }

  /** Rows from {@code ry} down; an open switch has its own rows under it, a step to the right. Returns where they end. */
  private float lines(Onyx.Theme th, List<PageLayout.Node> nodes, float x, float ry, float w, boolean free, boolean blink) {
    for (PageLayout.Node a : live(nodes, free)) {
      Row row = rows.get(a.row);
      Setting.Widget widget = row.s.widget();
      String under = widget != null || row.kind != 0 ? null : under(row.s, w);
      float rh = widget != null ? widget.height() * widgetUnit(w) + 8 : under != null ? ROW_TWO : ROW;
      jumpLight(th, row.s, x, ry, w, rh);
      if (ry + rh >= hitTop && ry <= hitBottom) {
        if (ruled) Onyx.hair(x, ry, w, th.line);
        if (widget != null) widgetRow(widget, x, ry + 4, w);
        else {
          if (under == null && row.s.tooltip() != null && !row.s.tooltip().isEmpty() && over(x, ry, w, rh) && py >= hitTop && py <= hitBottom) {
            hint = row.s.tooltip();
            hintY = ry + rh;
          }
          row(th, a, row, x, ry, w, rh, under, blink);
        }
      }
      ruled = true;
      ry += rh;
      if (!isOpen(a)) continue;
      List<PageLayout.Node> more = options(a);
      if (more.isEmpty()) continue;
      ry = lines(th, more, x + 24, ry, w - 24, !Boolean.TRUE.equals(row.s.get()), blink);
    }
    return ry;
  }

  /** The line of a section that opens and closes: its name, how much is inside, an arrow. */
  private void sectionBar(Onyx.Theme th, PageLayout.Section s, List<PageLayout.Node> live, float x, float y, float w, boolean open) {
    boolean hover = over(x, y, w, ROW) && py >= hitTop && py <= hitBottom;
    if (ruled) Onyx.hair(x, y, w, th.line);
    String count = pillText(live.size());
    float cw = Onyx.width(count, 12.5f, false), right = x + w - 12;
    Onyx.chevron(right, y + ROW / 2, open ? 1 : 0, hover ? th.text : th.faint);
    if (!open) Onyx.right(count, right - 14, Onyx.middle(y + ROW / 2, 12.5f), 12.5f, false, th.faint);
    Onyx.text(Onyx.fit(s.title, 14, false, w - cw - 44), x + 2, Onyx.middle(y + ROW / 2, 14), 14, false, hover ? th.ink2() : th.text);
    hit(x, y, w, ROW, () -> openState.put("s:" + s.title, !open));
  }

  /** The groups of a page that shows one at a time. */
  private float tabChips(Onyx.Theme th, float x, float y, float w) {
    PageLayout.Plan plan = PageLayout.plan(card.name());
    final List<String> tabs = plan.tabs, labels = new ArrayList<>();
    for (String g : tabs) {
      String own = plan.labels.get(g.toLowerCase(Locale.ROOT));
      labels.add(own == null ? g : own);
    }
    if (segmentsWidth(labels, null) <= w) {
      segments(th, x, y, labels, null, tabs.indexOf(pageTab), n -> { pageTab = tabs.get(n); arrange(); });
      return y + 38;
    }
    float tx = x;
    for (int i = 0; i < tabs.size(); i++) {
      final String g = tabs.get(i);
      float tw = Math.min(w, Onyx.width(labels.get(i), 13, false) + 22);
      if (tx + tw > x + w && tx > x) { tx = x; y += 34; }
      boolean on = g.equals(pageTab), hover = over(tx, y, tw, 28);
      Onyx.round(tx, y, tw, 28, th.rs, on ? th.selected : hover ? th.button : th.card);
      Onyx.label(labels.get(i), tx, y, tw, 28, 13, false, on || hover ? th.text : th.muted);
      hit(tx, y, tw, 28, () -> { pageTab = g; arrange(); });
      tx += tw + 6;
    }
    return y + 34;
  }

  private static final float SIDE_W = 280, STAGE_H = 226;
  /** Whether the page has its right column (a live picture). */
  private boolean side;
  /** What is behind the live picture: dark, sky, grass or snow. */
  private static int stage;
  private static final int[] STAGES = {0xFF191B23, 0xFF7FA6DC, 0xFF56803A, 0xFFE9EEF2};

  /** The ground of the live picture and, in its corner, the other grounds to pick. */
  private void ground(Onyx.Theme th, float x, float y, float w, float h) {
    Onyx.round(x, y, w, h, th.r, STAGES[stage]);
    for (int i = 0; i < STAGES.length; i++) {
      final int n = i;
      float cx = x + w - 16 - (STAGES.length - 1 - i) * 20, cy = y + h - 15;
      Onyx.circle(cx, cy, 7, i == stage ? th.accent : 0x60000000);
      Onyx.circle(cx, cy, 5, STAGES[i]);
      hit(cx - 10, cy - 10, 20, 20, () -> stage = n);
    }
    Onyx.outline(x, y, w, h, th.r, 1, Onyx.edge(th));
  }

  /** Right of a mod's rows: its HUD box as it looks now, or its picture. */
  private void sideColumn(Onyx.Theme th, float x, float y, float w) {
    if (!card.hasHud()) {
      float high = ModPreviews.draw(th, card, x, y, w, px, py, designedIcon(card.name()), pageTab), below = y + high + 10;
      if (!(card instanceof dev.cbui.feature.chat.ChatModule)) return;
      Onyx.button(th, x, below, w, 32, "Move it on the HUD", false, over(x, below, w, 32));
      hit(x, below, w, 32, this::openHudEditor);
      return;
    }
    ground(th, x, y, w, STAGE_H);
    preview(card, x, y, w, STAGE_H - 26);
    float by = y + STAGE_H + 10;
    Onyx.button(th, x, by, w, 32, "Move it on the HUD", false, over(x, by, w, 32));
    hit(x, by, w, 32, this::openHudEditor);
  }

  /** The boxes shown on the presets page. */
  private static final String[] SAMPLES = {"FPS", "CPS", "Ping", "Coordinates", "Keystrokes", "Potion effects"};

  /** Right of the presets: some of the HUD's boxes with the look of now. */
  private void hudSamples(Onyx.Theme th, float x, float y, float w, float h) {
    h = Math.min(h - 42, 420);
    if (h < 120) return;
    ground(th, x, y, w, h);
    List<AbstractHudModule> boxes = new ArrayList<>();
    for (String name : SAMPLES) for (AbstractHudModule m : modules()) if (m.name().equalsIgnoreCase(name)) boxes.add(m);
    int fit = Math.min(boxes.size(), Math.max(2, (int) ((h - 30) / 62)));
    float each = (h - 36) / Math.max(1, fit);
    for (int i = 0; i < fit; i++) preview(boxes.get(i), x + 8, y + 6 + i * each, w - 16, each);
    float by = y + h + 10;
    Onyx.button(th, x, by, w, 32, "Edit HUD layout", false, over(x, by, w, 32));
    hit(x, by, w, 32, this::openHudEditor);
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
    Onyx.steady(false);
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
      Onyx.steady(true);
      Onyx.unclip();
    }
  }

  private void tooltip(Onyx.Theme th, String text, float hx, float hy) {
    List<String> lines = wrap(text, 12.5f, 280);
    float tw = 0;
    for (String l : lines) tw = Math.max(tw, Onyx.width(l, 12.5f, false));
    tw += 20;
    float h = lines.size() * 17 + 12, sw = Onyx.width(), sh = Onyx.height();
    float bx = Math.max(8, Math.min(hx + 12, sw - tw - 8)), by = hy + h + 4 > sh ? Math.max(8, hy - 40 - h) : hy + 4;
    Onyx.popup(th, bx, by, tw, h, 8);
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

  /** Units of this menu a unit of a module's own row takes: two, less when the row (290 wide) would not fit. */
  private static float widgetUnit(float w) {
    return Math.min(2, w / 292f);
  }

  /** A row the module draws itself: given its place in its own units, whatever the GUI scale. */
  private Setting.Widget widgetAt;
  private float widgetF = 1;

  private void widgetRow(Setting.Widget widget, float x, float y, float w) {
    float f = 1 / widgetUnit(w);
    int gx = Math.round(x * f), gy = Math.round(y * f), gw = Math.round(w * f);
    int mx = Math.round(px * f), my = Math.round(py * f);
    net.minecraft.client.renderer.GlStateManager.pushMatrix();
    net.minecraft.client.renderer.GlStateManager.scale(1 / f, 1 / f, 1);
    Onyx.rowUnits = 1 / f;
    Onyx.steady(false);
    try { widget.draw(gx, gy, gw, mx, my); } finally { Onyx.rowUnits = 0; }
    net.minecraft.client.renderer.GlStateManager.popMatrix();
    Onyx.steady(true);
    hit(x, y, w, widget.height() / f, () -> {
      // where the click is now (mouseClicked has just set px, py), not where the pointer was when the row was drawn
      int cx = Math.round(px * f), cy = Math.round(py * f);
      if (widget.click(gx, gy, gw, cx, cy)) { widgetAt = widget; widgetF = f; }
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
    AbstractHudModule of = view == View.CARD ? card : foundIn.get(row);
    if (of == null) return spell(name);
    String own = PageLayout.plan(of.name()).labels.get(name.toLowerCase(Locale.ROOT));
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

  /** A row: the name (its explanation {@code under} it) at the left, what it is set with at the right. */
  @SuppressWarnings("unchecked")
  private void row(Onyx.Theme th, PageLayout.Node node, Row row, float x, float y, float w, float rh, String under, boolean blink) {
    final int i = node.row;
    if (row.kind != 0) {
      entryRow(th, row, x, y, w, rh);
      return;
    }
    Setting<?> s = row.s;
    float right = x + w - 2, cy = y + rh / 2, controlW;
    if (row.button != null) {
      float tw = Math.min(w * 0.6f, Onyx.width(row.button, 13.5f, false) + 38), bx = right - tw;
      boolean hover = over(x, y, w, rh);
      if (hover) Onyx.round(bx, cy - 14, tw, 28, th.rs, th.selected);
      Onyx.text(Onyx.fit(row.button, 13.5f, false, tw - 36), bx + 11, Onyx.middle(cy, 13.5f), 13.5f, false, hover ? th.text : th.muted);
      Onyx.chevron(bx + tw - 13, cy, 0, th.faint);
      hit(x, y, w, rh, row.action);
      controlW = tw;
    } else if (s instanceof Setting.Toggle && ((Setting.Toggle) s).button() != null) {
      String word = ((Setting.Toggle) s).button();
      float tw = Math.min(w * 0.6f, Math.max(64, Onyx.width(word, 13.5f, true) + 26)), bx = right - tw;
      Onyx.button(th, bx, cy - 14, tw, 28, word, false, over(bx, cy - 14, tw, 28));
      hit(bx, cy - 14, tw, 28, () -> { ((Setting.Toggle) s).set(true); changed(row); });
      controlW = tw;
    } else if (s instanceof Setting.Toggle) {
      controlW = switchRow(th, node, row, s, x, y, w, rh, right, cy);
    } else if (s instanceof Setting.Slider) {
      controlW = sliderRow(th, i, (Setting.Slider) s, y, w, rh, right, cy, blink);
    } else if (s instanceof Setting.Choice) {
      controlW = choiceRow(th, i, row, (Setting.Choice) s, w, right, cy);
    } else if (s instanceof Setting.Color) {
      controlW = style != null && s == style.accent ? accents(th, i, right, cy, w) : swatch(th, i, right - 24, cy);
    } else if (s instanceof Setting.Key) {
      controlW = keyRow(th, i, row, (Setting.Key) s, w, right, cy);
    } else if (s instanceof Setting.Text) {
      float fw = Math.max(Math.min(140, w * 0.5f), Math.min(260, w * 0.4f));
      boolean focused = typing == i;
      Onyx.field(th, right - fw, cy - 14, fw, 28, focused ? typed : String.valueOf(s.get()), "", focused, blink);
      hit(right - fw, cy - 14, fw, 28, () -> { typing = i; typed = String.valueOf(s.get()); });
      controlW = fw;
    } else {
      controlW = 0;
    }
    float lw = Math.max(40, w - controlW - 34), lx = x + 2, ny = under == null ? cy : cy - 9;
    String name = label(row), shown = Onyx.fit(name, 14, false, lw);
    float labelW = Onyx.text(shown, lx, Onyx.middle(ny, 14), 14, false, th.text);
    if (!shown.equals(name) && over(x, y, lw, rh)) { hint = name; hintY = y + rh; }
    if (under != null) {
      String small = Onyx.fit(under, 12, false, lw + 14);
      Onyx.text(small, lx, Onyx.middle(cy + 10, 12), 12, false, th.faint);
      if (!small.equals(under) && over(x, y, lw, rh)) { hint = under; hintY = y + rh; }
    }
    // a dot after the label when the row differs from its default (a press resets it)
    if (row.button == null && row.switches == null && s.get() != null && !s.get().equals(s.defaultValue())) {
      float dx = lx + labelW + 11;
      boolean hover = over(dx - 7, ny - 7, 14, 14);
      Onyx.circle(dx, ny, 2.5f, hover ? th.text : th.off);
      if (hover) { hint = "Press to put it back"; hintY = y + rh; }
      hit(dx - 8, ny - 8, 16, 16, () -> { s.reset(); changed(row); });
    }
  }

  /** A switch, with the button that opens its settings and its colour beside it. Returns the room it takes. */
  private float switchRow(Onyx.Theme th, PageLayout.Node node, Row row, Setting<?> s, float x, float y, float w, float rh, float right, float cy) {
    boolean on = Boolean.TRUE.equals(s.get());
    Onyx.toggle(th, right - 37, cy - 11, on ? 1 : 0);
    final int more = options(node).size();
    final String key = "k:" + s.name();
    hit(inSearch ? right - 46 : x, y, inSearch ? 48 : w, rh, () -> {
      boolean now = !Boolean.TRUE.equals(s.get());
      ((Setting.Toggle) s).set(now);
      if (more > 0) openState.put(key, now);
      changed(row);
    });
    float controlW = 40;
    PageLayout.Node colour = beside(node);
    if (colour != null) {
      swatch(th, colour.row, right - controlW - 32, cy);
      controlW += 36;
    }
    if (more > 0) {
      final boolean open = isOpen(node);
      float pw = pill(more), bx = right - controlW - 8 - pw;
      boolean hover = over(bx, cy - 14, pw, 28);
      if (hover) Onyx.round(bx, cy - 13, pw, 26, th.rs, th.selected);
      Onyx.text(pillText(more), bx + 9, Onyx.middle(cy, 12.5f), 12.5f, false, hover ? th.text : th.faint);
      Onyx.chevron(bx + pw - 11, cy, open ? 1 : 0, hover ? th.text : th.faint);
      hit(bx, cy - 15, pw, 30, () -> openState.put(key, !open));
      controlW += pw + 8;
    }
    return controlW;
  }

  /** A slider and the box to type its number into. Returns the room it takes. */
  private float sliderRow(Onyx.Theme th, int i, Setting.Slider sl, float y, float w, float rh, float right, float cy, boolean blink) {
    float v = sl.get(), f = sl.max() > sl.min() ? (v - sl.min()) / (sl.max() - sl.min()) : 0;
    float tw = Math.max(70, Math.min(176, w * 0.3f)), vw = ValueBox.W + 16, tx = right - vw - tw, bx = right - ValueBox.W;
    boolean dragging = drag == i;
    Onyx.slider(th, tx, cy - 11, tw, f, dragging || over(tx - 8, y, tw + 16, rh));
    String number = numberText(sl, v);
    boxes.add(i);
    if (typing == i) {
      box.draw(th, bx, cy - 14, ValueBox.W, blink);
      box.range(th, tx, cy + 7, tw, numberText(sl, sl.min()), numberText(sl, sl.max()));
    } else ValueBox.rest(th, bx, cy - 14, ValueBox.W, number, over(bx, cy - 16, ValueBox.W, 32));
    hit(tx - 8, y, tw + 16, rh, () -> { drag = i; dragX = tx; dragW = tw; slide(); });
    hit(bx - 2, cy - 16, ValueBox.W + 4, 32, () -> openBox(i));
    if (dragging) { dragX = tx; dragW = tw; }
    return tw + vw + 8;
  }

  /** A choice: side by side for a few short values, a list for the rest. Returns the room it takes. */
  private float choiceRow(Onyx.Theme th, int i, Row row, Setting.Choice c, float w, float right, float cy) {
    List<String> choices = c.choices();
    float sw = choices.size() <= SIDE_BY_SIDE ? segmentsWidth(choices, null) : Float.MAX_VALUE;
    if (sw <= w * 0.56f) {
      segments(th, right - sw, cy - 15, 30, choices, null, choices.indexOf(c.get()), n -> { c.set(choices.get(n)); changed(row); });
      return sw;
    }
    float tw = 0;
    for (String one : choices) tw = Math.max(tw, quietWidth(one)); // as wide for every choice
    tw = Math.min(tw, w * 0.56f);
    dropButton(th, right - tw, cy - SEG_H / 2, tw, c.get(), i, choices, c.get(), one -> { c.set(one); changed(row); });
    return tw;
  }

  /** A key, and what else is on it. Returns the room it takes. */
  private float keyRow(Onyx.Theme th, int i, Row row, Setting.Key s, float w, float right, float cy) {
    boolean waiting = listening == i;
    String text = Onyx.fit(waiting ? "Press a key..." : keyText(s.code()), 13, false, w * 0.5f);
    float tw = Math.max(30, Onyx.width(text, 13, false) + 22), bx = right - tw;
    Onyx.round(bx, cy - 13, tw, 26, 6, waiting ? th.primary : over(bx, cy - 13, tw, 26) ? th.selected : th.button);
    Onyx.outline(bx, cy - 13, tw, 26, 6, 1, Onyx.edge(th));
    Onyx.centred(text, bx + tw / 2, Onyx.middle(cy, 13), 13, false, waiting ? th.primaryText : th.text);
    hit(bx, cy - 15, tw, 30, () -> listening = i);
    float controlW = tw;
    String clash = waiting ? null : dev.cbui.gui.KeyClash.with(s);
    float left = w - tw - 60 - Onyx.width(label(row), 14, false);
    if (clash != null && left > 40) { // both work, but one press does both; the name of the row keeps its room
      String also = Onyx.fit("Also: " + clash, 12.5f, false, left);
      Onyx.right(also, bx - 10, Onyx.middle(cy, 12.5f), 12.5f, false, 0xFFF8AE2F);
      controlW += 10 + Onyx.width(also, 12.5f, false);
    }
    return controlW;
  }

  /** A colour as a small tile; a press opens the wheel. Returns the room it takes. */
  private float swatch(Onyx.Theme th, int i, float x, float cy) {
    int col = ((Setting.Color) rows.get(i).s).get();
    boolean hover = over(x - 4, cy - 16, 32, 32);
    Onyx.round(x, cy - 12, 24, 24, 9, 0xFF808080);
    Onyx.round(x, cy - 12, 24, 24, 9, col);
    Onyx.outline(x, cy - 12, 24, 24, 9, 1, hover ? th.text : Onyx.alpha(th.text, 0x30));
    if (hover) { hint = label(rows.get(i)) + ": " + String.format("#%08X", col); hintY = cy + 18; }
    hit(x - 4, cy - 16, 32, 32, () -> openPicker(i));
    return 30;
  }

  /** Accent colours to pick with one press; the first is the theme's own, the last opens the wheel. */
  private static final int[] ACCENTS = {0xFF5B98F8, 0xFF16C3DB, 0xFF55C583, 0xFFDFBC46, 0xFFF48440, 0xFFE96A62, 0xFFE778B0};

  private float accents(Onyx.Theme th, int i, float right, float cy, float w) {
    boolean own = OnyxOptions.flag("menuOwnAccent", false);
    int now = 0xFF000000 | style.accent.get(), shown = Math.max(1, Math.min(ACCENTS.length, (int) ((w * 0.7f - 60) / 31)));
    float x = right - 24;
    boolean known = !own;
    for (int k = 0; k < shown; k++) known |= own && ACCENTS[k] == now;
    accentTile(th, x, cy, known ? th.button : now, !known, () -> openPicker(i));
    Onyx.glyph("plus", x + 6, cy - 6, 12, known ? th.muted : 0xC0FFFFFF);
    for (int k = shown - 1; k >= -1; k--) {
      x -= 31;
      final int col = k < 0 ? Onyx.themeAccent() : ACCENTS[k];
      final boolean theme = k < 0;
      accentTile(th, x, cy, col, theme ? !own : own && col == now, () -> {
        if (theme) OnyxOptions.set("menuOwnAccent", "false");
        else {
          OnyxOptions.set("menuAccent", String.format("#%08X", col));
          OnyxOptions.set("menuOwnAccent", "true");
          style.accent.set(col);
        }
      });
    }
    return right - x;
  }

  private void accentTile(Onyx.Theme th, float x, float cy, int argb, boolean on, Runnable action) {
    boolean hover = over(x - 3, cy - 15, 30, 30);
    Onyx.round(x, cy - 12, 24, 24, 9, argb);
    if (on) Onyx.outline(x - 3, cy - 15, 30, 30, 12, 2, th.text);
    else if (hover) Onyx.outline(x, cy - 12, 24, 24, 9, 1, th.text);
    hit(x - 3, cy - 15, 30, 30, action);
  }

  /** A preset, profile or another client's profile: a press on the row uses it, the small buttons on the right do the rest. */
  private void entryRow(Onyx.Theme th, Row row, float x, float y, float w, float rh) {
    final String name = row.entry;
    boolean active = row.kind == PRESET ? name.equals(dev.cbui.config.StylePresets.active()) : row.kind == PROFILE && name.equals(activeProfile());
    final List<String> buttons = new ArrayList<>();
    if (row.kind == IMPORT) buttons.add("Copy");
    else {
      if (row.kind == PRESET) buttons.add("Update");
      if (row.kind == PROFILE && !name.equals("Default")) buttons.add("Servers");
      buttons.add("Share");
      if (!name.equals("Default") || row.kind == PRESET) {
        buttons.add("Rename");
        buttons.add(isArmed(row.kind + ":" + name) ? "Sure?" : "Delete");
      }
    }
    java.util.function.Consumer<String> press = label -> {
      if (label.equals("Copy")) importOther(row.other);
      else if (label.equals("Update")) updatePreset(name);
      else if (label.equals("Share")) { if (row.kind == PRESET) sharePreset(name); else shareProfile(name); }
      else if (label.equals("Servers")) startNaming(SERVERS, name);
      else if (label.equals("Rename")) startNaming(row.kind, name);
      else if (sure(row.kind + ":" + name)) {
        if (row.kind == PRESET) deletePreset(name);
        else deleteProfile(name);
      }
    };
    boolean onRow = over(x, y, w, rh) && py >= hitTop && py <= hitBottom;
    // the row first, so the buttons drawn on it win the press
    hit(x, y, w, rh, () -> {
      if (row.kind == PRESET) applyPreset(name);
      else if (row.kind == PROFILE) switchProfile(name);
      else importOther(row.other);
    });
    float cy = y + rh / 2, bx = x + w, sum = 0;
    for (String label : buttons) sum += Onyx.width(label, 13, false) + 22;
    if (sum > w * 0.62f) { // too narrow for all of them: behind one
      float bw = quietWidth("More");
      bx -= bw;
      dropButton(th, bx, cy - SEG_H / 2, bw, "More", 1000 + rows.indexOf(row), buttons, "", press);
    } else for (int j = buttons.size() - 1; j >= 0; j--) {
      final String label = buttons.get(j);
      boolean danger = label.equals("Sure?");
      float bw = Onyx.width(label, 13, false) + 22;
      bx -= bw;
      boolean hover = over(bx, cy - 14, bw, 28);
      if (danger || hover) Onyx.round(bx, cy - 14, bw, 28, th.rs, danger ? 0xFF4A1F28 : th.selected);
      Onyx.label(label, bx, cy - 14, bw, 28, 13, false, danger ? 0xFFFF9AA8 : hover ? th.text : onRow ? th.muted : th.faint);
      hit(bx, cy - 14, bw, 28, () -> press.accept(label));
    }
    float badge = active ? Onyx.width("Active", 11.5f, false) + 26 : 0, lw = Math.max(40, bx - x - 14 - badge);
    float nw = Onyx.text(Onyx.fit(name, 14, false, lw), x + 2, Onyx.middle(cy, 14), 14, false, onRow ? th.ink2() : th.text);
    if (active) {
      float pw = Onyx.width("Active", 11.5f, false) + 16, ax = x + 2 + nw + 10;
      Onyx.round(ax, cy - 10, pw, 20, 6, th.soft());
      Onyx.label("Active", ax, cy - 10, pw, 20, 11.5f, false, th.ink2());
      nw += pw + 10;
    }
    if (row.kind == PROFILE) {
      String on = dev.cbui.config.ServerProfiles.of(name);
      float sx = x + 2 + nw + 12;
      if (!on.isEmpty() && bx - sx > 60) Onyx.text(Onyx.fit(on, 12.5f, false, bx - sx - 10), sx, Onyx.middle(cy, 12.5f), 12.5f, false, th.faint);
    }
  }

  /** The box asking for a preset's or profile's name. */
  private void namePopup(Onyx.Theme th, float sw, float sh, boolean blink) {
    if (naming == 0) return;
    Onyx.rect(0, 0, sw, sh, 0x60000000);
    hit(0, 0, sw, sh, () -> naming = 0);
    float bw = Math.min(380, sw - 24), bh = nameError.isEmpty() ? 154 : 176, bx = Onyx.snap((sw - bw) / 2), by = Onyx.snap((sh - bh) / 2);
    Onyx.panel(th, bx, by, bw, bh, th.r);
    hit(bx, by, bw, bh, () -> { });
    String what = naming == PRESET ? "preset" : "profile";
    Onyx.text(Onyx.fit(naming == SERVERS ? "Servers for " + renaming : renaming != null ? "Rename " + what : naming == PRESET ? "Save as preset" : "New profile", 16, true, bw - 40), bx + 20, by + 18, 16, true, th.text);
    Onyx.field(th, bx + 20, by + 52, bw - 40, 34, nameText, naming == SERVERS ? "hypixel.net, minemen.club" : "Name", true, blink);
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

  /** Up to this many choices stand side by side when they are short; more open as a list. */
  private static final int SIDE_BY_SIDE = 4;
  private static final float LIST_ROW = 32;
  /** What a list belongs to when that is not a row. */
  private static final int DROP_LIST = -10, DROP_SORT = -11;

  /** An open list of choices: what it belongs to, its button's place, and what a pick does. */
  private static final class Drop {
    final int of;
    final List<String> list;
    final String on;
    final java.util.function.Consumer<String> pick;
    float x, y, w, scroll;

    Drop(int of, List<String> list, String on, java.util.function.Consumer<String> pick) {
      this.of = of; this.list = list; this.on = on; this.pick = pick;
    }
  }

  private Drop drop;
  private final dev.cbui.gui.ScrollGrip dropBar = new dev.cbui.gui.ScrollGrip();
  /** While the list is drawn over the page, nothing under it lights up. */
  private boolean covered;

  /** A button that opens a list: only its words and an arrow until the pointer is on it. */
  private void dropButton(Onyx.Theme th, float x, float y, float w, String text, int of, List<String> list, String on, java.util.function.Consumer<String> pick) {
    boolean open = drop != null && drop.of == of, hover = open || over(x, y, w, SEG_H);
    if (hover) Onyx.round(x, y + 2, w, SEG_H - 4, th.rs, th.selected);
    String shown = Onyx.fit(text, 13.5f, false, w - 36);
    Onyx.right(shown, x + w - 26, Onyx.middle(y + SEG_H / 2, 13.5f), 13.5f, false, th.text);
    Onyx.chevron(x + w - 14, y + SEG_H / 2, 1, th.faint);
    if (open) { drop.x = x; drop.y = y; drop.w = w; }
    hit(x, y, w, SEG_H, () -> {
      drop = new Drop(of, list, on, pick);
      drop.x = x;
      drop.y = y;
      drop.w = w;
      drop.scroll = Math.max(0, (list.indexOf(on) - 5) * LIST_ROW);
    });
  }

  /** The open list: under its button, above it when there is no room below. */
  private void dropList(Onyx.Theme th, float sw, float sh) {
    final Drop d = drop;
    if (d == null) return;
    float w = d.w;
    for (String one : d.list) w = Math.max(w, Onyx.width(one, 13.5f, false) + 48);
    w = Math.min(w, sw - 16);
    float all = d.list.size() * LIST_ROW, h = Math.min(Math.min(all, 9.5f * LIST_ROW) + 10, sh - 16);
    float x = Math.max(8, Math.min(sw - w - 8, d.x + d.w - w)), y = d.y + SEG_H + 4;
    if (y + h > sh - 8) y = d.y - 4 - h >= 8 ? d.y - 4 - h : sh - 8 - h;
    float shown = h - 10, top = y + 5;
    d.scroll = Math.max(0, Math.min(all - shown, d.scroll));
    hit(0, 0, sw, sh, () -> drop = null);
    Onyx.popup(th, x, y, w, h, th.r);
    hit(x, y, w, h, null);
    Onyx.clip(x, top, w, shown);
    hitTop = top;
    hitBottom = top + shown;
    for (int i = 0; i < d.list.size(); i++) {
      final String one = d.list.get(i);
      float ry = top + i * LIST_ROW - d.scroll;
      if (ry + LIST_ROW < top || ry > top + shown) continue;
      boolean chosen = one.equals(d.on), hover = over(x + 5, ry, w - 10, LIST_ROW) && py >= top && py < top + shown;
      if (hover) Onyx.round(x + 5, ry + 1, w - 10, LIST_ROW - 2, th.rs, th.selected);
      Onyx.text(Onyx.fit(one, 13.5f, false, w - 44), x + 15, Onyx.middle(ry + LIST_ROW / 2, 13.5f), 13.5f, false, chosen || hover ? th.text : th.muted);
      if (chosen) Onyx.softLine(1.8f, th.ink2(), x + w - 24, ry + 16, x + w - 20.5f, ry + 19.5f, x + w - 14, ry + 12.5f);
      hit(x + 5, ry, w - 10, LIST_ROW, () -> { drop = null; d.pick.accept(one); });
    }
    Onyx.unclip();
    hitBottom = -1;
    float bar = Math.max(24, shown * shown / Math.max(1, all));
    d.scroll = dropBar.place(x + w - 10, top, 10, shown, bar, d.scroll, all - shown);
    if (all > shown) {
      boolean lit = dropBar.held() || dropBar.over(px, py);
      Onyx.round(x + w - (lit ? 6 : 5), top + (shown - bar) * (d.scroll / (all - shown)), lit ? 5 : 3, bar, lit ? 2.5f : 1.5f, lit ? th.muted : th.off);
    }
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
    listedAt = 0;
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
    if (button == 0 && drop != null && dropBar.press(px, py)) return;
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
    dropBar.drag(py);
    if (barGrab >= 0) barDrag();
    if (widgetAt != null) widgetAt.drag(Math.round(px * widgetF), Math.round(py * widgetF));
  }

  @Override protected void mouseReleased(int mouseX, int mouseY, int state) {
    if (picker != null) picker.release();
    moving = false;
    dropBar.release();
    barGrab = -1;
    if (drag >= 0) { Row r = drag < rows.size() ? rows.get(drag) : null; drag = -1; if (r != null) changed(r); }
    if (widgetAt != null) { widgetAt.release(); widgetAt = null; save(); }
  }

  @Override public void handleMouseInput() {
    super.handleMouseInput();
    int wheel = Mouse.getEventDWheel();
    if (wheel != 0 && drop != null) drop.scroll -= Math.signum(wheel) * LIST_ROW * 2;
    else if (wheel != 0 && palette < 0 && naming == 0) scrollTo -= Math.signum(wheel) * 60;
  }

  @Override protected void keyTyped(char c, int key) {
    listedAt = 0;
    if (drop != null) {
      int at = drop.list.indexOf(drop.on), n = drop.list.size();
      if (key == Keyboard.KEY_ESCAPE || key == Keyboard.KEY_RETURN) drop = null;
      else if ((key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN) && n > 0 && at >= 0) {
        Drop d = drop;
        String next = d.list.get((at + (key == Keyboard.KEY_UP ? n - 1 : 1)) % n);
        d.pick.accept(next);
        drop = new Drop(d.of, d.list, next, d.pick);
        drop.x = d.x;
        drop.y = d.y;
        drop.w = d.w;
        drop.scroll = Math.max(0, (d.list.indexOf(next) - 5) * LIST_ROW);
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
      remember();
      mc.displayGuiScreen(mc.theWorld != null ? null : parent);
      return;
    }
    if (view == View.PROFILES && key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown()) { pasteProfile(); return; }
    if (view == View.SETTINGS && tab == HUD_TAB && key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown()) { pastePreset(); return; }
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

  private static int menuKey() {
    for (net.minecraft.client.settings.KeyBinding b : net.minecraft.client.Minecraft.getMinecraft().gameSettings.keyBindings)
      if ("Open luka module menu".equals(b.getKeyDescription())) return b.getKeyCode();
    return 0;
  }

  private void close() {
    mc.displayGuiScreen(toGame ? null : parent);
  }
}
