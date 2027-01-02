package dev.cbui.feature.labels;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.util.List;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityArmorStand;
import net.minecraft.entity.item.EntityTNTPrimed;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.EnumChatFormatting;

/**
 * Card "Nametags": restyles the labels vanilla draws over entities. While on, vanilla's label routine is handed to
 * {@link LabelPainter}; while off nothing here runs and labels stay vanilla. Labels of primed TNT are never touched.
 */
public final class LabelsModule extends FeatureModule {
  private final Setting.Toggle hideAll = add(new Setting.Toggle("Hide all nametags", false, ""));
  // the draw range is Video Settings > Performance "Nametag distance" (one control)
  // no size setting: a bigger tag reads from farther away than other players see it
  final Setting.Slider shift = add(new Setting.Slider("Vertical shift", 0, -10, 10, 0.25f, "Moves the label up (positive) or down"));
  final Setting.Toggle shadow = add(new Setting.Toggle("Shadow under letters", false, ""));
  private final Setting.Toggle ownName = add(new Setting.Toggle("Show my own name", true, ""));
  final Setting.Toggle walls = add(new Setting.Toggle("Blocked by walls", false, "Off: a faint label shows through walls, as in vanilla"));
  private final Setting.Toggle ping = add(new Setting.Toggle("Ping above name", false,
      "Each player's ping as the tab list has it. Nothing shows where the server does not tell it"));
  private final Setting.Toggle onModel = add(new Setting.Toggle("On inventory model", false,
      "Your name above the model in the inventory screen"));

  private final Setting.Toggle f1Players = grouped("With HUD hidden (F1)", add(new Setting.Toggle("Hide players' names", true,
      "")));
  private final Setting.Toggle f1Stands = grouped("With HUD hidden (F1)", add(new Setting.Toggle("Hide armor stand names", true,
      "")));
  private final Setting.Toggle f1Others = grouped("With HUD hidden (F1)", add(new Setting.Toggle("Hide mob and other names", true,
      "")));

  final Setting.Toggle box = grouped("Label box", add(new Setting.Toggle("Box behind name", true, "")));
  final Setting.Color boxColour = grouped("Label box", add(new Setting.Color("Box colour", 0x3F000000, "")));
  private final Setting.Toggle teamBox = grouped("Label box", add(new Setting.Toggle("Box in the team's colour", false,
      "Behind a player's name, in the colour the server gives their team")));
  private final Setting.Slider boxOpacity = grouped("Label box", add(new BoxOpacity()));
  {
    Setting.showWhen(boxOpacity, () -> {
      if (box.get()) ((BoxOpacity) boxOpacity).follow();
      return box.get();
    });
  }
  final Setting.Toggle rounded = grouped("Label box", add(new Setting.Toggle("Round box corners", false, "")));
  final Setting.Slider roundness = grouped("Label box", add(new Setting.Slider("Corner roundness", 3, 0, 10, 1, "")));
  final Setting.Slider padSides = grouped("Label box", add(new Setting.Slider("Side padding", 0, 0, 10, 1,
      "")));
  final Setting.Slider padEnds = grouped("Label box", add(new Setting.Slider("Top and bottom padding", 0, 0, 10, 1,
      "")));

  final Setting.Color nameColour = grouped("Name text", add(new Setting.Color("Name colour", 0xFFFFFFFF, "")));
  final Setting.Toggle forceColour = grouped("Name text", add(new Setting.Toggle("Force this colour", false,
      "Ignore colour codes and team colours in names")));

  /** How solid the box is: the same value as the opacity in its colour. */
  private final class BoxOpacity extends Setting.Slider {
    private boolean live;

    BoxOpacity() {
      super("Box opacity (%)", 25, 0, 100, 5, "");
      live = true;
    }

    @Override public void set(Float value) {
      super.set(value);
      if (live) boxColour.set(Math.round(get() * 2.55f) << 24 | boxColour.get() & 0xFFFFFF);
    }

    /** The colour was changed in its picker: this row follows. */
    private void follow() {
      live = false;
      set((float) Math.round((boxColour.get() >>> 24) / 2.55f));
      live = true;
    }
  }

  /** The box's colour behind this name. */
  int boxColour(Entity owner) {
    int own = boxColour.get();
    if (!teamBox.get() || !(owner instanceof EntityPlayer)) return own;
    int team = dev.cbui.feature.hitboxes.HitboxPass.teamTint(owner, own);
    if (team == own) return own;
    // a darker shade: the name is usually written in the team's colour itself
    return team & 0xFF000000 | (team >> 16 & 255) * 2 / 5 << 16 | (team >> 8 & 255) * 2 / 5 << 8 | (team & 255) * 2 / 5;
  }

  /** Nesting depth of the inventory/creative screen drawing the player model. */
  private int modelDepth;
  /** A server hologram (always-visible armor stand name containing yours) floats at your head; refreshed each tick. */
  private boolean hologramOverHead;

  public LabelsModule() {
    super("Nametags", true);
  }

  @Override
  public String category() {
    return "VISUALS";
  }

  /** The module whether or not it is switched on, or null when not registered. */
  public static LabelsModule instance() {
    return Features.get(LabelsModule.class);
  }

  /** The module while it should act, else null. */
  public static LabelsModule active() {
    LabelsModule module = Features.get(LabelsModule.class);
    return module != null && module.enabled() ? module : null;
  }

  @Override
  public void tick() {
    hologramOverHead = false;
    try {
      findHologram();
    } catch (Throwable error) {
      Cbui.reportOnce("nametag hologram check", error);
    }
  }

  private void findHologram() {
    EntityPlayer me = mc.thePlayer;
    if (me == null || mc.theWorld == null) return;
    String mine = me.getName();
    if (mine == null || mine.isEmpty()) return;
    double head = me.posY + me.height;
    AxisAlignedBB around = new AxisAlignedBB(me.posX - 0.6, head - 0.6, me.posZ - 0.6, me.posX + 0.6, head + 1.6, me.posZ + 0.6);
    List<EntityArmorStand> stands = mc.theWorld.getEntitiesWithinAABB(EntityArmorStand.class, around);
    for (EntityArmorStand stand : stands) {
      if (!stand.getAlwaysRenderNameTag() || !stand.hasCustomName()) continue;
      String shown = EnumChatFormatting.getTextWithoutFormattingCodes(stand.getCustomNameTag());
      if (shown != null && shown.contains(mine)) {
        hologramOverHead = true;
        return;
      }
    }
  }

  /** True while the line with the ping is drawn above players' names. */
  public static boolean pings() {
    LabelsModule module = active();
    return module != null && module.ping.get() && !module.hideAll.get();
  }

  // ---- inventory model ----

  public void modelStart() {
    modelDepth++;
  }

  public void modelEnd() {
    if (modelDepth > 0) modelDepth--;
  }

  // ---- decisions asked by the hooks ----

  /**
   * Whether vanilla's name check should say yes for the local player's own label: 1 yes, 0 no, -1 leave it to vanilla.
   */
  public int ownLabel(EntityLivingBase entity) {
    if (entity != mc.thePlayer) return -1;
    if (modelDepth > 0) return onModel.get() && !dev.cbui.feature.emotes.Emotes.previewing() ? 1 : 0;
    if (!ownName.get() || entity != mc.getRenderViewEntity()) return -1;
    if (mc.gameSettings.thirdPersonView == 0) return -1;
    if (entity.isInvisibleToPlayer(mc.thePlayer) || entity.riddenByEntity != null) return 0;
    return hologramOverHead ? 0 : 1;
  }

  /** True when a sneaking entity's label should go through the restyled routine instead of vanilla's inline code. */
  public boolean takesSneakLabel(EntityLivingBase entity) {
    return entity.isSneaking();
  }

  /** Draws a sneaking entity's label through vanilla's label routine (kept to vanilla's 32-block sneak range). */
  public void drawSneakLabel(Render<?> renderer, EntityLivingBase entity, double x, double y, double z) {
    Entity viewer = renderer.getRenderManager().livingPlayer;
    if (viewer == null || entity.getDistanceSqToEntity(viewer) >= 32.0 * 32.0) return;
    GlStateManager.alphaFunc(516, 0.1F);
    String name = entity.getDisplayName().getFormattedText();
    double lowered = y - (entity.isChild() ? entity.height / 2.0 : 0.0);
    ((dev.cbui.mixin.LabelsRenderInvoker) renderer).cbui$drawLivingLabel(entity, name, x, lowered, z, 64);
  }

  /**
   * Vanilla's label routine was called. Returns true when this card handled the label (drawn or skipped), false to let
   * vanilla draw it unchanged.
   */
  public boolean paint(Render<?> renderer, Entity owner, String text, double x, double y, double z, int maxDistance) {
    if (owner == null || text == null || owner instanceof EntityTNTPrimed) return false;
    if (hideAll.get()) return true;
    RenderManager manager = renderer.getRenderManager();
    Entity viewer = manager == null ? null : manager.livingPlayer;
    if (viewer == null) return false;
    int limit = dev.cbui.config.GlobalOptions.nametagDistance;
    double reach = limit > 0 && limit < maxDistance ? limit : maxDistance;
    if (owner.getDistanceSqToEntity(viewer) > reach * reach) return true;
    if (mc.gameSettings.hideGUI && hiddenWithHud(owner)) return true;
    FontRenderer font = renderer.getFontRendererFromRenderManager();
    if (font == null) return false;
    try {
      if (LabelBatch.collecting) LabelBatch.add(this, font, manager.playerViewX, manager.playerViewY, owner, text, x, y, z);
      else LabelPainter.paint(this, font, manager.playerViewX, manager.playerViewY, owner, text, x, y, z);
    } catch (Throwable error) {
      Cbui.reportOnce("nametag draw", error);
    }
    return true;
  }

  private boolean hiddenWithHud(Entity owner) {
    if (owner instanceof EntityPlayer) return f1Players.get();
    if (owner instanceof EntityArmorStand) return f1Stands.get();
    return f1Others.get();
  }

  // the menu shows the main rows first, the rest folded (2026-12-09)
  {
    regroup("More", "Vertical shift", "Shadow under letters", "On inventory model");
    fold("More", "With HUD hidden (F1)", "Label box", "Name text");
    shownWith("Box behind name", "Box colour", "Box in the team's colour", "Round box corners", "Corner roundness", "Side padding", "Top and bottom padding");
  }
}
