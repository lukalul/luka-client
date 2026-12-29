package dev.cbui.gui.onyx;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import dev.cbui.Cbui;
import dev.cbui.gui.FontChoiceScreen;
import dev.cbui.gui.LukaMainMenu;
import dev.cbui.gui.ModuleMenu;
import dev.cbui.gui.SendLogsScreen;
import dev.cbui.gui.TwoStep;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiSelectWorld;
import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.network.OldServerPinger;
import dev.luka.compat.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

/**
 * The title screen: a valley turning slowly behind the logo and one block of buttons (in the middle, or at the left), the
 * servers at the top of the list as a row under it, the account and its skin top right. Settings > Appearance > "Title
 * screen" moves the buttons, hides the servers and changes the picture. The picture and every action are
 * {@link LukaMainMenu}'s.
 */
public final class OnyxMainMenu extends LukaMainMenu {
  private enum Act { MULTI, SINGLE, REPLAYS, MODS, SETTINGS, OLD, CURRENT, QUIT, ACCOUNT, SKIN, SERVER0, SERVER1, SERVER2, LOGS }

  private static final int RECENT = 3;
  /** The game version this build is for; the other one of the pair is picked in the launcher. */
  private static final String VERSION = "1.7.10";
  private static final ResourceLocation MARK = new ResourceLocation("cbui", "logo_mark.png");
  private static boolean introPlayed;

  private final List<Object[]> hits = new ArrayList<>();
  private final Map<Act, Float> hover = new EnumMap<>(Act.class);
  private final TwoStep quit = new TwoStep();
  private long opened, lastFrame;
  private boolean intro;
  private boolean replays;

  private final List<ServerData> servers = new ArrayList<>();
  private final ResourceLocation[] icons = new ResourceLocation[RECENT];
  private final String[] iconData = new String[RECENT];
  private OldServerPinger pinger;
  private ExecutorService pings;

  private static volatile ResourceLocation face;
  private static volatile boolean faceAsked;
  private static volatile MinecraftProfileTexture faceTexture;
  /** A skin just worn from the skin screen (its 64 x 64 picture), or NO_SKIN for the default one; taken by the next frame. */
  private static volatile Object faceChange;
  private static final Object NO_SKIN = new Object();

  /** The skin screen changed the account's skin: the face top right follows. Any thread. */
  static void wearing(BufferedImage drawn) {
    faceChange = drawn != null ? drawn : NO_SKIN;
  }

  static String version() {
    return displayVersion();
  }

  static boolean replaysInstalled() {
    return classExists("dev.subframe.ReplayManagerScreen");
  }

  /** Opens a screen another mod provides, by class name (a no-argument or parent-screen constructor). */
  static void open(String name, net.minecraft.client.gui.GuiScreen parent) {
    try {
      Class<?> type = Class.forName(name);
      for (java.lang.reflect.Constructor<?> c : type.getDeclaredConstructors()) {
        Class<?>[] p = c.getParameterTypes();
        c.setAccessible(true);
        if (p.length == 0) { net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen((net.minecraft.client.gui.GuiScreen) c.newInstance()); return; }
        if (p.length == 1 && net.minecraft.client.gui.GuiScreen.class.isAssignableFrom(p[0])) {
          net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen((net.minecraft.client.gui.GuiScreen) c.newInstance(parent));
          return;
        }
      }
    } catch (Throwable error) { Cbui.reportOnce("optional screen " + name, error); }
  }

  @Override public void initGui() {
    super.initGui();
    opened = System.currentTimeMillis();
    lastFrame = 0;
    intro = !introPlayed;
    replays = classExists("dev.subframe.ReplayManagerScreen");
    if (pinger == null && recentServers()) loadServers(); // a resized window comes here again: the pings still run
    askFace();
  }

  @Override public void onGuiClosed() {
    super.onGuiClosed();
    try { if (pinger != null) pinger.clearPendingNetworks(); } catch (Throwable ignored) { }
    if (pings != null) pings.shutdownNow();
    pings = null;
    pinger = null;
  }

  @Override public void updateScreen() {
    super.updateScreen();
    dev.cbui.gui.JoinAtStart.tick(this);
    try { if (pinger != null) pinger.pingPendingNetworks(); } catch (Throwable ignored) { }
  }

  /** The top of the server list, pinged once while the screen is open. */
  private void loadServers() {
    servers.clear();
    try {
      ServerList list = new ServerList(mc);
      list.loadServerList();
      for (int i = 0; i < Math.min(RECENT, list.countServers()); i++) servers.add(list.getServerData(i));
    } catch (Throwable error) { Cbui.reportOnce("onyx recent servers", error); }
    if (servers.isEmpty()) return;
    pinger = new OldServerPinger();
    pings = Executors.newFixedThreadPool(RECENT, r -> { Thread t = new Thread(r, "luka title ping"); t.setDaemon(true); return t; });
    for (ServerData data : servers) {
      data.pingToServer = -2;
      final OldServerPinger p = pinger;
      pings.submit(() -> {
        try { p.ping(data); } catch (Throwable error) { data.pingToServer = -1; }
      });
    }
  }

  /** The account's skin, asked once a run (its face is drawn top right): the profile is filled on a side thread, the
   *  texture made on the game thread when the frame needs it. */
  private void askFace() {
    if (faceAsked) return;
    faceAsked = true;
    final com.mojang.authlib.minecraft.MinecraftSessionService service = mc.getSessionService();
    final GameProfile profile = mc.getSession().getProfile();
    Thread t = new Thread(() -> {
      try {
        GameProfile filled = service.fillProfileProperties(profile, false);
        faceTexture = service.getTextures(filled, false).get(MinecraftProfileTexture.Type.SKIN);
      } catch (Throwable ignored) {
        // offline or no skin: the initial is drawn
      }
    }, "luka account face");
    t.setDaemon(true);
    t.start();
  }

  private static ResourceLocation face() {
    Object change = faceChange;
    if (change != null) {
      faceChange = null;
      faceTexture = null;
      face = null;
      if (change instanceof BufferedImage) {
        try { face = net.minecraft.client.Minecraft.getMinecraft().getTextureManager().getDynamicTextureLocation("luka-account-face", new DynamicTexture((BufferedImage) change)); }
        catch (Throwable error) { Cbui.reportOnce("onyx account face", error); }
      }
      return face;
    }
    MinecraftProfileTexture t = faceTexture;
    if (face == null && t != null) {
      faceTexture = null;
      try { face = net.minecraft.client.Minecraft.getMinecraft().getSkinManager().loadSkin(t, MinecraftProfileTexture.Type.SKIN); }
      catch (Throwable error) { Cbui.reportOnce("onyx account face", error); }
    }
    return face;
  }

  private ResourceLocation icon(int i, ServerData data) {
    String b64 = data.getBase64EncodedIconData();
    if (b64 == null) return null;
    if (!b64.equals(iconData[i])) {
      iconData[i] = b64;
      icons[i] = null;
      try {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(b64.replace("\n", ""))));
        if (image != null && image.getWidth() == 64 && image.getHeight() == 64)
          icons[i] = mc.getTextureManager().getDynamicTextureLocation("onyx-server-" + i, new DynamicTexture(image));
      } catch (Throwable ignored) { }
    }
    return icons[i];
  }

  private float fade(Act a) {
    Float v = hover.get(a);
    return v == null ? 0 : v;
  }

  private static boolean missing(Act a) {
    return (a == Act.OLD && !"1.7.10".equals(VERSION)) || (a == Act.CURRENT && !"1.8.9".equals(VERSION))
        || (a == Act.REPLAYS && !classExists("dev.subframe.ReplayManagerScreen"));
  }

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    if (dev.cbui.config.GlobalOptions.uiFont < 0) { mc.displayGuiScreen(new FontChoiceScreen(this)); return; }
    if (dev.cbui.config.OptimalPreset.setupDue()) { mc.displayGuiScreen(dev.cbui.gui.FirstImportScreen.next(this)); return; }
    if (dev.cbui.gui.FeedbackScreen.show(this)) return;
    try {
      GlStateManager.disableAlpha();
      drawBackground(partialTicks);
      GlStateManager.enableAlpha();
      draw(Onyx.units(mouseX), Onyx.units(mouseY));
    } catch (Throwable error) { Onyx.recover(); fallback("drawing", error); }
  }

  private static boolean left() {
    return "left".equalsIgnoreCase(OnyxOptions.text("titleButtons", "centre"));
  }

  private static boolean recentServers() {
    return OnyxOptions.flag("titleServers", true);
  }

  /** "18576/200000" as "18.6k", "49/500" as "49". */
  static String online(String population) {
    String s = population == null ? "" : population.replaceAll("\u00a7.", "").trim();
    int slash = s.indexOf('/');
    if (slash > 0) s = s.substring(0, slash).trim();
    try {
      int n = Integer.parseInt(s);
      return n < 1000 ? String.valueOf(n) : n < 100000 ? String.format(java.util.Locale.ROOT, "%.1fk", n / 1000f) : n / 1000 + "k";
    } catch (NumberFormatException notANumber) {
      return "";
    }
  }

  /** Words on the bare picture: a shadow under them keeps them readable on the bright sky. */
  private static void bare(String s, float x, float y, float size, boolean bold, int argb) {
    Onyx.text(s, x + 1, y + 1.2f, size, bold, 0xB0000000);
    Onyx.text(s, x, y, size, bold, argb);
  }

  private static final float ROW_W = 352, ROW_H = 40, GAP = 6, CELL_H = 42;

  private void draw(float px, float py) {
    long now = System.currentTimeMillis();
    float since = now - opened;
    float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f) / 0.12f;
    lastFrame = now;

    Onyx.begin();
    Onyx.Theme th = Onyx.theme();
    float sw = Onyx.width(), sh = Onyx.height(), r = Math.min(th.rs, 4);
    boolean left = left(), strip = recentServers() && !servers.isEmpty();
    Onyx.rect(0, 0, sw, sh, 0x38000000);
    if (left) Onyx.gradientAcross(0, 0, sw * 0.5f, sh, 0x90000000, 0);

    // Logo, buttons and servers are one block in the middle of the height.
    float ls = 54, mark = 56, logoH = mark + 30, rows = 4 * ROW_H + 3 * GAP;
    float blockH = logoH + rows + (strip ? GAP + CELL_H : 0);
    float top = Math.round((sh - blockH) / 2 - 22), cx = left ? 72 : Math.round((sw - ROW_W) / 2);
    float word = Onyx.width("luka", ls, true), lx = left ? cx : (sw - mark - 14 - word) / 2;
    Onyx.image(MARK, lx, top, mark, mark, 0, 0, 1, 1);
    bare("luka", lx + mark + 14, top + (mark - ls * 1.15f) / 2 - ls * 0.09f, ls, true, 0xFFFFFFFF);

    hits.clear();
    float y = top + logoH, half = (ROW_W - GAP) / 2;
    hits.add(new Object[] { new float[] { cx, y, ROW_W, ROW_H }, Act.SINGLE });
    hits.add(new Object[] { new float[] { cx, y + ROW_H + GAP, ROW_W, ROW_H }, Act.MULTI });
    float y3 = y + 2 * (ROW_H + GAP), y4 = y3 + ROW_H + GAP;
    boolean noReplays = missing(Act.REPLAYS);
    hits.add(new Object[] { new float[] { cx, y3, noReplays ? ROW_W : half, ROW_H }, Act.MODS });
    if (!noReplays) hits.add(new Object[] { new float[] { cx + half + GAP, y3, half, ROW_H }, Act.REPLAYS });
    hits.add(new Object[] { new float[] { cx, y4, half, ROW_H }, Act.SETTINGS });
    hits.add(new Object[] { new float[] { cx + half + GAP, y4, half, ROW_H }, Act.QUIT });

    Act[] serverActs = { Act.SERVER0, Act.SERVER1, Act.SERVER2 };
    if (strip) {
      int n = servers.size();
      float w = (ROW_W - (n - 1) * GAP) / n;
      for (int i = 0; i < n; i++) hits.add(new Object[] { new float[] { cx + i * (w + GAP), y4 + ROW_H + GAP, w, CELL_H }, serverActs[i] });
    }

    // The account, top right: the face and the name, and the skin beside it.
    // Minecraft's font grows in whole pixels: at the size of the buttons' text the corners step up together with them
    float corner = Onyx.minecraftFont() ? 15 : 14, small = Onyx.minecraftFont() ? 15 : 12;
    String name = mc.getSession().getUsername();
    float aw = 6 + 26 + 9 + Onyx.width(name, corner, true) + 13, skinW = Onyx.width("Skin", corner, true) + 26;
    hits.add(new Object[] { new float[] { sw - 24 - aw, 24, aw, 38 }, Act.ACCOUNT });
    hits.add(new Object[] { new float[] { sw - 24 - aw - GAP - skinW, 24, skinW, 38 }, Act.SKIN });

    String version = "luka " + displayVersion() + " for " + VERSION;
    float vw = Onyx.width(version, small, false), foot = sh - 32;
    hits.add(new Object[] { new float[] { 24 + vw + 14, foot - 3, Onyx.width("Send logs", small, false) + 8, 20 }, Act.LOGS });

    for (Object[] hit : hits) {
      float[] b = (float[]) hit[0];
      Act act = (Act) hit[1];
      float v = fade(act);
      hover.put(act, Onyx.inside(px, py, b[0], b[1], b[2], b[3]) ? Math.min(1, v + dt) : Math.max(0, v - dt));
    }
    boolean armed = quit.armed("quit");
    int plate = Onyx.alpha(th.panel, 0xCC), lit = Onyx.alpha(Onyx.mix(0xFF000000 | th.panel, 0xFF000000 | th.text, 0.2f), 0xEC);
    int tip = -1;
    for (Object[] hit : hits) {
      float[] b = (float[]) hit[0];
      Act act = (Act) hit[1];
      float t = fade(act), x = b[0], yy = b[1], w = b[2], h = b[3];
      if (act == Act.LOGS) {
        bare("Send logs", x + 4, foot, small, false, Onyx.mix(0xFFC9CDD6, 0xFFFFFFFF, t));
        continue;
      }
      Onyx.round(x, yy, w, h, r, act == Act.QUIT && armed ? 0xE6A12B3C : Onyx.mix(plate, lit, t));
      switch (act) {
        case ACCOUNT: {
          ResourceLocation skin = face();
          if (skin != null) {
            Onyx.image(skin, x + 6, yy + 6, 26, 26, 8 / 64f, 8 / 64f, 16 / 64f, 16 / 64f);
            Onyx.image(skin, x + 5, yy + 5, 28, 28, 40 / 64f, 8 / 64f, 48 / 64f, 16 / 64f);
          } else if (!name.isEmpty()) {
            Onyx.rect(x + 6, yy + 6, 26, 26, th.off);
            Onyx.centred(name.substring(0, 1).toUpperCase(), x + 19, yy + 11, 14, true, th.text);
          }
          Onyx.text(name, x + 41, yy + 11, corner, true, th.text);
          break;
        }
        case SERVER0: case SERVER1: case SERVER2: {
          int i = act.ordinal() - Act.SERVER0.ordinal();
          ServerData data = servers.get(i);
          ResourceLocation icon = icon(i, data);
          float is = 24, ns = 10.5f;
          if (icon != null) Onyx.image(icon, x + 7, yy + 9, is, is, 0, 0, 1, 1);
          else {
            Onyx.rect(x + 7, yy + 9, is, is, th.off);
            String first = data.serverName == null || data.serverName.isEmpty() ? "?" : data.serverName.substring(0, 1).toUpperCase();
            Onyx.centred(first, x + 7 + is / 2, yy + 12, 15, true, th.text);
          }
          float tx = x + 7 + is + 6, room = w - (tx - x) - 5;
          String count = data.pingToServer == -2 ? "" : data.pingToServer < 0 ? "offline" : online(data.populationInfo);
          boolean two = !count.isEmpty();
          Onyx.text(Onyx.fit(data.serverName, ns, true, room), tx, yy + (two ? 7 : 13), ns, true, th.text);
          if (two) Onyx.text(count, tx, yy + 22, 12, false, th.muted);
          if (Onyx.inside(px, py, x, yy, w, h)) tip = i;
          break;
        }
        default: {
          String label = act == Act.MULTI ? "Multiplayer" : act == Act.SINGLE ? "Singleplayer" : act == Act.REPLAYS ? "Replays"
              : act == Act.MODS ? "Mods" : act == Act.SETTINGS ? "Settings" : act == Act.SKIN ? "Skin" : armed ? "Click again" : "Quit";
          Onyx.label(label, x, yy, w, h, act == Act.SKIN ? corner : 15, true, act == Act.QUIT && armed ? 0xFFFFFFFF : th.text);
          break;
        }
      }
    }

    if (tip >= 0) {
      ServerData data = servers.get(tip);
      String s = "Join " + data.serverName + (data.pingToServer >= 0 ? ", " + data.pingToServer + " ms" : "");
      float[] b = null;
      for (Object[] hit : hits) if (hit[1] == serverActs[tip]) b = (float[]) hit[0];
      if (b != null) bare(s, left ? cx : (sw - Onyx.width(s, 12, false)) / 2, b[1] + b[3] + 9, 12, false, 0xFFFFFFFF);
    }

    bare(version, 24, foot, small, false, 0xFFC9CDD6);
    String legal = "Not affiliated with Mojang or Microsoft";
    bare(legal, sw - 24 - Onyx.width(legal, small, false), foot, small, false, 0xFFC9CDD6);

    if (intro && since < 400) Onyx.rect(0, 0, sw, sh, ((int) (255 * (1 - since / 400f))) << 24);
    if (intro && since > 1200) introPlayed = true;
    Onyx.end();
  }

  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    if (button != 0) return;
    try {
      float px = Onyx.units(mouseX), py = Onyx.units(mouseY);
      for (Object[] hit : new ArrayList<>(hits)) {
        float[] r = (float[]) hit[0];
        Act act = (Act) hit[1];
        if (!Onyx.inside(px, py, r[0], r[1], r[2], r[3]) || missing(act) || act == Act.CURRENT || act == Act.OLD) continue;
        mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.createPositionedSoundRecord(new ResourceLocation("gui.button.press"), 1.0f));
        switch (act) {
          case MULTI: mc.displayGuiScreen(new GuiMultiplayer(this)); break;
          case SINGLE: mc.displayGuiScreen(new GuiSelectWorld(this)); break;
          case REPLAYS: openScreen("dev.subframe.ReplayManagerScreen"); break;
          case MODS: mc.displayGuiScreen(Onyx.on() ? new OnyxModMenu(this) : new ModuleMenu(this)); break;
          case SETTINGS: mc.displayGuiScreen(new GuiOptions(this, mc.gameSettings)); break;
          case QUIT: if (quit.click("quit")) mc.shutdown(); break;
          case ACCOUNT: openAccounts(); break;
          case SKIN: mc.displayGuiScreen(new OnyxSkins(this)); break;
          case LOGS: mc.displayGuiScreen(new SendLogsScreen(this)); break;
          case SERVER0: case SERVER1: case SERVER2: {
            int i = act.ordinal() - Act.SERVER0.ordinal();
            if (i < servers.size()) mc.displayGuiScreen(new GuiConnecting(this, mc, servers.get(i)));
            break;
          }
          default: break;
        }
        return;
      }
    } catch (Throwable error) { fallback("mouse input", error); }
  }
}
