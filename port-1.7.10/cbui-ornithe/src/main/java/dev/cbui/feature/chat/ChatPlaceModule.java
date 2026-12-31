package dev.cbui.feature.chat;

import dev.cbui.Cbui;
import dev.cbui.feature.Features;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.MathHelper;

/**
 * Where the chat stands: its box in the HUD editor. Moving it moves the game's own chat, and its size is the game's own chat
 * scale, so Options &gt; Chat Settings shows the same value. The switch and the settings are the Chat card's.
 */
public final class ChatPlaceModule extends AbstractHudModule {
  public static final String NAME = "Chat place";
  /** Under the chat, from the bottom of the screen, and left of it: the game's own place. */
  private static final int LEFT = 2, UNDER = 28, LINE = 9;
  private static volatile ChatPlaceModule instance;

  /** True once the game's own options are read: a saved size from before that must not go over them. */
  private boolean ready;
  /** The chat's own options were changed here: lines are wrapped again and options.txt written a little later. */
  private boolean changed;
  private int quiet;

  public ChatPlaceModule() {
    super(NAME, true, Anchor.BOTTOM_LEFT, 0, -26, 324, 90);
    background.setDefault(false);
    instance = this;
  }

  public static ChatPlaceModule get() { return instance; }

  @Override public String label() { return "Chat"; }
  @Override public boolean visible() { return false; }

  // ---- the Chat card's switch ----

  private static ChatModule card() { return Features.get(ChatModule.class); }
  @Override public boolean userEnabled() { return card() == null || card().userEnabled(); }
  @Override public boolean enabled() { return card() == null || card().enabled(); }
  @Override public void enabled(boolean value) { if (ready && card() != null) card().enabled(value); }

  /** Only the key to show it with: how it looks is on the Chat card. */
  @Override public List<Setting<?>> settings() {
    List<Setting<?>> all = super.settings();
    return all.isEmpty() ? all : Collections.<Setting<?>>singletonList(all.get(0));
  }

  // ---- size ----

  private GameSettings options() { return mc.gameSettings; }

  @Override public float scale() {
    return options() == null ? 1 : Math.max(0.1f, options().chatScale);
  }

  @Override public void scale(float value) {
    if (!ready || options() == null) return;
    float now = Math.round(Math.max(MIN_SCALE, Math.min(MAX_SCALE, value)) * 100) / 100f;
    if (now == options().chatScale) return;
    options().chatScale = now;
    change();
  }

  @Override public void resetLayout() {
    super.resetLayout();
    scale(1);
  }

  /** The chat's lines have to be wrapped again, and options.txt written. */
  void change() {
    changed = true;
    quiet = 0;
  }

  /** Writes the game's options after a change; called when a menu saves. */
  public static void save() {
    ChatPlaceModule m = instance;
    if (m == null || !m.changed || m.options() == null) return;
    m.changed = false;
    if (m.mc.ingameGUI != null) m.mc.ingameGUI.getChatGUI().refreshChat();
    m.options().saveOptions();
  }

  /** Once a tick, also with chat switched off. */
  public static void endTick() {
    ChatPlaceModule m = instance;
    if (m == null || m.options() == null) return;
    m.ready = true;
    m.measure();
    if (m.changed && ++m.quiet > 10) save();
  }

  /** With a box behind the lines the chat reaches 4 pixels past its text. */
  private static boolean boxed() {
    ChatModule look = card();
    return look == null || look.vanillaBox() || look.box.get();
  }

  /** As large as the chat gets with the present settings while playing: the longest line and the most lines. */
  private void measure() {
    float s = scale(); // the game's chat scale, which Minecraft's own chat settings change too
    super.scale(s);
    size(MathHelper.ceiling_float_int(net.minecraft.client.gui.GuiNewChat.calculateChatboxWidth(options().chatWidth) / s) + (boxed() ? 4 : 0),
        Math.max(1, net.minecraft.client.gui.GuiNewChat.calculateChatboxHeight(options().chatHeightUnfocused) / LINE) * LINE);
  }

  // ---- place ----

  private float moveX, moveY;

  /** How far the chat is from the game's own place, in GUI units; asked every frame. */
  public void place(ScaledResolution r, int openLines) {
    if (contentWidth() <= 0) measure();
    int h = r.getScaledHeight();
    if (anchor() == Anchor.BOTTOM_LEFT && offsetX() == 0 && offsetY() == -26) { moveX = moveY = 0; return; }
    float[] b = bounds(r);
    moveX = b[0] - LEFT;
    moveY = b[1] + b[3] - (h - UNDER);
    // the open chat is higher: near the top of the screen it comes down as far as it has to
    float top = h - UNDER + moveY - openLines * LINE * scale();
    if (openLines > 0 && top < 2) moveY += Math.min(2 - top, UNDER - 16 - moveY);
  }

  public float moveX() { return moveX; }
  public float moveY() { return moveY; }

  /** Whether the chat is not to be drawn: its box is hidden and nobody is typing, or the HUD editor shows its own. */
  public boolean away(boolean typing) {
    return !typing && !shownOnHud() || dev.cbui.hud.HudManager.editing();
  }

  // ---- the HUD editor's sample ----

  @Override protected boolean nothingToShow() { return true; } // the game draws the chat itself
  @Override protected boolean padded() { return false; }

  /** From the bottom up. */
  private static final String[] LINES = {"\u00a77This box is the most room your chat can take", "\u00a7aRowan\u00a7f: one more?", "Steve joined the game",
      "\u00a77[MVP] Alex\u00a7f: gg, that last fight on the bridge was really close", "\u00a7eMoss\u00a7f: gg", "\u00a7bJuniper\u00a7f: who has the bed", "\u00a7aRowan\u00a7f: defending, two are coming over mid",
      "Alex joined the game", "\u00a7eMoss\u00a7f: hi", "\u00a7bJuniper\u00a7f: ready when you are"};

  @Override protected void draw(float partialTicks, boolean editor) {
    if (!editor) return;
    FontRenderer font = mc.fontRendererObj;
    int w = Math.round(contentWidth()), bottom = Math.round(contentHeight()), most = bottom / LINE;
    int box = Math.round((options() == null ? 1 : options().chatOpacity * 0.9f + 0.1f) * 127) << 24;
    ChatModule look = card();
    if (look != null && !look.vanillaBox()) box = look.box.get() ? look.lineColor(box) : 0;
    for (int i = 0; i < most; i++) {
      int y = bottom - i * LINE;
      if (box >>> 24 != 0) Gui.drawRect(0, y - LINE, w, y, box);
      font.drawStringWithShadow(font.trimStringToWidth(LINES[i % LINES.length], Math.max(10, w)), 0, y - 8, 0xFFFFFF);
    }
  }

  // ---- the game's own chat options, for the Chat card ----

  /** Sliders over Minecraft's own chat options (Options &gt; Chat Settings), kept in options.txt. */
  public List<Setting<?>> gameRows() {
    List<Setting<?>> out = new java.util.ArrayList<>();
    if (options() == null) return out;
    out.add(new Option("Size (%)", 100, 50, 200, 5, "Also in the HUD editor and in Minecraft's chat settings") {
      @Override float read() { return options().chatScale * 100; }
      @Override void write(float v) { options().chatScale = v / 100; }
    });
    out.add(new Option("Width", 320, 40, 640, 10, "") {
      @Override float read() { return options().chatWidth * 280 + 40; }
      @Override void write(float v) { options().chatWidth = (v - 40) / 280; }
    });
    out.add(new Option("Height", 90, 20, 360, 10, "") {
      @Override float read() { return options().chatHeightUnfocused * 160 + 20; }
      @Override void write(float v) { options().chatHeightUnfocused = (v - 20) / 160; }
    });
    out.add(new Option("Height while typing", 180, 20, 360, 10, "") {
      @Override float read() { return options().chatHeightFocused * 160 + 20; }
      @Override void write(float v) { options().chatHeightFocused = (v - 20) / 160; }
    });
    out.add(new Option("Opacity (%)", 100, 10, 100, 5, "") {
      @Override float read() { return options().chatOpacity * 90 + 10; }
      @Override void write(float v) { options().chatOpacity = (v - 10) / 90; }
    });
    return out;
  }

  private abstract class Option extends Setting.Slider {
    private boolean live;

    Option(String name, float value, float min, float max, float step, String tip) {
      super(name, value, min, max, step, tip);
      setGroup("Size");
      try { super.set(read()); } catch (Throwable error) { Cbui.reportOnce("chat options", error); }
      live = true;
    }

    abstract float read();
    abstract void write(float v);

    @Override public void set(Float value) {
      super.set(value);
      if (!live) return;
      write(get());
      measure();
      change();
    }
  }
}
