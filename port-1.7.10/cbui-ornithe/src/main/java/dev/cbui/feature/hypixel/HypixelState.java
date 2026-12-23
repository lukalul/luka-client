package dev.cbui.feature.hypixel;

import com.google.gson.JsonObject;
import dev.cbui.config.JsonFiles;
import java.io.File;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.MovingObjectPosition;

/**
 * What the Hypixel mods know about the current game, read from the server's own chat, sidebar and hologram names: whether
 * this is Hypixel, whether a Bed Wars game is on, this game's and this session's counts, resources and generator timers.
 * Updated at most once per client tick by whichever Hypixel module ticks first, plus once per chat message.
 */
public final class HypixelState {
  private static final Minecraft mc = Minecraft.getMinecraft();
  private HypixelState() {}

  private static Object world, player;
  private static int lastTick = -1, ticks;
  static boolean onHypixel, bedWars;
  static String map = "";
  static String teamColour = "";
  /** Lowest Y where a block can no longer be placed in this game (-1: not known yet). */
  static int heightLimit = -1;

  // this game
  static int gameKills, gameFinals, gameBeds;
  static boolean gameCounted, gameWon;

  // this session (since the client started)
  static int games, wins, kills, finals, beds, deaths, finalDeaths, quests;
  static long coins, xp, tokens;
  static long sessionStart;

  // Bed Wars resources and generator timers
  static int iron, gold, diamond, emerald;
  static int diamondSecs = -1, emeraldSecs = -1;
  static String diamondTier = "", emeraldTier = "";

  /** Bumped whenever a counter shown on a HUD changes, so the HUDs rebuild their text only then. */
  static int version;

  /** Called from module ticks; does the work once per client tick. */
  public static void tick() {
    if (mc.theWorld == null || mc.thePlayer == null) {
      onHypixel = false;
      bedWars = false;
      world = null;
      return;
    }
    if (player == mc.thePlayer && lastTick == mc.thePlayer.ticksExisted) return;
    player = mc.thePlayer;
    lastTick = mc.thePlayer.ticksExisted;
    if (world != mc.theWorld) newWorld();
    ticks++;
    if (ticks % 20 == 1) readServer();
    if (!onHypixel) return;
    if (ticks % 20 == 2) readSidebar();
    if (bedWars && ticks % 5 == 3) countResources();
    if (bedWars && ticks % 10 == 4) scanGenerators();
  }

  private static void newWorld() {
    world = mc.theWorld;
    ticks = 0;
    bedWars = false;
    map = "";
    teamColour = "";
    heightLimit = -1;
    gameKills = gameFinals = gameBeds = 0;
    gameCounted = gameWon = false;
    iron = gold = diamond = emerald = 0;
    diamondSecs = emeraldSecs = -1;
    diamondTier = emeraldTier = "";
    version++;
    HypixelModule card = HypixelModule.instance;
    if (card != null) card.newWorld();
  }

  public static boolean onHypixel() {
    return onHypixel;
  }

  private static void readServer() {
    boolean hp = false;
    ServerData data = mc.getCurrentServerData();
    if (data != null && data.serverIP != null) {
      String host = data.serverIP.trim().toLowerCase(Locale.ROOT);
      int colon = host.lastIndexOf(':');
      if (colon > 0 && host.indexOf(':') == colon) host = host.substring(0, colon);
      while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
      hp = host.equals("hypixel.net") || host.endsWith(".hypixel.net");
    }
    if (!hp && !mc.isSingleplayer()) {
      try {
        String brand = mc.thePlayer.getClientBrand();
        hp = brand != null && brand.toLowerCase(Locale.ROOT).contains("hypixel");
      } catch (Throwable ignored) { }
    }
    if (hp && sessionStart == 0L) sessionStart = System.currentTimeMillis();
    if (hp != onHypixel) version++;
    onHypixel = hp;
  }

  private static void readSidebar() {
    Scoreboard board = mc.theWorld.getScoreboard();
    ScoreObjective side = board == null ? null : board.getObjectiveInDisplaySlot(1);
    boolean bw = side != null && HypixelText.strip(side.getDisplayName()).toUpperCase(Locale.ROOT).contains("BED WARS");
    if (bw != bedWars) version++;
    bedWars = bw;
    String colour = "";
    ScorePlayerTeam team = board == null ? null : board.getPlayersTeam(mc.thePlayer.getCommandSenderName());
    if (team != null) {
      String prefix = team.getColorPrefix();
      int at = prefix == null ? -1 : prefix.lastIndexOf('§');
      if (at >= 0 && at + 1 < prefix.length()) colour = prefix.substring(at, at + 2);
    }
    if (!colour.equals(teamColour)) { teamColour = colour; version++; }
    if (!bw || !map.isEmpty()) return;
    Collection<?> scores = board.getSortedScores(side);
    for (Object o : scores) {
      Score s = (Score) o;
      String name = s.getPlayerName();
      if (name == null || name.startsWith("#")) continue;
      String row = HypixelText.strip(ScorePlayerTeam.formatPlayerName(board.getPlayersTeam(name), name)).trim();
      if (row.startsWith("Map: ")) {
        map = row.substring(5).trim();
        if (heightLimit < 0) {
          int known = savedLimit(map);
          if (known <= 0) known = builtInLimit(map);
          if (known > 0) { heightLimit = known; version++; }
        }
        break;
      }
    }
  }

  private static void countResources() {
    int i = 0, g = 0, d = 0, e = 0;
    ItemStack[] inv = mc.thePlayer.inventory.mainInventory;
    for (int k = 0; k < inv.length; k++) {
      ItemStack stack = inv[k];
      if (stack == null) continue;
      Item item = stack.getItem();
      if (item == Items.iron_ingot) i += stack.stackSize;
      else if (item == Items.gold_ingot) g += stack.stackSize;
      else if (item == Items.diamond) d += stack.stackSize;
      else if (item == Items.emerald) e += stack.stackSize;
    }
    if (i != iron || g != gold || d != diamond || e != emerald) {
      iron = i; gold = g; diamond = d; emerald = e;
      version++;
    }
  }

  /**
   * Generator holograms: a stack of named armour stands over each diamond and emerald generator ("Diamond", "Tier II",
   * "Spawns in 25 seconds"). The nearest loaded generator of each kind is shown.
   */
  private static void scanGenerators() {
    @SuppressWarnings("unchecked") List<Entity> list = mc.theWorld.loadedEntityList;
    int dSecs = -1, eSecs = -1;
    double dBest = Double.MAX_VALUE, eBest = Double.MAX_VALUE;
    String dTier = "", eTier = "";
    double px = mc.thePlayer.posX, pz = mc.thePlayer.posZ;
    for (int i = 0, n = list.size(); i < n; i++) {
      Entity timer = list.get(i);
      if (!(timer instanceof EntityLiving) || !((EntityLiving) timer).hasCustomNameTag()) continue;
      String name = HypixelText.strip(((EntityLiving) timer).getCustomNameTag());
      int at = name.indexOf("Spawns in ");
      if (at < 0) continue;
      int secs = digits(name, at + 10);
      if (secs < 0) continue;
      int kind = 0;
      String tier = "";
      for (int j = 0; j < n; j++) {
        Entity other = list.get(j);
        if (other == timer || !(other instanceof EntityLiving) || !((EntityLiving) other).hasCustomNameTag()) continue;
        if (Math.abs(other.posX - timer.posX) > 0.6 || Math.abs(other.posZ - timer.posZ) > 0.6 || Math.abs(other.posY - timer.posY) > 3) continue;
        String label = HypixelText.strip(((EntityLiving) other).getCustomNameTag()).trim();
        if (label.equals("Diamond")) kind = 1;
        else if (label.equals("Emerald")) kind = 2;
        else if (label.startsWith("Tier ")) tier = label.substring(5).trim();
      }
      double dist = (timer.posX - px) * (timer.posX - px) + (timer.posZ - pz) * (timer.posZ - pz);
      if (kind == 1 && dist < dBest) { dBest = dist; dSecs = secs; dTier = tier; }
      else if (kind == 2 && dist < eBest) { eBest = dist; eSecs = secs; eTier = tier; }
    }
    if (dSecs != diamondSecs || eSecs != emeraldSecs || !dTier.equals(diamondTier) || !eTier.equals(emeraldTier)) {
      diamondSecs = dSecs; emeraldSecs = eSecs; diamondTier = dTier; emeraldTier = eTier;
      version++;
    }
  }

  private static int digits(String s, int from) {
    int v = 0, n = 0;
    for (int i = from; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c < '0' || c > '9') break;
      v = v * 10 + (c - '0');
      if (++n > 5) return -1;
    }
    return n == 0 ? -1 : v;
  }

  // ---- chat ----

  /** One stripped, trimmed chat line from the server. */
  static void onLine(String line) {
    String me = mc.thePlayer == null ? "" : mc.thePlayer.getCommandSenderName();
    if (HypixelText.gameStart(line) || HypixelText.bedWarsStart(line)) {
      if (!gameCounted) { gameCounted = true; games++; version++; }
      return;
    }
    if (line.equals("Build height limit reached!")) {
      learnLimit();
      return;
    }
    long plus = HypixelText.plusNumber(line);
    if (plus > 0) {
      if (line.contains(" coins!") || line.contains(" Coins!")) coins += plus;
      else if (line.contains(" tokens!") || line.contains(" Tokens!")) tokens += plus;
      else if (line.contains(" Experience") && !line.contains("GEXP")) xp += plus;
      if (line.endsWith("(Win)") && !gameWon) { gameWon = true; wins++; }
      version++;
      return;
    }
    if (HypixelText.questDone(line)) { quests++; version++; return; }
    String bed = HypixelText.bedTeam(line);
    if (bed != null) {
      if (HypixelText.word(line, me, line.indexOf('>')) >= 0 && !bed.startsWith("Your")) { gameBeds++; beds++; version++; }
      return;
    }
    if (!bedWars || me.isEmpty() || line.indexOf(':') >= 0) return;
    boolean fin = line.endsWith("FINAL KILL!");
    if (!fin && !line.endsWith(".")) return;
    if (line.startsWith(me + " ")) {
      deaths++;
      if (fin) finalDeaths++;
      version++;
    } else if (HypixelText.word(line, me, 1) > 0) {
      if (fin) { gameFinals++; finals++; }
      else { gameKills++; kills++; }
      version++;
    }
  }

  static void resetSession() {
    games = wins = kills = finals = beds = deaths = finalDeaths = quests = 0;
    coins = xp = tokens = 0;
    sessionStart = onHypixel ? System.currentTimeMillis() : 0L;
    version++;
  }

  // ---- height limit ----

  /** The server refused a block for height: the block being placed sat at the limit. */
  private static void learnLimit() {
    int y = -1;
    MovingObjectPosition hit = mc.objectMouseOver;
    if (hit != null && hit.typeOfHit == net.minecraft.util.MovingObjectPosition$MovingObjectType.BLOCK) {
      y = hit.blockY + (hit.sideHit == 1 ? 1 : hit.sideHit == 0 ? -1 : 0);
    }
    if (y <= 0 && mc.thePlayer != null) y = (int) Math.floor(mc.thePlayer.boundingBox.minY + 1e-3) + 2;
    if (y <= 0) return;
    if (heightLimit < 0 || y < heightLimit) {
      heightLimit = y;
      version++;
      if (!map.isEmpty()) saveLimit(map, y);
    }
  }

  private static File heightsFile() {
    return new File(mc.mcDataDir, "config/cbui/hypixel-heights.json");
  }

  private static JsonObject heights;

  private static int savedLimit(String mapName) {
    try {
      if (heights == null) {
        File f = heightsFile();
        heights = f.isFile() ? JsonFiles.read(f) : new JsonObject();
      }
      String key = mapName.toLowerCase(Locale.ROOT).trim();
      return heights.has(key) ? heights.get(key).getAsInt() : -1;
    } catch (Throwable error) {
      heights = new JsonObject();
      return -1;
    }
  }

  private static JsonObject builtIn;

  /**
   * The first refused height from the bundled map table (assets/cbui/hypixel/bedwars_maps.json, "max" is the highest block
   * you can place), or -1 for a map it does not know. A refusal message seen in game still lowers it and is kept per map.
   */
  private static int builtInLimit(String mapName) {
    try {
      if (builtIn == null) {
        try (java.io.InputStream in = HypixelState.class.getResourceAsStream("/assets/cbui/hypixel/bedwars_maps.json")) {
          builtIn = in == null ? new JsonObject()
              : new com.google.gson.JsonParser().parse(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        }
      }
      String key = mapName.toLowerCase(Locale.ROOT).trim();
      if (!builtIn.has(key)) return -1;
      com.google.gson.JsonElement max = builtIn.getAsJsonObject(key).get("max");
      return max == null || max.isJsonNull() ? -1 : max.getAsInt() + 1;
    } catch (Throwable error) {
      builtIn = new JsonObject();
      return -1;
    }
  }

  private static void saveLimit(String mapName, int y) {
    try {
      savedLimit(mapName);
      heights.addProperty(mapName.toLowerCase(Locale.ROOT), y);
      File f = heightsFile();
      if (!f.getParentFile().isDirectory()) f.getParentFile().mkdirs();
      JsonFiles.writeAtomic(f, heights);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("hypixel height save", error);
    }
  }

  /** Blocks left between your feet and the limit, or Integer.MAX_VALUE when not known. */
  static int blocksToLimit() {
    if (heightLimit < 0 || mc.thePlayer == null) return Integer.MAX_VALUE;
    return heightLimit - (int) Math.floor(mc.thePlayer.boundingBox.minY + 1e-3);  // posY is the eye height here
  }
}
