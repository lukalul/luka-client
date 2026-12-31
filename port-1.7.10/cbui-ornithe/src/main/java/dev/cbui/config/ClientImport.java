package dev.cbui.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.HudManager;
import dev.cbui.hud.Setting;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.settings.GameSettings;

/**
 * Copies a profile of Lunar, Badlion, Feather, NoRisk or OneClient onto luka's cards: what is on, where each HUD box sits,
 * its size and look, and the options both sides have. A HUD box the other client did not show is switched off, so the screen
 * looks as it did there. Only reads the other client's settings files on this PC; nothing is written
 * there and nothing is sent anywhere.
 *
 * Where the files are, what their entries mean and how each client counts HUD positions follows client-importer by
 * ooTruffle (https://github.com/ooTruffle/client-importer), used with permission.
 *
 * A HUD position is the distance from one of nine screen points to the matching point of the box (its left edge, middle or
 * right edge, and the same vertically). luka's own boxes rest {@link #INSET} pixels inside the screen edge.
 */
public final class ClientImport {
  public static final String LUNAR = "Lunar", BADLION = "Badlion", FEATHER = "Feather", NORISK = "NoRisk", ONECLIENT = "OneClient";

  private static final int INSET = 2;
  private static final long MAX_BYTES = 16L * 1024 * 1024;
  private static final long KEEP_LIST_MS = 15000;

  // ---- each client's own name for a mod -> luka's card ----

  private static final Map<String, String> LUNAR_CARDS = table(
      "FPS", "FPS", "CPS", "CPS", "KEYSTROKES", "Keystrokes", "COORDINATES", "Coordinates", "ARMORSTATUS", "Armour status",
      "POTION_EFFECTS", "Potion status", "DIRECTION_HUD", "Direction", "TOGGLE_SNEAK", "Toggle sprint",
      "POTION_COUNTER", "Potion counter", "ITEM_COUNTER", "Item counter", "PING", "Ping", "MEMORY", "Memory",
      "CLOCK", "Clock", "COMBO", "Combo", "REACH_DISPLAY", "Reach", "COOLDOWNS", "Cooldowns",
      "SERVER_ADDRESS", "Server address", "SCOREBOARD", "Scoreboard",
      "PACK_DISPLAY", "Resource packs", "MEDIA_PLAYER", "Now Playing", "HEIGHT_LIMIT", "Build Height",
      "SATURATION", "Saturation", "BOSSBAR", "Boss bar", "TAB", "Tab List", "MENU_BLUR", "Menu Blur",
      "FREELOOK", "Freelook", "ZOOM", "Zoom", "FOV", "FOVChanger", "HURT_CAM", "BetterHurtCam",
      "CROSSHAIR", "Crosshair", "HITBOX", "Hitboxes", "BLOCK_OUTLINE", "Block Overlay", "TIME_CHANGER", "Time Changer",
      "DAMAGE_TINT", "DamageTint", "HIT_COLOR", "DamageTint", "NAMETAG", "Nametags", "CHAT", "Chat",
      "OVERLAY_MOD", "Overlay Tweaks", "TNT_COUNTDOWN", "TNTCountdown", "SOUND_CHANGER", "SoundTweaks",
      "SCREENSHOT", "Screenshot Message Enhancer", "MOTION_BLUR", "Motion Blur", "GLINT_COLORIZER", "Enchantment Glint",
      "COLOR_SATURATION", "Colour Correction", "ITEM_PHYSICS", "Item Physics", "PARTICLE_CHANGER", "Particles",
      "ONE_SEVEN_VISUALS", "Old Animations", "SCROLLABLE_TOOLTIPS", "Scroll Tweaks", "NICK_HIDER", "Nick Hider");

  private static final Map<String, String> BADLION_CARDS = table(
      "showFPS", "FPS", "showCPS", "CPS", "showPing", "Ping", "coordinates", "Coordinates", "showDirection", "Direction",
      "armorStatus", "Armour status", "potionStatus", "Potion status", "keyStroke", "Keystrokes", "mouse", "Mouse Movement",
      "comboCounter", "Combo", "reachDisplay", "Reach", "clock", "Clock", "memoryDisplay", "Memory",
      "resourcePackDisplay", "Resource packs", "itemCounter", "Item counter", "speedometer", "Speed",
      "saturation", "Saturation", "bossBar", "Boss bar", "scoreboard", "Scoreboard", "serverAddress", "Server address",
      "showTps", "TPS", "playerList", "Tab List", "stopwatch", "Stopwatch", "music", "Now Playing",
      "toggleSprint", "Toggle sprint", "toggleSneak", "Toggle sprint", "perspective", "Freelook", "zoom", "Zoom",
      "crosshair", "Crosshair", "hitboxes", "Hitboxes", "motionBlur", "Motion Blur", "blockOverlay", "Block Overlay",
      "timeChanger", "Time Changer", "enchantGlint", "Enchantment Glint", "hitColor", "DamageTint",
      "damageTint", "DamageTint", "colorSaturation", "Colour Correction", "fovChanger", "FOVChanger",
      "fullbright", "Fullbright", "itemPhysic", "Item Physics", "tntTime", "TNTCountdown", "nameTags", "Nametags",
      "particles", "Particles", "animations", "Old Animations", "chat", "Chat", "heightLimitBlockOverlay", "Build Height",
      "nickHider", "Nick Hider", "inventoryBlur", "Menu Blur");

  /** Badlion keeps the places in a list of their own, under these names. */
  private static final Map<String, String> BADLION_BOXES = table(
      "fps", "FPS", "cps", "CPS", "ping", "Ping", "coordinates", "Coordinates", "direction", "Direction",
      "armor status", "Armour status", "potion status", "Potion status", "keystrokes", "Keystrokes",
      "mouse strokes", "Mouse Movement", "combo counter", "Combo", "reach display", "Reach", "clock", "Clock",
      "memory", "Memory", "pack display", "Resource packs", "item counter", "Item counter", "speedometer", "Speed",
      "boss bar", "Boss bar");

  private static final Map<String, String> FEATHER_CARDS = table(
      "fps", "FPS", "coordinates", "Coordinates", "cps", "CPS", "ping", "Ping", "direction", "Direction",
      "keystrokes", "Keystrokes", "mousestrokes", "Mouse Movement", "comboDisplay", "Combo", "packdisplay", "Resource packs",
      "armorStatus", "Armour status", "potionEffects", "Potion status", "reachDisplay", "Reach", "time", "Clock",
      "serverAddress", "Server address", "itemCounter", "Item counter", "tps", "TPS", "speedMeter", "Speed",
      "systemresources", "Memory", "scoreboard", "Scoreboard", "bossBar", "Boss bar", "tablist", "Tab List",
      "toggleSprint", "Toggle sprint", "perspective", "Freelook", "crosshair", "Crosshair", "hitbox", "Hitboxes",
      "motionBlur", "Motion Blur", "blockOverlay", "Block Overlay", "timeChanger", "Time Changer",
      "glint", "Enchantment Glint", "colorSaturation", "Colour Correction", "fovChanger", "FOVChanger",
      "brightness", "Fullbright", "itemPhysic", "Item Physics", "tnttimer", "TNTCountdown", "nametags", "Nametags",
      "particles", "Particles", "animations", "Old Animations", "customChat", "Chat");

  private static final Map<String, String> NORISK_CARDS = table(
      "armorstatus", "Armour status", "armor status", "Armour status", "boss bar", "Boss bar", "bossbar", "Boss bar",
      "chat", "Chat", "chat window", "Chat", "clock", "Clock", "combo counter", "Combo", "coordinates", "Coordinates",
      "cps", "CPS", "direction hud", "Direction", "fps", "FPS", "fps counter", "FPS", "inventory", "Inventory",
      "item counter", "Item counter", "keystrokes", "Keystrokes", "mousetracker", "Mouse Movement",
      "mouse tracker", "Mouse Movement", "ping", "Ping", "potion effects", "Potion status", "potion status", "Potion status",
      "status effects", "Potion status", "reach display", "Reach", "resource pack display", "Resource packs",
      "scoreboard", "Scoreboard", "server", "Server address", "speedometer", "Speed", "spotifyoverlay", "Now Playing",
      "tab", "Tab List", "tab list", "Tab List", "tps", "TPS", "togglesprint", "Toggle sprint", "freelook", "Freelook",
      "custom crosshair", "Crosshair", "hitbox", "Hitboxes", "motionblur", "Motion Blur", "block outlines", "Block Overlay",
      "time changer", "Time Changer", "glint colorizer", "Enchantment Glint", "hitcolor", "DamageTint",
      "color saturation", "Colour Correction", "fov changer", "FOVChanger", "fullbright", "Fullbright",
      "item physics", "Item Physics", "tnt timer", "TNTCountdown", "nametags", "Nametags", "particles", "Particles",
      "old animations", "Old Animations");

  /** OneClient's HUD boxes, by the last part of the class each saved box names. */
  private static final Map<String, String> ONECLIENT_BOXES = table(
      "FpsHud", "FPS", "PositionHud", "Coordinates", "DirectionHud", "Direction", "ArmorHud", "Armour status",
      "PotionEffectsHud", "Potion status", "KeystrokesHud", "Keystrokes", "CpsHud", "CPS", "PingHud", "Ping", "TpsHud", "TPS",
      "MemoryHud", "Memory", "ComboHud", "Combo", "ReachHud", "Reach", "SpeedHud", "Speed", "ServerAddressHud", "Server address",
      "ResourcePackHud", "Resource packs", "ClockHud", "Clock", "ItemCounterHud", "Item counter", "InventoryHud", "Inventory",
      "MediaHud", "Now Playing", "HeightLimitHud", "Build Height", "SaturationHud", "Saturation",
      "MouseStrokesHud", "Mouse Movement", "ScoreboardHud", "Scoreboard", "BossBarHud", "Boss bar", "TabListHud", "Tab List");

  /** OneClient's other mods: {settings file, its switch, luka's card}. */
  private static final String[][] ONECLIENT_MODS = {
      {"freelook", "enabled", "Freelook"}, {"polycrosshair", "enabled", "Crosshair"}, {"polyhitbox", "enabled", "Hitboxes"},
      {"polyblur", "isEnabled", "Motion Blur"}, {"custom-block-highlight", "enableModRendering", "Block Overlay"},
      {"polytime", "isEnabled", "Time Changer"}, {"glintcolorizer", "enabled", "Enchantment Glint"},
      {"damagetint", "enabled", "DamageTint"}, {"colorsaturation", "isEnabled", "Colour Correction"},
      {"fovchanger", "enabled", "FOVChanger"}, {"fullbright", "enable", "Fullbright"}, {"countdown", "enabled", "TNTCountdown"},
      {"nametag", "isEnabled", "Nametags"}, {"overflowparticles", "modEnabled", "Particles"},
      {"overflowanimations-1.8.9", "modEnabled", "Old Animations"}, {"overflowanimations", "modEnabled", "Old Animations"},
      {"tooltipscroll", "canScroll", "Scroll Tweaks"}, {"chatting", "modEnabled", "Chat"},
      {"streamhider", "enabled", "Nick Hider"}};

  /** Where Lunar shows a box that was never moved; it saves no place for those. */
  private static final Map<String, String> LUNAR_HOME = table(
      "FPS", "topleft", "COORDINATES", "topleft", "DIRECTION_HUD", "topcenter", "ARMORSTATUS", "bottomright",
      "POTION_EFFECTS", "middleleft", "KEYSTROKES", "topleft", "CPS", "topleft", "PING", "topleft", "MEMORY", "topright",
      "COMBO", "topright", "REACH_DISPLAY", "topleft", "SERVER_ADDRESS", "topleft", "PACK_DISPLAY", "topright",
      "CLOCK", "topright", "ITEM_COUNTER", "topleft", "MEDIA_PLAYER", "topleft", "HEIGHT_LIMIT", "topright");

  /** Lunar mods that are on until switched off; Lunar saves the switch only once it was pressed. */
  private static final Set<String> LUNAR_ON = set("COORDINATES", "DIRECTION_HUD", "POTION_EFFECTS", "ARMORSTATUS",
      "SCOREBOARD", "SATURATION", "BOSSBAR", "TAB");
  /** The same for Feather. */
  private static final Set<String> FEATHER_ON = set("fps", "ping", "potionEffects", "scoreboard", "bossBar", "tablist");
  /** Feather's fixed screen point per HUD, as {column, row}; any other one follows the sign of its offsets. */
  private static final Map<String, int[]> FEATHER_POINTS = new HashMap<>();
  /** Lunar mods whose place is saved on a part of them. */
  private static final Map<String, String> LUNAR_PART = table("TOGGLE_SNEAK", "TOGGLE_SNEAK_HUD_CHILD", "PING", "PING_HUD");
  /** Lunar's screen points: {column, row, x and y its offsets start from}. */
  private static final Map<String, int[]> LUNAR_POINTS = new HashMap<>();
  private static final List<String> COLUMNS = Arrays.asList("LEFT", "CENTER", "RIGHT");
  private static final List<String> ROWS = Arrays.asList("TOP", "MIDDLE", "BOTTOM");

  /** Cards that hide the thing completely when off, while the other client then shows the game's own: only switched on. */
  private static final Set<String> HIDES_WHEN_OFF = set("Chat", "Chat place", "Game titles", "Scoreboard", "Boss bar", "Tab List");
  /** Switches of other clients that are no loss: plumbing, or something luka does anyway. */
  private static final Set<String> NOT_WORTH_NAMING = set("tcpNoDelay", "antiXray", "sponsoredBy", "guiMod", "TITLES", "ACTION_BAR");
  /** OneClient boxes for parts of the game that luka leaves where they are. */
  private static final Set<String> ONECLIENT_OWN = set("ActionBarHud", "TitleHud", "HotbarHud", "HeldItemTooltipHud");
  private static final java.util.regex.Pattern GUI_SCALE = java.util.regex.Pattern.compile("^\\W*guiScale\\W+(\\d{1,2})\\b");
  private static final Set<String> SKIP_FOLDERS = set("saves", "resourcepacks", "shaderpacks", "mods", "assets", "libraries",
      "logs", "versions", "screenshots", "crash-reports", "natives", "cache", "replay_recordings");

  static {
    FEATHER_POINTS.put("fps", new int[] {0, 0});
    FEATHER_POINTS.put("coordinates", new int[] {0, 0});
    FEATHER_POINTS.put("cps", new int[] {0, 0});
    FEATHER_POINTS.put("ping", new int[] {2, 0});
    FEATHER_POINTS.put("direction", new int[] {1, 0});
    FEATHER_POINTS.put("keystrokes", new int[] {1, 2});
    FEATHER_POINTS.put("mousestrokes", new int[] {1, 0});
    LUNAR_POINTS.put("topleft", new int[] {0, 0, 2, 2});
    LUNAR_POINTS.put("topcenter", new int[] {1, 0, 0, 2});
    LUNAR_POINTS.put("topright", new int[] {2, 0, -2, 2});
    LUNAR_POINTS.put("middleleft", new int[] {0, 1, 2, 0});
    LUNAR_POINTS.put("middlecenter", new int[] {1, 1, 0, 0});
    LUNAR_POINTS.put("middle", new int[] {1, 1, 0, 0});
    LUNAR_POINTS.put("center", new int[] {1, 1, 0, 0});
    LUNAR_POINTS.put("middleright", new int[] {2, 1, -2, 0});
    LUNAR_POINTS.put("bottomleft", new int[] {0, 2, 2, -2});
    LUNAR_POINTS.put("bottomcenter", new int[] {1, 2, 0, -2});
    // beside the hotbar: counted to the box's right (left) edge, from 30 pixels past the middle
    LUNAR_POINTS.put("bottomcenterleft", new int[] {1, 2, 30, -2});
    LUNAR_POINTS.put("bottomcenterright", new int[] {1, 2, -30, -2});
    LUNAR_POINTS.put("bottomright", new int[] {2, 2, -2, -2});
  }

  /** What an import did: how many cards it changed, and the mods that were on but have no card here. */
  public static final class Result {
    public final int changed;
    public final List<String> missing;

    Result(int changed, List<String> missing) {
      this.changed = changed;
      this.missing = missing;
    }

    /** The mods left out as one short line, or "" when there are none. */
    public String missingLine() {
      if (missing.isEmpty()) return "";
      int shown = Math.min(4, missing.size());
      String line = ". Not copied: " + join(missing.subList(0, shown));
      return missing.size() > shown ? line + " and " + (missing.size() - shown) + " more" : line;
    }

    private static String join(List<String> names) {
      StringBuilder out = new StringBuilder();
      for (String n : names) out.append(out.length() == 0 ? "" : ", ").append(n);
      return out.toString();
    }
  }

  private static List<String[]> found = Collections.emptyList();
  private static long foundAt;

  private final HudManager hud;
  private float screenW, screenH;
  /** From the other client's GUI pixels to the ones used here. */
  private float factor = 1;
  private final Set<String> changed = new HashSet<>();
  private final Set<String> missing = new LinkedHashSet<>();
  /** Cards one of the profile's mods switched on; a second mod for the same card that is off does not undo that. */
  private final Set<String> on = new HashSet<>();
  /** Cards whose place and size came from the other client. */
  private final Set<String> placed = new HashSet<>(), sized = new HashSet<>();

  private ClientImport(HudManager hud) {
    this.hud = hud;
    measure();
  }

  private static ScaledResolution screen() {
    Minecraft mc = Minecraft.getMinecraft();
    return new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
  }

  private void measure() {
    ScaledResolution r = screen();
    screenW = r.getScaledWidth();
    screenH = r.getScaledHeight();
  }

  // ---- finding profiles ----

  /** {file, profile name, client} for every profile found, each client's active one first. */
  public static synchronized List<String[]> profiles() {
    if (foundAt != 0 && System.currentTimeMillis() - foundAt < KEEP_LIST_MS) return found;
    List<String[]> out = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      try {
        if (i == 0) findLunar(out);
        else if (i == 1) findBadlion(out);
        else if (i == 2) findFeather(out);
        else if (i == 3) findNoRisk(out);
        else findOneClient(out);
      } catch (Exception unreadable) {
        // one client's folder that cannot be read must not hide the others
      }
    }
    found = Collections.unmodifiableList(out);
    foundAt = System.currentTimeMillis();
    return found;
  }

  private static void findLunar(List<String[]> out) throws Exception {
    File dir = new File(System.getProperty("user.home"), ".lunarclient/settings/game");
    if (!dir.isDirectory()) return;
    int first = out.size();
    JsonElement root = null;
    try {
      root = read(new File(dir, "profile_manager.json"));
    } catch (Exception damaged) {
      // the folders themselves are listed below
    }
    if (root != null && root.isJsonArray()) {
      for (JsonElement e : root.getAsJsonArray()) {
        if (!e.isJsonObject()) continue;
        JsonObject p = e.getAsJsonObject();
        String folder = text(p, "name");
        if (folder == null || !safeFolder(folder)) continue;
        File mods = new File(new File(dir, folder), "mods.json");
        if (!mods.isFile()) continue;
        String shown = text(p, "displayName");
        String[] row = {mods.getPath(), shown == null || shown.isEmpty() ? folder : shown, LUNAR};
        if (Boolean.TRUE.equals(flag(p, "active"))) out.add(first, row);
        else out.add(row);
      }
    }
    if (out.size() > first) return;
    for (File f : children(dir)) {
      File mods = new File(f, "mods.json");
      if (mods.isFile()) out.add(new String[] {mods.getPath(), f.getName(), LUNAR});
    }
  }

  private static void findBadlion(List<String[]> out) {
    int first = out.size();
    for (File f : children(new File(minecraftFolder(), "BLClient-Mod-Profiles"))) {
      if (!f.isFile() || !f.getName().toLowerCase(Locale.ROOT).endsWith(".zip")) continue;
      String name = f.getName().substring(0, f.getName().length() - 4);
      boolean active = false;
      try {
        JsonObject info = object(readZipped(f, "info.json"));
        String own = info == null ? null : text(info, "name");
        if (own != null && !own.trim().isEmpty()) name = own.trim();
        active = info != null && Boolean.TRUE.equals(flag(info, "active"));
      } catch (Exception noInfo) {
        // the file's own name will do
      }
      String[] row = {f.getPath(), name, BADLION};
      if (active) out.add(first, row);
      else out.add(row);
    }
  }

  private static void findFeather(List<String[]> out) {
    List<File> games = new ArrayList<>();
    games.add(minecraftFolder());
    File data = dataFolder();
    if (data != null) {
      games.addAll(Arrays.asList(children(new File(data, ".dawn/auto-sync/groups"))));
      games.addAll(Arrays.asList(children(new File(data, ".dawn/profiles"))));
    }
    for (File game : games) {
      File config = new File(game, "feather/configuration");
      String current = "";
      try {
        File pointer = new File(config, "current.profile");
        if (pointer.isFile() && pointer.length() < 4096)
          current = new String(Files.readAllBytes(pointer.toPath()), StandardCharsets.UTF_8).trim();
      } catch (Exception unknown) {
        // no active one then
      }
      int first = out.size();
      for (File f : children(new File(config, "profiles"))) {
        if (!f.isFile() || !f.getName().endsWith(".json")) continue;
        String name = f.getName().substring(0, f.getName().length() - 5);
        String[] row = {f.getPath(), name, FEATHER};
        if (name.equals(current)) out.add(first, row);
        else out.add(row);
      }
    }
  }

  private static void findNoRisk(List<String[]> out) {
    File data = dataFolder();
    if (data == null) return;
    File root = new File(data, "norisk/NoRiskClientV3/data/profiles");
    List<File> files = new ArrayList<>();
    noRiskFiles(root, 6, new int[] {2500}, files);
    Collections.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
    int read = 0;
    for (File f : files) {
      if (++read > 24) return;
      try {
        // the launcher keeps other .json files in folders of the same name
        JsonObject o = object(read(f));
        if (o == null || !o.has("modules") || !o.get("modules").isJsonArray()) continue;
      } catch (Exception other) {
        continue;
      }
      String name = f.getName().substring(0, f.getName().length() - 5);
      String under = f.getPath().substring(root.getPath().length()).replace('\\', '/');
      int slash = under.indexOf('/', 1);
      if (slash > 1) name = under.substring(1, slash) + " " + name;
      out.add(new String[] {f.getPath(), name, NORISK});
    }
  }

  /** Every .json in a folder called "profiles", a bounded number of steps down. */
  private static void noRiskFiles(File dir, int deeper, int[] budget, List<File> out) {
    boolean profiles = dir.getName().equals("profiles");
    for (File f : children(dir)) {
      if (--budget[0] < 0) return;
      if (f.isDirectory()) {
        if (deeper > 0 && !SKIP_FOLDERS.contains(f.getName()) && !Files.isSymbolicLink(f.toPath()))
          noRiskFiles(f, deeper - 1, budget, out);
      } else if (profiles && f.getName().endsWith(".json")) {
        out.add(f);
      }
    }
  }

  /** The same rows, the client whose files changed last first. */
  public static List<String[]> recent() {
    List<String[]> out = new ArrayList<>(profiles());
    Map<String, Long> used = new HashMap<>();
    for (String[] row : out) used.merge(row[2], new File(row[0]).lastModified(), Math::max);
    Collections.sort(out, (a, b) -> Long.compare(used.get(b[2]), used.get(a[2])));
    return out;
  }

  /** OneClient's folder is named after its maker or itself; its mods also run in other launchers' game folders. */
  private static void findOneClient(List<String[]> out) {
    List<File> homes = new ArrayList<>();
    File data = dataFolder();
    String local = System.getenv("LOCALAPPDATA");
    for (File root : new File[] {data, local == null || local.isEmpty() ? null : new File(local), new File(System.getProperty("user.home"))}) {
      if (root == null) continue;
      for (File f : children(root)) {
        String name = f.getName().toLowerCase(Locale.ROOT);
        if ((name.contains("polyfrost") || name.contains("oneclient") || name.contains("onelauncher")) && f.isDirectory()) homes.add(f);
      }
    }
    homes.add(new File(minecraftFolder(), "OneConfig"));
    for (File f : children(new File(data, "PrismLauncher/instances"))) {
      homes.add(new File(f, ".minecraft/OneConfig"));
      homes.add(new File(f, "minecraft/OneConfig"));
    }
    for (File f : children(new File(data, "ModrinthApp/profiles"))) homes.add(new File(f, "OneConfig"));
    List<File> profiles = new ArrayList<>();
    int[] budget = {4000};
    for (File home : homes) oneClientProfiles(home, 8, budget, profiles);
    Collections.sort(profiles, (a, b) -> Long.compare(newest(new File(b, "huds")), newest(new File(a, "huds"))));
    Set<String> seen = new HashSet<>();
    for (File p : profiles) {
      if (!seen.add(p.getAbsolutePath()) || seen.size() > 24) continue;
      String name = p.getName().equals("OneConfig") ? "Default" : p.getName();
      if (name.endsWith(" Profile") && name.length() > 8) name = name.substring(0, name.length() - 8);
      out.add(new String[] {p.getPath(), name, ONECLIENT});
    }
  }

  /** Every folder with a "huds" folder of saved boxes in it, a bounded number of steps down. */
  private static void oneClientProfiles(File dir, int deeper, int[] budget, List<File> out) {
    for (File f : children(dir)) {
      if (--budget[0] < 0) return;
      if (!f.isDirectory() || Files.isSymbolicLink(f.toPath())) continue;
      if (f.getName().equals("huds")) {
        for (File box : children(f)) {
          if (!box.getName().endsWith(".json")) continue;
          out.add(dir);
          break;
        }
      } else if (deeper > 0 && !SKIP_FOLDERS.contains(f.getName())) {
        oneClientProfiles(f, deeper - 1, budget, out);
      }
    }
  }

  private static long newest(File dir) {
    long last = dir.lastModified();
    for (File f : children(dir)) last = Math.max(last, f.lastModified());
    return last;
  }

  // ---- importing ----

  /**
   * Applies a row of {@link #profiles()} to the live cards. The whole file is read before anything changes, and a failure
   * on the way puts every card back.
   */
  public static Result apply(String[] row, HudManager hud, ConfigStore config) throws Exception {
    return apply(row, hud, config, false);
  }

  /** {@code guiScaleToo}: also takes over the other client's GUI scale, so that everything has the size it had there. */
  public static Result apply(String[] row, HudManager hud, ConfigStore config, boolean guiScaleToo) throws Exception {
    File file = new File(row[0]);
    boolean one = row[2].equals(ONECLIENT);
    List<JsonObject> boxes = one ? boxes(file) : null;
    JsonObject root = one ? null : object(row[2].equals(BADLION) ? readZipped(file, "data.json") : read(file));
    if (one ? boxes.isEmpty() : root == null) throw new IOException("No settings in that " + row[2] + " profile");
    ClientImport run = new ClientImport(hud);
    JsonObject before = config.snapshot(hud);
    GameSettings game = Minecraft.getMinecraft().gameSettings;
    int scaleBefore = game.guiScale;
    try {
      Integer theirs = guiScale(file, row[2]);
      if (theirs != null && guiScaleToo) {
        game.guiScale = Math.max(0, Math.min(32, theirs));
        run.measure();
      } else if (theirs != null) {
        run.factor = (float) effectiveScale(theirs) / Math.max(1, screen().getScaleFactor());
      }
      if (row[2].equals(LUNAR)) run.lunar(root);
      else if (row[2].equals(BADLION)) run.badlion(root);
      else if (row[2].equals(FEATHER)) run.feather(root);
      else if (one) run.oneClient(boxes, file);
      else run.noRisk(root);
      run.settle();
    } catch (Exception | LinkageError error) {
      game.guiScale = scaleBefore;
      config.apply(hud, before);
      throw error;
    }
    if (game.guiScale != scaleBefore) game.saveOptions();
    return new Result(run.changed.size(), new ArrayList<>(run.missing));
  }

  /** The GUI scale the other client was played with (0 = Auto), or null when its options are not found. */
  private static Integer guiScale(File profile, String client) {
    List<File> options = new ArrayList<>();
    if (client.equals(LUNAR)) options.add(new File(minecraftFolder(), "optionsLC.txt"));
    if (client.equals(FEATHER)) {
      File feather = profile.getParentFile().getParentFile().getParentFile();
      options.add(new File(feather, "mc_options_v2.txt"));
      options.add(new File(feather, "mc_options_v1.txt"));
    }
    if (client.equals(LUNAR) || client.equals(BADLION)) options.add(new File(minecraftFolder(), "options.txt"));
    else {
      File up = profile;
      for (int i = 0; i < 9 && (up = up.getParentFile()) != null; i++) options.add(new File(up, "options.txt"));
    }
    for (File f : options) {
      if (!f.isFile() || f.length() > 1024 * 1024) continue;
      try {
        for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
          // guiScale:3, or "guiScale": "3" in Lunar's own file
          java.util.regex.Matcher m = GUI_SCALE.matcher(line);
          if (m.find()) return Integer.parseInt(m.group(1));
        }
      } catch (Exception unreadable) {
        // the next one may do
      }
    }
    return null;
  }

  /** Switches off the boxes among {@code cards} that the other client did not show. */
  private void hideOthers(java.util.Collection<String> cards) {
    for (String name : cards) {
      AbstractHudModule card = hud.find(name);
      if (card == null || !card.hasHud() || !card.userEnabled() || on.contains(name) || HIDES_WHEN_OFF.contains(name)) continue;
      card.enabled(false);
      changed.add(name);
    }
  }

  /** Boxes that came without a size get the normal one; those without a place move on until they cover no other box. */
  private void settle() {
    List<float[]> taken = new ArrayList<>();
    List<AbstractHudModule> loose = new ArrayList<>();
    for (AbstractHudModule card : hud.modules()) {
      if (!on.contains(card.name()) || !card.hasHud()) continue;
      if (!sized.contains(card.name())) size(card, 1);
      if (placed.contains(card.name())) taken.add(box(card));
      else if (!HIDES_WHEN_OFF.contains(card.name())) loose.add(card);
    }
    for (AbstractHudModule card : loose) {
      boolean up = card.anchor().ordinal() >= 6;
      float home = card.offsetY();
      float[] mine = box(card);
      for (int tries = 0; tries < 40; tries++) {
        float[] over = null;
        for (float[] t : taken)
          if (mine[0] < t[0] + t[2] && t[0] < mine[0] + mine[2] && mine[1] < t[1] + t[3] && t[1] < mine[1] + mine[3]) over = t;
        if (over == null) break;
        card.offset(card.offsetX(), card.offsetY() + (up ? over[1] - 2 - mine[3] - mine[1] : over[1] + over[3] + 2 - mine[1]));
        mine = box(card);
      }
      if (mine[1] < 0 || mine[1] + mine[3] > screenH) {
        card.offset(card.offsetX(), home);
        mine = box(card);
      }
      taken.add(mine);
    }
  }

  private static float[] box(AbstractHudModule card) {
    return card.bounds(screen()).clone();
  }

  private void lunar(JsonObject root) {
    for (Map.Entry<String, JsonElement> e : root.entrySet()) {
      String key = e.getKey().toUpperCase(Locale.ROOT);
      JsonObject mod = object(e.getValue());
      if (mod == null) continue;
      Boolean on = flag(mod, "enabled");
      AbstractHudModule card = card(LUNAR_CARDS, key, on);
      if (card == null) continue;
      JsonObject part = LUNAR_PART.containsKey(key) ? object(mod.get(LUNAR_PART.get(key))) : null;
      JsonObject placed = placedLunar(mod) || part == null ? mod : part;
      for (Map.Entry<String, JsonElement> child : mod.entrySet()) {
        // other mods keep their box on a part named after them, too
        JsonObject o = object(child.getValue());
        if (!placedLunar(placed) && o != null && child.getKey().toUpperCase(Locale.ROOT).startsWith(key) && placedLunar(o)) placed = o;
      }
      if (on == null && card.hasHud() && placedLunar(placed)) on = LUNAR_ON.contains(key);
      turn(card, on, true);
      JsonObject options = object(mod.get("options"));
      JsonObject partOptions = part == null ? null : object(part.get("options"));
      if (card.hasHud()) {
        Float size = first(number(options, "scale"), number(mod, "scale"), number(partOptions, "scale"), number(part, "scale"));
        if (size == null && placedLunar(placed)) size = 1f;
        if (size != null) size(card, size);
        placeLunar(card, placed, key);
        lunarLook(card, partOptions);
        lunarLook(card, options);
      }
      if (options == null) continue;
      if (key.equals("COORDINATES")) {
        set(card, "Show facing", flag(options, "showDirection"));
        set(card, "Numbers only", not(flag(options, "showAxisLabels")));
      } else if (key.equals("HITBOX")) {
        Integer line = lunarColour(options, "hitboxPlayerLineColor");
        if (line != null) {
          hitboxLook(card, "Other players", line, null);
          hitboxLook(card, "You", line, null);
        }
      } else if (key.equals("NICK_HIDER")) {
        nick(card, flag(options, "hideRealName"), text(options, "ownName"), flag(options, "hideOwnSkin"),
            flag(options, "hideOthersSkin"));
      }
    }
    lunarPart(root, "HYPIXEL_MOD", "HYPIXEL_TPS", "TPS");
    lunarPart(root, "HYPIXEL_BEDWARS", "HYPIXEL_BEDWARS_HEIGHT_LIMIT_CHILD", "Build Height");
    Set<String> cards = new HashSet<>(LUNAR_CARDS.values());
    // on by themselves in Lunar and not in the file: nothing is known about them
    for (String key : LUNAR_ON) if (!root.has(key) && LUNAR_CARDS.containsKey(key)) cards.remove(LUNAR_CARDS.get(key));
    hideOthers(cards);
  }

  /** A box Lunar keeps as part of a bigger mod. */
  private void lunarPart(JsonObject root, String mod, String part, String name) {
    JsonObject whole = object(root.get(mod)), box = whole == null ? null : object(whole.get(part));
    AbstractHudModule card = box == null || on.contains(name) ? null : hud.find(name);
    if (card == null || Boolean.FALSE.equals(flag(whole, "enabled"))) return;
    Boolean shown = flag(box, "enabled");
    if (!Boolean.TRUE.equals(shown == null ? flag(whole, "enabled") : shown)) return;
    turn(card, true, true);
    JsonObject options = object(box.get("options"));
    Float size = first(number(options, "scale"), number(box, "scale"));
    if (size != null) size(card, size);
    placeLunar(card, box, "");
    lunarLook(card, options);
  }

  private static boolean placedLunar(JsonObject o) {
    return o.has("position") || o.has("x") || o.has("y");
  }

  private void placeLunar(AbstractHudModule card, JsonObject box, String key) {
    String where = text(box, "position");
    if (where == null) where = LUNAR_HOME.get(key);
    if (where == null) return;
    where = where.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
    int[] point = LUNAR_POINTS.get(where);
    if (point == null) return;
    // an axis that was never moved is not saved
    float x = point[2] + or(number(box, "x"), 0), y = point[3] + or(number(box, "y"), 0);
    float half = card.width() * card.scale() / 2 / factor;
    if (where.equals("bottomcenterleft")) x -= half;
    else if (where.equals("bottomcenterright")) x += half;
    place(card, point[0], point[1], x * factor, y * factor);
    if (!placedLunar(box)) placed.remove(card.name());
  }

  private void lunarLook(AbstractHudModule card, JsonObject options) {
    if (options == null) return;
    set(card, "Background", flag(options, "background"));
    set(card, "Text shadow", flag(options, "textShadow"));
    brackets(card, flag(options, "brackets"));
    set(card, "Background color", lunarColour(options, "backgroundColor"));
    set(card, "Text color", lunarColour(options, "textColor"));
    JsonObject text = object(options.get("textColor"));
    if (text != null) set(card, "Chroma text", flag(text, "chroma"));
  }

  private static Integer lunarColour(JsonObject options, String key) {
    JsonObject colour = object(options.get(key));
    try {
      return colour == null || !colour.has("value") ? null : (int) colour.get("value").getAsLong();
    } catch (RuntimeException notNumber) {
      return null;
    }
  }

  private void badlion(JsonObject root) {
    JsonObject everywhere = object(root.get("graphicModeSettings"));
    for (Map.Entry<String, JsonElement> e : root.entrySet()) {
      String key = e.getKey();
      JsonObject mod = object(e.getValue());
      if (mod == null) continue;
      Boolean on = flag(mod, "enabled");
      AbstractHudModule card = card(BADLION_CARDS, key, on);
      if (card == null) continue;
      // every mod is saved with its switch, also the ones never opened; only a HUD box that is off means something here.
      // Two mods share the sprint card, so one of them being off must not switch it off.
      turn(card, on, BADLION_BOXES.containsValue(card.name()));
      if (!Boolean.TRUE.equals(on)) continue;
      if (card.hasHud()) {
        badlionLook(card, everywhere);
        badlionLook(card, object(mod.get("graphicModeSettings")));
      }
      badlionOptions(card, key, mod);
    }
    hideOthers(BADLION_BOXES.values());
    JsonElement boxes = root.get("boxes");
    if (boxes == null || !boxes.isJsonArray()) return;
    for (JsonElement e : boxes.getAsJsonArray()) {
      JsonObject box = object(e);
      String id = box == null ? null : text(box, "identifier");
      String name = id == null ? null : BADLION_BOXES.get(id.toLowerCase(Locale.ROOT));
      AbstractHudModule card = name == null ? null : hud.find(name);
      int[] point = card == null ? null : point(text(box, "quadrant"));
      if (point == null) continue;
      Float x = number(box, "xPosition"), y = number(box, "yPosition");
      if (x == null || y == null || x < -.5f || x > 1.5f || y < -.5f || y > 1.5f) continue;
      // a place is a fraction of one cell of a 3x3 grid over the screen
      place(card, point[0], point[1], ((point[0] + x) / 3 - point[0] / 2f) * screenW, ((point[1] + y) / 3 - point[1] / 2f) * screenH);
    }
  }

  /** Badlion marks what was changed by hand with "set"; the rest are its own defaults and stay luka's. */
  private void badlionLook(AbstractHudModule card, JsonObject look) {
    if (look == null) return;
    JsonObject back = chosen(look, "backgroundColor"), edge = chosen(look, "backgroundBorderColor"), text = chosen(look, "textColor");
    if (back != null) {
      set(card, "Background", flag(back, "enabled"));
      set(card, "Background color", bytes(back));
    }
    if (edge != null) {
      set(card, "Border", flag(edge, "enabled"));
      set(card, "Border color", bytes(edge));
      set(card, "Chroma border", chroma(edge));
    }
    if (text != null) {
      set(card, "Text color", bytes(text));
      set(card, "Chroma text", chroma(text));
    }
    JsonObject shadow = chosen(look, "textShadow"), brackets = chosen(look, "brackets"), font = chosen(look, "vanillaFont");
    JsonObject round = chosen(look, "roundedCorners"), size = chosen(look, "textSize");
    if (shadow != null) set(card, "Text shadow", flag(shadow, "value"));
    if (brackets != null) brackets(card, flag(brackets, "enabled"));
    if (font != null) set(card, "Minecraft font", flag(font, "value"));
    if (round != null && flag(round, "value") != null) set(card, "Corner radius", flag(round, "value") ? 4f : 0f);
    if (size != null && number(size, "value") != null) size(card, number(size, "value"));
  }

  private static JsonObject chosen(JsonObject look, String key) {
    JsonObject o = object(look.get(key));
    return o != null && Boolean.TRUE.equals(flag(o, "set")) ? o : null;
  }

  private void badlionOptions(AbstractHudModule card, String key, JsonObject mod) {
    switch (key) {
      case "keyStroke":
        set(card, "Background color", colour(mod, "keystrokeBackgroundColor"));
        set(card, "Pressed color", colour(mod, "keystrokeColorClicked"));
        set(card, "Text color", colour(mod, "fontColor"));
        set(card, "Pressed text color", colour(mod, "fontColorClicked"));
        break;
      case "armorStatus":
        if ("VERTICAL".equals(text(mod, "armorOrientation"))) set(card, "Layout", "Vertical");
        else if ("HORIZONTAL".equals(text(mod, "armorOrientation"))) set(card, "Layout", "Horizontal");
        break;
      case "potionStatus":
        set(card, "Time color", colour(mod, "timeTextColor"));
        set(card, "Text color", colour(mod, "potionTextColor"));
        set(card, "Show icons", flag(mod, "showIcon"));
        set(card, "Blink when ending", flag(mod, "blinkingEnabled"));
        break;
      case "scoreboard":
        set(card, "Hide red score numbers", not(flag(mod, "showNumbers")));
        break;
      case "toggleSneak":
        set(card, "Toggle sneak", true);
        break;
      case "zoom":
        set(card, "Magnification", number(mod, "defaultZoomFactor"));
        set(card, "Mouse wheel refines zoom", flag(mod, "scrollToZoomIn"));
        if (flag(mod, "zoomKeybindToggle") != null) set(card, "Key mode", flag(mod, "zoomKeybindToggle") ? "Press to switch" : "Hold");
        break;
      case "blockOverlay":
        set(card, "Outline", flag(mod, "outline"));
        set(card, "Outline color", colour(mod, "outlineColor"));
        set(card, "Outline width", number(mod, "thickness"));
        set(card, "Fill", flag(mod, "fill"));
        set(card, "Fill color", colour(mod, "fillColor"));
        break;
      case "hitColor":
        set(card, "Hurt overlay colour", colour(mod, "damageColor"));
        break;
      case "nameTags":
        set(card, "Shadow under letters", flag(mod, "textShadow"));
        set(card, "Show my own name", flag(mod, "showInF5"));
        set(card, "Box colour", colour(mod, "backgroundColor"));
        break;
      case "particles":
        set(card, "Always sharpness particles", flag(mod, "sharpnessParticles"));
        set(card, "Particle multiplier", number(mod, "particleMulti"));
        break;
      case "nickHider":
        boolean names = !Boolean.FALSE.equals(flag(mod, "hideNames")), skins = !Boolean.FALSE.equals(flag(mod, "hideSkins"));
        nick(card, names && Boolean.TRUE.equals(flag(mod, "hideOwnName")), text(mod, "selfName"), null,
            skins && Boolean.TRUE.equals(flag(mod, "hideOtherSkins")));
        break;
      case "hitboxes":
        badlionHitboxes(card, mod);
        break;
      default:
        break;
    }
  }

  private void badlionHitboxes(AbstractHudModule card, JsonObject saved) {
    // the keys are spelled with changing capitals
    JsonObject mod = new JsonObject();
    for (Map.Entry<String, JsonElement> e : saved.entrySet()) mod.add(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
    Integer main = colour(mod, "mainhitboxcolor");
    Float line = number(mod, "mainhitboxsize");
    set(card, "Edge colour", main);
    if (line != null) set(card, "Edge width", line / 2);
    String[][] kinds = {{"player", "Other players"}, {"monster", "Hostile mobs"}, {"animal", "Creatures"},
        {"itemdrop", "Dropped items"}, {"itemframe", "Hanging entities"}, {"projectile", "Thrown items"},
        {"fireball", "Fireballs"}, {"witherskull", "Wither skulls"}, {"arrow", "Arrows"}, {"xporb", "Experience orbs"}};
    for (String[] kind : kinds) {
      boxesOn(card, kind[1], flag(mod, kind[0] + "hitboxesenabled"));
      Integer own = colour(mod, kind[0] + "hitboxcolor");
      Float ownLine = number(mod, kind[0] + "hitboxsize");
      // a kind drawn like the rest keeps following the main colours
      boolean differs = own != null && !own.equals(main) || ownLine != null && !ownLine.equals(line);
      if (differs) hitboxLook(card, kind[1], own == null ? main : own, or(ownLine == null ? line : ownLine, 2) / 2);
    }
  }

  private void feather(JsonObject root) {
    for (Map.Entry<String, JsonElement> e : root.entrySet()) {
      String key = e.getKey();
      JsonObject mod = object(e.getValue());
      if (mod == null) continue;
      Boolean on = flag(mod, "enabled");
      AbstractHudModule card = card(FEATHER_CARDS, key, on);
      if (card == null) continue;
      Float x = number(mod, "hudRelativeX"), y = number(mod, "hudRelativeY");
      boolean placed = x != null && y != null;
      // Feather saves the switch only once it differs from its own default
      if (on == null && placed) on = FEATHER_ON.contains(key);
      turn(card, on, true);
      if (!placed || !card.hasHud()) continue;
      int[] point = FEATHER_POINTS.get(key);
      if (point == null) point = new int[] {x < 0 ? 2 : 0, y < 0 ? 2 : 0};
      place(card, point[0], point[1], x * factor, y * factor);
    }
    for (String key : FEATHER_ON) {
      // on by itself and never touched, so not in the file
      AbstractHudModule card = root.has(key) ? null : hud.find(FEATHER_CARDS.get(key));
      if (card != null) turn(card, true, true);
    }
    hideOthers(FEATHER_CARDS.values());
  }

  /** Every saved box of a OneClient profile. */
  private static List<JsonObject> boxes(File profile) {
    List<JsonObject> out = new ArrayList<>();
    File[] files = children(new File(profile, "huds"));
    Arrays.sort(files);
    for (File f : files) {
      if (!f.getName().endsWith(".json") || out.size() >= 200) continue;
      try {
        JsonObject box = object(read(f));
        if (box != null && text(box, "hudClass") != null) out.add(box);
      } catch (Exception damaged) {
        // one box that cannot be read must not hide the others
      }
    }
    return out;
  }

  /**
   * OneClient saves each HUD box in a file of its own and shows only those. A place is counted in GUI pixels from one of nine
   * screen points, inwards from an edge; "growthAnchor" is the point of the box that sits there when it is not the same one.
   */
  private void oneClient(List<JsonObject> boxes, File profile) {
    for (JsonObject box : boxes) {
      String type = text(box, "hudClass");
      type = type.substring(type.lastIndexOf('.') + 1);
      boolean shown = !Boolean.TRUE.equals(flag(box, "hidden"));
      if (ONECLIENT_OWN.contains(type)) continue;
      String name = ONECLIENT_BOXES.get(type);
      if (name != null && on.contains(name)) continue; // the same box twice: the first one shown counts
      AbstractHudModule card = card(ONECLIENT_BOXES, type, shown);
      if (card == null || !shown) continue;
      turn(card, true, true);
      Float size = number(box, "customScale");
      if (size != null) size(card, size);
      set(card, "Background", flag(box, "showBackground"));
      set(card, "Background color", packed(box, "bgColor"));
      set(card, "Text shadow", flag(box, "showShadow"));
      set(card, "Text color", packed(box, "textColor"));
      set(card, "Chroma text", flag(box, "textChroma"));
      brackets(card, flag(box, "brackets"));
      if (name.equals("Coordinates")) {
        set(card, "Show facing", flag(box, "showDirection"));
        set(card, "Numbers only", not(flag(box, "showAxis")));
      }
      String section = text(box, "section");
      Float x = number(box, "relativeX"), y = number(box, "relativeY");
      if (section == null || x == null || y == null) continue;
      int[] point = corner(section);
      String grows = text(box, "growthAnchor");
      int[] own = grows == null || grows.equalsIgnoreCase("Auto") ? point : corner(grows);
      x = (point[0] == 2 ? -x : x) * factor + (point[0] - own[0]) * card.width() * card.scale() / 2;
      y = (point[1] == 2 ? -y : y) * factor + (point[1] - own[1]) * card.height() * card.scale() / 2;
      place(card, point[0], point[1], x, y);
    }
    hideOthers(ONECLIENT_BOXES.values());

    JsonObject sprint = settings(profile, "polysprint");
    AbstractHudModule keep = sprint == null ? null : hud.find("Toggle sprint");
    if (keep != null) {
      boolean used = !Boolean.FALSE.equals(flag(sprint, "isEnabled"));
      Boolean run = flag(sprint, "toggleSprint"), sneak = flag(sprint, "toggleSneak");
      if (run != null || sneak != null || !used) turn(keep, used && (Boolean.TRUE.equals(run) || Boolean.TRUE.equals(sneak)), true);
      set(keep, "Toggle sneak", sneak);
    }
    for (String[] mod : ONECLIENT_MODS) {
      JsonObject saved = settings(profile, mod[0]);
      AbstractHudModule card = saved == null || !Boolean.TRUE.equals(flag(saved, mod[1])) ? null : hud.find(mod[2]);
      if (card != null) turn(card, true, false);
    }
  }

  private static JsonObject settings(File profile, String mod) {
    try {
      return object(read(new File(profile, mod + ".json")));
    } catch (Exception damaged) {
      return null;
    }
  }

  /** {column, row} of a name like TopLeft, Center or BottomCenter. */
  private static int[] corner(String name) {
    return new int[] {name.endsWith("Left") ? 0 : name.endsWith("Right") ? 2 : 1, name.startsWith("Top") ? 0 : name.startsWith("Bottom") ? 2 : 1};
  }

  /** A colour saved as one ARGB number or as [red, green, blue, alpha]. */
  private static Integer packed(JsonObject o, String key) {
    JsonElement e = o.get(key);
    if (e != null && e.isJsonObject()) e = e.getAsJsonObject().get("value");
    try {
      if (e != null && e.isJsonPrimitive()) return (int) e.getAsLong();
      if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() != 4) return null;
      JsonArray c = e.getAsJsonArray();
      return part(c.get(3).getAsInt(), 1) << 24 | part(c.get(0).getAsInt(), 1) << 16 | part(c.get(1).getAsInt(), 1) << 8 | part(c.get(2).getAsInt(), 1);
    } catch (RuntimeException notNumber) {
      return null;
    }
  }

  /** The scale the game really uses for this window when {@code wanted} is chosen (0 = Auto). */
  private static int effectiveScale(int wanted) {
    Minecraft mc = Minecraft.getMinecraft();
    int scale = 1;
    while ((wanted <= 0 || scale < wanted) && mc.displayWidth / (scale + 1) >= 320 && mc.displayHeight / (scale + 1) >= 240) scale++;
    return scale;
  }

  private void noRisk(JsonObject root) throws IOException {
    JsonElement modules = root.get("modules");
    if (modules == null || !modules.isJsonArray()) throw new IOException("No modules in that NoRisk profile");
    for (JsonElement e : modules.getAsJsonArray()) {
      JsonObject mod = object(e);
      String shown = mod == null ? null : text(mod, "name");
      if (shown == null || !mod.has("values") || !mod.get("values").isJsonArray()) continue;
      JsonObject values = new JsonObject();
      JsonArray pairs = mod.getAsJsonArray("values");
      for (JsonElement pair : pairs) {
        JsonObject p = object(pair);
        String name = p == null ? null : text(p, "name");
        if (name != null && p.has("value")) values.add(name, p.get("value"));
      }
      String key = shown.trim().toLowerCase(Locale.ROOT).replace('_', ' ');
      Boolean on = flag(values, "isEnabled");
      AbstractHudModule card = card(NORISK_CARDS, key, on);
      if (card == null) continue;
      JsonObject anchor = object(values.get("anchorPosition"));
      turn(card, on, anchor != null);
      if (card.name().equals("Hitboxes") && Boolean.TRUE.equals(on)) noRiskHitboxes(card, object(values.get("settings")));
      if (!card.hasHud()) continue;
      Float size = number(values, "hudScale");
      if (size != null) size(card, size);
      JsonObject back = object(values.get("background")), text = object(values.get("multiColor"));
      if (back != null) {
        String type = text(back, "backgroundType");
        if (type != null) set(card, "Background", !type.equals("BLANK"));
        JsonObject colour = object(back.get("color"));
        if (colour != null) set(card, "Background color", fractions(colour));
      }
      if (text != null) {
        set(card, "Text color", fractions(text));
        set(card, "Chroma text", flag(text, "isRainbow"));
      }
      int[] point = anchor == null ? null : point(text(anchor, "anchor"));
      Float x = anchor == null ? null : number(anchor, "relativX"), y = anchor == null ? null : number(anchor, "relativY");
      if (point == null || x == null || y == null || x < -1 || x > 2 || y < -1 || y > 2) continue;
      // fractions of the whole screen, counted from its top left corner
      place(card, point[0], point[1], (x - point[0] / 2f) * screenW, (y - point[1] / 2f) * screenH);
    }
    hideOthers(NORISK_CARDS.values());
  }

  private void noRiskHitboxes(AbstractHudModule card, JsonObject settings) {
    if (settings == null) return;
    String[][] kinds = {{"SELF", "You"}, {"PLAYER", "Other players"}, {"MOBS", "Creatures"}, {"MOBS", "Hostile mobs"},
        {"ITEM", "Dropped items"}, {"PROJECTILE", "Thrown items"}, {"EXPERIENCE", "Experience orbs"}};
    for (String[] kind : kinds) {
      JsonObject style = object(settings.get(kind[0]));
      if (style == null) continue;
      boxesOn(card, kind[1], flag(style, "visible"));
      JsonObject edge = object(style.get("multiColor")), look = object(style.get("facingColor"));
      hitboxLook(card, kind[1], edge == null ? null : fractions(edge), number(style, "lineWidth"));
      set(card, kind[1] + " - Look direction", flag(style, "showLookVector"));
      if (look != null) set(card, kind[1] + " - Look line colour", fractions(look));
    }
  }

  // ---- onto luka's cards ----

  /** The card for a mod, or null; a mod that was on and has none is remembered for the message. */
  private AbstractHudModule card(Map<String, String> cards, String key, Boolean on) {
    String name = cards.get(key);
    AbstractHudModule card = name == null ? null : hud.find(name);
    if (card == null && Boolean.TRUE.equals(on) && !NOT_WORTH_NAMING.contains(key)) missing.add(readable(key));
    return card;
  }

  private void turn(AbstractHudModule card, Boolean wanted, boolean alsoOff) {
    if (wanted == null || !wanted && (!alsoOff || on.contains(card.name()) || HIDES_WHEN_OFF.contains(card.name()))) return;
    card.enabled(wanted);
    if (wanted) on.add(card.name());
    if (wanted && card.hasHud()) card.hudVisible(true);
    changed.add(card.name());
  }

  private void size(AbstractHudModule card, float scale) {
    if (!(scale > 0)) return;
    card.scale(scale * factor);
    sized.add(card.name());
    changed.add(card.name());
  }

  /** Puts the box's matching point {@code x, y} GUI pixels away from the screen point at this column and row (0 to 2). */
  private void place(AbstractHudModule card, int column, int row, float x, float y) {
    if (!card.hasHud()) return;
    card.anchor(Anchor.values()[row * 3 + column]);
    card.offset(x + (column - 1) * INSET, y + (row - 1) * INSET);
    placed.add(card.name());
    changed.add(card.name());
  }

  private void boxesOn(AbstractHudModule card, String kind, Boolean on) {
    if (on == null) return;
    set(card, "Show boxes on", "Pick kinds");
    set(card, "Boxes on " + kind, on);
  }

  private void hitboxLook(AbstractHudModule card, String kind, Integer colour, Float width) {
    if (colour == null && width == null) return;
    set(card, kind + " - Use own look", true);
    set(card, kind + " - Edge colour", colour);
    set(card, kind + " - Edge width", width);
  }

  private void nick(AbstractHudModule card, Boolean hideName, String name, Boolean hideSkin, Boolean hideOthers) {
    set(card, "Hide my name", hideName);
    String shown = name == null ? "" : name.trim();
    if (!shown.isEmpty()) set(card, "Fake name", shown.length() > 16 ? shown.substring(0, 16) : shown);
    set(card, "Hide my skin", hideSkin);
    set(card, "Hide other skins", hideOthers);
  }

  private void brackets(AbstractHudModule card, Boolean on) {
    if (on != null) set(card, "Brackets", on ? "Always" : "Off");
  }

  /** Sets an option by its name when the card has it and the kind of value fits; null means the other client said nothing. */
  private void set(AbstractHudModule card, String name, Object value) {
    if (value == null) return;
    name = dev.cbui.hud.GlobalStyle.nameIn(card, name);
    for (Setting<?> s : card.settings()) {
      if (!s.name().equals(name)) continue;
      if (s instanceof Setting.Toggle && value instanceof Boolean) ((Setting.Toggle) s).set((Boolean) value);
      else if (s instanceof Setting.Color && value instanceof Integer) ((Setting.Color) s).set((Integer) value);
      else if (s instanceof Setting.Slider && value instanceof Float) ((Setting.Slider) s).set((Float) value);
      else if (s instanceof Setting.Choice && value instanceof String) ((Setting.Choice) s).set((String) value);
      else if (s instanceof Setting.Text && value instanceof String) ((Setting.Text) s).set((String) value);
      else continue;
      changed.add(card.name());
      return;
    }
  }

  // ---- reading ----

  /** {column, row} of a name like TOP_LEFT or MIDDLE_CENTER. */
  private static int[] point(String name) {
    int cut = name == null ? -1 : name.indexOf('_');
    if (cut < 0) return null;
    int row = ROWS.indexOf(name.substring(0, cut)), column = COLUMNS.indexOf(name.substring(cut + 1));
    return row < 0 || column < 0 ? null : new int[] {column, row};
  }

  /** A colour saved under {@code key} as signed bytes; null when it is switched off or missing. */
  private static Integer colour(JsonObject mod, String key) {
    JsonObject o = object(mod.get(key));
    return o == null || Boolean.FALSE.equals(flag(o, "enabled")) ? null : bytes(o);
  }

  private static Integer bytes(JsonObject holder) {
    return argb(object(holder.get("color")), 1);
  }

  private static Integer fractions(JsonObject holder) {
    return argb(object(holder.get("color")), 255);
  }

  private static Integer argb(JsonObject c, int times) {
    if (c == null) return null;
    Float r = number(c, "red"), g = number(c, "green"), b = number(c, "blue"), a = number(c, "alpha");
    if (r == null || g == null || b == null) return null;
    return part(a == null ? 255f / times : a, times) << 24 | part(r, times) << 16 | part(g, times) << 8 | part(b, times);
  }

  private static int part(float value, int times) {
    // signed bytes wrap (-1 is 255); fractions are kept between 0 and 1
    return times == 1 ? (int) value & 0xFF : Math.round(Math.max(0, Math.min(1, value)) * times);
  }

  private static Boolean chroma(JsonObject colour) {
    String mode = text(colour, "mode");
    return mode == null ? null : mode.contains("CHROMA") || mode.contains("RAINBOW");
  }

  /** A saved value, also when it sits in an object of its own as {"value": ...}. */
  private static JsonElement plain(JsonObject o, String key) {
    JsonElement e = o == null ? null : o.get(key);
    if (e != null && e.isJsonObject()) e = e.getAsJsonObject().get("value");
    return e != null && e.isJsonPrimitive() ? e : null;
  }

  private static Boolean flag(JsonObject o, String key) {
    JsonElement e = plain(o, key);
    if (e == null) return null;
    String s = e.getAsString();
    return s.equalsIgnoreCase("true") ? Boolean.TRUE : s.equalsIgnoreCase("false") ? Boolean.FALSE : null;
  }

  private static Float number(JsonObject o, String key) {
    JsonElement e = plain(o, key);
    try {
      if (e == null) return null;
      float f = Float.parseFloat(e.getAsString());
      return Float.isNaN(f) || Float.isInfinite(f) ? null : f;
    } catch (NumberFormatException notNumber) {
      return null;
    }
  }

  private static String text(JsonObject o, String key) {
    JsonElement e = plain(o, key);
    return e == null ? null : e.getAsString();
  }

  private static JsonObject object(JsonElement e) {
    return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
  }

  private static Boolean not(Boolean b) {
    return b == null ? null : !b;
  }

  private static float or(Float value, float otherwise) {
    return value == null ? otherwise : value;
  }

  private static Float first(Float... values) {
    for (Float v : values) if (v != null) return v;
    return null;
  }

  /** "AUTO_TEXT_ACTIONS" and "autoTextActions" as "Auto text actions". */
  private static String readable(String key) {
    String s = key.startsWith("show") && key.length() > 5 && Character.isUpperCase(key.charAt(4)) ? key.substring(4) : key;
    if (s.endsWith("Hud") && s.length() > 3) s = s.substring(0, s.length() - 3);
    if (!s.equals(s.toUpperCase(Locale.ROOT))) s = s.replaceAll("([a-z])([A-Z])", "$1 $2");
    s = s.replace('_', ' ').trim().toLowerCase(Locale.ROOT);
    return s.isEmpty() ? key : Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }

  /** A profile folder name from Lunar's own list: never a path. */
  private static boolean safeFolder(String name) {
    return !name.isEmpty() && !name.contains("/") && !name.contains("\\") && !name.contains("..") && name.length() <= 64;
  }

  private static JsonElement read(File file) throws Exception {
    if (!file.isFile() || file.length() > MAX_BYTES) return null;
    try (Reader r = new InputStreamReader(Files.newInputStream(file.toPath()), StandardCharsets.UTF_8)) {
      return new JsonParser().parse(r);
    }
  }

  private static JsonElement readZipped(File file, String name) throws Exception {
    if (!file.isFile()) return null;
    try (ZipFile zip = new ZipFile(file)) {
      ZipEntry entry = zip.getEntry(name);
      // the size a zip states may be wrong or missing, so the reading itself is bounded too
      if (entry == null || entry.getSize() > MAX_BYTES) return null;
      try (Reader r = new InputStreamReader(new Bounded(zip.getInputStream(entry), MAX_BYTES), StandardCharsets.UTF_8)) {
        return new JsonParser().parse(r);
      }
    }
  }

  private static final class Bounded extends java.io.FilterInputStream {
    private long left;

    Bounded(InputStream in, long most) {
      super(in);
      left = most;
    }

    @Override public int read() throws IOException {
      int b = super.read();
      if (b >= 0) took(1);
      return b;
    }

    @Override public int read(byte[] into, int from, int length) throws IOException {
      int n = super.read(into, from, length);
      if (n > 0) took(n);
      return n;
    }

    private void took(int n) throws IOException {
      if ((left -= n) < 0) throw new IOException("Too large");
    }
  }

  private static File[] children(File dir) {
    File[] files = dir.listFiles();
    return files == null ? new File[0] : files;
  }

  /** Where programs keep their data for this user: %APPDATA%, or the usual folder on a Mac or Linux. */
  private static File dataFolder() {
    String roaming = System.getenv("APPDATA");
    if (roaming != null && !roaming.isEmpty()) return new File(roaming);
    File home = new File(System.getProperty("user.home"));
    File mac = new File(home, "Library/Application Support");
    return mac.isDirectory() ? mac : home;
  }

  private static File minecraftFolder() {
    File data = dataFolder();
    File mac = new File(data, "minecraft");
    return data.getName().equals("Application Support") ? mac : new File(data, ".minecraft");
  }

  private static Map<String, String> table(String... pairs) {
    Map<String, String> out = new HashMap<>();
    for (int i = 0; i < pairs.length; i += 2) out.put(pairs[i], pairs[i + 1]);
    return out;
  }

  private static Set<String> set(String... names) {
    return new HashSet<>(Arrays.asList(names));
  }
}
