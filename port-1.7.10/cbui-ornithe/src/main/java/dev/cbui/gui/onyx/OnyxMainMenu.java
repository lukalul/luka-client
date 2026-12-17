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
 * The title screen in the Onyx look (the same main menu idek draws): luka's turning, blurred panorama darkened from the
 * left, the logo and a column of buttons on the left (Multiplayer first, then Singleplayer, Replays, Mods & HUD, Settings,
 * and a row with the version and quit, two clicks), the account top right (a click opens the accounts) and the top of the
 * server list bottom right (a click joins). The panorama and every action are {@link LukaMainMenu}'s.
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
    loadServers();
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
    try {
      GlStateManager.disableAlpha();
      drawBackground(partialTicks);
      GlStateManager.enableAlpha();
      draw(Onyx.units(mouseX), Onyx.units(mouseY));
    } catch (Throwable error) { Onyx.recover(); fallback("drawing", error); }
  }

  private void draw(float px, float py) {
    long now = System.currentTimeMillis();
    float since = now - opened;
    float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f) / 0.15f;
    lastFrame = now;

    Onyx.begin();
    Onyx.Theme th = Onyx.theme();
    float sw = Onyx.width(), sh = Onyx.height();
    // The scene darkened from the left.
    int shade = th.light ? th.panel & 0xFFFFFF : 0;
    Onyx.gradientAcross(0, 0, sw * 0.7f, sh, 0xE0000000 | shade, shade);

    // The logo.
    float lx = 70, ly = 90, ls = 46, mark = Math.round(ls * 1.1f);
    Onyx.image(MARK, lx, ly, mark, mark, 0, 0, 1, 1);
    // lowercase word: raised a little so the letters (not the font's line box) sit on the mark's middle
    Onyx.text("luka", lx + mark + 10, ly + (mark - ls * 1.15f) / 2 - ls * 0.09f, ls, true, th.text);

    // The column.
    hits.clear();
    float cx = 70, cw = 320, y = 200;
    for (Act act : new Act[] { Act.MULTI, Act.SINGLE, Act.REPLAYS, Act.MODS, Act.SETTINGS }) {
      float h = act == Act.MULTI ? 46 : 44;
      hits.add(new Object[] { new float[] { cx, y, cw, h }, act });
      y += h + 10;
    }
    float row = y + 8;
    hits.add(new Object[] { new float[] { cx, row, cw, 44 }, Act.QUIT });

    // The account, top right.
    String pending = dev.cbui.account.AccountLauncher.status;
    String name = mc.getSession().getUsername();
    String status = pending.isEmpty() ? "Change account" : pending;
    float aw = 8 + 32 + 10 + Math.max(Onyx.width(name, 14, true), Onyx.width(status, 12, false)) + 14;
    float[] account = { sw - 30 - aw, 30, aw, 48 };
    hits.add(new Object[] { account, Act.ACCOUNT });
    float skinW = Onyx.width("Change skin", 13, true) + 30;
    hits.add(new Object[] { new float[] { sw - 30 - skinW, account[1] + account[3] + 8, skinW, 30 }, Act.SKIN });

    // Recent servers, bottom right.
    float rowH = 50, listH = servers.isEmpty() ? 40 : servers.size() * rowH;
    float panelH = 16 + 22 + listH + 16;
    float[] panel = { sw - 30 - 330, sh - 30 - panelH, 330, panelH };
    Act[] serverActs = { Act.SERVER0, Act.SERVER1, Act.SERVER2 };
    for (int i = 0; i < servers.size(); i++)
      hits.add(new Object[] { new float[] { panel[0] + 16, panel[1] + 38 + i * rowH, panel[2] - 32, rowH }, serverActs[i] });

    // The footer.
    String version = "luka " + displayVersion() + "  ·  " + VERSION;
    float vw = Onyx.width(version, 12, false);
    float[] logs = { 70 + vw + 18, sh - 30 - 16, Onyx.width("Send logs", 12, false) + 4, 18 };
    hits.add(new Object[] { logs, Act.LOGS });

    // Hover fades (150 ms).
    for (Object[] hit : hits) {
      float[] r = (float[]) hit[0];
      Act act = (Act) hit[1];
      boolean over = Onyx.inside(px, py, r[0], r[1], r[2], r[3]) && !missing(act);
      float v = fade(act);
      hover.put(act, over ? Math.min(1, v + dt) : Math.max(0, v - dt));
    }
    boolean armed = quit.armed("quit");
    float[] hint = null;
    Act hintAct = null;
    for (Object[] hit : hits) {
      float[] r = (float[]) hit[0];
      Act act = (Act) hit[1];
      float t = fade(act), x = r[0], yy = r[1], w = r[2], h = r[3];
      switch (act) {
        case MULTI:
          Onyx.round(x, yy, w, h, th.rs, Onyx.mix(th.primary, th.muted, t * 0.25f));
          Onyx.text("Multiplayer", x + 18, yy + (h - 17 * 1.15f) / 2, 17, true, th.primaryText);
          break;
        case SINGLE: case REPLAYS: case MODS: case SETTINGS: case OLD: case CURRENT: case QUIT: {
          boolean on = (act == Act.OLD && "1.7.10".equals(VERSION)) || (act == Act.CURRENT && "1.8.9".equals(VERSION));
          int fill = on ? th.selected : Onyx.mix(th.button, th.text, t * 0.08f);
          Onyx.round(x, yy, w, h, th.rs, fill);
          if (!on) Onyx.outline(x, yy, w, h, th.rs, 1, act == Act.QUIT && armed ? 0xFFFF5A6E : th.line);
          int colour = missing(act) ? th.muted : th.text;
          float size = 15, ty = yy + (h - size * 1.15f) / 2;
          String label = act == Act.SINGLE ? "Singleplayer" : act == Act.REPLAYS ? "Replays" : act == Act.MODS ? "Mods & HUD"
              : act == Act.SETTINGS ? "Settings" : act == Act.OLD ? "1.7.10" : act == Act.CURRENT ? "1.8.9" : "";
          if (act == Act.OLD || act == Act.CURRENT) Onyx.centred(label, x + w / 2, ty, size, true, colour);
          else if (act == Act.QUIT) {
            Onyx.text(armed ? "Click again to quit" : "Quit", x + 18, ty, size, true, armed ? 0xFFFF8A9A : colour);
            Onyx.power(x + w - 24, yy + h / 2 + 1, armed ? 0xFFFF5A6E : Onyx.mix(th.muted, th.text, t));
          }
          else Onyx.text(label, x + 18, ty, size, true, colour);
          if (missing(act) && Onyx.inside(px, py, x, yy, w, h)) { hint = r; hintAct = act; }
          break;
        }
        case ACCOUNT: {
          Onyx.round(x, yy, w, h, th.r, th.panel);
          Onyx.outline(x, yy, w, h, th.r, 1, t > 0 ? Onyx.mix(th.line, th.text, t * 0.5f) : th.line);
          Onyx.round(x + 8, yy + 8, 32, 32, 4, th.selected);
          ResourceLocation skin = face();
          if (skin != null) {
            Onyx.image(skin, x + 10, yy + 10, 28, 28, 8 / 64f, 8 / 64f, 16 / 64f, 16 / 64f);
            Onyx.image(skin, x + 9, yy + 9, 30, 30, 40 / 64f, 8 / 64f, 48 / 64f, 16 / 64f);
          } else if (!name.isEmpty()) {
            Onyx.centred(name.substring(0, 1).toUpperCase(), x + 24, yy + 14, 16, true, th.text);
          }
          Onyx.text(name, x + 50, yy + 8, 14, true, th.text);
          Onyx.text(status, x + 50, yy + 26, 12, false, Onyx.mix(th.muted, th.accent, t));
          break;
        }
        case SKIN: {
          Onyx.round(x, yy, w, h, th.rs, Onyx.mix(th.button, th.text, t * 0.08f));
          Onyx.outline(x, yy, w, h, th.rs, 1, th.line);
          Onyx.label("Change skin", x, yy, w, h, 13, true, Onyx.mix(th.muted, th.text, 0.6f + 0.4f * t));
          break;
        }
        default:
          break;
      }
    }

    // The servers' panel.
    Onyx.round(panel[0], panel[1], panel[2], panel[3], th.r, th.panel);
    Onyx.outline(panel[0], panel[1], panel[2], panel[3], th.r, 1, th.line);
    Onyx.text("RECENT SERVERS", panel[0] + 16, panel[1] + 16, 12.5f, false, th.muted);
    if (servers.isEmpty()) Onyx.text(Onyx.fit("No servers yet: add one in Multiplayer.", 13, false, panel[2] - 40), panel[0] + 24, panel[1] + 46, 13, false, th.muted);
    for (int i = 0; i < servers.size(); i++) {
      ServerData data = servers.get(i);
      float x = panel[0] + 16, yy = panel[1] + 38 + i * rowH, w = panel[2] - 32, h = rowH;
      float t = fade(serverActs[i]);
      if (i == 0 || t > 0)
        Onyx.round(x, yy, w, h, th.rs, i == 0 ? Onyx.mix(th.field, th.text, t * 0.06f) : Onyx.alpha(th.field, (int) (t * 255)));
      ResourceLocation icon = icon(i, data);
      if (icon != null) Onyx.image(icon, x + 8, yy + 8, 34, 34, 0, 0, 1, 1);
      else Onyx.round(x + 8, yy + 8, 34, 34, 9, Onyx.alpha(th.primary, (int) (255 * (1 - i * 0.25f))));
      long ms = data.pingToServer;
      String ping = ms == -2 ? "..." : ms < 0 ? "offline" : ms + " ms";
      float pw = Onyx.width(ping, 12, false);
      Onyx.text(Onyx.fit(data.serverName, 14, true, w - 54 - pw - 16), x + 54, yy + 9, 14, true, th.text);
      String players = data.populationInfo == null ? "" : data.populationInfo.replaceAll("§.", "");
      Onyx.text(players.isEmpty() ? "" : Onyx.fit(players + " playing", 12, false, w - 54 - pw - 16), x + 54, yy + 27, 12, false, th.muted);
      Onyx.right(ping, x + w - 8, yy + 17, 12, false, th.accent);
    }
    if (hint != null) {
      String s = hintAct == Act.REPLAYS ? "Replay mod not installed" : "Pick " + (hintAct == Act.OLD ? "1.7.10" : "1.8.9") + " in the launcher";
      float tw = Onyx.width(s, 12, true) + 14, bx = hint[0] + hint[2] + 10, by = hint[1] + 11;
      Onyx.round(bx, by, tw, 22, 11, 0x40FFB347);
      Onyx.outline(bx, by, tw, 22, 11, 1, 0x90FFB347);
      Onyx.text(s, bx + 7, by + 4.5f, 12, true, 0xFFFFC46B);
    }
    Onyx.text(version, 70, sh - 30 - 14, 12, false, th.muted);
    Onyx.text("Send logs", logs[0] + 2, sh - 30 - 14, 12, false, Onyx.mix(th.muted, th.text, fade(Act.LOGS)));
    String legal = "luka is not affiliated with Mojang or Microsoft.";
    legal = Onyx.fit(legal, 11, false, panel[0] - 24 - (logs[0] + logs[2] + 24));
    if (legal != null && legal.length() > 8) Onyx.right(legal, panel[0] - 24, sh - 30 - 14, 11, false, Onyx.alpha(th.muted, 0x90));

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
