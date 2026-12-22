package dev.cbui.gui;

import dev.cbui.Cbui;
import dev.cbui.gui.onyx.Onyx;
import dev.cbui.social.CapeArt;
import dev.cbui.social.Feedback;
import dev.cbui.social.LukaNet;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

/**
 * Asked once on the title screen (see Feedback): the FPS before and with luka and a few words, with a hat as thanks. Says that the
 * account name is shared with the text. "No thanks" or Esc and it never comes back.
 */
public final class FeedbackScreen extends GuiScreen {
  private static final float W = 560, H = 456, PAD = 24, SIZE = 14, LINE = 19;
  private static final int LINES = 5;
  /** The window opens by itself, so a click meant for the title screen does not count yet. */
  private static final long GUARD_MS = 700;

  private final GuiScreen parent;
  private final Feedback.Ask ask;
  private final long opened = System.currentTimeMillis();
  private final Map<String, BufferedImage> pictures = new ConcurrentHashMap<String, BufferedImage>();
  private final List<int[]> lines = new ArrayList<int[]>();
  private GuiTextField field;
  private DynamicTexture picture;
  private ResourceLocation hat;
  private int firstLine;
  private boolean closing;
  /** FPS before luka, FPS with luka: digits only. */
  private final String[] fps = {"", ""};
  /** What the keys go to: 0 and 1 the FPS fields, 2 the text. */
  private int focus;

  public FeedbackScreen(GuiScreen parent, Feedback.Ask ask) {
    this.parent = parent;
    this.ask = ask;
    CapeArt.load(ask.hat, pictures, true);
  }

  /** Called while a title screen draws: opens the form when it is due. */
  public static boolean show(GuiScreen title) {
    Feedback.Ask due = Feedback.due();
    if (due == null) return false;
    net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(new FeedbackScreen(title, due));
    return true;
  }

  private static float left() { return (Onyx.width() - W) / 2; }
  private static float top() { return (Onyx.height() - H) / 2; }
  private static float boxY() { return top() + 194; }
  private static float fpsY() { return top() + 142; }
  private static float fpsW() { return (W - 2 * PAD - 24) / 3; }
  private static float fpsX(int i) { return left() + PAD + i * (fpsW() + 12); }
  private static float boxH() { return LINES * LINE + 18; }
  private static float buttonsY() { return top() + H - PAD - 38; }

  @Override public void initGui() {
    Keyboard.enableRepeatEvents(true);
    String text = field == null ? "" : field.getText();
    field = new GuiTextField(47, fontRendererObj, 0, 0, 4000, 12);
    field.setMaxStringLength(ask.max);
    field.setText(text);
    field.setCanLoseFocus(false);
    field.setFocused(true);
  }

  @Override public void onGuiClosed() {
    Keyboard.enableRepeatEvents(false);
    if (picture != null) picture.deleteGlTexture();
    picture = null;
    hat = null;
  }

  @Override public boolean doesGuiPauseGame() { return false; }

  private int length() { return field.getText().trim().replaceAll("\\s+", " ").length(); }

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    drawDefaultBackground();
    try {
      loadPicture();
      Onyx.begin();
      try {
        Onyx.Theme th = Onyx.theme();
        Onyx.panel(th, left(), top(), W, H, th.r);
        if (Feedback.sent()) thanks(th);
        else form(th);
      } finally {
        Onyx.end();
      }
    } catch (Throwable error) {
      Onyx.recover();
      Cbui.reportOnce("feedback screen", error);
      Feedback.decline(ask);
      mc.displayGuiScreen(parent);
    }
  }

  private void form(Onyx.Theme th) {
    float x = left() + PAD, y = top(), w = W - 2 * PAD;
    line("What do you think of luka?", x, y + 22, 24, true, th.text, w - 104);
    line("We're making a video and want to hear from players.", x, y + 56, 14, false, th.muted, w - 104);
    line("Answer and the " + ask.hat.name + " is yours, free.", x, y + 78, 14, true, th.text, w - 104);
    if (hat != null) Onyx.image(hat, x + w - 92, y + 18, 92, 92, 0, 0, 1, 1);

    boolean blink = System.currentTimeMillis() / 500 % 2 == 0;
    for (int i = 0; i < 2; i++) {
      Onyx.text(i == 0 ? "FPS before luka" : "FPS with luka", fpsX(i), fpsY() - 20, 13, false, th.muted);
      Onyx.field(th, fpsX(i), fpsY(), fpsW(), 38, fps[i], "", focus == i, blink);
    }
    Onyx.text("Your boost", fpsX(2), fpsY() - 20, 13, false, th.muted);
    Onyx.text(boost(), fpsX(2), fpsY() + 7, 20, true, th.text);

    float by = boxY(), bh = boxH();
    Onyx.round(x, by, w, bh, th.rs, th.field);
    Onyx.outline(x, by, w, bh, th.rs, 1, focus == 2 ? Onyx.fade(th.accent, 0.6f) : th.line);
    text(th, x + 12, by + 9, focus == 2 && blink);

    int n = length();
    float ny = by + bh + 8;
    String problem = Feedback.problem();
    if (!problem.isEmpty()) Onyx.text(Onyx.fit(problem, 12, false, w - 80), x, ny, 12, false, 0xFFFF8A8A);
    else if (number(0) == 0 || number(1) == 0) Onyx.text("Fill in both FPS numbers, a guess is fine", x, ny, 12, false, th.muted);
    else if (n < ask.min) Onyx.text("At least " + ask.min + " characters", x, ny, 12, false, th.muted);
    Onyx.right(field.getText().length() + " / " + ask.max, x + w, ny, 12, false, th.muted);

    float sy = ny + 25;
    if (closing) {
      Onyx.text("Close without sending? You won't be asked again.", x, sy, 14, true, th.text);
    } else {
      line("Your name (" + ask.name + ") is shared with your feedback.", x, sy, 14, true, th.text, w);
      Onyx.text("People may see both, for example in the video.", x, sy + 19, 12, false, th.muted);
    }

    float ky = buttonsY(), half = (w - 12) / 2;
    Onyx.button(th, x, ky, half, 38, closing ? "Close" : "No thanks", false, Onyx.hover(x, ky, half, 38));
    boolean ready = complete() && !Feedback.sending();
    String label = Feedback.sending() ? "Sending..." : "Send";
    if (ready) Onyx.button(th, x + half + 12, ky, half, 38, label, true, Onyx.hover(x + half + 12, ky, half, 38));
    else {
      Onyx.round(x + half + 12, ky, half, 38, th.rs, Onyx.fade(th.primary, 0.3f));
      Onyx.label(label, x + half + 12, ky, half, 38, 14, true, Onyx.fade(th.primaryText, 0.7f));
    }
  }

  private int number(int i) { return fps[i].isEmpty() ? 0 : Integer.parseInt(fps[i]); }

  private boolean complete() { return number(0) > 0 && number(1) > 0 && length() >= ask.min; }

  /** "+180%" from the two numbers, "-" until both are there. */
  private String boost() {
    if (number(0) == 0 || number(1) == 0) return "-";
    long percent = Math.round((number(1) / (double) number(0) - 1) * 100);
    return (percent > 0 ? "+" : "") + percent + "%";
  }

  /** One line of text; wider than {@code max} it is not bold, then smaller. */
  private static void line(String s, float x, float y, float size, boolean bold, int argb, float max) {
    if (Onyx.width(s, size, bold) > max) bold = false;
    float fit = size;
    while (fit > 9 && Onyx.width(s, fit, bold) > max) fit -= 0.5f;
    Onyx.text(s, x, y + (size - fit) * 0.58f, fit, bold, argb);
  }

  /** The typed text, wrapped, with its selection and the caret; scrolls so the caret stays in view. */
  private void text(Onyx.Theme th, float x, float y, boolean blink) {
    String s = field.getText();
    wrap(s, W - 2 * PAD - 24);
    if (s.isEmpty()) {
      Onyx.text("What do you like? What should be better?", x, y, SIZE, false, th.muted);
      if (blink) Onyx.rect(x, y, 1, SIZE * 1.17f, th.text);
      return;
    }
    int caret = field.getCursorPosition(), from = Math.min(caret, field.getSelectionEnd()), to = Math.max(caret, field.getSelectionEnd());
    int at = lineOf(caret);
    firstLine = Math.max(0, Math.min(Math.max(at - LINES + 1, Math.min(firstLine, at)), Math.max(0, lines.size() - LINES)));
    for (int i = firstLine; i < Math.min(lines.size(), firstLine + LINES); i++) {
      int[] l = lines.get(i);
      float ly = y + (i - firstLine) * LINE;
      int a = Math.max(from, l[0]), b = Math.min(to, l[1]);
      if (a < b) {
        float x0 = Onyx.width(s.substring(l[0], a), SIZE, false), x1 = Onyx.width(s.substring(l[0], b), SIZE, false);
        Onyx.rect(x + x0, ly - 1, x1 - x0, SIZE * 1.17f + 2, Onyx.fade(th.accent, 0.45f));
      }
      Onyx.text(s.substring(l[0], l[1]), x, ly, SIZE, false, th.text);
      if (i == at && blink) Onyx.rect(x + Onyx.width(s.substring(l[0], Math.min(caret, l[1])), SIZE, false), ly, 1, SIZE * 1.17f, th.text);
    }
  }

  /** Splits the text into lines of {start, end}; a line ends after its last space. */
  private void wrap(String s, float width) {
    lines.clear();
    int start = 0;
    while (start < s.length()) {
      int end = start, space = -1;
      float used = 0;
      while (end < s.length()) {
        used += Onyx.width(s.substring(end, end + 1), SIZE, false);
        if (used > width && end > start && s.charAt(end) != ' ') break;
        if (s.charAt(end) == ' ') space = end;
        end++;
      }
      if (end < s.length() && space > start) end = space + 1;
      lines.add(new int[] {start, end});
      start = end;
    }
    if (lines.isEmpty()) lines.add(new int[] {0, 0});
  }

  private int lineOf(int caret) {
    for (int i = 0; i < lines.size(); i++) if (caret < lines.get(i)[1]) return i;
    return lines.size() - 1;
  }

  private void thanks(Onyx.Theme th) {
    float cx = Onyx.width() / 2, y = top(), x = left() + PAD, w = W - 2 * PAD, half = (w - 12) / 2, ky = buttonsY();
    if (hat != null) Onyx.image(hat, cx - 85, y + 34, 170, 170, 0, 0, 1, 1);
    Onyx.centred("Thank you!", cx, y + 222, 26, true, th.text);
    Onyx.centred("The " + ask.hat.name + " is yours. It's under Cosmetics > Hats.", cx, y + 264, 14, false, th.muted);
    Onyx.button(th, x, ky, half, 38, "Done", false, Onyx.hover(x, ky, half, 38));
    Onyx.button(th, x + half + 12, ky, half, 38, "Wear it", true, Onyx.hover(x + half + 12, ky, half, 38));
  }

  private void loadPicture() {
    BufferedImage image = pictures.remove(ask.hat.id);
    if (image == null) return;
    picture = new DynamicTexture(image);
    hat = mc.getTextureManager().getDynamicTextureLocation("luka_feedback_hat", picture);
    mc.getTextureManager().bindTexture(hat);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
  }

  @Override protected void mouseClicked(int mx, int my, int button) {
    if (button != 0 || System.currentTimeMillis() - opened < GUARD_MS) return;
    int hit = 0;
    Onyx.begin();
    try {
      float x = left() + PAD, half = (W - 2 * PAD - 12) / 2, px = Onyx.units(mx), py = Onyx.units(my);
      if (Onyx.inside(px, py, x, buttonsY(), half, 38)) hit = 1;
      else if (Onyx.inside(px, py, x + half + 12, buttonsY(), half, 38)) hit = 2;
      else if (!Feedback.sent() && Onyx.inside(px, py, fpsX(0), fpsY(), fpsW(), 38)) focus = 0;
      else if (!Feedback.sent() && Onyx.inside(px, py, fpsX(1), fpsY(), fpsW(), 38)) focus = 1;
      else if (!Feedback.sent() && Onyx.inside(px, py, x, boxY(), W - 2 * PAD, boxH())) place(px - x - 12, py - boxY() - 9);
    } finally {
      Onyx.end();
    }
    if (hit == 1) {
      if (Feedback.sent()) mc.displayGuiScreen(parent);
      else no();
    } else if (hit == 2) {
      if (Feedback.sent()) {
        LukaNet.equipHat(ask.hat.id);
        mc.displayGuiScreen(parent);
      } else if (complete()) {
        closing = false;
        Feedback.send(ask, field.getText(), number(0), number(1));
      }
    }
  }

  /** Puts the caret where the text was clicked. */
  private void place(float x, float y) {
    focus = 2;
    String s = field.getText();
    if (s.isEmpty() || lines.isEmpty()) return;
    int row = Math.max(0, Math.min(lines.size() - 1, firstLine + (int) (y / LINE)));
    int[] l = lines.get(row);
    int at = l[0];
    while (at < l[1] && Onyx.width(s.substring(l[0], at + 1), SIZE, false) - Onyx.width(s.substring(at, at + 1), SIZE, false) / 2 < x) at++;
    if (at == l[1] && row < lines.size() - 1) at--; // the end of a wrapped line is the start of the next
    field.setCursorPosition(at);
  }

  /** With something typed it asks once more, so a stray key does not throw the text away. */
  private void no() {
    if (Feedback.sending()) return;
    if (!closing && (length() > 0 || number(0) > 0 || number(1) > 0)) {
      closing = true;
      return;
    }
    Feedback.decline(ask);
    mc.displayGuiScreen(parent);
  }

  @Override protected void keyTyped(char c, int key) {
    if (key == Keyboard.KEY_ESCAPE) {
      if (Feedback.sent()) mc.displayGuiScreen(parent);
      else if (System.currentTimeMillis() - opened >= GUARD_MS) no();
      return;
    }
    if (Feedback.sent() || Feedback.sending()) return;
    if (key == Keyboard.KEY_TAB) {
      focus = (focus + (isShiftKeyDown() ? 2 : 1)) % 3;
    } else if (focus == 2) {
      if (field.textboxKeyTyped(c, key)) closing = false;
    } else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
      focus++;
    } else if (key == Keyboard.KEY_BACK) {
      if (!fps[focus].isEmpty()) fps[focus] = fps[focus].substring(0, fps[focus].length() - 1);
    } else if (c >= '0' && c <= '9' && fps[focus].length() < 4 && !(c == '0' && fps[focus].isEmpty())) {
      fps[focus] += c;
      closing = false;
    }
  }
}
