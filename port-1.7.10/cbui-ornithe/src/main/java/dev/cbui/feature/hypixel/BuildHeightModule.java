package dev.cbui.feature.hypixel;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

/**
 * "Build Height": how many blocks are left to a Bed Wars map's build limit, a note when you get close and a see-through
 * layer at the limit. Hypixel limits come from the built-in map table (corrected by the server's refusal message); on
 * CompMC every game has the same limit, set below. Shown only while a game is on. With "Set the limit myself" the number
 * below it counts instead, on every server and in singleplayer.
 */
public final class BuildHeightModule extends AbstractHudModule {
  static volatile BuildHeightModule instance;
  private static final Minecraft mc = Minecraft.getMinecraft();

  private final Setting.Toggle showLeft = grouped("Show", add(new Setting.Toggle("Blocks left", true, "Blocks between your feet and the limit")));
  private final Setting.Toggle numberOnly = grouped("Show", add(new Setting.Toggle("Number only", false, "Just the blocks left, e.g. 4")));
  private final Setting.Toggle note = grouped("Show", add(new Setting.Toggle("Warning note", true, "A note when you get close to the limit")));
  private final Setting.Toggle layer = grouped("Show", add(new Setting.Toggle("Limit layer", true, "A see-through layer at the limit while you are close to it")));
  final Setting.Slider range = grouped("Show", add(new Setting.Slider("Warn within (blocks)", 5, 1, 15, 1, "")));
  private final Setting.Toggle own = grouped("Limit", add(new Setting.Toggle("Set the limit myself", false,
      "Use your own height on every server and in singleplayer, instead of the known limits")));
  private final Setting.Slider ownLimit = grouped("Limit", Setting.showWhen(add(new Setting.Slider("My limit (Y)", 100, 1, 256, 1,
      "Highest Y a block can be placed at. Click the number to type it")), own::get));
  private final Setting.Slider compLimit = grouped("Servers", add(new Setting.Slider("CompMC limit (Y)", 100, 60, 256, 1,
      "Highest Y you can place a block at in CompMC games")));
  private final Setting.Color warnColour = grouped("Colors", adv(new Setting.Color("Near limit color", 0xFFFF5555, "")));
  final Setting.Color layerColour = grouped("Colors", adv(new Setting.Color("Layer color", 0x50FF5555, "")));

  private static boolean onComp;
  private static int hostTicks;
  private boolean warned;
  private Object warnedWorld;
  private String line = "";
  private boolean lineWarn;
  private int builtLeft = Integer.MIN_VALUE;
  private boolean builtPlain;
  private int builtFont;

  public BuildHeightModule() {
    super("Build Height", true, Anchor.CENTER_LEFT, 5, 20, 80, 11);
    instance = this;
  }

  /** The card when it is on, else null. */
  static BuildHeightModule active() {
    BuildHeightModule m = instance;
    return m != null && m.enabled() ? m : null;
  }

  /** Lowest Y where a block can no longer be placed in this game, or -1 when no game with a known limit is on. */
  int limit() {
    if (mc.theWorld == null || mc.thePlayer == null) return -1;
    if (own.get()) return canBuild() ? Math.round(ownLimit.get()) + 1 : -1;
    if (onComp) return inGame() ? Math.round(compLimit.get()) + 1 : -1;
    if (HypixelState.onHypixel && HypixelState.bedWars) return HypixelState.heightLimit;
    return -1;
  }

  /** In a game rather than a lobby: lobbies put you in adventure mode, games in survival. */
  private static boolean inGame() {
    try {
      return mc.thePlayer.capabilities.allowEdit && !mc.thePlayer.capabilities.isCreativeMode;
    } catch (Throwable ignored) {
      return false;
    }
  }

  /** With an own limit creative counts too (practice worlds); lobbies and spectators cannot build. */
  private static boolean canBuild() {
    try {
      return mc.thePlayer.capabilities.allowEdit;
    } catch (Throwable ignored) {
      return false;
    }
  }

  /** Blocks left between your feet and the limit, or Integer.MAX_VALUE when not known. */
  int blocksLeft() {
    int lim = limit();
    if (lim <= 0 || mc.thePlayer == null) return Integer.MAX_VALUE;
    return lim - (int) Math.floor(mc.thePlayer.boundingBox.minY + 1e-3);  // posY is the eye height here
  }

  /** Whether the limit layer should be drawn now. */
  boolean layerWanted() {
    return layer.get() && blocksLeft() <= range.get();
  }

  private static void readHost() {
    boolean comp = false;
    ServerData data = mc.getCurrentServerData();
    if (data != null && data.serverIP != null && !mc.isSingleplayer()) {
      String host = data.serverIP.trim().toLowerCase(Locale.ROOT);
      int colon = host.lastIndexOf(':');
      if (colon > 0 && host.indexOf(':') == colon) host = host.substring(0, colon);
      while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
      comp = host.equals("compmc.net") || host.endsWith(".compmc.net");
    }
    onComp = comp;
  }

  @Override public void tick() {
    HypixelState.tick();
    if (mc.theWorld == null) {
      onComp = false;
      hostTicks = 0;
      return;
    }
    if (hostTicks++ % 20 == 0) readHost();
    if (warnedWorld != mc.theWorld) {
      warnedWorld = mc.theWorld;
      warned = false;
    }
    int left = blocksLeft();
    if (note.get() && left != Integer.MAX_VALUE) {
      if (!warned && left <= range.get()) {
        warned = true;
        HypixelNoticesModule.post("Build limit in " + Math.max(0, left) + (left == 1 ? " block" : " blocks"), 0xFFFFAA00);
      } else if (warned && left > range.get() + 2) warned = false;
    }
    int font = textWidth("Build limit") * 31 + lineStep();
    if (left == builtLeft && numberOnly.get() == builtPlain && font == builtFont) return;
    builtFont = font;
    builtLeft = left;
    build(left == Integer.MAX_VALUE ? 4 : left);
  }

  private void build(int l) {
    builtPlain = numberOnly.get();
    if (builtPlain) line = Integer.toString(Math.max(0, l));
    else line = l <= 0 ? "Build limit reached" : "Build limit: " + l + (l == 1 ? " block" : " blocks");
    lineWarn = l <= range.get();
    size(Math.max(textWidth(line), builtPlain ? textWidth("00") : 40), linesHeight(1));
  }

  @Override protected boolean nothingToShow() {
    return !showLeft.get() || builtLeft == Integer.MAX_VALUE || builtLeft == Integer.MIN_VALUE;
  }

  @Override protected void draw(float partialTicks, boolean editor) {
    if (line.isEmpty() || editor && numberOnly.get() != builtPlain) build(builtLeft == Integer.MIN_VALUE || builtLeft == Integer.MAX_VALUE ? 4 : builtLeft);
    text(line, 0, 0, lineWarn ? warnColour.get() : textColor.get());
  }
}
