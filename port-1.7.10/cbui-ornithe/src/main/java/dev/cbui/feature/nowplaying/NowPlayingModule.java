package dev.cbui.feature.nowplaying;

import dev.cbui.feature.Features;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.HudCache;
import dev.cbui.gui.onyx.Onyx;
import dev.cbui.hud.Setting;
import dev.cbui.input.GameKey;
import dev.cbui.render.Draw;
import java.awt.image.BufferedImage;
import dev.luka.compat.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/**
 * Now Playing: the song or video playing on the PC (any app that shows up in Windows' media controls) with its cover,
 * title, artist and a progress bar. The data comes from {@link MediaHelper}, which runs only while this card is on and the
 * game window exists. Everything is worked out on the tick; drawing is a few rectangles, one texture and three strings.
 * It can also be controlled: from the box while the chat is open, from the {@link MusicPanel}, and with keys.
 * On Linux it reads the desktop's MPRIS players through playerctl. Without either, or when nothing plays, the box is not drawn (the HUD editor shows a sample).
 */
public final class NowPlayingModule extends AbstractHudModule implements Features.Synced, dev.cbui.feature.ChatBox {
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

  private final GameKey panelKey = new GameKey("Music panel", 0), playKey = new GameKey("Play or pause music", 0),
      nextKey = new GameKey("Next song", 0), previousKey = new GameKey("Previous song", 0);
  private final Setting.Key panelRow = grouped("Controls", add(new Setting.Key("Music panel key", 0,
      "Opens the music panel: jump in the song, previous, play and next. A click on the box while chatting opens it too")));
  private final Setting.Key playRow = grouped("Controls", add(new Setting.Key("Play or pause key", 0, "")));
  private final Setting.Key nextRow = grouped("Controls", add(new Setting.Key("Next song key", 0, "")));
  private final Setting.Key previousRow = grouped("Controls", add(new Setting.Key("Previous song key", 0, "")));
  private final Setting.Toggle inChat = grouped("Controls", add(new Setting.Toggle("Buttons while chatting", true,
      "Open the chat and point at the box for previous, play and next")));
  private final Setting.Toggle spotify = grouped("Controls", add(new Setting.Toggle("Spotify first", false,
      "While Spotify is open, show and control it even when something else plays, like a video in the browser")));

  private static final float GAP = 4f, BAR = 2f;
  private static final MediaHelper.Track SAMPLE = new MediaHelper.Track("Song title", "Artist", "Album", false, 72_000L, 210_000L, 0L, "", false, false, false);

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
    panelRow.bind(panelKey);
    playRow.bind(playKey);
    nextRow.bind(nextKey);
    previousRow.bind(previousKey);
  }

  // ---- helper lifecycle and cover upload: every tick, on or off ----

  private boolean told;

  @Override public void sync() {
    boolean want = enabled() && (MediaHelper.WINDOWS || MediaHelper.LINUX) && windowOpen();
    MediaHelper.spotifyFirst(spotify.get());
    if (want) MediaHelper.start();
    else MediaHelper.stop();
    if (want && !told && mc.thePlayer != null && MediaHelper.needsPlayerctl()) {
      told = true;
      mc.thePlayer.addChatMessage(new net.minecraft.util.ChatComponentText(
          "\u00a75[luka] \u00a7fNow Playing needs the program playerctl. Install it and restart the game."));
    }
    Object next = MediaHelper.takeCover();
    if (next != null) setCover(next instanceof BufferedImage ? (BufferedImage) next : null);
    keys();
  }

  private void keys() {
    try {
      panelKey.list();
      playKey.list();
      nextKey.list();
      previousKey.list();
    } catch (java.io.IOException error) {
      dev.cbui.Cbui.reportOnce("music keys", error);
    }
    boolean panel = panelKey.pressed(), play = playKey.pressed(), next = nextKey.pressed(), previous = previousKey.pressed();
    if (!enabled() || mc.currentScreen != null || dev.cbui.input.InputTrack.replaying()) return;
    if (play) MusicPanel.press(MusicPanel.PLAY);
    if (next) MusicPanel.press(MusicPanel.NEXT);
    if (previous) MusicPanel.press(MusicPanel.PREVIOUS);
    if (panel) mc.displayGuiScreen(new MusicPanel(this, null));
  }

  int panelKey() {
    return panelKey.get();
  }

  ResourceLocation cover() {
    return MediaHelper.track() == null ? null : coverTexture;
  }

  // ---- the box while the chat is open ----

  /** The box on the screen in the menus' units {x, y, w, h} when it can be pointed at, else null. Between Onyx.begin and end. */
  private static float[] target(NowPlayingModule m) {
    if (m == null || !m.enabled() || !m.inChat.get() || !m.shownOnHud() || m.nothingToShow()) return null;
    float[] b = m.bounds(new ScaledResolution(m.mc, m.mc.displayWidth, m.mc.displayHeight)).clone();
    for (int i = 0; i < 4; i++) b[i] *= Onyx.unitsPerGui();
    return b;
  }

  /** Which button of the box is under the point: 0 to 2, 3 for the rest of the box, -1 outside it. */
  private static int at(float[] b, float x, float y) {
    if (!Onyx.inside(x, y, b[0], b[1], b[2], b[3])) return -1;
    for (int i = 0; i < 3; i++) if (Math.abs(x - buttonX(b, i)) <= SLOT / 2 * grow(b)) return i;
    return 3;
  }

  private static final float SLOT = 34;

  private static float buttonX(float[] b, int i) {
    return b[0] + b[2] / 2 + (i - 1) * SLOT * grow(b);
  }

  /** The buttons' size: larger on a large box, as far as three fit side by side. */
  private static float grow(float[] b) {
    return Math.min(Math.max(1, Math.min(2, b[3] / 60)), b[2] / (3 * SLOT));
  }

  /** Called after the chat has drawn itself. */
  @Override public void overChat(int mouseX, int mouseY) {
    NowPlayingModule m = this;
    if (!m.enabled()) return;
    Onyx.begin(Onyx.OVERLAY);
    try {
      float[] b = target(m);
      int at = b == null ? -1 : at(b, Onyx.units(mouseX, Onyx.OVERLAY), Onyx.units(mouseY, Onyx.OVERLAY));
      if (at < 0) return;
      MediaHelper.Track t = MediaHelper.track();
      if (t == null) return;
      Onyx.round(b[0], b[1], b[2], b[3], 4, 0xD0101014);
      for (int i = 0; i < 3; i++) {
        float cx = buttonX(b, i), cy = b[1] + b[3] / 2;
        if (i == at && MusicPanel.can(t, i)) Onyx.circle(cx, cy, Math.min(15 * grow(b), b[3] / 2), 0xFF3A3A44);
        MusicPanel.icon(i, t.playing, cx, cy, grow(b), MusicPanel.can(t, i) ? 0xFFFFFFFF : 0xFF55555C);
      }
    } finally {
      Onyx.end();
    }
  }

  /** A click with the chat open; true when it was on the box. */
  @Override public boolean clickInChat(int mouseX, int mouseY, int button) {
    NowPlayingModule m = this;
    if (!m.enabled() || button != 0) return false;
    int at;
    Onyx.begin(Onyx.OVERLAY);
    try {
      float[] b = target(m);
      at = b == null ? -1 : at(b, Onyx.units(mouseX, Onyx.OVERLAY), Onyx.units(mouseY, Onyx.OVERLAY));
    } finally {
      Onyx.end();
    }
    if (at < 0) return false;
    if (at < 3) MusicPanel.press(at);
    else m.mc.displayGuiScreen(new MusicPanel(m, null));
    return true;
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

  static String clock(long ms) {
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
