package dev.cbui.feature.chat;

import dev.cbui.feature.ToggleKey;

import dev.cbui.chat.Mentions;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.util.regex.Pattern;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.ResourceLocation;

/**
 * How chat looks and behaves. The card's on/off switch shows or hides chat: off, no chat lines are drawn at all
 * (messages still arrive and are kept). Each look/behaviour option below can be turned
 * off for vanilla behaviour. A server that blocks the mod gives plain vanilla chat (still shown).
 */
public final class ChatModule extends FeatureModule implements Features.Synced {
  /** Vanilla's chat box colour at full chat opacity (Minecraft's chat opacity and fade still scale it). */
  public static final int VANILLA_BOX = 0x7F000000;
  // Saved under "Text shadow" (was "Chat text shadow"; sync() reads the old name once).
  public final Setting.Toggle shadow = grouped("Look", add(new Setting.Toggle("Text shadow", true, "")));
  public final Setting.Toggle smooth = grouped("Look", add(new Setting.Toggle("Smooth chat", true, "")));
  // The box rows of every HUD card, under the same names; the defaults draw vanilla's chat box.
  public final Setting.Toggle box = grouped("Background", add(new Setting.Toggle("Background", true, "")));
  public final Setting.Color boxColor = Setting.showWhen(grouped("Background", add(new Setting.Color(
      "Background color", VANILLA_BOX, "Minecraft's chat opacity still applies on top"))),
      () -> box.get());
  public final Setting.Slider boxRadius = Setting.showWhen(grouped("Background", add(new Setting.Slider(
      "Corner radius", 0, 0, 8, .5f, ""))), () -> box.get() || this.boxBorder.get());
  public final Setting.Slider boxPadding = Setting.showWhen(grouped("Background", add(new Setting.Slider(
      "Padding", 0, 0, 10, .5f, ""))), () -> box.get() || this.boxBorder.get());
  public final Setting.Toggle boxBorder = grouped("Border", add(new Setting.Toggle("Border", false, "")));
  public final Setting.Color boxBorderColor = Setting.showWhen(grouped("Border", add(new Setting.Color(
      "Border color", 0x9F8641D5, ""))), () -> boxBorder.get());
  public final Setting.Toggle boxChroma = Setting.showWhen(grouped("Border", add(new Setting.Toggle(
      "Chroma border", false, ""))), () -> boxBorder.get());
  // Rows saved before 2026-12-03 under their old names: never shown, read once by sync() ("" = not in the save).
  private final Setting.Text oldNoBackground = Setting.showWhen(add(new Setting.Text("No chat background", "")), () -> false);
  private final Setting.Text oldShadow = Setting.showWhen(add(new Setting.Text("Chat text shadow", "")), () -> false);
  public final Setting.Toggle highlight = grouped("Mentions", add(new Setting.Toggle("Highlight your name", true, "Your name and the words below get the highlight colour in chat")));
  public final Setting.Toggle mentionSound = grouped("Mentions", add(new Setting.Toggle("Mention sound", true, "A sound when someone writes your name or one of the words below")));
  public final Setting.Text alsoWords = grouped("Mentions", add(new Setting.Text("Also highlight words", "",
      "Separated by commas, e.g. a nickname or your team's name")));
  static final String[] COLOUR_NAMES = {"Yellow", "Gold", "Red", "Light purple", "Aqua", "Green", "Blue", "White"};
  /** Chat colour codes of {@link #COLOUR_NAMES}, in the same order. */
  static final String COLOUR_CODES = "e6cdba9f";
  public final Setting.Choice highlightColour = Setting.showWhen(grouped("Mentions", add(Setting.tip(
      new Setting.Choice("Highlight colour", "Yellow", COLOUR_NAMES), ""))),
      () -> highlight.get());
  public final Setting.Toggle stack = grouped("Messages", add(new Setting.Toggle("Stack repeated messages", true, "")));
  public final Setting.Toggle timestamps = grouped("Messages", add(new Setting.Toggle("Timestamps", false, "A grey [HH:mm] in front of every new message")));
  public final Setting.Toggle longHistory = grouped("Messages", add(new Setting.Toggle("Long chat history", true, "Remember 1000 lines instead of 100")));
  public final Setting.Toggle copy = grouped("Messages", add(new Setting.Toggle("Ctrl+click copies", true, "")));

  private String patternName;
  private Pattern pattern;
  private String wordsText;
  private Pattern wordsPattern;

  /** Hides and shows chat (the card's switch); see ToggleKey. */
  private final Setting.Key hideKey = ToggleKey.attach(this, grouped("Key", add(new Setting.Key("Hide chat key", 0,
      "Hides chat and shows it again"))), "chat-key.txt", "Hide chat");

  public ChatModule() {
    super("Chat", true);
  }

  @Override public String category() { return "UTILITY"; }

  /** The module while it is switched on, or null when chat should stay vanilla. */
  public static ChatModule active() {
    ChatModule module = Features.get(ChatModule.class);
    return module != null && module.enabled() ? module : null;
  }

  /** True when the player switched Chat off: chat is not drawn at all. (A server block is not the player's switch.) */
  public static boolean hidden() {
    ChatModule module = Features.get(ChatModule.class);
    return module != null && !module.userEnabled();
  }

  private boolean switchChecked;

  /**
   * Once per install: before 1.6.8 the switch meant "luka's chat options off, plain vanilla chat"; now off hides chat.
   * A player who had it off keeps seeing chat: the switch goes on with every option set to vanilla's behaviour.
   */
  @Override
  public void sync() {
    readOldSave();
    if (switchChecked) return;
    switchChecked = true;
    try {
      java.io.File marker = new java.io.File(mc.mcDataDir, "config/cbui/chat-switch-hides.done");
      if (marker.exists()) return;
      if (!userEnabled()) {
        box.set(true);
        shadow.set(true);
        smooth.set(false);
        highlight.set(false);
        mentionSound.set(false);
        stack.set(false);
        timestamps.set(false);
        longHistory.set(false);
        copy.set(false);
        enabled(true);
        if (dev.cbui.Cbui.config() != null && dev.cbui.Cbui.hud() != null) dev.cbui.Cbui.config().save(dev.cbui.Cbui.hud());
      }
      if (!marker.getParentFile().isDirectory()) marker.getParentFile().mkdirs();
      marker.createNewFile();
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("chat switch update", error);
    }
  }

  /**
   * A config or profile saved before 2026-12-03 has "No chat background" and "Chat text shadow". Its "Background",
   * "Padding"... values were the card's hidden HUD look, never the chat's, so the box starts from vanilla's look and
   * takes only the two old rows.
   */
  private void readOldSave() {
    String noBox = oldNoBackground.get(), oldText = oldShadow.get();
    if (noBox.isEmpty() && oldText.isEmpty()) return;
    box.reset();
    boxColor.reset();
    boxRadius.reset();
    boxPadding.reset();
    boxBorder.reset();
    boxBorderColor.reset();
    boxChroma.reset();
    if (!noBox.isEmpty()) box.set(!"true".equals(noBox));
    if (!oldText.isEmpty()) shadow.set(!"false".equals(oldText));
    oldNoBackground.set("");
    oldShadow.set("");
  }

  // ---- chat box (drawn by ChatFeaturesMixin) ----

  /** True when the box is exactly vanilla's: the game draws it unchanged. */
  public boolean vanillaBox() {
    return box.get() && boxColor.get() == VANILLA_BOX && plainBox();
  }

  /** No rounding, padding or border: each line keeps its own box, as in vanilla. */
  public boolean plainBox() {
    return boxRadius.get() < .75f && boxPadding.get() <= 0 && !boxBorder.get();
  }

  /** Colour of one line's box in the plain look; {@code vanilla} is the game's colour for it (its alpha carries fade and opacity). 0 = none. */
  public int lineColor(int vanilla) {
    if (!box.get()) return 0;
    return faded(boxColor.get(), fade(vanilla));
  }

  /**
   * Draws one box (and border) around the shown lines, in chat coordinates. {@code vanilla} is the game's colour for the
   * bottom line's box, the most visible one; the left edge stops at {@code minLeft} so padding stays on screen.
   */
  public void drawBox(float left, float top, float right, float bottom, float minLeft, int vanilla) {
    float fade = fade(vanilla), p = boxPadding.get(), r = boxRadius.get();
    float x1 = Math.max(minLeft, left - p), y1 = top - p, x2 = right + p, y2 = bottom + p;
    if (box.get()) {
      int color = faded(boxColor.get(), fade);
      if (color >>> 24 != 0) dev.cbui.render.Draw.rounded(x1, y1, x2, y2, r, color);
    }
    if (boxBorder.get()) {
      final int color = faded(boxBorderColor.get(), fade);
      if (color >>> 24 != 0) {
        if (boxChroma.get()) dev.cbui.render.Shapes.roundedOutline(x1, y1, x2, y2, r, 1, (x, y) -> chroma(color, x - x1, y - y1));
        else dev.cbui.render.Shapes.roundedOutline(x1, y1, x2, y2, r, 1, color);
      }
    }
  }

  /** How visible a line is (0..1): the alpha of vanilla's box colour against its full-opacity value. */
  private static float fade(int vanilla) {
    return Math.min(1f, (vanilla >>> 24) / (float) (VANILLA_BOX >>> 24));
  }

  private static int faded(int color, float fade) {
    int alpha = Math.round((color >>> 24) * fade);
    return alpha << 24 | (color & 0xFFFFFF);
  }

  /** Applies the mention options to a new message and returns the message to show. */
  public IChatComponent onMessage(IChatComponent message) {
    if (!highlight.get() && !mentionSound.get()) return message;
    Pattern name = namePattern();
    Pattern words = wordsPattern();
    String plain = message.getUnformattedText();
    boolean byName = name != null && Mentions.mentioned(plain, name);
    boolean byWord = words != null && Mentions.mentioned(plain, words);
    if (!byName && !byWord) return message;
    if (mentionSound.get()) mc.getSoundHandler().playSound(PositionedSoundRecord.createPositionedSoundRecord(new ResourceLocation("note.pling"), 1.5f));
    if (!highlight.get()) return message;
    String colour = colourCode();
    if (name != null) message = mark(message, name, colour);
    if (words != null) message = mark(message, words, colour);
    return message;
  }

  /** The chat colour code of the chosen highlight colour. */
  private String colourCode() {
    String chosen = highlightColour.get();
    for (int i = 0; i < COLOUR_NAMES.length; i++) if (COLOUR_NAMES[i].equals(chosen)) return "\u00a7" + COLOUR_CODES.charAt(i);
    return "\u00a7e";
  }

  /** The extra mention words, rebuilt when the text changes; null when there are none. */
  private Pattern wordsPattern() {
    String text = alsoWords.get();
    if (!text.equals(wordsText)) {
      wordsText = text;
      java.util.List<String> list = new java.util.ArrayList<String>();
      for (String word : text.split(",")) if (word.trim().length() >= 2) list.add(word);
      wordsPattern = Mentions.anyOf(list);
    }
    return wordsPattern;
  }

  private Pattern namePattern() {
    String me = mc.getSession().getUsername();
    if (me == null || me.length() < 3) return null;
    if (!me.equals(patternName)) {
      patternName = me;
      pattern = Mentions.pattern(me);
    }
    return pattern;
  }

  private static IChatComponent mark(IChatComponent component, Pattern name, String colour) {
    IChatComponent out;
    String base = component.getChatStyle().getFormattingCode();
    if (component instanceof ChatComponentText) {
      out = new ChatComponentText(Mentions.highlight(component.getUnformattedTextForChat(), name, base, colour));
    } else if (component instanceof ChatComponentTranslation) {
      ChatComponentTranslation translation = (ChatComponentTranslation) component;
      Object[] args = translation.getFormatArgs().clone();
      for (int i = 0; i < args.length; i++) {
        if (args[i] instanceof IChatComponent) args[i] = mark((IChatComponent) args[i], name, colour);
        else if (args[i] instanceof String) args[i] = Mentions.highlight((String) args[i], name, base, colour);
      }
      out = new ChatComponentTranslation(translation.getKey(), args);
    } else {
      return component;
    }
    out.setChatStyle(component.getChatStyle().createShallowCopy());
    for (Object sibling : component.getSiblings()) out.appendSibling(mark((IChatComponent) sibling, name, colour));
    return out;
  }

  // the menu shows the main rows first, the rest folded (2026-12-09)
  {
    foldRows("Text shadow", "Also highlight words", "Highlight colour", "Long chat history", "Ctrl+click copies");
    fold("Background", "Border");
  }
}
