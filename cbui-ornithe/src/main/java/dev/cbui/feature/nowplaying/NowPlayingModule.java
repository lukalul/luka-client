package dev.cbui.feature.nowplaying;

import dev.cbui.feature.Features;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.HudCache;
import dev.cbui.hud.Setting;
import dev.cbui.render.Draw;
import java.awt.image.BufferedImage;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/**
 * Now Playing: the song or video playing on the PC (any app that shows up in Windows' media controls) with its cover,
 * title, artist and a progress bar. The data comes from {@link MediaHelper}, which runs only while this card is on and the
 * game window exists. Everything is worked out on the tick; drawing is a few rectangles, one texture and three strings.
 * On Linux it reads the desktop's MPRIS players through playerctl. Without either, or when nothing plays, the box is not drawn (the HUD editor shows a sample).
 */
public final class NowPlayingModule extends AbstractHudModule implements Features.Synced {
  private final Setting.Toggle showCover = grouped("Show", add(new Setting.Toggle("Show cover", true, "The album art or video thumbnail")));
  private final Setting.Toggle showArtist = grouped("Show", add(new Setting.Toggle("Show artist", true, "")));
  private final Setting.Toggle showAlbum = grouped("Show", adv(new Setting.Toggle("Show album", false, "")));
  private final Setting.Toggle showProgress = grouped("Show", add(new Setting.Toggle("Show progress bar", true, "Only for media that reports its length")));
  private final Setting.Toggle showTimes = grouped("Show", add(new Setting.Toggle("Show times", true, "Elapsed and total time next to the bar")));
  private final Setting.Toggle hidePaused = grouped("Show", add(new Setting.Toggle("Hide when paused", false, "")));
  private final Setting.Slider boxWidth = grouped("Size", add(new Setting.Slider("Text width", 130, 80, 260, 5, "Longer titles are cut with ...")));
  private final Setting.Color artistColor = grouped("Colors", adv(new Setting.Color("Artist color", 0xFFB4B4B4, "")));
  private final Setting.Color barColor = grouped("Colors", add(new Setting.Color("Bar color", 0xFF1ED760, "")));
  private final Setting.Color barBackColor = grouped("Colors", adv(new Setting.Color("Bar background", 0x50FFFFFF, "")));

  private static final float GAP = 4f, BAR = 2f;
  private static final MediaHelper.Track SAMPLE = new MediaHelper.Track("Song title", "Artist", "Album", false, 72_000L, 210_000L, 0L);

  private ResourceLocation coverTexture;
  private int coverSerial;

  /** Layout worked out on the tick for the track being shown. */
  private MediaHelper.Track shown;
  private String title = "", artist = "", album = "", elapsed = "", total = "", slotText = "";
  private boolean rowArtist, rowAlbum, rowBar;
  private float coverSide, textX, textTop, timeSlot;
  private String fitKey = "";

  public NowPlayingModule() {
    super("Now Playing", false, Anchor.TOP_LEFT, 5, 60, 170, 28);
    shownWith("Show progress bar", "Show times");
  }

  // ---- helper lifecycle and cover upload: every tick, on or off ----

  @Override public void sync() {
    boolean want = enabled() && (MediaHelper.WINDOWS || MediaHelper.LINUX) && windowOpen();
    if (want) MediaHelper.start();
    else MediaHelper.stop();
    Object next = MediaHelper.takeCover();
    if (next != null) setCover(next instanceof BufferedImage ? (BufferedImage) next : null);
  }

  /** The tick only runs once the game window exists; a zero size means it is not there (yet, or any more). */
  private boolean windowOpen() {
    return mc.displayWidth > 0 && mc.displayHeight > 0;
  }

  private void setCover(BufferedImage image) {
    if (coverTexture != null) {
      mc.getTextureManager().deleteTexture(coverTexture);
      coverTexture = null;
    }
    if (image != null) {
      ResourceLocation location = new ResourceLocation("luka", "nowplaying/cover_" + (coverSerial++));
      mc.getTextureManager().loadTexture(location, new DynamicTexture(image));
      try { // smooth when drawn smaller or larger than the picture
        mc.getTextureManager().bindTexture(location);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
      } catch (Throwable ignored) { }
      coverTexture = location;
    }
    HudCache.dirty = true;
  }

  // ---- layout (tick) ----

  @Override public void tick() {
    MediaHelper.Track live = MediaHelper.track();
    MediaHelper.Track t = live != null ? live : SAMPLE;
    boolean bar = showProgress.get() && t.duration > 0;
    boolean art = showArtist.get() && !t.artist.isEmpty();
    boolean alb = showAlbum.get() && !t.album.isEmpty();
    float width = boxWidth.get();
    String key = t.title + '\n' + t.artist + '\n' + t.album + '\n' + width + art + alb + textWidth("M");
    if (!key.equals(fitKey)) {
      fitKey = key;
      title = fit(t.title.isEmpty() ? t.artist : t.title, width);
      artist = art ? fit(t.artist, width) : "";
      album = alb ? fit(t.album, width) : "";
      HudCache.dirty = true;
    }
    shown = t;
    rowArtist = art;
    rowAlbum = alb;
    rowBar = bar;
    if (bar) {
      elapsed = clock(t.positionNow(live == null ? 0L : System.currentTimeMillis()));
      String length = clock(t.duration);
      if (!length.equals(total)) {
        total = length;
        slotText = length.replaceAll("[0-9]", "0");
      }
      timeSlot = showTimes.get() ? textWidth(slotText) : 0f;
    }
    int rows = 1 + (art ? 1 : 0) + (alb ? 1 : 0) + (bar ? 1 : 0);
    float textH = linesHeight(rows);
    coverSide = showCover.get() ? Math.max(textH, 2 * lineHeight() + 1) : 0f;
    textX = coverSide > 0 ? coverSide + GAP : 0f;
    float height = Math.max(coverSide, textH);
    textTop = (height - textH) / 2f;
    size(textX + width, height);
  }

  /** Cuts {@code text} to {@code width} with "..." (only when the text or the width changes, never per frame). */
  private String fit(String text, float width) {
    if (textWidth(text) <= width) return text;
    String dots = "...";
    float room = width - textWidth(dots);
    int lo = 0, hi = text.length();
    while (lo < hi) {
      int mid = (lo + hi + 1) >>> 1;
      if (textWidth(text.substring(0, mid)) <= room) lo = mid;
      else hi = mid - 1;
    }
    return text.substring(0, lo).trim() + dots;
  }

  private static String clock(long ms) {
    long s = ms / 1000L;
    long h = s / 3600L, m = (s / 60L) % 60L, sec = s % 60L;
    String ss = sec < 10 ? "0" + sec : Long.toString(sec);
    if (h > 0) return h + ":" + (m < 10 ? "0" + m : Long.toString(m)) + ":" + ss;
    return m + ":" + ss;
  }

  @Override protected boolean nothingToShow() {
    MediaHelper.Track t = MediaHelper.track();
    return t == null || (hidePaused.get() && !t.playing);
  }

  // ---- drawing ----

  @Override protected void draw(float partialTicks, boolean editor) {
    if (shown == null) tick(); // a preview before the first tick (card off)
    MediaHelper.Track t = shown;
    boolean sample = t == SAMPLE;
    if (coverSide > 0) {
      float cy = (contentHeight() - coverSide) / 2f;
      if (coverTexture != null && !sample) {
        GlStateManager.enableTexture2D();
        Draw.texture(coverTexture, 0, cy, coverSide, coverSide, 1f);
      } else {
        Draw.rounded(0, cy, coverSide, cy + coverSide, 2, 0x60FFFFFF);
        float n = coverSide / 2f;
        Draw.rect(n - 1, cy + coverSide * .25f, n + 1, cy + coverSide * .7f, 0xC0FFFFFF);
        Draw.rect(n - 5, cy + coverSide * .62f, n + 1, cy + coverSide * .75f, 0xC0FFFFFF);
      }
      GlStateManager.enableTexture2D();
    }
    float y = textTop;
    int step = lineStep();
    text(title, textX, y, textColor.get());
    y += step;
    if (rowArtist) { text(artist, textX, y, artistColor.get()); y += step; }
    if (rowAlbum) { text(album, textX, y, artistColor.get()); y += step; }
    if (rowBar) {
      float width = boxWidth.get();
      float left = textX, right = textX + width;
      if (timeSlot > 0) {
        text(elapsed, left + timeSlot - textWidth(elapsed), y, artistColor.get());
        text(total, right - timeSlot, y, artistColor.get());
        left += timeSlot + 4;
        right -= timeSlot + 4;
      }
      if (right > left) {
        long now = sample ? 0L : System.currentTimeMillis();
        float f = t.duration > 0 ? Math.min(1f, t.positionNow(now) / (float) t.duration) : 0f;
        float by = y + (lineHeight() - BAR) / 2f - .5f;
        Draw.rounded(left, by, right, by + BAR, 1, barBackColor.get());
        if (f > 0) Draw.rounded(left, by, left + (right - left) * f, by + BAR, 1, barColor.get());
        GlStateManager.enableTexture2D();
      }
    }
  }
}
