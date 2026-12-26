package dev.cbui.feature.enchantglint;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import dev.cbui.input.GameKey;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The enchantment shine: which kind, where it shows, its colour, strength and speed. Every enchanted item is drawn twice
 * (the item, then the moving shine over it), so "Off" saves a lot of drawing in fights full of enchanted gear. Hiding goes
 * through {@link dev.cbui.render.GlintDistance#skip()}; at its defaults the card changes nothing.
 *
 * <p>A key on the card and in Controls hides and shows the shine.
 */
public final class EnchantGlintModule extends FeatureModule implements Features.Synced {
  /** The colour the game draws the shine with. */
  private static final int USUAL = 0xFF8040CC;
  private static final String OFF = "Off";
  private static volatile EnchantGlintModule instance;

  private final Setting.Choice style = add(Setting.tip(new Setting.Choice("Style", "1.8", "1.8", "1.7", "Off"),
      "1.8 is the game's own, 1.7 the older one that lies over the whole item, Off hides it (and saves FPS in fights full of enchanted gear). Old Animations has a switch for the 1.7 one too"));
  private final Setting.Toggle hand = grouped("Where", add(new Setting.Toggle("Hand and inventory", true,
      "The item in your hand, the hotbar and items in menus")));
  private final Setting.Toggle world = grouped("Where", add(new Setting.Toggle("Players, armour and dropped items", true,
      "Everything else in the world")));
  private final Setting.Toggle ownColour = grouped("Look", add(new Setting.Toggle("Own colour", false,
      "Use the colour below instead of the game's purple")));
  private final Setting.Color colour = grouped("Look", add(new Setting.Color("Colour", USUAL)));
  private final Setting.Slider strength = grouped("Look", add(new Setting.Slider("Strength", 100, 20, 125, 5,
      "How bright the shine is, in percent")));
  private final Setting.Slider speed = grouped("Look", add(new Setting.Slider("Speed", 100, 0, 300, 10,
      "How fast it moves, in percent. 0 holds it still")));
  private final Setting.Key keyRow = grouped("Key", add(new Setting.Key("Glint toggle key", 0, "")));

  private final GameKey key = new GameKey("Toggle enchant glint", oldCode());
  /** What the key goes back to. */
  private String before = "1.8";

  public EnchantGlintModule() {
    super("Enchantment Glint", true);
    instance = this;
    keyRow.bind(key);
    for (Setting<?> s : new Setting<?>[] {hand, world, ownColour, strength, speed}) Setting.showWhen(s, () -> !OFF.equals(style.get()));
    Setting.showWhen(colour, () -> !OFF.equals(style.get()) && ownColour.get());
  }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() { return "no glint enchant enchantment shine old 1.7 legacy colour color"; }

  private static EnchantGlintModule active() {
    EnchantGlintModule m = instance;
    return m != null && m.enabled() ? m : null;
  }

  /** No shine here: {@code inHand} is the hand and everything in menus, else what is drawn in the world. */
  public static boolean hidden(boolean inHand) {
    EnchantGlintModule m = active();
    return m != null && (OFF.equals(m.style.get()) || !(inHand ? m.hand : m.world).get());
  }

  /** The 1.7 shine is chosen. */
  public static boolean old() {
    EnchantGlintModule m = active();
    return m != null && "1.7".equals(m.style.get());
  }

  /** Whether the shine has another colour, strength or speed than the game gives it. */
  public static boolean changed() {
    EnchantGlintModule m = active();
    return m != null && (m.ownColour.get() || m.strength.get() != 100F || m.speed.get() != 100F);
  }

  /**
   * The colour to draw the shine with.
   *
   * @param usual what the game takes, @param shade how much darker than an item's this shine is (1 the same)
   */
  public static int colour(int usual, float shade) {
    EnchantGlintModule m = active();
    if (m == null || !m.ownColour.get() && m.strength.get() == 100F) return usual;
    int c = m.ownColour.get() ? m.colour.get() : usual;
    float f = m.strength.get() / 100F * (m.ownColour.get() ? shade : 1F);
    int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255, most = Math.max(r, Math.max(g, b));
    // brighter than full would shift the colour
    if (most * f > 255F) f = 255F / most;
    return 0xFF000000 | Math.round(r * f) << 16 | Math.round(g * f) << 8 | Math.round(b * f);
  }

  /** The time the shine moves by. */
  public static long clock(long now) {
    EnchantGlintModule m = active();
    return m == null || m.speed.get() == 100F ? now : (long) (now * (double) m.speed.get() / 100.0D);
  }

  /** How far armour's shine has moved. */
  public static float moved(float way) {
    EnchantGlintModule m = active();
    return m == null ? way : way * m.speed.get() / 100F;
  }

  /** Every client tick, also while the card is off: the toggle key. Key presses only count outside menus. */
  @Override
  public void sync() {
    try {
      key.list();
    } catch (java.io.IOException error) {
      Cbui.reportOnce("glint key", error);
    }
    if (!key.pressed() || mc.thePlayer == null) return;
    if (!userEnabled()) enabled(true);
    if (OFF.equals(style.get())) style.set(before);
    else {
      before = style.get();
      style.set(OFF);
    }
    try {
      if (Cbui.config() != null && Cbui.hud() != null) Cbui.config().save(Cbui.hud());
    } catch (Throwable error) {
      Cbui.reportOnce("glint key save", error);
    }
    try {
      if (mc.ingameGUI != null) mc.ingameGUI.setRecordPlaying("Enchantment glint: " + (OFF.equals(style.get()) ? "hidden" : "shown"), false);
    } catch (Throwable ignored) { }
  }

  /** The key as it was kept until 3.4, in a file of its own. */
  private static int oldCode() {
    try {
      File file = new File(net.minecraft.client.Minecraft.getMinecraft().mcDataDir, "config/cbui/glint-key.txt");
      if (file.isFile()) return Integer.parseInt(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim());
    } catch (Throwable ignored) { }
    return 0;
  }
}
