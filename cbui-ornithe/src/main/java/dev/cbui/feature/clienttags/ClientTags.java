package dev.cbui.feature.clienttags;

import dev.cbui.feature.Features;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.GlyphVector;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;

/**
 * Which client other players use, as small badges behind their names. {@link TagServer} knows the players who said so
 * themselves; while the card is off it is not contacted.
 */
public final class ClientTags {
  public enum Client {
    LUNAR("Lunar", "lunar", "L", 0x3FA7E8), BADLION("Badlion", "badlion", "B", 0xD9534F), DAWN("Dawn", "dawn", "D", 0xE8A33F),
    ESSENTIAL("Essential", "essential", "E", 0x2F80ED), LABYMOD("LabyMod", "labymod", "M", 0x0A84C6),
    NORISK("NoRisk", "norisk", "N", 0x2FB36D), AXOLOTL("Axolotl", "axolotl", "A", 0xE58AB4),
    POLYPLUS("PolyPlus", "polyplus", "P", 0x6C63FF);

    public final String label;
    /** The tag server's name for it. */
    final String id;
    final String letter;
    final int color;

    Client(String label, String id, String letter, int color) {
      this.label = label;
      this.id = id;
      this.letter = letter;
      this.color = color;
    }

    int bit() { return 1 << ordinal(); }
  }

  /** The server forgets a player after 90 s; new faces are asked about sooner, but not faster than every 5 s. */
  private static final long REPORT_MS = 30_000, NEW_PLAYERS_MS = 5_000, FAILED_MS = 60_000, LONGEST_WAIT_MS = 1_800_000;
  private static final int MOST = 3, AT_ONCE = 512;
  private static final TagServer SERVER = new TagServer();
  /** One bit per client, by player. */
  private static final Map<UUID, Integer> KNOWN = new ConcurrentHashMap<>();
  private static Set<UUID> asked = new HashSet<>();
  private static volatile boolean busy, reported;
  private static volatile long waitUntil, failedMs = FAILED_MS;
  private static long lastSync;
  private static DynamicTexture sheet;

  private ClientTags() {}

  /** Every tick, also while the card is off: keeps the report fresh on a server, and takes it back afterwards. */
  static void tick(boolean on) {
    if (busy) return;
    Minecraft mc = Minecraft.getMinecraft();
    if (!on || mc.getNetHandler() == null || mc.theWorld == null || mc.isSingleplayer() && !TagServer.TEST) {
      if (!reported) return;
      reported = false;
      asked = new HashSet<>();
      KNOWN.clear();
      lastSync = 0;
      work(SERVER::leave);
      return;
    }
    long now = System.currentTimeMillis();
    if (now < waitUntil || now - lastSync < NEW_PLAYERS_MS) return;
    UUID self = mc.getSession().getProfile().getId();
    Set<UUID> players = new HashSet<>();
    for (NetworkPlayerInfo info : mc.getNetHandler().getPlayerInfoMap()) {
      UUID id = info.getGameProfile() == null ? null : info.getGameProfile().getId();
      // a server's own list entries and NPCs have other kinds of id
      if (id != null && (id.version() == 4 || TagServer.TEST) && !id.equals(self) && players.size() < AT_ONCE) players.add(id);
    }
    if (now - lastSync < REPORT_MS && asked.containsAll(players)) return;
    lastSync = now;
    asked = players;
    reported = true;
    work(() -> {
      Map<UUID, Set<String>> answer = SERVER.sync(players);
      KNOWN.keySet().retainAll(players);
      for (UUID id : players) {
        int bits = 0;
        Set<String> clients = answer.get(id);
        if (clients != null) for (Client c : Client.values()) if (clients.contains(c.id)) bits |= c.bit();
        KNOWN.put(id, bits);
      }
      failedMs = FAILED_MS;
    });
  }

  private interface Job { void run() throws Exception; }

  private static void work(Job job) {
    busy = true;
    Thread thread = new Thread(() -> {
      try {
        job.run();
      } catch (Throwable error) {
        long wait = error instanceof TagServer.Refused ? LONGEST_WAIT_MS : failedMs;
        failedMs = Math.min(failedMs * 2, LONGEST_WAIT_MS);
        waitUntil = System.currentTimeMillis() + wait;
        // a server that is away is nothing to report as a fault of luka
        System.out.println("[CBUI] client tags: " + error.getMessage() + ", next try in " + wait / 1000 + " s");
      } finally {
        busy = false;
      }
    }, "luka-client-tags");
    thread.setDaemon(true);
    thread.start();
  }

  /** The badges to show for a player, a bit each; 0 for none. */
  private static int shown(UUID id) {
    ClientTagsModule card = Features.get(ClientTagsModule.class);
    Integer known = id == null || card == null || !card.enabled() ? null : KNOWN.get(id);
    return known == null ? 0 : known & card.mask();
  }

  public static int onNametag(Entity owner) {
    ClientTagsModule card = Features.get(ClientTagsModule.class);
    if (card == null || !card.enabled() || !card.nametags.get()) return 0;
    AbstractClientPlayer player = dev.cbui.social.RankIcon.named(owner);
    return player == null ? 0 : shown(player.getUniqueID());
  }

  public static int inTabList(UUID id) {
    ClientTagsModule card = Features.get(ClientTagsModule.class);
    return card == null || !card.tabList.get() ? 0 : shown(id);
  }

  public static int count(int tags) { return Math.min(MOST, Integer.bitCount(tags)); }

  /** Draws the badges from x to the right, 8 units each and 1 apart. */
  public static void draw(int tags, float x, float y, float alpha) {
    if (tags == 0) return;
    if (sheet == null) sheet = new DynamicTexture(picture());
    Client[] all = Client.values();
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 771);
    GlStateManager.bindTexture(sheet.getGlTextureId());
    GlStateManager.color(1f, 1f, 1f, alpha);
    Tessellator tess = Tessellator.getInstance();
    WorldRenderer wr = tess.getWorldRenderer();
    wr.begin(7, DefaultVertexFormats.POSITION_TEX);
    int drawn = 0;
    for (Client client : all) {
      if ((tags & client.bit()) == 0 || drawn == MOST) continue;
      float x0 = x + drawn++ * 9f, u0 = client.ordinal() / (float) all.length, u1 = (client.ordinal() + 1) / (float) all.length;
      wr.pos(x0, y + 8, 0).tex(u0, 1).endVertex();
      wr.pos(x0 + 8, y + 8, 0).tex(u1, 1).endVertex();
      wr.pos(x0 + 8, y, 0).tex(u1, 0).endVertex();
      wr.pos(x0, y, 0).tex(u0, 0).endVertex();
    }
    tess.draw();
    GlStateManager.color(1f, 1f, 1f, 1f);
  }

  /** One rounded tile with a letter for each client, side by side. */
  private static BufferedImage picture() {
    Client[] all = Client.values();
    int size = 32;
    BufferedImage image = new BufferedImage(size * all.length, size, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = image.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    Font font = new Font(Font.SANS_SERIF, Font.BOLD, 24);
    for (Client client : all) {
      int x = client.ordinal() * size;
      g.setColor(new Color(client.color));
      g.fillRoundRect(x + 1, 1, size - 2, size - 2, 12, 12);
      GlyphVector letter = font.createGlyphVector(g.getFontRenderContext(), client.letter);
      Rectangle2D box = letter.getVisualBounds();
      g.setColor(Color.WHITE);
      g.drawGlyphVector(letter, (float) (x + size / 2.0 - box.getCenterX()), (float) (size / 2.0 - box.getCenterY()));
    }
    g.dispose();
    return image;
  }
}
