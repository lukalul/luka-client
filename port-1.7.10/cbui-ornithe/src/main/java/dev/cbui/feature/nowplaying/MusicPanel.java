package dev.cbui.feature.nowplaying;

import dev.cbui.Cbui;
import dev.cbui.gui.onyx.Onyx;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;

/** The music panel: cover, title, a bar to jump in the song, and previous, play and next, for whatever plays on the PC. */
public final class MusicPanel extends GuiScreen {
  static final int PREVIOUS = 0, PLAY = 1, NEXT = 2;
  private static final float W = 420, H = 316, COVER = 112, PAD = 24;
  private final NowPlayingModule module;
  private final GuiScreen back;
  private final long opened = System.currentTimeMillis();
  private final float[] glow = new float[3];
  private long last;
  /** Where the bar is being dragged to (0 to 1), or -1. */
  private float drag = -1;

  MusicPanel(NowPlayingModule module, GuiScreen back) {
    this.module = module;
    this.back = back;
  }

  private float x() { return (Onyx.width() - W) / 2; }
  private float y() { return (Onyx.height() - H) / 2; }
  private float barY() { return y() + PAD + COVER + 24; }
  private float buttonX(int i) { return x() + W / 2 + (i - 1) * 72; }
  private float buttonY() { return y() + H - 62; }
  private static float radius(int i) { return i == PLAY ? 28 : 21; }

  /** Whether the program that plays takes this command. */
  static boolean can(MediaHelper.Track t, int i) {
    return t != null && (i == PLAY || (i == NEXT ? t.canNext : t.canPrevious));
  }

  static void press(int i) {
    if (!can(MediaHelper.track(), i)) return;
    if (i == PLAY) MediaHelper.toggle();
    else if (i == NEXT) MediaHelper.next();
    else MediaHelper.previous();
  }

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    try {
      draw(mouseX, mouseY);
    } catch (Throwable error) {
      Onyx.recover();
      Cbui.reportOnce("music panel", error);
      mc.displayGuiScreen(null);
    }
  }

  private void draw(int mouseX, int mouseY) {
    long now = System.currentTimeMillis();
    float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f), in = Math.min(1, (now - opened) / 140f);
    last = now;
    in = in * in * (3 - 2 * in);
    Onyx.begin();
    Onyx.Theme th = Onyx.theme();
    MediaHelper.Track t = MediaHelper.track();
    float px = Onyx.units(mouseX), py = Onyx.units(mouseY), x = x(), y = y();
    Onyx.rect(0, 0, Onyx.width(), Onyx.height(), Onyx.fade(0x70000000, in));
    Onyx.panel(th, x, y, W, H, th.r);
    cover(module.cover(), x + PAD, y + PAD, COVER, th.button, th.muted);
    float tx = x + PAD + COVER + 20, room = x + W - PAD - tx;
    if (t == null) {
      Onyx.text("Nothing is playing", tx, y + PAD + 26, 20, true, th.text);
      Onyx.text("Start a song in Spotify, your", tx, y + PAD + 56, 13, false, th.muted);
      Onyx.text("browser or any other player.", tx, y + PAD + 74, 13, false, th.muted);
    } else {
      if (!t.app.isEmpty()) Onyx.text(Onyx.fit(t.app, 12, false, room), tx, y + PAD + 6, 12, false, th.muted);
      Onyx.text(Onyx.fit(t.title.isEmpty() ? t.artist : t.title, 21, true, room), tx, y + PAD + 32, 21, true, th.text);
      if (!t.title.isEmpty()) Onyx.text(Onyx.fit(t.artist, 14, false, room), tx, y + PAD + 64, 14, false, th.muted);
      Onyx.text(Onyx.fit(t.album, 13, false, room), tx, y + PAD + 86, 13, false, Onyx.fade(th.muted, 0.8f));
    }
    if (t != null && t.duration > 0) {
      float w = W - 2 * PAD, by = barY(), f = drag >= 0 ? drag : t.positionNow(now) / (float) t.duration;
      if (drag >= 0) drag = Math.max(0, Math.min(1, (px - x - PAD) / w));
      if (t.canSeek) Onyx.slider(th, x + PAD, by, w, f, drag >= 0 || overBar(px, py));
      else {
        Onyx.round(x + PAD, by + 9, w, 4, 2, th.off);
        Onyx.round(x + PAD, by + 9, w * Math.min(1, f), 4, 2, th.accent);
      }
      Onyx.text(NowPlayingModule.clock((long) (f * t.duration)), x + PAD, by + 24, 12, false, th.muted);
      Onyx.right(NowPlayingModule.clock(t.duration), x + W - PAD, by + 24, 12, false, th.muted);
    }
    for (int i = 0; i < 3; i++) {
      boolean on = can(t, i);
      glow[i] += ((on && over(i, px, py) ? 1 : 0) - glow[i]) * Math.min(1, dt * 18);
      float cx = buttonX(i), cy = buttonY(), r = radius(i);
      boolean main = i == PLAY;
      Onyx.circle(cx, cy, r + glow[i], Onyx.fade(main ? Onyx.mix(th.primary, th.primaryText, 0.1f * glow[i]) : Onyx.mix(th.button, th.text, 0.12f * glow[i]), on ? 1 : 0.35f));
      icon(i, t != null && t.playing, cx, cy, main ? 1.5f : 1.1f, Onyx.mix(main ? th.primary : th.button, main ? th.primaryText : th.text, on ? 1 : 0.35f));
    }
    Onyx.end();
  }

  private boolean over(int i, float px, float py) {
    float dx = px - buttonX(i), dy = py - buttonY(), r = radius(i) + 3;
    return dx * dx + dy * dy <= r * r;
  }

  private boolean overBar(float px, float py) {
    return Onyx.inside(px, py, x() + PAD - 8, barY(), W - 2 * PAD + 16, 22);
  }

  /** The cover with a note in its place while there is none. */
  private static void cover(ResourceLocation texture, float x, float y, float size, int back, int note) {
    if (texture != null) {
      Onyx.image(texture, x, y, size, size, 0, 0, 1, 1);
      return;
    }
    Onyx.round(x, y, size, size, 8, back);
    float u = size / 28;
    Onyx.circle(x + 10.5f * u, y + 19 * u, 2.6f * u, note);
    Onyx.rect(x + 12 * u, y + 8 * u, 1.3f * u, 11 * u, note);
    Onyx.rect(x + 12 * u, y + 8 * u, 6 * u, 2.4f * u, note);
  }

  /** Previous, play or pause, or next, about 14 units wide at size 1. One solid colour: the strokes overlap. */
  static void icon(int i, boolean playing, float cx, float cy, float size, int argb) {
    argb |= 0xFF000000;
    if (i == PLAY && playing) {
      Onyx.round(cx - 5 * size, cy - 6 * size, 3.4f * size, 12 * size, 1 * size, argb);
      Onyx.round(cx + 1.6f * size, cy - 6 * size, 3.4f * size, 12 * size, 1 * size, argb);
      return;
    }
    float to = i == PREVIOUS ? -1 : 1, w = (i == PLAY ? 10 : 8) * size, h = (i == PLAY ? 12 : 10) * size;
    float from = cx - to * (i == PLAY ? 4 : 5) * size, tip = from + to * w;
    for (float d = 0; d < w; d += 0.5f) {
      float half = h / 2 * (1 - d / w);
      Onyx.line(from + to * d, cy - half, from + to * d, cy + half, 0.8f, argb);
    }
    Onyx.polyline(1.4f, argb, from, cy - h / 2, tip, cy, from, cy + h / 2, from, cy - h / 2);
    if (i != PLAY) Onyx.round(cx + (to > 0 ? 3.6f : -5.8f) * size, cy - h / 2 - 0.6f, 2.2f * size, h + 1.2f, 0.8f, argb);
  }

  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    if (button != 0) return;
    float px = Onyx.units(mouseX), py = Onyx.units(mouseY);
    MediaHelper.Track t = MediaHelper.track();
    if (!Onyx.inside(px, py, x(), y(), W, H)) mc.displayGuiScreen(back);
    else if (t != null && t.canSeek && t.duration > 0 && overBar(px, py)) drag = Math.max(0, Math.min(1, (px - x() - PAD) / (W - 2 * PAD)));
    else for (int i = 0; i < 3; i++) if (over(i, px, py)) press(i);
  }

  @Override public void updateScreen() {
    if (drag < 0 || org.lwjgl.input.Mouse.isButtonDown(0)) return;
    MediaHelper.Track t = MediaHelper.track();
    if (t != null) MediaHelper.seek((long) (drag * t.duration));
    drag = -1;
  }

  @Override protected void keyTyped(char c, int key) {
    if (key == Keyboard.KEY_ESCAPE || key != 0 && key == module.panelKey()) mc.displayGuiScreen(back);
    else if (key == Keyboard.KEY_SPACE) press(PLAY);
    else if (key == Keyboard.KEY_LEFT) press(PREVIOUS);
    else if (key == Keyboard.KEY_RIGHT) press(NEXT);
  }

  @Override public boolean doesGuiPauseGame() {
    return false;
  }
}
