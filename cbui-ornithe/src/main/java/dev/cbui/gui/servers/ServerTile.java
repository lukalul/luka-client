package dev.cbui.gui.servers;

import dev.cbui.gui.onyx.GameSkin;
import dev.cbui.gui.onyx.Onyx;
import dev.cbui.social.ServerFriends;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

/**
 * One saved server in luka's server list: icon, name, the server's own two lines, players and ping, all in the menus'
 * font. The lines lose the spaces and symbols servers centre them with; a line in letters that font does not have is drawn
 * in the game's font. The icon sits where the game's own row has it, so the click areas on it stay the game's.
 */
final class ServerTile {
  private ServerTile() { }

  /** The protocol number of this game version: other servers show the version they want instead of their players. */
  private static final int PROTOCOL = 47;

  private static final class Kept {
    String motd = "\0", iconData;
    float width;
    ResourceLocation icon;
    final List<String> lines = new ArrayList<String>();
    /** Per line: drawn in the game's font. */
    final List<Boolean> foreign = new ArrayList<Boolean>();
  }

  private static final Map<ServerData, Kept> KEPT = new IdentityHashMap<ServerData, Kept>();
  private static int made;

  /** The list closed: its icons are freed. */
  static void clear() {
    for (Kept k : KEPT.values()) if (k.icon != null) Minecraft.getMinecraft().getTextureManager().deleteTexture(k.icon);
    KEPT.clear();
  }

  /** Whether the icon a ping brought is new (the list is saved then, as the game does). Set by {@link #draw}. */
  static boolean iconChanged;

  private static void icon(Kept k, ServerData d) {
    String data = d.getBase64EncodedIconData();
    if (data == null ? k.iconData == null : data.equals(k.iconData)) return;
    boolean first = k.iconData == null && d.pingToServer == -2;
    k.iconData = data;
    if (k.icon != null) Minecraft.getMinecraft().getTextureManager().deleteTexture(k.icon);
    k.icon = null;
    if (!first) iconChanged = true;
    if (data == null) return;
    try {
      BufferedImage image = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(data.replace("\n", ""))));
      if (image != null && image.getWidth() == 64 && image.getHeight() == 64)
        k.icon = Minecraft.getMinecraft().getTextureManager().getDynamicTextureLocation("luka-server-" + made++, new DynamicTexture(image));
    } catch (Throwable notAPicture) {
      // the letter is drawn
    }
  }

  /** Colours stay; bold, italic and the like, runs of spaces and symbols the font lacks go. Null when letters would be lost. */
  static String clean(String line) {
    StringBuilder out = new StringBuilder();
    boolean space = false;
    String colour = "";
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (c == '\u00a7' && i + 1 < line.length()) {
        char f = Character.toLowerCase(line.charAt(++i));
        if ("0123456789abcdefr".indexOf(f) >= 0) colour = "\u00a7" + f;
        continue;
      }
      if (c >= 256) {
        if (Character.isLetter(c)) return null;
        if (c == '\u2019' || c == '\u2018') c = '\'';
        else if (c == '\u2013' || c == '\u2014') c = '-';
        else if (c == '\u2022' || c == '\u2503' || c == '\u2502') c = '|';
        else c = ' ';
      }
      if (Character.isWhitespace(c) || c == '\u00a0' || c < 32) {
        space = out.length() > 0;
        continue;
      }
      if (space) out.append(' ');
      space = false;
      out.append(colour).append(c);
      colour = "";
    }
    return out.toString();
  }

  private static String colourAt(String s, int end) {
    int at = s.lastIndexOf('\u00a7', end - 1);
    return at < 0 || at + 1 >= s.length() ? "" : s.substring(at, at + 2);
  }

  private static void lines(Kept k, String motd, float width, float size) {
    k.motd = motd;
    k.width = width;
    k.lines.clear();
    k.foreign.clear();
    for (String raw : motd.split("\n")) {
      if (k.lines.size() >= 2) return;
      String line = clean(raw);
      if (line == null) {
        k.lines.add(raw.trim());
        k.foreign.add(true);
        continue;
      }
      if (line.replaceAll("\u00a7.", "").trim().isEmpty()) continue;
      while (!line.isEmpty() && k.lines.size() < 2) {
        String now = line;
        if (Onyx.width(line, size, false) > width) {
          int cut = line.length();
          do cut = line.lastIndexOf(' ', cut - 1);
          while (cut > 0 && Onyx.width(line.substring(0, cut), size, false) > width);
          now = cut > 0 && k.lines.isEmpty() ? line.substring(0, cut) : Onyx.fit(line, size, false, width);
          line = cut > 0 && k.lines.isEmpty() ? colourAt(line, cut) + line.substring(cut + 1) : "";
        } else {
          line = "";
        }
        k.lines.add(now);
        k.foreign.add(false);
      }
    }
  }

  /** "18576/200000" as "18.6k", "49/500" as "49". */
  private static String players(ServerData d) {
    String s = d.populationInfo == null ? "" : d.populationInfo.replaceAll("\u00a7.", "").trim();
    int slash = s.indexOf('/');
    if (slash > 0) s = s.substring(0, slash).trim();
    try {
      return String.format(java.util.Locale.US, "%,d", Integer.parseInt(s));
    } catch (NumberFormatException none) {
      return "";
    }
  }

  static int pingColour(long ms) {
    return ms < 80 ? 0xFF7FD88F : ms < 160 ? 0xFFE3C566 : 0xFFE58A62;
  }

  /**
   * Draws the tile (GUI units). {@code mx, my}: the mouse, or far away. Returns what to show at the mouse, or null.
   */
  static String draw(ServerData d, float gx, float gy, float gw, float gh, boolean selected, boolean hover, float mx, float my) {
    Kept k = KEPT.get(d);
    if (k == null) KEPT.put(d, k = new Kept());
    icon(k, d);
    String tip = null;
    Onyx.begin(Onyx.SCREEN);
    try {
      Onyx.Theme th = Onyx.theme().light ? Onyx.dark(false) : Onyx.theme();
      float u = Onyx.unitsPerGui(), x = gx * u, y = gy * u, w = gw * u, h = gh * u;
      boolean waiting = d.pingToServer == -2, off = !waiting && d.pingToServer < 0 && d.f_94322754;
      int solid = 0xFF000000 | th.panel;
      int plate = selected ? Onyx.mix(solid, th.accent, 0.3f) : hover ? Onyx.mix(solid, th.text, 0.12f) : solid;
      Onyx.round(x, y, w, h, 3.6f * u, Onyx.alpha(plate, selected || hover ? 0xF4 : 0xD8));
      Onyx.outline(x, y, w, h, 3.6f * u, 1, selected ? Onyx.alpha(th.accent, 0xB0) : Onyx.alpha(th.text, hover ? 0x38 : 0x1C));

      float ix = x + 2 * u, iy = y + 2 * u, is = 32 * u;
      if (k.icon != null) {
        Onyx.imageRound(k.icon, ix, iy, is, is, 0, 0, 1, 1, 2.2f * u);
        if (off) Onyx.round(ix, iy, is, is, 2.2f * u, Onyx.alpha(solid, 0x90));
      }
      else {
        Onyx.round(ix, iy, is, is, 2.2f * u, Onyx.alpha(th.text, 0x14));
        String name = d.serverName == null || d.serverName.trim().isEmpty() ? "?" : d.serverName.trim().substring(0, 1).toUpperCase();
        Onyx.centred(name, ix + is / 2, iy + is / 2 - 14 * u * 0.6f, 14 * u, true, Onyx.alpha(th.text, off ? 0x50 : 0x90));
      }
      if (hover && mx >= gx + 2 && mx < gx + 34) {
        // the game's click areas on the icon: the left half moves the server up or down, the right half joins
        boolean play = mx >= gx + 18, up = my < gy + 18;
        Onyx.round(ix, iy, is, is, 2.2f * u, 0x98000000);
        int on = 0xFFFFFFFF, rest = 0x80FFFFFF;
        float cx = ix + is * 0.27f, a = 3.2f * u, t = 1.4f * u;
        float y1 = iy + is * 0.3f, y2 = iy + is * 0.7f;
        Onyx.polyline(t, !play && up ? on : rest, cx - a, y1 + a / 2, cx, y1 - a / 2, cx + a, y1 + a / 2);
        Onyx.polyline(t, !play && !up ? on : rest, cx - a, y2 - a / 2, cx, y2 + a / 2, cx + a, y2 - a / 2);
        float px = ix + is * 0.72f, py = iy + is / 2, b = 5 * u;
        for (float i = 0; i < b * 1.5f; i += 0.5f) Onyx.rect(px - b * 0.7f + i, py - b * (1 - i / (b * 1.5f)), 0.75f, 2 * b * (1 - i / (b * 1.5f)), play ? on : rest);
        tip = play ? null : "Move " + (up ? "up" : "down") + " (Shift: all the way)";
      }

      float big = 7.8f * u, small = 6.6f * u, left = x + 39 * u, right = x + w - 5 * u, room = right - left;
      boolean other = !waiting && !off && d.version != PROTOCOL;
      String count = waiting ? "" : off ? "Offline" : other ? d.gameVersion == null ? "" : d.gameVersion.replaceAll("\u00a7.", "").trim() : players(d);
      count = Onyx.fit(count, small, false, room * 0.45f);
      float cw = Onyx.width(count, small, false);
      Onyx.text(count, right - cw, y + 4.6f * u, small, false, other ? 0xFFE58A7A : th.muted);
      String ping = waiting ? "..." : off ? "" : d.pingToServer + " ms";
      float pw = Onyx.width(ping, small, false);
      Onyx.text(ping, right - pw, y + 14.6f * u, small, false, waiting ? th.muted : pingColour(d.pingToServer));

      String friends = ServerFriends.here(d);
      float fw = friends == null ? 0 : Onyx.width(friends, small, true) + 4 * u;
      String name = Onyx.fit(d.serverName == null ? "" : d.serverName, big, true, room - cw - fw - 5 * u);
      Onyx.text(name, left, y + 3.6f * u, big, true, off ? th.muted : th.text);
      if (friends != null) Onyx.text(friends, left + Onyx.width(name, big, true) + 4 * u, y + 4.6f * u, small, true, th.accent);

      String motd = d.serverMOTD == null ? "" : d.serverMOTD;
      if (off) motd = motd.replaceAll("\u00a7.", "");
      float space = room - pw - 5 * u;
      if (!motd.equals(k.motd) || Math.abs(space - k.width) > 0.5f) lines(k, motd, space, small);
      for (int i = 0; i < k.lines.size(); i++) {
        float ly = y + (14.6f + 9.2f * i) * u;
        if (!k.foreign.get(i)) Onyx.text(k.lines.get(i), left, ly, small, false, Onyx.mix(th.muted, th.text, off ? 0 : 0.25f));
        else {
          boolean font = GameSkin.font;
          GameSkin.font = false;
          GlStateManager.pushMatrix();
          GlStateManager.translate(left, ly, 0);
          GlStateManager.scale(u, u, 1);
          GlStateManager.enableTexture2D();
          Minecraft.getMinecraft().fontRendererObj.drawString(Minecraft.getMinecraft().fontRendererObj.trimStringToWidth(k.lines.get(i), (int) (space / u)), 0, 0, 0xFFAAAAAA);
          GlStateManager.popMatrix();
          GameSkin.font = font;
        }
      }
      if (hover && tip == null && mx >= gx + gw - 5 - Math.max(cw, pw) / u - 4 && my < gy + 24 && d.playerList != null && !d.playerList.isEmpty() && !off) tip = d.playerList;
    } finally {
      Onyx.end();
    }
    GlStateManager.enableTexture2D();
    return tip;
  }
}
