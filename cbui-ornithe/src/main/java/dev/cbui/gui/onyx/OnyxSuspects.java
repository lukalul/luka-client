package dev.cbui.gui.onyx;

import dev.cbui.Cbui;
import dev.cbui.feature.cheatwatch.CheatWatchModule;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** The Cheater Alerts card's list: who around here has signs of cheating, what the signs are, and who is never looked at. */
public final class OnyxSuspects extends GuiScreen {
  private static final float W = 600, ROW_H = 52, LINE_H = 18;
  private static final String[] TABS = {"Suspicious", "Ignored"};

  private static final class Hit {
    final float x, y, w, h;
    final Runnable action;
    Hit(float x, float y, float w, float h, Runnable action) {
      this.x = x; this.y = y; this.w = w; this.h = h; this.action = action;
    }
  }

  private final GuiScreen parent;
  private List<Hit> hits = new ArrayList<>();
  private int tab;
  private UUID open;
  private float px, py, scroll, listTop, listH;
  private final dev.cbui.gui.ScrollGrip bar = new dev.cbui.gui.ScrollGrip();

  public OnyxSuspects(GuiScreen parent) { this.parent = parent; }

  @Override public boolean doesGuiPauseGame() { return false; }

  private boolean over(float x, float y, float w, float h) { return Onyx.inside(px, py, x, y, w, h); }

  private void close() { mc.displayGuiScreen(parent instanceof net.minecraft.client.gui.GuiChat ? null : parent); }

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    try {
      if (mc.theWorld == null) drawGradientRect(0, 0, width, height, 0xFF0B0B0B, 0xFF000000);
      else drawRect(0, 0, width, height, 0x80000000);
      draw(mouseX, mouseY);
    } catch (Throwable error) {
      Onyx.recover();
      Cbui.reportOnce("suspicious players", error);
    }
  }

  private void draw(int mouseX, int mouseY) {
    px = Onyx.units(mouseX);
    py = Onyx.units(mouseY);
    Onyx.begin();
    Onyx.Theme th = Onyx.theme();
    hits = new ArrayList<>();
    CheatWatchModule card = CheatWatchModule.active();
    float w = Math.min(W, Onyx.width() - 40), h = Math.min(480, Onyx.height() - 40);
    float x = (Onyx.width() - w) / 2, y = (Onyx.height() - h) / 2;
    if (mc.theWorld != null) Onyx.round(x, y, w, h, th.r, 0xB0000000);
    Onyx.panel(th, x, y, w, h, th.r);

    if (over(x + 12, y + 14, 26, 34)) Onyx.round(x + 12, y + 16, 26, 30, th.rs, th.selected);
    Onyx.backArrow(x + 25, y + 31, th.text);
    hits.add(new Hit(x + 12, y + 14, 26, 34, this::close));
    Onyx.text("Cheater Alerts", x + 48, y + 20, 18, true, th.text);

    float tx = x + 18;
    for (int i = 0; i < TABS.length; i++) {
      final int to = i;
      float tw = Onyx.width(TABS[i], 13, true) + 24;
      if (tab == i || over(tx, y + 60, tw, 28)) Onyx.round(tx, y + 60, tw, 28, th.rs, tab == i ? th.selected : Onyx.fade(th.selected, 0.6f));
      Onyx.label(TABS[i], tx, y + 60, tw, 28, 13, true, tab == i ? th.text : th.muted);
      hits.add(new Hit(tx, y + 60, tw, 28, () -> { tab = to; scroll = 0; }));
      tx += tw + 6;
    }

    float lx = x + 12, lw = w - 24, content = 0;
    listTop = y + 98;
    listH = h - 98 - 40;
    List<CheatWatchModule.Suspect> here = tab == 0 && card != null ? card.suspects() : new ArrayList<>();
    Map<UUID, String> ignored = tab == 1 ? CheatWatchModule.ignored() : new java.util.HashMap<>();
    for (CheatWatchModule.Suspect s : here) content += tall(s);
    content += ignored.size() * ROW_H;
    scroll = Math.max(0, Math.min(scroll, Math.max(0, content - listH)));
    if (content == 0) {
      String a = card == null ? "Cheater Alerts is off" : tab == 1 ? "Nobody ignored" : "Nobody looks suspicious";
      String b = card == null || tab == 1 ? "" : "Players with signs of cheating show up here.";
      Onyx.centred(a, x + w / 2, listTop + listH / 2 - 30, 15, true, th.text);
      Onyx.centred(b, x + w / 2, listTop + listH / 2 - 8, 12.5f, false, th.muted);
    }
    Onyx.clip(lx, listTop, lw, listH);
    float ry = listTop - scroll;
    for (CheatWatchModule.Suspect s : here) {
      if (ry + tall(s) > listTop && ry < listTop + listH) row(th, card, s, lx, ry, lw);
      ry += tall(s);
    }
    for (Map.Entry<UUID, String> e : ignored.entrySet()) {
      if (ry + ROW_H > listTop && ry < listTop + listH) {
        Onyx.text(Onyx.fit(e.getValue() == null ? "" : e.getValue(), 14, true, lw - 130), lx + 12, ry + 16, 14, true, th.text);
        button(th, lx + lw - 100, ry + 11, 90, "Watch again", () -> { if (card != null) card.ignore(e.getKey(), e.getValue(), false); }, card != null);
      }
      ry += ROW_H;
    }
    Onyx.unclip();
    float handle = Math.max(24, listH * listH / Math.max(1, content));
    scroll = bar.place(x + w - 12, listTop, 12, listH, handle, scroll, content - listH);
    if (content > listH) {
      boolean lit = bar.held() || bar.over(px, py);
      Onyx.round(x + w - (lit ? 9 : 8), listTop + (listH - handle) * scroll / (content - listH), lit ? 5 : 3, handle, lit ? 2.5f : 1.5f, Onyx.fade(th.muted, lit ? 1 : 0.6f));
    }
    Onyx.text(Onyx.fit("Signs can be wrong. The list is kept until you leave the server.", 12, false, w - 36), x + 18, y + h - 28, 12, false, th.muted);
    Onyx.end();
  }

  private static String ago(long at) {
    long minutes = (System.currentTimeMillis() - at) / 60000;
    return minutes < 1 ? "just now" : minutes < 60 ? minutes + " min ago" : minutes / 60 + " h ago";
  }

  private float tall(CheatWatchModule.Suspect s) { return s.id.equals(open) && s.lines.size() > 1 ? ROW_H + s.lines.size() * LINE_H + 6 : ROW_H; }

  private void row(Onyx.Theme th, CheatWatchModule card, CheatWatchModule.Suspect s, float x, float y, float w) {
    float tall = tall(s), buttons = 206;
    if (py >= listTop && py <= listTop + listH && over(x, y, w, tall)) Onyx.round(x, y, w, tall, th.rs, Onyx.fade(th.selected, 0.6f));
    float room = w - buttons - 24;
    String level = s.alerts > 0 ? s.alerts + (s.alerts == 1 ? " alert, " : " alerts, ") + ago(s.at) : "Some signs";
    String name = Onyx.fit(s.name, 14, true, room - 140);
    Onyx.text(name, x + 12, y + 8, 14, true, th.text);
    Onyx.text(level, x + 20 + Onyx.width(name, 14, true), y + 10, 12, true, s.alerts > 0 ? 0xFFFF6B6B : 0xFFE8B84A);
    String about = s.lines.isEmpty() ? s.about + ": " + Math.round(s.share * 100) + "% of what an alert takes" : s.lines.peekFirst();
    Onyx.text(Onyx.fit(about, 12, false, room), x + 12, y + 28, 12, false, th.muted);
    // the buttons come first: a click on one is not a click on the row
    float bx = x + w - buttons;
    boolean plain = s.name.matches("[A-Za-z0-9_]{1,16}") && !dev.cbui.input.InputTrack.replaying() && mc.thePlayer != null;
    button(th, bx, y + 11, 64, "Report", () -> mc.thePlayer.sendChatMessage("/wdr " + s.name), plain);
    button(th, bx + 70, y + 11, 60, "Ignore", () -> card.ignore(s.id, s.name, true), true);
    button(th, bx + 136, y + 11, 60, "Clear", () -> card.clear(s.id), true);
    if (s.lines.size() < 2) return;
    listHit(x, y, w, tall, () -> open = s.id.equals(open) ? null : s.id);
    if (!s.id.equals(open)) return;
    float ly = y + ROW_H;
    for (String line : s.lines) {
      Onyx.text(Onyx.fit(line, 12, false, w - 36), x + 24, ly, 12, false, th.text);
      ly += LINE_H;
    }
  }

  private void button(Onyx.Theme th, float x, float y, float w, String label, Runnable action, boolean can) {
    if (!can) return;
    Onyx.button(th, x, y, w, 30, label, false, py >= listTop && py <= listTop + listH && over(x, y, w, 30));
    listHit(x, y, w, 30, action);
  }

  /** A row's button, only where the list shows it. */
  private void listHit(float x, float y, float w, float h, Runnable action) {
    float y0 = Math.max(y, listTop), y1 = Math.min(y + h, listTop + listH);
    if (y1 > y0) hits.add(new Hit(x, y0, w, y1 - y0, action));
  }

  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    if (button != 0) return;
    px = Onyx.units(mouseX);
    py = Onyx.units(mouseY);
    if (bar.press(px, py)) return;
    for (Hit hit : hits) if (over(hit.x, hit.y, hit.w, hit.h)) {
      hit.action.run();
      return;
    }
  }

  @Override protected void mouseClickMove(int mouseX, int mouseY, int button, long since) {
    bar.drag(Onyx.units(mouseY));
  }

  @Override protected void mouseReleased(int mouseX, int mouseY, int state) {
    super.mouseReleased(mouseX, mouseY, state);
    if (state >= 0) bar.release();
  }

  @Override public void handleMouseInput() {
    super.handleMouseInput();
    int wheel = Mouse.getEventDWheel();
    if (wheel != 0) scroll -= Math.signum(wheel) * ROW_H;
  }

  @Override protected void keyTyped(char typed, int key) { if (key == Keyboard.KEY_ESCAPE) close(); }
}
