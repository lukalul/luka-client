package dev.cbui.feature.tablist;

import dev.cbui.feature.FeatureModule;
import dev.cbui.hud.Setting;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiPlayerInfo;

/**
 * Tab list options: ping as a coloured number, a highlight on the player's own row, an optional tint by ping, and
 * switches for the list's dark background and the light box behind each row.
 *
 * <p>1.7.10 draws the list inside the in-game overlay, one row per entry of the connection's player list in order, so
 * the n-th row box drawn after the background belongs to the n-th entry. The mixin only passes calls through; the
 * choices are made here, on the render thread, with nothing allocated per frame.
 */
public final class TabListModule extends FeatureModule {
  /** The colours vanilla draws the list with: the dark background and each row's light box. */
  public static final int VANILLA_BACKGROUND = 0x80000000, VANILLA_ROW = 0x20FFFFFF;
  private static final int GOOD = 0xFF55FF55, OK = 0xFFFFFF55, BAD = 0xFFFF5555, UNKNOWN = 0xFFAAAAAA;
  /** Default ping thresholds; the sliders below are the one source of the thresholds for the tab list and the Ping box. */
  private static final int DEFAULT_GOOD = 80, DEFAULT_BAD = 200;
  private static volatile TabListModule instance;

  public final Setting.Toggle pingNumber = grouped("Ping", add(new Setting.Toggle(
      "Ping as number", true, "In ms, instead of the signal bars")));
  public final Setting.Slider goodPing = grouped("Ping", add(new Setting.Slider(
      "Good ping", DEFAULT_GOOD, 10, 300, 10, "Ping up to this is green (here and in the Ping box)")));
  public final Setting.Slider badPing = grouped("Ping", add(new Setting.Slider(
      "Bad ping", DEFAULT_BAD, 50, 1000, 10, "Ping above this is red, in between is yellow (also in the Ping box)")));
  public final Setting.Toggle tintRows = grouped("Rows", add(new Setting.Toggle(
      "Tint rows by ping", false, "")));
  public final Setting.Toggle highlightMe = grouped("Rows", add(new Setting.Toggle(
      "Highlight my row", true, "")));
  public final Setting.Color highlightColor = grouped("Rows", add(new Setting.Color(
      "Highlight color", 0x708942DA, "")));
  public final Setting.Toggle background = grouped("Look", add(new Setting.Toggle(
      "List background", true, "")));
  public final Setting.Toggle borders = grouped("Look", add(new Setting.Toggle(
      "Row borders", true, "The light box behind each row that draws the grid")));
  /** Same saved name as the hidden shared "Text shadow" row every card carries, so a saved value still applies. */
  public final Setting.Toggle shadow = grouped("Look", add(new Setting.Toggle(
      "Text shadow", true, "")));

  private static int row = -1;
  private static final String[] PING_TEXT = new String[1000];

  public TabListModule() {
    super("Tab List", false);
    instance = this;
  }

  @Override public String category() { return "VISUALS"; }

  private static TabListModule active() {
    TabListModule m = instance;
    return m != null && m.enabled() ? m : null;
  }

  /** Wide enough for the longest name in every column, as far as the screen allows (the game always uses 300). */
  public static int width(int vanilla) {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      int slots = mc.thePlayer.sendQueue.currentServerMaxPlayers, columns = 1;
      for (int rows = slots; rows > 20; rows = (slots + columns - 1) / columns) columns++;
      int longest = 0;
      net.minecraft.scoreboard.Scoreboard board = mc.theWorld.getScoreboard();
      List<?> list = mc.thePlayer.sendQueue.playerInfoList;
      for (int i = 0; i < list.size() && i < slots; i++) {
        String name = ((GuiPlayerInfo) list.get(i)).name;
        longest = Math.max(longest, mc.fontRendererObj.getStringWidth(
            net.minecraft.scoreboard.ScorePlayerTeam.formatPlayerName(board.getPlayersTeam(name), name)));
      }
      int screen = new net.minecraft.client.gui.ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaledWidth();
      // the ping bars, the gaps and a luka player's mark
      return Math.max(vanilla, Math.min(columns * (longest + 26), screen - 20));
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("tab list width", error);
      return vanilla;
    }
  }

  /** The row the next name belongs to: its right edge and its place in the list. Counted whether the card is on or not. */
  private static int nameRow = -1, nameRight;
  private static boolean nameDue, nameScaled;

  public static void rowBox(int right, int color) {
    if (color == VANILLA_BACKGROUND) nameRow = -1;
    if (color != VANILLA_ROW) return;
    nameRow++;
    nameRight = right;
    nameDue = true;
  }

  /**
   * Before a text of the list is drawn. The first one after a row's box is the player's name: a luka player gets the
   * mark in front, and a name too long for its column is drawn smaller, since the game lets it run under the ping bars.
   * Returns where the text starts.
   */
  public static int beginName(net.minecraft.client.gui.FontRenderer font, String text, int x, int y) {
    if (!nameDue) return x;
    nameDue = false;
    try {
      GuiPlayerInfo info = info(Minecraft.getMinecraft(), nameRow);
      int logo = info == null ? -1 : dev.cbui.social.RankIcon.colorFor(Minecraft.getMinecraft().theWorld.getPlayerEntityByName(info.name));
      if (logo >= 0) {
        dev.cbui.social.RankIcon.blit(x, y, 8, logo, 1f);
        x += 10;
      }
      int room = nameRight - 13 - x, width = font.getStringWidth(text);
      if (width > room && room > 0) {
        float scale = room / (float) width;
        dev.luka.compat.GlStateManager.pushMatrix();
        nameScaled = true;
        dev.luka.compat.GlStateManager.translate(x, y + 4f, 0f);
        dev.luka.compat.GlStateManager.scale(scale, scale, 1f);
        dev.luka.compat.GlStateManager.translate(-x, -y - 4f, 0f);
      }
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("tab list name", error);
    }
    return x;
  }

  public static void endName() {
    if (!nameScaled) return;
    nameScaled = false;
    dev.luka.compat.GlStateManager.popMatrix();
  }

  /** Colour for one of the overlay's boxes; 0 draws nothing. Other boxes keep their colour. */
  public static int box(int color) {
    TabListModule m = active();
    if (m == null) return color;
    if (color == VANILLA_BACKGROUND) {
      row = -1; // the background comes first: the rows follow
      return m.background.get() ? color : 0;
    }
    if (color != VANILLA_ROW) return color;
    row++;
    GuiPlayerInfo info = info(m.mc, row);
    if (info != null) {
      if (m.highlightMe.get() && isMe(m, info)) return m.highlightColor.get();
      if (m.tintRows.get()) return (m.pingColor(info.responseTime) & 0xFFFFFF) | 0x38000000;
    }
    return m.borders.get() ? color : 0;
  }

  /**
   * The ping bars of the current row are about to be drawn at (x, y), 10 wide. With numbers on, the number is drawn
   * there instead and 0 comes back as the bars' width, so they draw nothing.
   */
  public static int ping(int x, int y, int width) {
    TabListModule m = active();
    if (m == null || !m.pingNumber.get()) return width;
    GuiPlayerInfo info = info(m.mc, row);
    if (info == null) return width;
    int ms = info.responseTime;
    String text = ms < 0 ? "?" : pingText(ms);
    net.minecraft.client.gui.FontRenderer font = Minecraft.getMinecraft().fontRendererObj;
    font.drawString(text, x + 10 - font.getStringWidth(text), y, ms < 0 ? UNKNOWN : m.pingColor(ms), m.shadow.get());
    return 0;
  }

  private static GuiPlayerInfo info(Minecraft mc, int index) {
    if (index < 0 || mc.thePlayer == null || mc.thePlayer.sendQueue == null) return null;
    List<?> list = mc.thePlayer.sendQueue.playerInfoList;
    if (list == null || index >= list.size()) return null;
    Object entry = list.get(index);
    return entry instanceof GuiPlayerInfo ? (GuiPlayerInfo) entry : null;
  }

  /** False when the list's text is drawn without its drop shadow. */
  public static boolean shadow() {
    TabListModule m = active();
    return m == null || m.shadow.get();
  }

  private int pingColor(int ms) {
    return color(ms, goodPing.get(), badPing.get());
  }

  /**
   * Green up to Good ping, red above Bad ping, yellow between, grey for unknown (negative). Uses this card's sliders even
   * while the tab list options are off, so the Ping box colours ping the same way as the list.
   */
  public static int pingColorFor(int ms) {
    TabListModule m = instance;
    return m == null ? color(ms, DEFAULT_GOOD, DEFAULT_BAD) : m.pingColor(ms);
  }

  private static int color(int ms, float good, float bad) {
    if (ms < 0) return UNKNOWN;
    if (ms <= good) return GOOD;
    return ms > bad ? BAD : OK;
  }

  /** 1.7.10's list only carries names: the row whose name is the player's own. */
  private static boolean isMe(TabListModule m, GuiPlayerInfo info) {
    return info.name != null && m.mc.thePlayer != null && info.name.equals(m.mc.thePlayer.getCommandSenderName());
  }

  private static String pingText(int ms) {
    if (ms >= PING_TEXT.length) return ms > 9999 ? "9999" : Integer.toString(ms);
    String text = PING_TEXT[ms];
    if (text == null) PING_TEXT[ms] = text = Integer.toString(ms);
    return text;
  }

  // the menu shows the main rows first, the rest folded (2026-12-09)
  {
    foldRows("Good ping", "Bad ping", "Highlight color");
    fold("Look");
  }
}
