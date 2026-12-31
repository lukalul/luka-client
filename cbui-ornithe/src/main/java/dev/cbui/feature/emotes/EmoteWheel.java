package dev.cbui.feature.emotes;

import dev.cbui.Cbui;
import dev.cbui.gui.onyx.Onyx;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** The emote wheel: eight places, each with your own character doing it. Let the key go, or click, to play one. */
public final class EmoteWheel extends GuiScreen {
  private static final float RING = 176, BUBBLE = 54, DEAD = 46;
  private final EmotesModule module;
  private final Emote[] emotes = new Emote[EmotesModule.SLOTS];
  private final float[] glow = new float[EmotesModule.SLOTS];
  private final long opened = System.currentTimeMillis();
  private long last;
  private int hovered = -1, page, pages = 1;
  /** Tapped instead of held: the wheel stays open until a click. */
  private boolean tapped;

  EmoteWheel(EmotesModule module) {
    this.module = module;
    fill();
  }

  /** Page 0 is what the card's places say, the pages after it hold every other emote. */
  private void fill() {
    java.util.List<Emote> rest = new java.util.ArrayList<>(Emotes.all());
    for (int i = 0; i < emotes.length; i++) {
      emotes[i] = module.slot(i);
      rest.remove(emotes[i]);
    }
    pages = 1 + (rest.size() + emotes.length - 1) / emotes.length;
    page = (page % pages + pages) % pages;
    if (page > 0) for (int i = 0; i < emotes.length; i++) {
      int at = (page - 1) * emotes.length + i;
      emotes[i] = at < rest.size() ? rest.get(at) : null;
    }
  }

  @Override public void handleMouseInput() {
    int turned = Mouse.getEventDWheel();
    if (turned != 0) {
      page += turned < 0 ? 1 : -1;
      fill();
    }
    super.handleMouseInput();
  }

  /** The place under this point (Onyx units from the middle), or -1. */
  private int at(float x, float y) {
    if (x * x + y * y <= DEAD * DEAD) return -1;
    double a = Math.atan2(y, x) + Math.PI / 2 + Math.PI / EmotesModule.SLOTS;
    int i = (int) Math.floor((a + Math.PI * 2) % (Math.PI * 2) / (Math.PI * 2 / EmotesModule.SLOTS)) % EmotesModule.SLOTS;
    return emotes[i] == null ? -1 : i;
  }

  private static float angle(int i) {
    return (float) (Math.PI * 2 * i / EmotesModule.SLOTS - Math.PI / 2);
  }

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    try {
      draw(mouseX, mouseY);
    } catch (Throwable error) {
      Emotes.preview = null;
      Onyx.recover();
      Cbui.reportOnce("emote wheel", error);
      mc.displayGuiScreen(null);
    }
  }

  private void draw(int mouseX, int mouseY) {
    long now = System.currentTimeMillis();
    float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f), in = Math.min(1, (now - opened) / 140f);
    last = now;
    in = in * in * (3 - 2 * in);
    Onyx.begin(Onyx.OVERLAY);
    Onyx.Theme th = Onyx.theme();
    float cx = Onyx.width() / 2, cy = Onyx.height() / 2, toGui = 1 / Onyx.unitsPerGui();
    float px = Onyx.units(mouseX, Onyx.OVERLAY) - cx, py = Onyx.units(mouseY, Onyx.OVERLAY) - cy, ring = RING * (0.82f + 0.18f * in);
    hovered = at(px, py);
    Onyx.rect(0, 0, Onyx.width(), Onyx.height(), Onyx.fade(0x70000000, in));
    for (int i = 0; i < emotes.length; i++) {
      if (emotes[i] == null) continue;
      glow[i] += ((i == hovered ? 1 : 0) - glow[i]) * Math.min(1, dt * 18);
      float x = cx + (float) Math.cos(angle(i)) * ring, y = cy + (float) Math.sin(angle(i)) * ring, r = BUBBLE + 6 * glow[i];
      Onyx.circle(x, y, r, Onyx.fade(Onyx.mix(0xC0101014, 0xE02A2A33, glow[i]), in));
      Onyx.ring(x, y, r, 1.5f, Onyx.fade(Onyx.mix(0x30FFFFFF, 0xFFFFFFFF, glow[i]), in));
    }
    Onyx.end();
    // the figures, in the game's own GUI units
    if (mc.thePlayer != null && in > 0.5f) {
      GlStateManager.enableDepth();
      GlStateManager.depthMask(true);
      GlStateManager.color(1, 1, 1, 1);
      try {
        for (int i = 0; i < emotes.length; i++) {
          if (emotes[i] == null) continue;
          float x = (cx + (float) Math.cos(angle(i)) * ring) * toGui, y = (cy + (float) Math.sin(angle(i)) * ring) * toGui;
          int size = Math.max(4, Math.round((38 + 5 * glow[i]) * toGui));
          // a still figure shows its best moment, the one pointed at plays
          Emote e = emotes[i];
          long at = i == hovered ? (now - opened) % (long) (e.length * 1000 + (e.loop ? 0 : 400)) : (long) (e.length * 1000 * STILL);
          Emotes.preview = new Emotes.Play(e, dev.cbui.render.ReplayClock.hudMillis() - Math.max(230, at));
          GuiInventory.drawEntityOnScreen(Math.round(x), Math.round(y + size * (0.95f - e.lift())), size, -size * 0.6f, -size * 0.1f, mc.thePlayer);
        }
      } finally {
        Emotes.preview = null;
      }
    }
    Onyx.begin(Onyx.OVERLAY);
    String name = hovered < 0 ? "Emotes" : emotes[hovered].name;
    Onyx.centred(name, cx, cy - 16, 22, true, Onyx.fade(0xFFFFFFFF, in));
    Onyx.centred(hovered < 0 ? "Point at one" : tapped ? "Click to play" : "Let go to play", cx, cy + 12, 12.5f, false, Onyx.fade(0xFFB8B8C0, in));
    if (pages > 1) Onyx.centred("Scroll for more  " + (page + 1) + "/" + pages, cx, cy + RING + BUBBLE + 26, 12.5f, false, Onyx.fade(0xFFB8B8C0, in));
    Onyx.end();
  }

  /** Where in an emote its still picture is taken, as a part of its length. */
  private static final float STILL = 0.4f;

  @Override public void updateScreen() {
    int code = module.keyCode();
    boolean down = dev.cbui.input.Keys.down(code);
    if (down || tapped) return;
    if (System.currentTimeMillis() - opened < 250) tapped = true;
    else if (hovered >= 0) choose(hovered);
    else mc.displayGuiScreen(null);
  }

  private void choose(int i) {
    mc.displayGuiScreen(null);
    module.play(emotes[i]);
  }

  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    float scale = Onyx.unitsPerGui();
    int i = at(mouseX * scale - width * scale / 2, mouseY * scale - height * scale / 2);
    if (button == 0 && i >= 0) choose(i);
    else mc.displayGuiScreen(null);
  }

  @Override protected void keyTyped(char c, int key) {
    if (key == Keyboard.KEY_ESCAPE || tapped && key == module.keyCode()) mc.displayGuiScreen(null);
    else if (c >= '1' && c <= '8' && emotes[c - '1'] != null) choose(c - '1');
  }

  @Override public boolean doesGuiPauseGame() {
    return false;
  }
}
