package dev.cbui.hud;

import dev.cbui.font.Fonts;
import net.minecraft.client.gui.FontRenderer;
import dev.cbui.render.Chroma;
import dev.cbui.render.Draw;
import dev.cbui.render.Shapes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;

/**
 * One HUD element (CPS, FPS, keystrokes...): a named box with an anchor on the screen, an offset, a
 * scale and a list of editable settings.
 *
 * <p>Subclasses report the size of their <em>content</em> with {@link #size} and draw it in content
 * coordinates (0,0 to content width/height). This class adds the shared box frame:
 * padding, a flat rounded translucent background, an optional border, and the text helpers that
 * give every module the same font, colour and shadow. {@link #renderBox} draws the whole box at the
 * current origin; {@link #renderAt} places and scales it, so the HUD and the editor's previews draw
 * exactly the same thing.
 */
public abstract class AbstractHudModule {
  private static final String HOLD = "Hold to show";

  /** Whether a key row is a box's "Hold to show"; several boxes may share one key there. */
  public static boolean isHold(Setting.Key row) {
    return row.name().equals(HOLD);
  }

  public static final float MIN_SCALE = .5f, MAX_SCALE = 2f;
  protected final Minecraft mc = Minecraft.getMinecraft();
  private final String name;
  private final List<Setting<?>> settings = new ArrayList<>();
  /** Settings every module shares; they come after a module's own settings in the menu. */
  private final java.util.Set<Setting<?>> common =
      java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Setting<?>, Boolean>());
  private boolean enabled;
  /** False hides the box on the HUD while the module itself stays on (it keeps working, just isn't drawn). */
  private boolean hudVisible = true;
  private Anchor anchor;
  private float offsetX, offsetY, contentWidth, contentHeight, scale = 1;
  private final Anchor defaultAnchor;
  private final float defaultX, defaultY;
  /** True while the hold key is down: the box's visibility is flipped. Never saved; {@link #hudVisible} keeps the real value. */
  private boolean held;
  /** The hold key's code (0 = none), mirrored from {@link HoldKeys} so the per-frame check is a field read. */
  private int holdCode;
  /** Second key next to the on/off switch: with one, the box shows only while it is held (HudManager.updateHolds). */
  private final Setting.Key holdKey =
      add(new Setting.Key(HOLD, 0, "With a key here the box shows only while you hold it"));
  protected final Setting.Toggle background =
      grouped("Background", add(new Setting.Toggle("Background", true, "")));
  protected final Setting.Color backgroundColor =
      grouped("Background", adv(new Setting.Color("Background color", 0x6F000000, "")));
  protected final Setting.Slider radius =
      grouped("Background", adv(new Setting.Slider("Corner radius", 2, 0, 8, .5f, "")));
  protected final Setting.Slider padding =
      grouped("Background", adv(new Setting.Slider("Padding", 4, 0, 10, .5f, "")));
  protected final Setting.Toggle border = grouped("Border", adv(new Setting.Toggle("Border", false, "")));
  protected final Setting.Color borderColor = grouped("Border", adv(new Setting.Color("Border color", 0x9F8641D5, "")));
  protected final Setting.Slider borderWidth =
      grouped("Border", adv(new Setting.Slider("Border width", 1, .5f, 4, .5f, "")));
  protected final Setting.Toggle chromaBorder =
      grouped("Border", adv(new Setting.Toggle("Chroma border", false, "")));
  protected final Setting.Color textColor = grouped("Text", add(new Setting.Color("Text color", 0xFFFFFFFF, "")));
  protected final Setting.Toggle chromaText =
      grouped("Text", add(new Setting.Toggle("Chroma text", false, "")));
  protected final Setting.Choice chromaStyle =
      grouped("Text", adv(Setting.tip(new Setting.Choice("Chroma style", Chroma.STYLES[0], Chroma.STYLES), Chroma.HINT)));
  protected final Setting.Slider chromaSpeed =
      grouped("Text", adv(new Setting.Slider("Chroma speed", 4, 1, 10, 1, "")));
  protected final Setting.Toggle textShadow = grouped("Text", adv(new Setting.Toggle("Text shadow", true, "")));
  protected final Setting.Toggle minecraftFont =
      grouped("Text", adv(new Setting.Toggle("Minecraft font", true, "Off: the smooth Roboto font")));

  /** Puts a setting under a menu heading; returns it so declarations stay one expression. */
  protected static <S extends Setting<?>> S grouped(String group, S setting) {
    setting.setGroup(group);
    return setting;
  }

  protected AbstractHudModule(
      String name, boolean enabled, Anchor anchor, float x, float y, float width, float height) {
    this.name = name;
    this.enabled = enabled;
    this.anchor = this.defaultAnchor = anchor;
    this.offsetX = this.defaultX = x;
    this.offsetY = this.defaultY = y;
    this.contentWidth = width;
    this.contentHeight = height;
    common.addAll(settings);
    Setting.showWhen(chromaStyle, this::chromaOn);
    Setting.showWhen(chromaSpeed, this::chromaOn);
    holdCode = HoldKeys.get(name);
    holdKey.bind(new Setting.Key.Binding() {
      @Override public int get() { return holdCode; }
      @Override public void set(int key) {
        holdCode = key;
        HoldKeys.set(AbstractHudModule.this.name, key);
      }
    });
  }

  protected final <T extends Setting<?>> T add(T setting) {
    settings.add(setting);
    return setting;
  }

  /** A setting that only matters for fine tuning: shown under "More options". */
  protected final <T extends Setting<?>> T adv(T setting) {
    setting.markAdvanced();
    return add(setting);
  }

  /**
   * Folds every row of these groups (2026-12-09): a group with no row left up front shows as one closed dropdown line
   * in the menu. Call at the end of the constructor.
   */
  protected final void fold(String... groups) {
    for (Setting<?> s : settings) {
      if (common.contains(s)) continue;
      for (String g : groups) if (g.equals(s.group())) s.markAdvanced();
    }
  }

  /** Folds these rows (by name) behind their group's "+ more" line. */
  protected final void foldRows(String... names) {
    for (Setting<?> s : own(names)) s.markAdvanced();
  }

  /** Moves these rows (by name) under another heading. */
  protected final void regroup(String group, String... names) {
    for (Setting<?> s : own(names)) s.setGroup(group);
  }

  /** These rows (by name) are listed only while the switch named {@code toggle} is on (their values are kept either way). */
  protected final void shownWith(String toggle, String... names) {
    Setting<?> sw = null;
    for (Setting<?> s : settings) if (!common.contains(s) && s.name().equals(toggle) && s instanceof Setting.Toggle) sw = s;
    if (sw == null) return;
    final Setting.Toggle on = (Setting.Toggle) sw;
    for (Setting<?> s : own(names)) Setting.showWhen(s, on::get);
  }

  private List<Setting<?>> own(String... names) {
    List<Setting<?>> out = new ArrayList<>();
    for (Setting<?> s : settings) {
      if (common.contains(s)) continue;
      for (String n : names) if (n.equals(s.name())) out.add(s);
    }
    return out;
  }

  /** What the menu shows first: this module's own settings, then the shared basics (background, text colour). */
  public List<Setting<?>> basicSettings() {
    List<Setting<?>> out = new ArrayList<>();
    // the hold key sits right under the on/off switch and the scale
    if (hasHud()) out.add(holdKey);
    for (Setting<?> s : settings()) if (!s.isAdvanced() && !common.contains(s) && s.shown()) out.add(s);
    // a module without a HUD box has no use for the box's background/border/text settings
    if (hasHud()) for (Setting<?> s : settings()) if (!s.isAdvanced() && common.contains(s) && s != holdKey && s.shown()) out.add(s);
    return out;
  }

  /** Fine-tuning settings, revealed by "More options". */
  public List<Setting<?>> advancedSettings() {
    List<Setting<?>> out = new ArrayList<>();
    for (Setting<?> s : settings()) if (s.isAdvanced() && (hasHud() || !common.contains(s)) && s.shown()) out.add(s);
    return out;
  }

  /** False hides the module's card in the menu (its settings live on another card, or it was merged into one). */
  public boolean visible() {
    return true;
  }

  /** Takes another module's setting onto this card (merged cards, see BridgeModule.embedInto). */
  public final void adopt(Setting<?> setting) {
    add(setting);
  }

  /** True for the box rows every module carries (hold key, background, border, text). */
  public final boolean isCommon(Setting<?> setting) {
    return common.contains(setting);
  }

  /**
   * Called once per client tick while the module is enabled; compute values here, not in {@link
   * #draw}.
   */
  public void tick() {}

  /** Native path: places, scales and draws the box using CBUI's anchor/offset layout. */
  public final void render(ScaledResolution resolution, float partialTicks, boolean editor) {
    float[] b = bounds(resolution);
    if (!editor
        && (b[0] >= resolution.getScaledWidth()
            || b[1] >= resolution.getScaledHeight()
            || b[0] + b[2] <= 0
            || b[1] + b[3] <= 0)) return;
    renderAt(b[0], b[1], scale, partialTicks, editor);
  }

  /** Draws the box with its top-left corner at (x, y) in GUI units at the given scale. */
  public final void renderAt(float x, float y, float scale, float partialTicks, boolean editor) {
    GlStateManager.pushMatrix();
    try {
      GlStateManager.translate(x, y, 0);
      GlStateManager.scale(scale, scale, 1);
      dev.cbui.font.LukaFontRenderer.moduleScale = scale; // the smooth font keeps its shadow one screen pixel at any size
      renderBox(partialTicks, editor);
    } finally {
      dev.cbui.font.LukaFontRenderer.moduleScale = 1F;
      GlStateManager.popMatrix();
    }
  }

  /** Draws background, border and content with the box's top-left corner at the current origin. */
  public final void renderBox(float partialTicks, boolean editor) {
    float w = width(), h = height();
    if (w <= 0 || h <= 0) return;
    if (!editor && (!shownOnHud() || nothingToShow())) return;
    GlStateManager.color(1, 1, 1, 1);
    GlStateManager.enableBlend();
    if (background.get()) Draw.rounded(0, 0, w, h, radius.get(), backgroundColor.get());
    if (border.get() && framed()) edge(0, 0, w, h, radius.get(), 1);
    float p = pad();
    GlStateManager.pushMatrix();
    try {
      GlStateManager.translate(p, p, 0);
      draw(partialTicks, editor);
    } finally {
      GlStateManager.popMatrix();
      GlStateManager.color(1, 1, 1, 1);
    }
  }

  /** Draws the content; (0,0) is the content's top-left corner, inside the padding. */
  protected abstract void draw(float partialTicks, boolean editor);

  /** True when the module has no content right now (e.g. no active potion effects): the box is then not drawn outside the editor. */
  protected boolean nothingToShow() {
    return false;
  }

  /** False for switches without an on-screen box (e.g. GUI blur): not shown in any HUD editor. */
  public boolean hasHud() {
    return true;
  }

  /** False for modules whose own artwork fills the box edge to edge (keystrokes, scoreboard). */
  protected boolean padded() {
    return true;
  }

  /** Whether the border goes around the whole box, not only around the parts the module frames itself. */
  protected boolean framed() {
    return true;
  }

  protected final float pad() {
    return padded() ? padding.get() : 0;
  }

  public float[] bounds(ScaledResolution r) {
    return LayoutMath.bounds(
        anchor, offsetX, offsetY, width(), height(), scale, r.getScaledWidth(), r.getScaledHeight());
  }

  public String name() {
    return name;
  }

  /** The name the HUD editor shows. */
  public String label() {
    return name;
  }

  /** The player's own switch (what is saved and shown in the menu). */
  public boolean userEnabled() {
    return enabled;
  }

  private long blockedVersion = -2;
  private boolean blocked;

  /** True while the server has switched this mod off (server mod APIs); the player's own setting is kept. */
  public boolean serverBlocked() {
    long version = dev.cbui.server.ServerRulesBridge.cachedVersion();
    if (version != blockedVersion) {
      blockedVersion = version;
      blocked = dev.cbui.server.ServerRulesBridge.moduleBlocked(name);
    }
    return blocked;
  }

  /** Whether the module is in effect: the player's switch, unless the server has disabled this mod. */
  public boolean enabled() {
    return enabled && !serverBlocked();
  }

  public void enabled(boolean value) {
    enabled = value;
  }

  public boolean hudVisible() {
    return hudVisible;
  }

  public void hudVisible(boolean value) {
    hudVisible = value;
  }

  /** Whether the box is drawn right now: the saved visibility, flipped while the hold key is down. */
  public boolean shownOnHud() {
    return hudVisible != held;
  }

  /** The hold key's code (0 = none; mouse buttons are -100 + button). Modules without a box have none. */
  public int holdKeyCode() {
    return hasHud() ? holdCode : 0;
  }

  public boolean held() {
    return held;
  }

  /** Called by the HUD every frame with whether the hold key is down; returns true when that changed. */
  public boolean held(boolean down) {
    if (held == down) return false;
    held = down;
    return true;
  }

  /** Re-anchors to the screen region (3x3 grid) the box centre is in, keeping it exactly where it is. */
  public void reanchor(ScaledResolution r) {
    float[] b = bounds(r);
    int sw = r.getScaledWidth(), sh = r.getScaledHeight();
    float cx = b[0] + b[2] / 2, cy = b[1] + b[3] / 2;
    int col = cx < sw / 3f ? 0 : cx < sw * 2f / 3f ? 1 : 2;
    int row = cy < sh / 3f ? 0 : cy < sh * 2f / 3f ? 1 : 2;
    Anchor target = Anchor.values()[row * 3 + col];
    if (target == anchor) return;
    float[] base = LayoutMath.bounds(target, 0, 0, width(), height(), scale, sw, sh);
    anchor = target;
    offsetX = b[0] - base[0];
    offsetY = b[1] - base[1];
  }

  public Anchor anchor() {
    return anchor;
  }

  public void anchor(Anchor value) {
    anchor = value;
  }

  public float offsetX() {
    return offsetX;
  }

  public float offsetY() {
    return offsetY;
  }

  public void offset(float x, float y) {
    offsetX = x;
    offsetY = y;
  }

  /** Unscaled box width: content plus padding on both sides. */
  public float width() {
    return contentWidth <= 0 ? 0 : contentWidth + 2 * pad();
  }

  /** Unscaled box height: content plus padding on both sides. */
  public float height() {
    return contentHeight <= 0 ? 0 : contentHeight + 2 * pad();
  }

  protected final float contentWidth() {
    return contentWidth;
  }

  protected final float contentHeight() {
    return contentHeight;
  }

  /** Sets the content size (the box adds the padding). */
  protected void size(float w, float h) {
    contentWidth = w;
    contentHeight = h;
  }

  public float scale() {
    return scale;
  }

  public void scale(float value) {
    scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, value));
  }

  public List<Setting<?>> settings() {
    return Collections.unmodifiableList(settings);
  }

  public void resetLayout() {
    anchor = defaultAnchor;
    offsetX = defaultX;
    offsetY = defaultY;
    scale = 1f;
  }

  public void resetSettings() {
    for (Setting<?> setting : settings) setting.reset();
  }

  // ---- shared text helpers: one font, one colour, one shadow rule for every module ----

  /** Chroma colour for the current time and place in the box, in the module's style; keeps the alpha of {@code argb}. */
  protected final int chroma(int argb, float x, float y) {
    return Chroma.color(chromaStyle.get(), 12000f / chromaSpeed.get(), argb, x, y, 0.75f);
  }

  /** The module's border around a box, in its colour or in chroma. */
  protected final void edge(float x1, float y1, float x2, float y2, float r, float alpha) {
    int c = borderColor.get();
    c = Math.round((c >>> 24) * alpha) << 24 | c & 0xFFFFFF;
    if (c >>> 24 == 0) return;
    final int argb = c;
    if (chromaBorder.get()) Shapes.roundedOutline(x1, y1, x2, y2, r, borderWidth.get(), (px, py) -> chroma(argb, px, py));
    else Shapes.roundedOutline(x1, y1, x2, y2, r, borderWidth.get(), argb);
  }

  /** Whether anything on the box is in chroma, so the style and speed rows mean something. */
  protected boolean chromaOn() {
    return chromaText.get() || chromaBorder.get() && border.get();
  }

  /** Text whose letters each have their own chroma colour. Letters under a colour code of their own keep it. */
  private float letters(String text, float x, float y, int color) {
    String format = "";
    boolean own = false;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '\u00a7' && i + 1 < text.length()) {
        char code = Character.toLowerCase(text.charAt(++i));
        if (code == 'r') { format = ""; own = false; }
        else if (code >= '0' && code <= '9' || code >= 'a' && code <= 'f') { format = "\u00a7" + code; own = true; }
        else format += "\u00a7" + code;
        continue;
      }
      String letter = format + c;
      x = next(letter, x, plain(letter, x, y, own ? color : chroma(color, x, y)));
    }
    return x;
  }

  /** Where the text after this piece starts. The smooth font's own end is exact, its width is rounded up. */
  protected final float next(String piece, float x, float end) {
    return useVanilla() ? x + textWidth(piece) : end;
  }

  protected final float text(String text, float x, float y, int color) {
    if (chromaText.get() && color == textColor.get()) {
      if (Chroma.byLetter(chromaStyle.get())) return letters(text, x, y, color);
      color = chroma(color, x, y);
    }
    return plain(text, x, y, color);
  }

  /** Text in one colour, never in chroma. */
  protected final float plain(String text, float x, float y, int color) {
    if (useVanilla()) {
      FontRenderer font = mc.fontRendererObj;
      return textShadow.get() ? font.drawStringWithShadow(text, x, y, color) : font.drawString(text, x, y, color, false);
    }
    boolean was = dev.cbui.font.LukaFontRenderer.moduleRoboto;
    dev.cbui.font.LukaFontRenderer.moduleRoboto = true;
    try {
      return textShadow.get()
          ? Fonts.regular().drawStringWithShadow(text, x, y, color)
          : Fonts.regular().drawString(text, x, y, color);
    } finally {
      dev.cbui.font.LukaFontRenderer.moduleRoboto = was;
    }
  }

  /**
   * The module's own "Minecraft font" switch decides (2026-12-03: it used to be overridden by the client font, so
   * switching it off did nothing for players on the Minecraft client font).
   */
  private boolean useVanilla() {
    return minecraftFont.get() && mc.fontRendererObj != null;
  }

  protected final int textWidth(String text) {
    if (useVanilla()) return mc.fontRendererObj.getStringWidth(text);
    boolean was = dev.cbui.font.LukaFontRenderer.moduleRoboto;
    dev.cbui.font.LukaFontRenderer.moduleRoboto = true;
    try {
      return Fonts.regular().getStringWidth(text);
    } finally {
      dev.cbui.font.LukaFontRenderer.moduleRoboto = was;
    }
  }

  /** Height of one text row (the shadow fits inside it). */
  protected final int lineHeight() {
    if (useVanilla()) return mc.fontRendererObj.FONT_HEIGHT;
    boolean was = dev.cbui.font.LukaFontRenderer.moduleRoboto;
    dev.cbui.font.LukaFontRenderer.moduleRoboto = true;
    try {
      return Fonts.regular().lineHeight();
    } finally {
      dev.cbui.font.LukaFontRenderer.moduleRoboto = was;
    }
  }

  /** Distance between the tops of two text rows. */
  protected final int lineStep() {
    return lineHeight() + 1;
  }

  /** Content height of {@code lines} stacked text rows. */
  protected final float linesHeight(int lines) {
    return lines <= 0 ? 0 : lines * lineHeight() + (lines - 1) * (lineStep() - lineHeight());
  }

  /** One line of text centered horizontally in the content area. */
  protected void centered(String text, float y) {
    text(text, (contentWidth - textWidth(text)) / 2f, y, textColor.get());
  }
}
