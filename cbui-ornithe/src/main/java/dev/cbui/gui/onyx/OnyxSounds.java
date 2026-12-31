package dev.cbui.gui.onyx;

import dev.cbui.Cbui;
import dev.cbui.feature.soundmixer.SoundNames;
import dev.cbui.feature.soundmixer.SoundsModule;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * The Sounds card's list: the sounds just heard, the ones that were changed, or all of them, found by name. Each row plays
 * its sound, sets its volume and switches it off.
 */
public final class OnyxSounds extends GuiScreen {
  private static final float W = 640, ROW_H = 46, SLIDER = 130;
  private static final String[] TABS = {"Just heard", "Changed", "All sounds"};

  private static final class Hit {
    final float x, y, w, h;
    final Runnable action;
    Hit(float x, float y, float w, float h, Runnable action) {
      this.x = x; this.y = y; this.w = w; this.h = h; this.action = action;
    }
  }

  private final GuiScreen parent;
  private final SoundsModule module = SoundsModule.get();
  private final List<String> heard = SoundsModule.heard(), all = SoundsModule.all();
  /** The Changed tab's rows: one that is reset stays until the tab is opened again. */
  private List<String> changed;
  private List<String> shown = new ArrayList<>();
  private List<Hit> hits = new ArrayList<>();
  private int tab;
  private String search = "";
  private float px, py, scroll, listTop, listH;
  private final dev.cbui.gui.ScrollGrip bar = new dev.cbui.gui.ScrollGrip();
  /** The slider being dragged: its sound and left end. */
  private String dragging;
  private float dragX;
  /** The sound whose number is being typed, and its box. */
  private String typing;
  private final ValueBox box = new ValueBox();

  public OnyxSounds(GuiScreen parent) {
    this.parent = parent;
    if (module != null) module.look();
    changed = module == null ? new ArrayList<>() : module.changed();
    tab = heard.isEmpty() ? 2 : 0;
    fill();
  }

  private void fill() {
    String q = search.trim().toLowerCase(Locale.ROOT);
    // a search looks through all of them, wherever it began
    List<String> from = !q.isEmpty() || tab == 2 ? all : tab == 1 ? changed : heard;
    shown = new ArrayList<>();
    for (String s : from) if (q.isEmpty() || s.contains(q) || SoundNames.of(s).toLowerCase(Locale.ROOT).contains(q)) shown.add(s);
    scroll = 0;
  }

  private void tab(int i) {
    tab = i;
    search = "";
    if (module != null) changed = module.changed();
    fill();
  }

  @Override public void initGui() {
    Keyboard.enableRepeatEvents(true);
  }

  @Override public void onGuiClosed() {
    keepTyped();
    Keyboard.enableRepeatEvents(false);
    if (module != null) module.save();
  }

  @Override public boolean doesGuiPauseGame() {
    return false;
  }

  private boolean over(float x, float y, float w, float h) {
    return Onyx.inside(px, py, x, y, w, h);
  }

  private void hit(float x, float y, float w, float h, Runnable action) {
    hits.add(new Hit(x, y, w, h, action));
  }

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    try {
      if (mc.theWorld == null) drawGradientRect(0, 0, width, height, 0xFF0B0B0B, 0xFF000000);
      else drawRect(0, 0, width, height, 0x80000000);
      draw(mouseX, mouseY);
    } catch (Throwable error) {
      Onyx.recover();
      Cbui.reportOnce("onyx sounds", error);
    }
  }

  private void draw(int mouseX, int mouseY) {
    px = Onyx.units(mouseX);
    py = Onyx.units(mouseY);
    Onyx.begin();
    Onyx.Theme th = Onyx.theme();
    hits = new ArrayList<>();
    float w = Math.min(W, Onyx.width() - 40), h = Math.min(520, Onyx.height() - 40);
    float x = (Onyx.width() - w) / 2, y = (Onyx.height() - h) / 2;
    if (mc.theWorld != null) Onyx.round(x, y, w, h, th.r, 0xB0000000);
    Onyx.panel(th, x, y, w, h, th.r);

    if (over(x + 12, y + 14, 26, 34)) Onyx.round(x + 12, y + 16, 26, 30, th.rs, th.selected);
    Onyx.backArrow(x + 25, y + 31, th.text);
    hit(x + 12, y + 14, 26, 34, this::close);
    Onyx.text("Sounds", x + 48, y + 20, 18, true, th.text);
    boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
    Onyx.field(th, x + w - 238, y + 14, 220, 34, search, "Search all sounds", typing == null, blink);

    float tx = x + 18;
    for (int i = 0; i < TABS.length; i++) {
      final int to = i;
      boolean on = search.trim().isEmpty() && tab == i;
      float tw = Onyx.width(TABS[i], 13, true) + 24;
      if (on || over(tx, y + 60, tw, 28)) Onyx.round(tx, y + 60, tw, 28, th.rs, on ? th.selected : Onyx.fade(th.selected, 0.6f));
      Onyx.label(TABS[i], tx, y + 60, tw, 28, 13, true, on ? th.text : th.muted);
      hit(tx, y + 60, tw, 28, () -> tab(to));
      tx += tw + 6;
    }

    float lx = x + 12, lw = w - 24;
    listTop = y + 98;
    listH = h - 98 - 40;
    scroll = Math.max(0, Math.min(scroll, Math.max(0, shown.size() * ROW_H - listH)));
    if (shown.isEmpty()) {
      String a = !search.trim().isEmpty() ? "No sound with that name" : tab == 0 ? "Nothing heard yet" : "No sound changed";
      String b = !search.trim().isEmpty() ? "" : tab == 0 ? "Play a little, then come back: the newest sound is on top." : "";
      Onyx.centred(a, x + w / 2, listTop + listH / 2 - 30, 15, true, th.text);
      Onyx.centred(b, x + w / 2, listTop + listH / 2 - 8, 12.5f, false, th.muted);
    }
    Onyx.clip(lx, listTop, lw, listH);
    for (int i = Math.max(0, (int) (scroll / ROW_H)); i < shown.size(); i++) {
      float ry = listTop + i * ROW_H - scroll;
      if (ry > listTop + listH) break;
      row(th, shown.get(i), lx, ry, lw);
    }
    Onyx.unclip();
    float content = shown.size() * ROW_H;
    float handle = Math.max(24, listH * listH / Math.max(1, content));
    scroll = bar.place(x + w - 12, listTop, 12, listH, handle, scroll, content - listH);
    if (content > listH) {
      boolean lit = bar.held() || bar.over(px, py);
      Onyx.round(x + w - (lit ? 9 : 8), listTop + (listH - handle) * scroll / (content - listH), lit ? 5 : 3, handle, lit ? 2.5f : 1.5f, Onyx.fade(th.muted, lit ? 1 : 0.6f));
    }
    String foot = module != null && !module.enabled() ? "The Sounds mod is off: changes here do nothing until it is on."
        : "The switch turns one sound off. The rest keep playing.";
    Onyx.text(Onyx.fit(foot, 12, false, w - 36), x + 18, y + h - 28, 12, false, th.muted);
    Onyx.end();
  }

  private void row(Onyx.Theme th, String sound, float x, float y, float w) {
    boolean inList = py >= listTop && py <= listTop + listH, hover = inList && over(x, y, w, ROW_H);
    if (hover) Onyx.round(x, y, w, ROW_H, th.rs, th.selected);
    float percent = SoundsModule.percent(sound);
    boolean on = percent > 0;

    // play
    boolean hot = inList && over(x + 8, y + 8, 30, 30);
    Onyx.circle(x + 23, y + 23, 14, hot ? Onyx.mix(th.button, th.text, 0.2f) : th.button);
    for (int i = 0; i < 9; i++) Onyx.rect(x + 19 + i, y + 23 - (9 - i) * 0.6f, 1.2f, (9 - i) * 1.2f, th.text);
    listHit(x + 8, y + 8, 30, 30, () -> SoundsModule.play(sound));

    float sw = x + w - 48, bx = sw - 14 - ValueBox.W, sx = bx - 16 - SLIDER, room = sx - x - 62;
    Onyx.text(Onyx.fit(SoundNames.of(sound), 13.5f, true, room), x + 48, y + 7, 13.5f, true, on ? th.text : th.muted);
    Onyx.text(Onyx.fit(sound, 11.5f, false, room), x + 48, y + 25, 11.5f, false, th.muted);

    boolean over = inList && over(sx - 6, y + 8, SLIDER + 12, 30);
    Onyx.slider(th, sx, y + 12, SLIDER, percent / 100, over || sound.equals(dragging));
    listHit(sx - 6, y + 8, SLIDER + 12, 30, () -> {
      dragging = sound;
      dragX = sx;
      drag();
    });
    if (sound.equals(typing)) {
      box.draw(th, bx, y + 9, ValueBox.W, System.currentTimeMillis() / 500 % 2 == 0);
      box.range(th, sx, y + 31, SLIDER, "0", "100");
    } else ValueBox.rest(th, bx, y + 9, ValueBox.W, Math.round(percent) + "%", inList && over(bx, y + 9, ValueBox.W, ValueBox.H));
    listHit(bx - 2, y + 7, ValueBox.W + 4, 32, () -> { typing = sound; box.open(String.valueOf(Math.round(percent)), 0, 100); });
    Onyx.toggle(th, sw, y + 12, on ? 1 : 0);
    listHit(sw - 4, y + 6, 46, 34, () -> { if (module != null) module.mute(sound, on); });
  }

  /** A row's button, only where the list shows it. */
  private void listHit(float x, float y, float w, float h, Runnable action) {
    float y0 = Math.max(y, listTop), y1 = Math.min(y + h, listTop + listH);
    if (y1 > y0) hit(x, y0, w, y1 - y0, action);
  }

  private void keepTyped() {
    String sound = typing;
    typing = null;
    if (sound == null || module == null || !box.changed()) return;
    float percent = Math.round(Math.max(0, Math.min(100, box.value())));
    if (percent == SoundsModule.percent(sound)) return;
    module.set(sound, percent);
    module.save();
  }

  private void boxKey(char c, int key) {
    ValueBox.Did did = box.key(c, key);
    int i = shown.indexOf(typing);
    if (did == ValueBox.Did.DONE) keepTyped();
    else if (did == ValueBox.Did.CANCEL) typing = null;
    else if (did == ValueBox.Did.NEXT || did == ValueBox.Did.PREVIOUS) {
      keepTyped();
      i += did == ValueBox.Did.NEXT ? 1 : -1;
      if (i < 0 || i >= shown.size()) return;
      typing = shown.get(i);
      box.open(String.valueOf(Math.round(SoundsModule.percent(typing))), 0, 100);
      scroll = Math.max(Math.min(scroll, i * ROW_H), (i + 1) * ROW_H - listH);
    } else if (did == ValueBox.Did.UP || did == ValueBox.Did.DOWN) {
      float from = Float.isNaN(box.value()) ? SoundsModule.percent(typing) : box.value(), by = GuiScreen.isShiftKeyDown() ? 10 : 1;
      box.show(String.valueOf(Math.round(Math.max(0, Math.min(100, did == ValueBox.Did.UP ? from + by : from - by)))));
    }
  }

  private void drag() {
    if (dragging == null || module == null) return;
    float f = Math.max(0, Math.min(1, (px - dragX) / SLIDER));
    float percent = Math.round(f * 20) * 5;
    if (percent != SoundsModule.percent(dragging)) module.set(dragging, percent);
  }

  private void close() {
    mc.displayGuiScreen(parent);
  }

  // ---- input

  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    try {
      px = Onyx.units(mouseX);
      py = Onyx.units(mouseY);
      keepTyped();
      if (button != 0 || bar.press(px, py)) return;
      for (int i = hits.size() - 1; i >= 0; i--) {
        Hit h = hits.get(i);
        if (!Onyx.inside(px, py, h.x, h.y, h.w, h.h)) continue;
        h.action.run();
        return;
      }
    } catch (Throwable error) {
      Cbui.reportOnce("onyx sounds click", error);
    }
  }

  @Override protected void mouseClickMove(int mouseX, int mouseY, int button, long since) {
    px = Onyx.units(mouseX);
    py = Onyx.units(mouseY);
    bar.drag(py);
    drag();
  }

  @Override protected void mouseReleased(int mouseX, int mouseY, int state) {
    super.mouseReleased(mouseX, mouseY, state);
    if (state >= 0) bar.release();
  }

  @Override public void handleMouseInput() {
    super.handleMouseInput();
    if (dragging != null && !Mouse.isButtonDown(0)) {
      dragging = null;
      if (module != null) module.save();
    }
    int wheel = Mouse.getEventDWheel();
    if (wheel != 0 && dragging == null) scroll -= Math.signum(wheel) * ROW_H;
  }

  @Override protected void keyTyped(char c, int key) {
    if (typing != null) { boxKey(c, key); return; }
    if (key == Keyboard.KEY_ESCAPE) {
      if (search.isEmpty()) close();
      else { search = ""; fill(); }
      return;
    }
    if (key == Keyboard.KEY_BACK) {
      if (!search.isEmpty()) search = search.substring(0, search.length() - 1);
    } else {
      String add = key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown() ? GuiScreen.getClipboardString() : String.valueOf(c);
      if (add == null) return;
      for (int i = 0; i < add.length() && search.length() < 40; i++) if (add.charAt(i) >= 32 && add.charAt(i) != 127) search += add.charAt(i);
    }
    fill();
  }
}
