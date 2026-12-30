package dev.cbui.hud.module;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;

/**
 * Shared base for single-line text modules. The label is replaced on the tick; the box is at least
 * as wide as the sample text (so it does not jitter as digits change) and is resized only when the
 * label's width changes. The drawn strings and their widths are built when the label or the look
 * changes, never per frame.
 */
abstract class LabelModule extends AbstractHudModule {
  /** In a label: a line between two parts, drawn as one (the "|" of the game's font has a hole in the middle). */
  static final char LINE = '\u2502';
  /** Room on each side of that line. */
  private static final float LINE_GAP = 3;

  static final String BRACKETS_OFF = "Off", BRACKETS_ALWAYS = "Always", BRACKETS_NO_BOX = "When background is off";

  /**
   * The usual client option: the text in square brackets, like [120 FPS]. "When background is off" draws the plain text
   * (no shadow) when the module has its box, and the bracketed text with a shadow, sized to the text, when it has none.
   * Null on modules whose text the player writes in full (toggle sprint).
   */
  protected final Setting.Choice brackets;
  private static final String CENTRE = "Centre", LEFT = "Left", RIGHT = "Right";
  private final Setting.Toggle ownNumbers = grouped("Text", adv(new Setting.Toggle("Own number colour", false,
      "The digits in a colour of their own, also when the rest is in chroma")));
  private final Setting.Color numberColor = Setting.showWhen(grouped("Text", adv(new Setting.Color("Number colour", 0xFFFFFFFF, ""))), ownNumbers::get);
  private final Setting.Choice position = grouped("Text", adv(Setting.tip(new Setting.Choice("Text position", CENTRE, CENTRE, LEFT, RIGHT),
      "Where the text stands when the box is wider than it")));
  private final Setting.Slider smallest = grouped("Text", adv(new Setting.Slider("Smallest width", 0, 0, 200, 1,
      "Give several boxes the same number and they line up")));
  private String sample, label;
  /** What is drawn for the sample and the label: with brackets when the look asks for them. */
  private String sampleShown, labelShown;
  private int sampleWidth = -1, labelWidth = -1;
  /** The look the strings above were built for. */
  private float widest;
  private boolean styled, bracketed, fitText, vanillaFont, noShadow;

  LabelModule(String name, boolean enabled, Anchor anchor, float x, float y, String sample, boolean bracketOption) {
    super(name, enabled, anchor, x, y, 48, 11);
    this.sample = sample;
    brackets = bracketOption
        ? grouped("Text", add(Setting.tip(new Setting.Choice("Brackets", BRACKETS_OFF, BRACKETS_OFF, BRACKETS_ALWAYS, BRACKETS_NO_BOX),
            "Always: [120 FPS]. When background is off: brackets only without the box")))
        : null;
  }

  LabelModule(String name, boolean enabled, Anchor anchor, float x, float y, String sample) {
    this(name, enabled, anchor, x, y, sample, true);
  }

  LabelModule(String name, Anchor anchor, float x, float y, String sample) {
    this(name, false, anchor, x, y, sample);
  }

  /** The text in brackets when the look asks for them (text that already starts with one is left alone). */
  private String wrap(String text) {
    if (text == null || !bracketed || text.startsWith("[")) return text;
    return "[" + text + "]";
  }

  protected final void label(String text) {
    if (text.equals(label) && labelWidth >= 0) return;
    label = text;
    labelWidth = -1;
    resize();
  }

  /** Replaces the sample (the text the box is at least as wide as, and what the HUD editor shows); measured on the next draw. */
  protected final void sample(String text) {
    if (text.equals(sample)) return;
    sample = text;
    sampleWidth = -1;
  }

  /**
   * Reads the look (brackets mode, background, font); true when it changed since the strings were built, which then
   * have to be measured again.
   */
  private boolean style() {
    String mode = brackets == null ? BRACKETS_OFF : brackets.get();
    boolean auto = BRACKETS_NO_BOX.equals(mode), box = background.get();
    boolean b = BRACKETS_ALWAYS.equals(mode) || auto && !box;
    boolean fit = auto && !box;
    boolean font = minecraftFont.get();
    noShadow = auto && box;
    if (styled && b == bracketed && fit == fitText && font == vanillaFont && widest == smallest.get()) return false;
    styled = true;
    bracketed = b;
    fitText = fit;
    vanillaFont = font;
    widest = smallest.get();
    sampleWidth = labelWidth = -1;
    return true;
  }

  /** Recomputes the box; also call when a setting changes the text's width. */
  protected final void resize() {
    style();
    if (sampleWidth < 0) {
      sampleShown = wrap(sample);
      sampleWidth = measure(sampleShown);
    }
    if (label == null) {
      labelShown = sampleShown;
      labelWidth = sampleWidth;
    } else if (labelWidth < 0) {
      labelShown = wrap(label);
      labelWidth = measure(labelShown);
    }
    // without a box the text is the module; with one, the sample keeps the box from jittering
    size(Math.max(smallest.get(), fitText ? labelWidth : Math.max(labelWidth, sampleWidth)), lineHeight());
  }

  /** Colour of the text this frame: the module's text colour unless a subclass colours by value. */
  protected int labelColor() {
    return textColor.get();
  }

  @Override
  protected void draw(float partialTicks, boolean editor) {
    if (style() || sampleWidth < 0 || labelWidth < 0) resize();
    // the editor shows the sample, except when the box is sized to the live text
    boolean sampled = editor && !fitText || label == null;
    String text = sampled ? sampleShown : labelShown;
    float x = (contentWidth() - (sampled ? sampleWidth : labelWidth)) * (LEFT.equals(position.get()) ? 0 : RIGHT.equals(position.get()) ? 1 : .5f);
    int color = labelColor();
    if (noShadow && textShadow.get()) {
      // plain text in its box: no shadow for this one line, the setting itself stays as the player set it
      textShadow.set(false);
      try {
        write(text, x, color);
      } finally {
        textShadow.set(true);
      }
    } else {
      write(text, x, color);
    }
  }

  private int measure(String text) {
    int at = text.indexOf(LINE);
    return at < 0 ? textWidth(text) : textWidth(text.substring(0, at)) + (int) (LINE_GAP * 2) + textWidth(text.substring(at + 1));
  }

  private void write(String text, float x, int color) {
    int at = text.indexOf(LINE);
    if (at < 0) {
      part(text, x, color);
      return;
    }
    String left = text.substring(0, at);
    part(left, x, color);
    // the game's digits end one pixel before their width, so the line sits in the middle of what is seen
    float lx = x + textWidth(left) + LINE_GAP - (minecraftFont.get() ? 1 : 0.5f), bottom = minecraftFont.get() ? 7 : lineHeight() - 2;
    int c = chromaText.get() && color == textColor.get() ? chroma(color, lx, 0) : color;
    org.lwjgl.opengl.GL11.glPushMatrix();
    org.lwjgl.opengl.GL11.glTranslatef(lx, 0, 0); // rectangles snap to whole units, the text beside it does not
    if (textShadow.get()) dev.cbui.render.Draw.rect(1, 1, 2, bottom + 1, c & 0xFF000000 | (c & 0xFCFCFC) >> 2);
    dev.cbui.render.Draw.rect(0, 0, 1, bottom, c);
    org.lwjgl.opengl.GL11.glPopMatrix();
    part(text.substring(at + 1), x + textWidth(left) + LINE_GAP * 2, color);
  }

  /** Text whose digits may have their own colour. A text with colours of its own, or coloured by its value, keeps them. */
  private void part(String text, float x, int color) {
    if (!ownNumbers.get() || color != textColor.get() || text.indexOf('\u00a7') >= 0) {
      text(text, x, 0, color);
      return;
    }
    for (int from = 0, to; from < text.length(); from = to) {
      boolean number = digit(text, from);
      for (to = from + 1; to < text.length() && digit(text, to) == number; ) to++;
      String run = text.substring(from, to);
      x = next(run, x, number ? plain(run, x, 0, numberColor.get()) : text(run, x, 0, color));
    }
  }

  /** A digit, or a point, comma or colon between two. */
  private static boolean digit(String s, int i) {
    char c = s.charAt(i);
    if (c == '.' || c == ',' || c == ':') return i > 0 && i + 1 < s.length() && Character.isDigit(s.charAt(i - 1)) && Character.isDigit(s.charAt(i + 1));
    return Character.isDigit(c);
  }
}
