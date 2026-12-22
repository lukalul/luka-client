package dev.cbui.social;

import dev.cbui.Cbui;
import dev.cbui.feature.Features;
import dev.cbui.feature.online.LukaOnlineModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;

/** The small luka mark drawn left of a luka player's nametag and tab name, in their rank colour (members: the launcher logo's purple). */
public final class RankIcon {
  private static final ResourceLocation LOGO = new ResourceLocation("cbui", "logo_white.png");
  /** The same mark scaled down cleanly for nametag size (the big one loses its thin ring when the game shrinks it). */
  private static final ResourceLocation SMALL_LOGO = new ResourceLocation("cbui", "logo_white_40.png");

  private RankIcon() {}

  /** luka's purple, #9655F5: the mark of every player without a staff or special rank. */
  public static final int MEMBER_PURPLE = 0x9655F5;

  /**
   * The colour a rank's mark is drawn in. Members always get luka's purple, whatever the server's table says;
   * other ranks use their table colour.
   */
  private static int shown(Ranks.Rank rank) {
    return "member".equals(rank.id) ? MEMBER_PURPLE : rank.color;
  }

  /** The rank colour (0xRRGGBB) of this entity if it is a luka player whose icon should be shown, else -1. */
  public static int colorFor(Entity owner) {
    try {
      if (!(owner instanceof AbstractClientPlayer)) return -1;
      LukaOnlineModule module = Features.get(LukaOnlineModule.class);
      if (module == null || !module.enabled() || !module.showIcons()) return -1;
      LukaNet.Info info = LukaNet.info(owner.getUniqueID());
      return info == null || info.rank.isEmpty() ? -1 : shown(Ranks.get(info.rank));
    } catch (Throwable error) {
      Cbui.reportOnce("rank icon", error);
      return -1;
    }
  }

  /** Like {@link #colorFor(Entity)} for a player known only by id (the tab list): their rank colour, or -1. */
  public static int colorFor(java.util.UUID id) {
    try {
      if (id == null) return -1;
      LukaOnlineModule module = Features.get(LukaOnlineModule.class);
      if (module == null || !module.enabled() || !module.showIcons()) return -1;
      LukaNet.Info info = LukaNet.info(id);
      return info == null || info.rank.isEmpty() ? -1 : shown(Ranks.get(info.rank));
    } catch (Throwable error) {
      Cbui.reportOnce("rank icon", error);
      return -1;
    }
  }

  /** The mark tinted with a colour (0xRRGGBB), for screens: {@code size} units square at (x, y). */
  public static void blit(float x, float y, float size, int rgb, float alpha) {
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 771); // the player list is painted into a picture of its own: keep what is behind
    Tessellator tess = Tessellator.getInstance();
    WorldRenderer wr = tess.getWorldRenderer();
    Minecraft.getMinecraft().getTextureManager().bindTexture(size <= 12 ? SMALL_LOGO : LOGO);
    GlStateManager.color((rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f, alpha);
    wr.begin(7, DefaultVertexFormats.POSITION_TEX);
    wr.pos(x, y + size, 0).tex(0, 1).endVertex();
    wr.pos(x + size, y + size, 0).tex(1, 1).endVertex();
    wr.pos(x + size, y, 0).tex(1, 0).endVertex();
    wr.pos(x, y, 0).tex(0, 0).endVertex();
    tess.draw();
    GlStateManager.color(1f, 1f, 1f, 1f);
  }

  /**
   * Draws the icon in nametag space: its box ends 1 unit left of where the name text starts. {@code solid} is the depth-tested second pass of
   * the label (full colour); the first pass is the faint see-through one.
   */
  /**
   * True for the line a server's below-name objective puts under a player's name ("20 ❤", the score, a space and the
   * objective's display name): vanilla draws it through the same label routine as the name, and the luka icon belongs on
   * the name only (2026-11-28: on ArchMC the icon showed on both lines).
   */
  public static boolean isBelowNameScore(String text) {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      if (text == null || mc.theWorld == null) return false;
      net.minecraft.scoreboard.ScoreObjective objective = mc.theWorld.getScoreboard().getObjectiveInDisplaySlot(2);
      if (objective == null) return false;
      String suffix = " " + objective.getDisplayName();
      if (!text.endsWith(suffix) || text.length() == suffix.length()) return false;
      String number = text.substring(0, text.length() - suffix.length());
      for (int i = number.charAt(0) == '-' && number.length() > 1 ? 1 : 0; i < number.length(); i++) {
        if (!Character.isDigit(number.charAt(i))) return false;
      }
      return true;
    } catch (Throwable error) {
      return false;
    }
  }

  public static void draw(Entity owner, float textX, float textY, boolean solid) {
    int rgb = colorFor(owner);
    if (rgb < 0) return;
    float x0 = textX - 11f, y0 = textY - 1f;
    float fill = solid ? 1f : 0.35f;
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    Tessellator tess = Tessellator.getInstance();
    WorldRenderer wr = tess.getWorldRenderer();
    // the luka mark alone, in the player's rank colour (purple for members, the launcher logo's #9655F5; the same
    // colour as the tab list, which already used the rank colour), no badge behind it
    Minecraft.getMinecraft().getTextureManager().bindTexture(SMALL_LOGO);
    GlStateManager.color((rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f, fill);
    wr.begin(7, DefaultVertexFormats.POSITION_TEX);
    wr.pos(x0, y0 + 10, 0).tex(0, 1).endVertex();
    wr.pos(x0 + 10, y0 + 10, 0).tex(1, 1).endVertex();
    wr.pos(x0 + 10, y0, 0).tex(1, 0).endVertex();
    wr.pos(x0, y0, 0).tex(0, 0).endVertex();
    tess.draw();
    GlStateManager.color(1f, 1f, 1f, 1f);
  }
}
