package dev.cbui.gui.onyx;

import java.io.ByteArrayInputStream;
import java.util.Base64;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.gui.GuiPlayerInfo;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

/** What the pause menu shows around its buttons: the logo, and where the player is (server, ping, players, time). */
public final class PausePanel {
  private static final ResourceLocation MARK = new ResourceLocation("cbui", "logo_mark.png");

  private static Object connection;
  private static long since;
  private static String iconData;
  private static ResourceLocation icon;

  private PausePanel() { }

  /** Every tick: a new connection starts the clock. */
  public static void tick() {
    Object now = Minecraft.getMinecraft().getNetHandler();
    if (now != connection) {
      connection = now;
      since = System.currentTimeMillis();
    }
  }

  private static String played() {
    long s = Math.max(0, (System.currentTimeMillis() - since) / 1000);
    return s >= 3600 ? s / 3600 + " h " + s % 3600 / 60 + " min" : s >= 60 ? s / 60 + " min" : s + " s";
  }

  private static int players(Minecraft mc) {
    return mc.getNetHandler() == null ? 0 : mc.getNetHandler().playerInfoList.size();
  }

  private static int ping(Minecraft mc) {
    if (mc.getNetHandler() == null || mc.thePlayer == null) return -1;
    String name = mc.thePlayer.getCommandSenderName();
    for (Object o : mc.getNetHandler().playerInfoList) if (((GuiPlayerInfo) o).name.equals(name)) return ((GuiPlayerInfo) o).responseTime;
    return -1;
  }

  private static ResourceLocation icon(Minecraft mc, ServerData data) {
    String b64 = data == null ? null : data.getBase64EncodedIconData();
    if (b64 == null) return null;
    if (!b64.equals(iconData)) {
      iconData = b64;
      icon = null;
      try {
        java.awt.image.BufferedImage image = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(b64.replace("\n", ""))));
        if (image != null && image.getWidth() == 64 && image.getHeight() == 64)
          icon = mc.getTextureManager().getDynamicTextureLocation("onyx-pause-server", new DynamicTexture(image));
      } catch (Throwable ignored) { }
    }
    return icon;
  }

  /** The button column's width, and the room the logo takes above it and the server below it, in units. */
  public static final float COLUMN_W = 400, ABOVE = 78, BELOW = 80;
  private static final float H = 60;
  private static int guiX, guiTop, guiW, guiRows;

  /** Where the pause menu put its buttons (GUI pixels); a width of 0: no logo and no server card. */
  public static void place(int x, int top, int w, int rows) {
    guiX = x;
    guiTop = top;
    guiW = w;
    guiRows = rows;
  }

  public static void draw() {
    Minecraft mc = Minecraft.getMinecraft();
    Onyx.begin(Onyx.SCREEN);
    try {
      Onyx.Theme th = Onyx.theme();
      float sw = Onyx.width(), sh = Onyx.height(), u = Onyx.unitsPerGui();
      Onyx.rect(0, 0, sw, sh, 0x8C06070A);
      if (guiW == 0) return;
      float x = guiX * u, w = guiW * u, top = guiTop * u, bottom = top + guiRows * u;
      if (top >= ABOVE - 8) {
        float size = 40, mark = 44, left = x + (w - mark - 12 - Onyx.width("luka", size, true)) / 2, y = top - ABOVE + 4;
        Onyx.image(MARK, left, y, mark, mark, 0, 0, 1, 1);
        Onyx.text("luka", left + mark + 12, y + (mark - size * 1.15f) / 2 - size * 0.09f, size, true, 0xFFFFFFFF);
      }
      if (bottom + BELOW - 12 > sh) return;

      ServerData data = mc.getCurrentServerData();
      boolean single = mc.isSingleplayer() || data == null;
      float y = bottom + 14, is = 38, ix = x + 11, iy = y + (H - is) / 2, tx = ix + is + 12, mid = y + H / 2;
      Onyx.plate(th, x, y, w, H, th.rs, false, 0);
      ResourceLocation picture = single ? null : icon(mc, data);
      String name = name(mc, data, single);
      if (picture != null) Onyx.imageRound(picture, ix, iy, is, is, 0, 0, 1, 1, 6);
      else {
        Onyx.round(ix, iy, is, is, 6, th.selected);
        if (single) Onyx.glyph("person", ix + is / 2 - 10, iy + is / 2 - 10, 20, th.text);
        else if (!name.isEmpty()) Onyx.label(name.substring(0, 1).toUpperCase(), ix, iy, is, is, 17, true, th.text);
      }
      int ms = single ? -1 : ping(mc), players = players(mc);
      String right = played(), below = single ? "Singleplayer" : (ms > 0 ? ms + " ms, " : "") + players + (players == 1 ? " player" : " players");
      float room = x + w - 16 - tx, rw = Onyx.width(right, 12.5f, false);
      Onyx.text(Onyx.fit(name, 15, true, room), tx, Onyx.middle(mid - 9.5f, 15), 15, true, th.text);
      Onyx.text(Onyx.fit(below, 12.5f, false, room - rw - 12), tx, Onyx.middle(mid + 10.5f, 12.5f), 12.5f, false, th.muted);
      Onyx.right(right, x + w - 16, Onyx.middle(mid + 10.5f, 12.5f), 12.5f, false, th.muted);
    } finally {
      Onyx.end();
    }
  }

  private static String name(Minecraft mc, ServerData data, boolean single) {
    if (!single) return data.serverName == null || data.serverName.isEmpty() ? "Server" : data.serverName;
    return mc.getIntegratedServer() == null ? "World" : mc.getIntegratedServer().getWorldName();
  }
}
