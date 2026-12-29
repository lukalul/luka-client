package dev.cbui.feature.crosshair;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.passive.EntityAmbientCreature;
import net.minecraft.entity.passive.EntityAnimal;
import net.minecraft.entity.passive.EntityWaterMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.scoreboard.Team;

/**
 * Replaces the crosshair with one of three profiles picked by what the player aims at, or restyles the game's own
 * crosshair. Profiles draw a built-in shape or the player's own drawing, painted on the canvas right on the card.
 */
public final class CrosshairModule extends FeatureModule implements Features.Synced {
  private static final String PLAIN = "Plain crosshair";
  private static final int NEUTRAL = 0;
  private static final int ALLY = 1;
  private static final int FOE = 2;
  /** Spectator mode exists on this version. */
  private static final boolean HAS_SPECTATOR = true;

  public final Setting.Toggle restyle = Setting.showWhen(plain(new Setting.Toggle("Restyle the plain crosshair", false,
      "When no profile applies, style the game's crosshair with the rows below")), () -> !defaultOn());
  public final Setting.Toggle plainSnap = plainRow(new Setting.Toggle("Plain - snap to centre", true,
      ""));
  public final Setting.Toggle plainInvert = plainRow(new Setting.Toggle("Plain - invert background", true,
      "Draw it as the inverse of what is behind it"));
  public final Setting.Color plainTint = plainRowIf(() -> plainInvert.get(), new Setting.Color("Plain - invert tint", 0xFFFFFFFF,
      ""));
  public final Setting.Color plainColour = plainRowIf(() -> !plainInvert.get(), new Setting.Color("Plain - colour", 0xFFFFFFFF,
      "Colour used when inversion is off"));
  public final Setting.Toggle plainOwnSize = plainRow(new Setting.Toggle("Plain - own size", false,
      "Ignore the GUI scale and use the size below"));
  public final Setting.Slider plainSize = plainRowIf(() -> plainOwnSize.get(), new Setting.Slider("Plain - size", 2F, .5F, 6F, .5F,
      "GUI scale to draw at; 2 is the Normal GUI scale"));
  public final Setting.Toggle plainThird = plainRow(new Setting.Toggle("Plain - third person", true,
      ""));
  public final Setting.Toggle plainSpectator = HAS_SPECTATOR ? plainRow(new Setting.Toggle("Plain - always in spectator",
      false, "Not only over entities and containers")) : null;

  final CrosshairSet normal = profile(0, "Default", true);
  final CrosshairSet ally = profile(1, "Ally", false);
  final CrosshairSet foe = profile(2, "Foe", false);

  /** One style for the three profiles. */
  public final Setting.Choice chromaStyle = Setting.showWhen(grouped("Chroma", add(Setting.tip(new Setting.Choice("Chroma style",
      dev.cbui.render.Chroma.STYLES[0], dev.cbui.render.Chroma.STYLES), dev.cbui.render.Chroma.HINT))), this::anyChroma);
  public final Setting.Slider chromaSpeed = Setting.showWhen(grouped("Chroma", add(new Setting.Slider("Chroma speed", 4F, 1F, 10F, 1F, ""))),
      this::anyChroma);

  private boolean anyChroma() {
    return normal.chroma.get() || ally.on.get() && ally.chroma.get() || foe.on.get() && foe.chroma.get();
  }

  private final CrosshairArt art = new CrosshairArt(mc.mcDataDir);
  private final CrosshairPainter painter = new CrosshairPainter(art, this);
  /** Set when drawing failed once; luka leaves the crosshair to the game until the next launch. */
  private static volatile boolean broken;

  public CrosshairModule() {
    super("Crosshair", false);
  }

  @Override
  public String category() {
    return "HUD";
  }

  public static CrosshairModule active() {
    CrosshairModule module = Features.get(CrosshairModule.class);
    return module != null && module.enabled() ? module : null;
  }

  // ---------------------------------------------------------------- settings

  private <S extends dev.cbui.hud.Setting<?>> S plain(S setting) {
    return grouped(PLAIN, add(setting));
  }

  /** The plain crosshair's own rows: they only matter while Default is off and "Restyle" is on. */
  private <S extends dev.cbui.hud.Setting<?>> S plainRow(S setting) {
    return Setting.showWhen(plain(setting), () -> !defaultOn() && restyle.get());
  }

  private <S extends dev.cbui.hud.Setting<?>> S plainRowIf(java.util.function.BooleanSupplier also, S setting) {
    return Setting.showWhen(plain(setting), () -> !defaultOn() && restyle.get() && also.getAsBoolean());
  }

  /** Default's switch; while it is on, the plain crosshair is never drawn. Null-safe during construction. */
  private boolean defaultOn() {
    return normal == null || normal.on.get();
  }

  private CrosshairSet profile(int slot, String title, boolean on) {
    final CrosshairSet p = new CrosshairSet(slot, title);
    String x = title + " - ";
    p.on = main(title, new Setting.Toggle(x + "on", on, slot == 0
        ? "Use this profile; off draws the game's plain crosshair (shows its rows). On shows this profile's rows"
        : "Use this profile for its targets; its rows are listed while it is on"));
    // a profile's rows are listed only while it is switched on; values are kept either way
    final java.util.function.BooleanSupplier live = () -> p.on.get();
    p.shape = mainIf(title, live, Setting.tip(new Setting.Choice(x + "shape", "Cross", CrosshairSet.SHAPES),
        "The canvas below shows the shape you pick: draw on it to change it. \"Custom (canvas)\" is your own drawing"));
    final java.util.function.BooleanSupplier painted = () -> live.getAsBoolean() && p.shapeIndex() == CrosshairSet.CUSTOM_INDEX;
    final java.util.function.BooleanSupplier builtIn = () -> live.getAsBoolean() && p.shapeIndex() != CrosshairSet.CUSTOM_INDEX;
    // kept for old configs; the canvas row has a "Big editor" button now
    p.editDrawing = Setting.showWhen(main(title, new Setting.Toggle(x + "edit canvas", false, "")), () -> false);
    // the painted canvas, drawn on right here (the row is the canvas itself, see CrosshairCanvasRow)
    p.drawing = Setting.widget(mainIf(title, live, new Setting.Text(x + "canvas drawing", CrosshairCanvas.DEFAULT,
        "")), new CrosshairCanvasRow(p, () -> drew(p)));
    p.colour = mainIf(title, live, new Setting.Color(x + "colour", 0xFFFFFFFF, ""));
    p.chroma = mainIf(title, live, new Setting.Toggle(x + "chroma", false, "Moving rainbow colours; style and speed are below"));
    p.reach = moreIf(title, builtIn, new Setting.Slider(x + "reach", 4F, 1F, 31F, 1F, "Distance from the centre, in cells"));
    p.lineWidth = moreIf(title, builtIn, new Setting.Slider(x + "line width", 1F, 1F, 7F, 1F,
        "In cells; even values draw like the next odd one"));
    p.gap = moreIf(title, () -> live.getAsBoolean() && p.shapeIndex() <= 1, new Setting.Slider(x + "middle gap", 0F, 0F, 15F, 1F,
        "Empty cells around the centre (crosses only)"));
    p.keepMiddle = moreIf(title, () -> live.getAsBoolean() && p.shapeIndex() <= 1, new Setting.Toggle(x + "keep middle pixel", false,
        "Fill the centre even with a gap (crosses only)"));
    p.canvas = moreIf(title, builtIn, Setting.tip(new Setting.Choice(x + "canvas", "Medium", CrosshairSet.CANVASES),
        "Drawing area for built-in shapes: 7, 15, 31 or 63 cells"));
    p.turn = moreIf(title, live, new Setting.Slider(x + "turn", 0F, 0F, 360F, 1F, "Clockwise, in degrees"));
    p.border = moreIf(title, live, new Setting.Toggle(x + "border", false, ""));
    p.borderWidth = moreIf(title, () -> live.getAsBoolean() && p.border.get(), new Setting.Slider(x + "border width", .5F, 0F, 1F, .01F, "In cells"));
    p.borderColour = moreIf(title, () -> live.getAsBoolean() && p.border.get(), new Setting.Color(x + "border colour", 0xFF000000, ""));
    p.invert = moreIf(title, live, new Setting.Toggle(x + "invert background", true,
        "Draw it as the inverse of what is behind it"));
    p.invertTint = moreIf(title, () -> live.getAsBoolean() && p.invert.get(), new Setting.Color(x + "invert tint", 0xFFFFFFFF, ""));
    p.lowHealth = moreIf(title, live, new Setting.Toggle(x + "low health tint", false, ""));
    p.lowHealthAt = moreIf(title, () -> live.getAsBoolean() && p.lowHealth.get(), new Setting.Slider(x + "low health at", 6F, 1F, 20F, 1F,
        "Health points at or below which the tint applies"));
    p.lowHealthColour = moreIf(title, () -> live.getAsBoolean() && p.lowHealth.get(), new Setting.Color(x + "low health colour", 0xFFFF3C3C, ""));
    p.bowSpread = moreIf(title, live, new Setting.Toggle(x + "bow spread", false, "Split the crosshair apart while drawing a bow"));
    p.spread = moreIf(title, () -> live.getAsBoolean() && p.bowSpread.get(), new Setting.Slider(x + "spread distance", 3F, 1F, 10F, .01F,
        "How far the pieces start apart, in cells"));
    p.ownSize = moreIf(title, live, new Setting.Toggle(x + "own size", false, "Ignore the GUI scale and use the size below"));
    p.size = moreIf(title, () -> live.getAsBoolean() && p.ownSize.get(), new Setting.Slider(x + "size", 2F, .5F, 6F, .5F, "GUI scale to draw at; 2 is the Normal GUI scale"));
    p.exact = moreIf(title, () -> live.getAsBoolean() && p.ownSize.get(), new Setting.Toggle(x + "exact sizing", false,
        "Use the exact size instead of rounding to whole pixels"));
    p.thirdPerson = moreIf(title, live, new Setting.Toggle(x + "third person", true, ""));
    if (HAS_SPECTATOR) {
      p.spectator = moreIf(title, live, new Setting.Toggle(x + "always in spectator", false,
          "Not only over entities and containers"));
    }
    return p;
  }

  private <S extends dev.cbui.hud.Setting<?>> S main(String group, S setting) {
    return grouped(group, add(setting));
  }

  private <S extends dev.cbui.hud.Setting<?>> S more(String group, S setting) {
    return grouped(group, adv(setting));
  }

  private <S extends dev.cbui.hud.Setting<?>> S mainIf(String group, java.util.function.BooleanSupplier shown, S setting) {
    return Setting.showWhen(main(group, setting), shown);
  }

  private <S extends dev.cbui.hud.Setting<?>> S moreIf(String group, java.util.function.BooleanSupplier shown, S setting) {
    return Setting.showWhen(more(group, setting), shown);
  }

  /** Drawing on a profile's canvas makes it that profile's crosshair, and turns the card on. */
  private void drew(CrosshairSet p) {
    if (p.shapeIndex() != CrosshairSet.CUSTOM_INDEX) p.shape.set(CrosshairSet.CUSTOM);
    if (!enabled()) enabled(true);
  }

  // ---------------------------------------------------------------- ticking

  /** Runs every tick even while the card is off, so a profile's "edit canvas" switch always opens the editor. */
  @Override
  public void sync() {
    try {
      CrosshairSet[] profiles = {normal, ally, foe};
      for (CrosshairSet p : profiles) if (p != null && OLD_IMPORTED.equals(p.shape.get())) fromOldArt(p);
      for (CrosshairSet p : profiles) {
        if (p == null || p.editDrawing == null || !p.editDrawing.get()) continue;
        p.editDrawing.set(false);
        mc.displayGuiScreen(new CrosshairCanvasScreen(mc.currentScreen, p));
        return;
      }
    } catch (Throwable error) {
      Cbui.reportOnce("crosshair canvas editor", error);
    }
  }

  private static final String OLD_IMPORTED = CrosshairSet.IMPORTED;

  /**
   * A profile saved with the removed "Imported art" shape: its picture in luka/crosshair becomes the drawing on its
   * canvas (cells with any colour are drawn, in the picture's main colour). Without a usable picture it goes back to Cross.
   */
  private void fromOldArt(CrosshairSet p) {
    CrosshairArt.Picture picture = art.picture(p.slot);
    if (picture == null || picture.side > CrosshairCanvas.MAX_SIZE) {
      p.shape.set("Cross");
    } else {
      int size = picture.side | 1;
      CrosshairCanvas canvas = new CrosshairCanvas(size);
      int colour = 0;
      for (int y = 0; y < picture.side; y++) {
        for (int x = 0; x < picture.side; x++) {
          int argb = picture.argb[y * picture.side + x];
          if (argb >>> 24 < 0x40) continue;
          canvas.set(x, y, true);
          if (colour == 0) colour = argb | 0xFF000000;
        }
      }
      p.drawing.set(canvas.encode());
      if (colour != 0) p.colour.set(colour);
      p.shape.set(CrosshairSet.CUSTOM);
      art.retire(p.slot); // converted once; the file is kept as .png.old
    }
    if (Cbui.config() != null && Cbui.hud() != null) Cbui.config().save(Cbui.hud());
  }

  // ---------------------------------------------------------------- drawing

  /**
   * Draws luka's crosshair if one applies. True means luka took charge (drew it, or deliberately hid it) and the
   * caller must not draw its own; false means the caller should draw the usual crosshair. Never throws.
   */
  public static boolean takeOver(boolean vanillaWouldShow, float partialTicks) {
    // the pause menu's buttons are in the middle: a crosshair would show between them
    if (net.minecraft.client.Minecraft.getMinecraft().currentScreen instanceof dev.cbui.gui.LukaPauseMenu && dev.cbui.gui.onyx.GameSkin.on()) return true;
    if (broken) return false;
    CrosshairModule module = active();
    if (module == null) return false;
    try {
      return module.draw(vanillaWouldShow, partialTicks);
    } catch (Throwable error) {
      broken = true;
      Cbui.reportOnce("crosshair", error);
      try {
        module.painter.restore();
      } catch (Throwable ignored) {
        // already reported
      }
      return false;
    }
  }

  private boolean draw(boolean vanillaWouldShow, float partialTicks) {
    EntityPlayerSP player = mc.thePlayer;
    if (player == null || mc.gameSettings == null) return false;
    CrosshairSet profile = pick(player);
    if (profile == null && !restyle.get()) return false;
    if (!vanillaWouldShow && !spectatorWantsIt(player, profile)) return true;
    if (mc.gameSettings.thirdPersonView != 0 && !(profile != null ? profile.thirdPerson.get() : plainThird.get())) {
      return true;
    }
    if (profile != null) {
      boolean low = profile.lowHealth.get() && player.getHealth() <= profile.lowHealthAt.get();
      painter.drawProfile(profile, low, partialTicks);
    } else {
      painter.drawPlain(plainSnap.get(), plainInvert.get(), plainTint.get(), plainColour.get(), plainOwnSize.get(),
          plainSize.get());
    }
    return true;
  }

  /** The game hides the crosshair in spectator mode unless over an entity or container; the switch overrides that. */
  private boolean spectatorWantsIt(EntityPlayerSP player, CrosshairSet profile) {
    Setting.Toggle always = profile != null ? profile.spectator : plainSpectator;
    if (always == null || !always.get() || !player.isSpectator()) return false;
    boolean debugScreen = mc.gameSettings.showDebugInfo && !player.hasReducedDebug() && !mc.gameSettings.reducedDebugInfo;
    return !debugScreen;
  }

  /** Draws a profile ("Default", "Ally" or "Foe") with its middle at 0, 0 in GUI units, for the menu's preview. */
  public void sample(String which) {
    CrosshairSet p = "Ally".equals(which) ? ally : "Foe".equals(which) ? foe : normal;
    float f = 2F * new net.minecraft.client.gui.ScaledResolution(mc).getScaleFactor();
    org.lwjgl.opengl.GL11.glTranslatef(-mc.displayWidth / f, -mc.displayHeight / f, 0F);
    painter.drawProfile(p, false, 1F);
  }

  /** The profile for the aimed-at entity, falling back to Default; null when Default is off too. */
  private CrosshairSet pick(EntityPlayerSP player) {
    Entity target = mc.objectMouseOver != null ? mc.objectMouseOver.entityHit : null;
    int side = sideOf(player, target);
    CrosshairSet chosen = side == ALLY ? ally : side == FOE ? foe : normal;
    if (!chosen.on.get()) chosen = normal;
    return chosen.on.get() ? chosen : null;
  }

  private static int sideOf(EntityPlayer player, Entity target) {
    if (target == null || target == player || target.isInvisible() || !(target instanceof EntityLivingBase)) return NEUTRAL;
    Team mine = player.getTeam();
    Team theirs = ((EntityLivingBase) target).getTeam();
    if (mine != null && theirs != null) return mine.isSameTeam(theirs) ? ALLY : FOE;
    if (target instanceof EntityAnimal || target instanceof EntityAmbientCreature || target instanceof EntityWaterMob) {
      return ALLY;
    }
    if (target instanceof IMob || target instanceof EntityPlayer) return FOE;
    return NEUTRAL;
  }
}
