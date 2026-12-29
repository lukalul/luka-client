package dev.cbui.feature.hitboxes;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityHanging;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.IProjectile;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityXPOrb;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityFishHook;
import net.minecraft.entity.projectile.EntityLargeFireball;
import net.minecraft.entity.projectile.EntitySmallFireball;
import net.minecraft.entity.projectile.EntityThrowable;
import net.minecraft.entity.projectile.EntityWitherSkull;
import org.lwjgl.input.Keyboard;

/**
 * Configurable hitboxes that take the place of the game's F3+B boxes while the module is on. F3+B and a luka key
 * flip a "toggle state" that categories can follow.
 */
public final class HitboxesModule extends FeatureModule implements Features.Synced {
  // Category indices, in menu order.
  static final int DEFAULT = 0;
  static final int OTHER_PLAYERS = 1;
  static final int YOU = 2;
  static final int CREATURES = 3;
  static final int HOSTILE = 4;
  static final int THROWN = 5;
  static final int ARROWS = 6;
  static final int FIREBALLS = 7;
  static final int WITHER_SKULLS = 8;
  static final int HANGING = 9;
  static final int ARMOUR_STANDS = 10;
  static final int DROPPED_ITEMS = 11;
  static final int XP_ORBS = 12;

  private static final String ALL = "All entities";
  private static final String KEY_NAME = "Flip hitboxes";

  public final Setting.Toggle hideWithHud = grouped(ALL, add(new Setting.Toggle("Hide when HUD is hidden", true,
      "")));
  /** The game's own F3+B look instead of luka's (no reach margin, fixed colours, thin lines). */
  public final Setting.Toggle vanillaBoxes = grouped(ALL, add(new Setting.Toggle("Vanilla boxes", false,
      "Boxes exactly as the game's own F3+B draws them: the entity's box without the reach margin, white edges, a red eye line on mobs and players, a blue look line, thin lines. Colour and line options are not used while it is on.")));
  public final Setting.Toggle shrinkFar = Setting.showWhen(grouped(ALL, add(new Setting.Toggle("Shrink lines far away", true,
      "Thinner past about 4 blocks, down to 1 pixel"))), () -> !vanillaBoxes.get());
  public final Setting.Toggle reachMargin = Setting.showWhen(grouped(ALL, add(new Setting.Toggle("Include reach margin", true,
      "Grow boxes to the area attacks really hit"))), () -> !vanillaBoxes.get());
  public final Setting.Toggle teamColours = Setting.showWhen(grouped(ALL, add(new Setting.Toggle("Team colours", false,
      "Player boxes take the colour of their name, so teammates and enemies show apart on servers that colour names by team (Hypixel, CompMC). Aimed-at, hit and in-range colours still win."))), () -> !vanillaBoxes.get());
  public final Setting.Toggle chroma = Setting.showWhen(grouped(ALL, add(new Setting.Toggle("Chroma edges", false,
      "The box edges in moving rainbow colours. Aimed-at, hit, in-range and team colours still win"))), () -> !vanillaBoxes.get());
  public final Setting.Choice chromaStyle = Setting.showWhen(grouped(ALL, add(Setting.tip(new Setting.Choice("Chroma style",
      dev.cbui.render.Chroma.STYLES[0], dev.cbui.render.Chroma.STYLES), dev.cbui.render.Chroma.HINT))), () -> chroma.shown() && chroma.get());
  public final Setting.Slider chromaSpeed = Setting.showWhen(grouped(ALL, add(new Setting.Slider("Chroma speed", 4F, 1F, 10F, 1F, ""))),
      () -> chroma.shown() && chroma.get());
  // "Show boxes on": which kinds of entity get boxes at all, before any category's own visibility
  static final String SHOW_ALL = "Everything";
  static final String SHOW_PLAYERS = "Players only";
  static final String SHOW_PICK = "Pick kinds";
  /** One name per category index (Default is everything no other category takes: boats, minecarts, TNT...). */
  private static final String[] KINDS = {"Everything else", "Other players", "You", "Creatures", "Hostile mobs", "Thrown items", "Arrows", "Fireballs", "Wither skulls", "Hanging entities", "Armour stands", "Dropped items", "Experience orbs"};
  public final Setting.Choice showOn = grouped(ALL, add(Setting.tip(new Setting.Choice("Show boxes on", SHOW_ALL, SHOW_ALL, SHOW_PLAYERS, SHOW_PICK),
      "Players only: other players, and you in third person. Pick kinds: tick each kind below.")));
  final Setting.Toggle[] showKind = kindToggles();

  private Setting.Toggle[] kindToggles() {
    Setting.Toggle[] out = new Setting.Toggle[KINDS.length];
    for (int i = 0; i < KINDS.length; i++) {
      out[i] = Setting.showWhen(grouped(ALL, add(new Setting.Toggle("Boxes on " + KINDS[i], true, ""))), () -> SHOW_PICK.equals(showOn.get()));
    }
    return out;
  }

  /** Whether entities of this category get boxes at all ("Show boxes on"). */
  boolean shows(int category) {
    String mode = showOn.get();
    if (SHOW_PLAYERS.equals(mode)) return category == OTHER_PLAYERS || category == YOU;
    if (SHOW_PICK.equals(mode)) return category < showKind.length && showKind[category].get();
    return true;
  }
  /** Only meant something while F3+B flipped a state inside the module; since 2026-12-02 it switches the module. */
  public final Setting.Toggle rememberToggle = Setting.showWhen(grouped(ALL, add(new Setting.Toggle("Remember toggle after restart", true,
      ""))), () -> false);
  /** Runtime state (flipped by F3+B or the hitbox key, drives "When toggled"); saved for "Remember toggle", never listed. */
  public final Setting.Toggle toggled = Setting.showWhen(grouped(ALL, add(new Setting.Toggle("Toggle state", false,
      "Flipped by F3+B or the hitbox key; drives \"When toggled\""))), () -> false);

  final HitboxGroup[] groups = {
      group("Default", true, false),
      group("Other players", false, false),
      group("You", false, false),
      group("Creatures", false, false),
      group("Hostile mobs", false, false),
      group("Thrown items", false, false),
      group("Arrows", false, true),
      group("Fireballs", false, false),
      group("Wither skulls", false, false),
      group("Hanging entities", false, false),
      group("Armour stands", false, false),
      group("Dropped items", false, false),
      group("Experience orbs", false, false),
  };

  private KeyBinding flipKey;
  private boolean keyFailed;
  private boolean sessionStarted;

  public HitboxesModule() {
    super("Hitboxes", false);
  }

  @Override
  public String category() {
    return "VISUALS";
  }

  public static HitboxesModule active() {
    HitboxesModule module = Features.get(HitboxesModule.class);
    return module != null && module.enabled() ? module : null;
  }

  // ---------------------------------------------------------------- settings

  private HitboxGroup group(String title, boolean base, boolean arrows) {
    final HitboxGroup g = new HitboxGroup(title);
    String x = base ? "" : title + " - ";
    if (!base) {
      g.ownVisibility = main(title, new Setting.Toggle(x + "Use own visibility", false,
          "Off: drawn when Default's boxes are"));
    }
    g.visibility = main(title, Setting.tip(new Setting.Choice(x + "Visibility", HitboxGroup.ALWAYS, HitboxGroup.VISIBILITY),
        ""));
    if (!base) Setting.showWhen(g.visibility, () -> g.ownVisibility.get());
    if (arrows) {
      g.stuckArrows = main(title, new Setting.Toggle(x + "Arrows stuck in blocks", true, ""));
    }
    if (!base) {
      g.ownLook = main(title, new Setting.Toggle(x + "Use own look", false,
          "Off: uses Default's colours and lines"));
    }
    // a category's style rows are listed only while it has its own look (Default always has one); values are kept either way
    final java.util.function.BooleanSupplier styled = base ? () -> true : () -> g.ownLook.get();
    g.pattern = more(title, styled, Setting.tip(new Setting.Choice(x + "Line pattern", HitboxGroup.SOLID, HitboxGroup.PATTERNS),
        ""));
    g.dash = more(title, () -> styled.getAsBoolean() && HitboxGroup.DASHED.equals(g.pattern.get()),
        new Setting.Slider(x + "Dash length", 10F, 1F, 20F, 1F, ""));
    g.throughModel = more(title, styled, new Setting.Toggle(x + "Show through own model", false,
        "Draw in front of the entity's model; blocks still cover it"));
    g.aimedColours = more(title, styled, new Setting.Toggle(x + "Aimed-at colours", false,
        "Separate colours for the entity under the crosshair"));
    g.hitColours = more(title, styled, new Setting.Toggle(x + "Hit-cooldown colours", false,
        "Separate colours while it flashes after a hit"));
    g.rangeColours = more(title, styled, new Setting.Toggle(x + "In-range colours", false,
        "Separate colours while it is close enough for you to hit"));
    final java.util.function.BooleanSupplier range = () -> styled.getAsBoolean() && g.rangeColours.get();
    final java.util.function.BooleanSupplier aimed = () -> styled.getAsBoolean() && g.aimedColours.get();
    final java.util.function.BooleanSupplier hit = () -> styled.getAsBoolean() && g.hitColours.get();
    g.fill = more(title, styled, new Setting.Toggle(x + "Fill faces", false, ""));
    final java.util.function.BooleanSupplier fill = () -> styled.getAsBoolean() && g.fill.get();
    g.fillColour = more(title, fill, new Setting.Color(x + "Fill colour", 0x3FFFFFFF, ""));
    g.fillAimed = more(title, () -> fill.getAsBoolean() && aimed.getAsBoolean(), new Setting.Color(x + "Fill colour, aimed at", 0x3FFFFFFF,
        ""));
    g.fillHit = more(title, () -> fill.getAsBoolean() && hit.getAsBoolean(), new Setting.Color(x + "Fill colour, hit cooldown", 0x3FFF5555,
        ""));
    g.fillRange = more(title, () -> fill.getAsBoolean() && range.getAsBoolean(), new Setting.Color(x + "Fill colour, in range", 0x3F55FF55,
        ""));
    g.edges = more(title, styled, new Setting.Toggle(x + "Box edges", true, ""));
    final java.util.function.BooleanSupplier edges = () -> styled.getAsBoolean() && g.edges.get();
    g.edgeColour = more(title, edges, new Setting.Color(x + "Edge colour", 0xFFFFFFFF, ""));
    g.edgeAimed = more(title, () -> edges.getAsBoolean() && aimed.getAsBoolean(), new Setting.Color(x + "Edge colour, aimed at", 0xFFFFFFFF,
        ""));
    g.edgeHit = more(title, () -> edges.getAsBoolean() && hit.getAsBoolean(), new Setting.Color(x + "Edge colour, hit cooldown", 0xFFFF5555,
        ""));
    g.edgeRange = more(title, () -> edges.getAsBoolean() && range.getAsBoolean(), new Setting.Color(x + "Edge colour, in range", 0xFF55FF55,
        ""));
    g.edgeWidth = more(title, edges, new Setting.Slider(x + "Edge width", 1F, .5F, 3F, .25F, "1 is about vanilla's line width"));
    g.eye = base ? main(title, new Setting.Toggle(x + "Eye line", true, "The red line at eye height"))
        : more(title, styled, new Setting.Toggle(x + "Eye line", true, ""));
    final java.util.function.BooleanSupplier eye = () -> styled.getAsBoolean() && g.eye.get();
    g.eyeColour = more(title, eye, new Setting.Color(x + "Eye line colour", 0xFFFF0000, ""));
    g.eyeAimed = more(title, () -> eye.getAsBoolean() && aimed.getAsBoolean(), new Setting.Color(x + "Eye line colour, aimed at", 0xFFFF0000,
        ""));
    g.eyeHit = more(title, () -> eye.getAsBoolean() && hit.getAsBoolean(), new Setting.Color(x + "Eye line colour, hit cooldown", 0xFFFF5555,
        ""));
    g.eyeRange = more(title, () -> eye.getAsBoolean() && range.getAsBoolean(), new Setting.Color(x + "Eye line colour, in range", 0xFFFF0000,
        ""));
    g.eyeWidth = more(title, eye, new Setting.Slider(x + "Eye line width", 1F, .5F, 3F, .25F, ""));
    g.look = base ? main(title, new Setting.Toggle(x + "Look direction", true, "The blue line showing where it faces"))
        : more(title, styled, new Setting.Toggle(x + "Look direction", true, ""));
    final java.util.function.BooleanSupplier look = () -> styled.getAsBoolean() && g.look.get();
    g.lookColour = more(title, look, new Setting.Color(x + "Look line colour", 0xFF0000FF, ""));
    g.lookAimed = more(title, () -> look.getAsBoolean() && aimed.getAsBoolean(), new Setting.Color(x + "Look line colour, aimed at", 0xFF0000FF,
        ""));
    g.lookHit = more(title, () -> look.getAsBoolean() && hit.getAsBoolean(), new Setting.Color(x + "Look line colour, hit cooldown", 0xFFFF5555,
        ""));
    g.lookRange = more(title, () -> look.getAsBoolean() && range.getAsBoolean(), new Setting.Color(x + "Look line colour, in range", 0xFF0000FF,
        ""));
    g.lookWidth = more(title, look, new Setting.Slider(x + "Look line width", 1F, .5F, 3F, .25F, ""));
    return g;
  }

  private <S extends Setting<?>> S main(String group, S setting) {
    return grouped(group, add(setting));
  }

  private <S extends Setting<?>> S more(String group, S setting) {
    return grouped(group, adv(setting));
  }

  /** A "More options" row listed only while {@code shown} holds. */
  private <S extends Setting<?>> S more(String group, java.util.function.BooleanSupplier shown, S setting) {
    return Setting.showWhen(more(group, setting), shown);
  }

  /** The group whose visibility a category follows. */
  HitboxGroup visibilityOf(int category) {
    HitboxGroup g = groups[category];
    return g.ownVisibility != null && g.ownVisibility.get() ? g : groups[DEFAULT];
  }

  /** The group whose colours and lines a category follows. */
  HitboxGroup lookOf(int category) {
    HitboxGroup g = groups[category];
    return g.ownLook != null && g.ownLook.get() ? g : groups[DEFAULT];
  }

  /** False when no category could draw anything right now, so the whole pass can be skipped. */
  boolean anythingToDraw() {
    for (int i = 0; i < groups.length; i++) {
      if (!shows(i)) continue;
      String mode = visibilityOf(i).visibility.get();
      if (HitboxGroup.NEVER.equals(mode)) continue;
      if (HitboxGroup.WHEN_TOGGLED.equals(mode) && !toggled.get()) continue;
      if (vanillaBoxes.get() || lookOf(i).anyPart()) return true;
    }
    return false;
  }

  /** Which category an entity belongs to; the first matching rule wins. */
  static int categoryOf(Entity entity, EntityPlayer you) {
    if (entity == you) return YOU;
    if (entity instanceof IMob) return HOSTILE;
    if (entity instanceof EntityArrow) return ARROWS;
    if (entity instanceof EntityLargeFireball || entity instanceof EntitySmallFireball) return FIREBALLS;
    if (entity instanceof EntityWitherSkull) return WITHER_SKULLS;
    if (entity instanceof EntityPlayer) return OTHER_PLAYERS;
    if (entity instanceof EntityLiving) return CREATURES;
    if (entity instanceof IProjectile || entity instanceof EntityThrowable || entity instanceof EntityFishHook) return THROWN;
    if (entity instanceof EntityHanging) return HANGING;
    if (entity instanceof EntityArmorStand) return ARMOUR_STANDS;
    if (entity instanceof EntityItem) return DROPPED_ITEMS;
    if (entity instanceof EntityXPOrb) return XP_ORBS;
    return DEFAULT;
  }

  // ---------------------------------------------------------------- toggle state and key

  /**
   * F3+B and the "Flip hitboxes" key switch the module itself on and off (F3+B turns the hitbox
   * module on, pressing it again turns it off), so the game's own debug boxes are never used. Saved at once.
   */
  void flip() {
    enabled(!userEnabled());
    toggled.set(userEnabled());
    if (Cbui.config() != null && Cbui.hud() != null) Cbui.config().save(Cbui.hud());
  }

  /** F3+B: always taken by the module (it switches the module); false only if the module is missing. */
  public static boolean takeDebugKey() {
    try {
      HitboxesModule module = Features.get(HitboxesModule.class);
      if (module == null) return false;
      module.flip();
      return true;
    } catch (Throwable error) {
      Cbui.reportOnce("hitbox F3+B", error);
      return false;
    }
  }

  /** True while the game's own debug boxes must stay hidden. */
  public static boolean hidesGameBoxes() {
    try {
      return active() != null;
    } catch (Throwable error) {
      return false;
    }
  }

  @Override
  public void sync() {
    ensureKey();
    if (flipKey != null && !userEnabled()) {
      // the key switches the module on (tick() only runs while it is on)
      while (flipKey.isPressed()) flip();
    }
  }

  @Override
  public void tick() {
    if (!sessionStarted) {
      sessionStarted = true;
      if (!rememberToggle.get()) toggled.set(false);
    }
    ensureKey();
    if (flipKey != null) {
      while (flipKey.isPressed()) {
        flip();
        if (!userEnabled()) break;
      }
    }
  }

  private void ensureKey() {
    if (flipKey != null || keyFailed || mc.gameSettings == null) return;
    try {
      KeyBinding key = new KeyBinding(KEY_NAME, Keyboard.KEY_NONE, "luka");
      File options = new File(mc.mcDataDir, "options.txt");
      if (options.isFile()) {
        // also finds the key saved under its name before the card was renamed
        Integer code = dev.cbui.config.CardRenames.savedKeyCode(
            Files.readAllLines(options.toPath(), StandardCharsets.UTF_8), key.getKeyDescription());
        if (code != null) key.setKeyCode(code); // a missing or damaged line keeps it unbound
      }
      KeyBinding[] old = mc.gameSettings.keyBindings;
      KeyBinding[] all = Arrays.copyOf(old, old.length + 1);
      all[old.length] = key;
      mc.gameSettings.keyBindings = all;
      KeyBinding.resetKeyBindingArrayAndHash();
      flipKey = key;
    } catch (Throwable error) {
      keyFailed = true;
      Cbui.reportOnce("hitbox key", error);
    }
  }
}
