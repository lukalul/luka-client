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
 * servers at the top of the list as a row under it, the account and its skin top right. Settings > Menus > "Title
 * screen" moves the buttons, hides the servers and changes the picture. The picture and every action are
 * {@link LukaMainMenu}'s.
 */
public final class OnyxMainMenu extends LukaMainMenu {
  private enum Act { MULTI, SINGLE, REPLAYS, MODS, SETTINGS, OLD, CURRENT, QUIT, ACCOUNT, SKIN, SERVER0, SERVER1, SERVER2, LOGS }

  private static final int RECENT = 3;
  /** The game version this build is for; the other one of the pair is picked in the launcher. */
  private static final String VERSION = "1.7.10";
  private static boolean introPlayed;

  private final List<Object[]> hits = new ArrayList<>();
  private final Map<Act, Float> hover = new EnumMap<>(Act.class);
  private final TwoStep quit = new TwoStep();
  private long opened, lastFrame;
  private boolean intro;
  private boolean replays;
  private float lastPx = Float.NaN, lastPy = Float.NaN;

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
    return ((a == Act.OLD || a == Act.CURRENT) && !dev.cbui.gui.ServerVersion.there())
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
      draw(Onyx.units(mouseX, Onyx.SCREEN), Onyx.units(mouseY, Onyx.SCREEN));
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

  private static final float ROW_W = 400, ROW_H = 40, GAP = 8, CELL_H = 48;
  private static final Act[] SERVER_ACTS = {Act.SERVER0, Act.SERVER1, Act.SERVER2};

  private void add(float x, float y, float w, float h, Act act) {
    hits.add(new Object[] {new float[] {x, y, w, h}, act});
  }

  private void draw(float px, float py) {
    lastPx = px;
    lastPy = py;
    long now = System.currentTimeMillis();
    float since = now - opened;
    float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f) / 0.12f;
    lastFrame = now;

    Onyx.begin(Onyx.SCREEN);
    Onyx.Theme th = Onyx.theme();
    float sw = Onyx.width(), sh = Onyx.height(), r = th.rs;
    boolean left = left(), strip = recentServers() && !servers.isEmpty();
    Onyx.rect(0, 0, sw, sh, darkScene() ? 0x20000000 : 0x4C06070A);
    if (left) Onyx.gradientAcross(0, 0, sw * 0.5f, sh, 0x90000000, 0);

    // Logo, buttons and servers are one block in the middle of the height.
    float ls = 54, mark = 56, logoH = mark + 30, rows = 4 * ROW_H + 3 * GAP;
    float blockH = logoH + rows + (strip ? GAP + CELL_H : 0);
    float top = Math.round((sh - blockH) / 2 - 22), cx = left ? 72 : Math.round((sw - ROW_W) / 2);
    float word = Onyx.width("luka", ls, true), lx = left ? cx : (sw - mark - 14 - word) / 2;
    Onyx.mark(lx, top, mark);
    bare("luka", lx + mark + 14, top + (mark - ls * 1.15f) / 2 - ls * 0.09f, ls, true, 0xFFFFFFFF);

    hits.clear();
    float y = top + logoH, half = (ROW_W - GAP) / 2, y3 = y + 2 * (ROW_H + GAP), y4 = y3 + ROW_H + GAP;
    boolean noReplays = missing(Act.REPLAYS);
    add(cx, y, ROW_W, ROW_H, Act.SINGLE);
    add(cx, y + ROW_H + GAP, ROW_W, ROW_H, Act.MULTI);
    add(cx, y3, noReplays ? ROW_W : half, ROW_H, Act.MODS);
    if (!noReplays) add(cx + half + GAP, y3, half, ROW_H, Act.REPLAYS);
    add(cx, y4, half, ROW_H, Act.SETTINGS);
    add(cx + half + GAP, y4, half, ROW_H, Act.QUIT);
    if (strip) {
      int n = servers.size();
      float w = (ROW_W - (n - 1) * GAP) / n;
      for (int i = 0; i < n; i++) add(cx + i * (w + GAP), y4 + ROW_H + GAP, w, CELL_H, SERVER_ACTS[i]);
    }

    // The account, top right: the face and the name, and the skin beside it.
    // Minecraft's font grows in whole pixels: at the size of the buttons' text the corners step up together with them
    float corner = Onyx.minecraftFont() ? 15 : 14, small = Onyx.minecraftFont() ? 15 : 12;
    String name = mc.getSession().getUsername();
    float aw = 6 + 26 + 9 + Onyx.width(name, corner, true) + 32, skinW = Onyx.width("Skin", corner, true) + 26 + 26;
    add(sw - 24 - aw, 24, aw, 38, Act.ACCOUNT);
    add(sw - 24 - aw - GAP - skinW, 24, skinW, 38, Act.SKIN);

    // Top left: the version the next server join speaks, when the mod for it is there
    float half17 = 52;
    boolean versions = !missing(Act.OLD), old = versions && dev.cbui.gui.ServerVersion.old(), versionHint = false;
    if (versions) {
      Onyx.plate(th, 24, 24, 2 * half17, 38, r, false, 0);
      add(24, 24, half17, 38, Act.OLD);
      add(24 + half17, 24, half17, 38, Act.CURRENT);
    }

    String version = "luka " + displayVersion() + " for " + VERSION;
    float vw = Onyx.width(version, small, false), foot = sh - 32;
    add(24 + vw + 14, foot - 3, Onyx.width("Send logs", small, false) + 8, 20, Act.LOGS);

    for (Object[] hit : hits) {
      float[] b = (float[]) hit[0];
      Act act = (Act) hit[1];
      float v = fade(act);
      hover.put(act, Onyx.inside(px, py, b[0], b[1], b[2], b[3]) ? Math.min(1, v + dt) : Math.max(0, v - dt));
    }
    boolean armed = quit.armed("quit");
    for (Object[] hit : hits) {
      float[] b = (float[]) hit[0];
      Act act = (Act) hit[1];
      float t = fade(act), x = b[0], yy = b[1], w = b[2], h = b[3];
      if (act == Act.LOGS) {
        bare("Send logs", x + 4, foot, small, false, Onyx.mix(0xFFC9CDD6, 0xFFFFFFFF, t));
        continue;
      }
      if (act == Act.OLD || act == Act.CURRENT) {
        boolean chosen = old == (act == Act.OLD);
        if (chosen) Onyx.round(x + 4, yy + 4, w - 8, h - 8, Math.max(0, r - 2), th.selected);
        Onyx.label(act == Act.OLD ? "1.7" : "1.8", x, yy, w, h, corner, true, chosen ? th.text : Onyx.mix(th.muted, th.text, t));
        versionHint |= Onyx.inside(px, py, x, yy, w, h);
        continue;
      }
      Onyx.plate(th, x, yy, w, h, r, false, t);
      switch (act) {
        case ACCOUNT:
          account(th, name, x, yy, w, corner);
          break;
        case SERVER0: case SERVER1: case SERVER2:
          server(th, act.ordinal() - Act.SERVER0.ordinal(), x, yy, w, t);
          break;
        case SKIN:
          Onyx.iconLabel("shirt", "Skin", x, yy, w, h, corner, th.text);
          break;
        default: {
          boolean sure = act == Act.QUIT && armed;
          if (sure) Onyx.outline(x, yy, w, h, r, 1.5f, 0xFFF96C7E);
          Onyx.iconLabel(act == Act.MULTI ? "globe" : act == Act.SINGLE ? "person" : act == Act.REPLAYS ? "play" : act == Act.MODS ? "list" : act == Act.SETTINGS ? "gear" : "door",
              act == Act.MULTI ? "Multiplayer" : act == Act.SINGLE ? "Singleplayer" : act == Act.REPLAYS ? "Replays" : act == Act.MODS ? "Mods"
                  : act == Act.SETTINGS ? "Settings" : armed ? "Click again" : "Quit", x, yy, w, h, 15, sure ? 0xFFF96C7E : th.text);
          break;
        }
      }
    }

    if (versionHint) bare("The version for the next server you join", 24, 70, small, false, 0xFFFFFFFF);
    bare(version, 24, foot, small, false, 0xFFC9CDD6);
    String legal = "Not affiliated with Mojang or Microsoft";
    bare(legal, sw - 24 - Onyx.width(legal, small, false), foot, small, false, 0xFFC9CDD6);

    if (intro && since < 400) Onyx.rect(0, 0, sw, sh, ((int) (255 * (1 - since / 400f))) << 24);
    if (intro && since > 1200) introPlayed = true;
    Onyx.end();
  }

  /** The account button: the face with its hat, the name, and a mark that a list opens. */
  private void account(Onyx.Theme th, String name, float x, float yy, float w, float corner) {
    ResourceLocation skin = face();
    if (skin != null) Onyx.imageRound(skin, x + 6, yy + 6, 26, 26, 8 / 64f, 8 / 64f, 16 / 64f, 16 / 64f, 5);
    if (skin != null) Onyx.imageRound(skin, x + 6, yy + 6, 26, 26, 40 / 64f, 8 / 64f, 48 / 64f, 16 / 64f, 5);
    else if (!name.isEmpty()) {
      Onyx.round(x + 6, yy + 6, 26, 26, 5, th.selected);
      Onyx.label(name.substring(0, 1).toUpperCase(), x + 6, yy + 6, 26, 26, 14, true, th.text);
    }
    Onyx.text(name, x + 41, Onyx.middle(yy + 19, corner), corner, true, th.text);
    Onyx.chevron(x + w - 16, yy + 19, 1, th.muted);
  }

  /** One of the last servers: its icon, its name, who is on; under the mouse the ping. */
  private void server(Onyx.Theme th, int i, float x, float yy, float w, float t) {
    ServerData data = servers.get(i);
    ResourceLocation icon = icon(i, data);
    float is = 30, ns = 12, ix = x + 9, iy = yy + (CELL_H - is) / 2;
    if (icon != null) Onyx.imageRound(icon, ix, iy, is, is, 0, 0, 1, 1, 5);
    else {
      Onyx.round(ix, iy, is, is, 5, th.selected);
      String first = data.serverName == null || data.serverName.isEmpty() ? "?" : data.serverName.substring(0, 1).toUpperCase();
      Onyx.label(first, ix, iy, is, is, 15, true, th.text);
    }
    float tx = ix + is + 9, room = w - (tx - x) - 6, mid = yy + CELL_H / 2;
    String count = data.pingToServer == -2 ? "" : data.pingToServer < 0 ? "Offline" : online(data.populationInfo);
    if (t > 0.5f && data.pingToServer >= 0) count = data.pingToServer + " ms";
    boolean two = !count.isEmpty();
    boolean bold = Onyx.width(data.serverName, ns, true) <= room;
    if (!bold && Onyx.width(data.serverName, ns, false) > room) ns = 10.5f;
    Onyx.text(Onyx.fit(data.serverName, ns, bold, room), tx, Onyx.middle(two ? mid - 8.5f : mid, ns), ns, bold, th.text);
    if (two) Onyx.text(count, tx, Onyx.middle(mid + 9, 12), 12, false, th.muted);
  }

  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    if (button != 0) return;
    try {
      float px = Onyx.units(mouseX, Onyx.SCREEN), py = Onyx.units(mouseY, Onyx.SCREEN);
      for (Object[] hit : new ArrayList<>(hits)) {
        float[] r = (float[]) hit[0];
        Act act = (Act) hit[1];
        if (!Onyx.inside(px, py, r[0], r[1], r[2], r[3]) || missing(act)) continue;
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
          case OLD: case CURRENT: dev.cbui.gui.ServerVersion.old(act == Act.OLD); break;
          case SERVER0: case SERVER1: case SERVER2: {
            int i = act.ordinal() - Act.SERVER0.ordinal();
            if (i < servers.size()) mc.displayGuiScreen(new GuiConnecting(this, mc, servers.get(i)));
            break;
          }
          default: break;
        }
        return;
      }
      for (Object[] hit : hits) {
        float[] r = (float[]) hit[0];
        Act act = (Act) hit[1];
        if (!missing(act) && Onyx.inside(lastPx, lastPy, r[0], r[1], r[2], r[3])) {
          dev.cbui.ClickWatch.wrongPlace(this, mouseX, mouseY, lastPx, lastPy);
          break;
        }
      }
    } catch (Throwable error) { fallback("mouse input", error); }
  }
}
