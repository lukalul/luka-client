package dev.cbui.feature.inspect;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.feature.helditem.HeldItemModule;
import dev.cbui.hud.Setting;
import dev.cbui.input.GameKey;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.entity.player.EnumPlayerModelParts;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemEgg;
import net.minecraft.item.ItemEnderPearl;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemSnowball;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

/**
 * Inspect: turns the item in your hand so you can look at it. Only the drawn item moves; nothing is sent to the server.
 */
public final class InspectModule extends FeatureModule implements Features.Synced {
  private static final int HANDLE = 0, BOW = 1, FLAT = 2, BLOCKS = 3;

  // Grip points in view space, one small table per item kind.
  private static final float[] GRIP_HANDLE = {0.631F, -0.573F, -0.741F};
  private static final float[] GRIP_BOW = {0.631F, -0.289F, -0.776F};
  private static final float[] GRIP_FLAT = {0.631F, -0.69F, -0.60F};
  private static final float[] GRIP_BLOCKS = {0.56F, -0.74F, -0.72F};
  private static final float[] MIDDLE_ITEM = {0.631F, -0.32F, -0.649F};
  private static final float[] MIDDLE_BLOCKS = {0.56F, -0.45F, -0.72F};

  private static final float[] ELBOW_BASE = {0.80F, -1.15F, -0.45F};
  private static float ARM_SCALE = 0.80F;

  private static final float[] ITEM_SAMPLE = new float[11];
  private static final float[] HAND_SAMPLE = new float[11];
  private static final float[] ARM_HAND = new float[3];
  private static final float[] ARM_ELBOW = new float[3];
  private static final float[] ARM_MATRIX = new float[16];
  private static final float[] ARM_VIEW = new float[16];
  private static final float[] ARM_PLACED = new float[16];
  /** How many times farther away the arm is drawn (and as much larger), so that no item reaches behind it. */
  private static final float BEHIND = 5F;
  private static final FloatBuffer ARM_BUFFER =
      ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();

  private static volatile InspectModule instance;

  private final GameKey key = new GameKey("Inspect", Keyboard.KEY_Y);
  private final Setting.Key keyRow = add(new Setting.Key("Inspect key", Keyboard.KEY_Y,
      "Turns the item in your hand so you can look at it. Press it again at any time to start over. Hitting, blocking or using it ends that"));
  private final Setting.Slider speed = add(new Setting.Slider("Speed", 1F, 0.5F, 2F, 0.1F));
  private final Setting.Toggle hand = add(new Setting.Toggle("Show your hand", true,
      "Your own arm holds the item while you look at it"));
  private final InspectRun run = new InspectRun();
  private final InspectPicker picker = new InspectPicker(new java.util.Random());
  private int slot = -1;
  private Item item;

  /** Test aid: when 0 or more, the time in ms that counts here instead of the real one. */
  public static volatile double clock = -1;

  private static float handLower;
  private static float armLift;
  private static boolean armPair;
  private static boolean handDraw;

  public InspectModule() {
    super("Inspect", true);
    keyRow.bind(key);
    instance = this;
    Thread loader = new Thread(() -> {
      try {
        InspectMove.all();
        Throwable error = InspectMove.failure();
        if (error != null) Cbui.reportOnce("inspect", error);
      } catch (Throwable error) {
        Cbui.reportOnce("inspect", error);
      }
    }, "luka-inspect");
    loader.setDaemon(true);
    loader.start();
  }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() {
    return "inspect item sword look spin flip hand viewmodel animation";
  }

  @Override public void enabled(boolean value) {
    super.enabled(value);
    if (!value) {
      try {
        run.cancel(now());
      } catch (Throwable error) {
        Cbui.reportOnce("inspect", error);
      }
    }
  }

  private static double now() {
    double set = clock;
    return set >= 0 ? set : System.nanoTime() / 1e6;
  }

  static InspectKind moveFor(Item item) {
    if (item instanceof ItemSword) return InspectKind.SWORD;
    if (item instanceof ItemBow) return InspectKind.BOW;
    if (item instanceof ItemBlock) return InspectKind.BLOCK;
    if (item instanceof ItemFood || item instanceof ItemPotion || item instanceof ItemEnderPearl
        || item instanceof ItemSnowball || item instanceof ItemEgg) return InspectKind.FOOD;
    return InspectKind.TOOL;
  }

  private static int kindFor(Item item) {
    if (item instanceof ItemBlock) return BLOCKS;
    if (item instanceof ItemFood || item instanceof ItemPotion || item instanceof ItemEnderPearl
        || item instanceof ItemSnowball || item instanceof ItemEgg) return FLAT;
    if (item instanceof ItemBow) return BOW;
    return HANDLE;
  }

  /** The point the item turns about: where it is held, or its middle for food and blocks. */
  private static float[] pivot(int kind, InspectMove move) {
    if (move.kind() == InspectKind.FOOD || move.kind() == InspectKind.BLOCK)
      return kind == BLOCKS ? MIDDLE_BLOCKS : MIDDLE_ITEM;
    return grip(kind);
  }

  /** Where the hand holds it. */
  private static float[] grip(int kind) {
    switch (kind) {
      case BOW: return GRIP_BOW;
      case FLAT: return GRIP_FLAT;
      case BLOCKS: return GRIP_BLOCKS;
      default: return GRIP_HANDLE;
    }
  }

  @Override public void sync() {
    try {
      key.list();
      EntityPlayerSP me = mc.thePlayer;
      if (me == null || mc.theWorld == null || dev.cbui.input.InputTrack.replaying()) {
        key.pressed(); // dropped
        if (me == null || mc.theWorld == null) run.stop();
        return;
      }
      double now = now();
      boolean pressed = key.pressed();
      if (!enabled() || mc.currentScreen != null || mc.gameSettings.thirdPersonView != 0 || !me.isEntityAlive()) {
        run.cancel(now);
      } else if (run.running(now)) {
        if (me.isSwingInProgress || me.isUsingItem()) run.hit(now);
        else {
          ItemStack held = me.getHeldItem();
          Item current = held == null ? null : held.getItem();
          if (me.inventory.currentItem != slot || current != item) run.cancel(now);
        }
      }
      if (!hand.get() && run.move() != null && run.move().kind() == InspectKind.HANDS) run.stop();
      if (pressed && enabled() && mc.currentScreen == null && mc.gameSettings.thirdPersonView == 0
          && me.isEntityAlive() && !me.isSwingInProgress && !me.isUsingItem()) {
        ItemStack held = me.getHeldItem();
        if (held == null) {
          if (hand.get()) {
            InspectMove move = picker.next(InspectKind.HANDS, run.running(now));
            if (run.press(now, move, speed.get())) {
              slot = me.inventory.currentItem;
              item = null;
            }
          }
        } else if (held.getItem() != Items.filled_map) {
          InspectMove move = picker.next(moveFor(held.getItem()), run.running(now));
          if (run.press(now, move, speed.get())) {
            slot = me.inventory.currentItem;
            item = held.getItem();
          }
        }
      }
    } catch (Throwable error) {
      Cbui.reportOnce("inspect", error);
    }
  }

  /** Called by the mixin on the matrix right before the game places the item. */
  public static void apply() {
    try {
      InspectModule m = instance;
      Minecraft mc = Minecraft.getMinecraft();
      EntityPlayerSP me = mc.thePlayer;
      if (m == null) return;
      if (me == null || mc.theWorld == null) {
        m.run.stop();
        return;
      }
      double now = now();
      if (!m.run.running(now)) return;
      InspectMove move = m.run.move();
      if (move.kind() == InspectKind.HANDS) return;
      InspectBlur.drawn();
      if (me.isSwingInProgress || me.isUsingItem()) m.run.hit(now);
      float[] v = ITEM_SAMPLE;
      m.run.pose(now, v);
      ItemStack held = me.getHeldItem();
      Item item = held == null ? null : held.getItem();
      int kind = kindFor(item);
      if (m.hand.get() && !me.isInvisible()) {
        HeldItemModule place = HeldItemModule.active();
        armPair = false;
        armLift = place == null ? 0F : place.lift();
        float[] p = grip(kind);
        float movedX = p[0] + v[0];
        float movedY = p[1] + v[1];
        float movedZ = p[2] + v[2];
        float entry = v[10];
        float hx = movedX + v[6] + 0.10F * entry;
        float hy = movedY + v[7] - (0.40F + armLift) * entry;
        float hz = movedZ + v[8];
        float ex = ELBOW_BASE[0] + 0.5F * (hx - p[0]);
        float ey = ELBOW_BASE[1];
        float ez = ELBOW_BASE[2];
        float roll = v[9];
        boolean slim = "slim".equals(me.getSkinType());
        float middle = slim ? -0.5F : -1F;
        boolean sleeve = me.isWearing(EnumPlayerModelParts.RIGHT_SLEEVE);
        drawArm(me, hx, hy, hz, ex, ey, ez, roll, middle, false, sleeve);
      }
      transform(v, kind, move);
    } catch (Throwable error) {
      Cbui.reportOnce("inspect", error);
    }
  }

  /** Called by the mixin before the game draws its own empty-hand arm. 0 = nothing, 1 = skip, 2 = draw lowered. */
  public static int handsState() {
    InspectModule m = instance;
    Minecraft mc = Minecraft.getMinecraft();
    EntityPlayerSP me = mc.thePlayer;
    if (m == null) return 0;
    if (me == null || mc.theWorld == null) {
      m.run.stop();
      return 0;
    }
    double now = now();
    if (!m.run.running(now) || m.run.move().kind() != InspectKind.HANDS || !m.hand.get()) return 0;
    InspectBlur.drawn();
    if (me.isSwingInProgress || me.isUsingItem()) m.run.hit(now);
    m.run.pose(now, HAND_SAMPLE);
    handDraw = true;
    float lower = InspectRun.lower(HAND_SAMPLE[1]);
    handLower = 0.7F * lower;
    return lower >= 0.999F ? 1 : 2;
  }

  public static float handsLower() {
    return handLower;
  }

  /** Draws both of the player's own arms for the empty-hand move. */
  public static void drawHands() {
    try {
      if (!handDraw) return;
      Minecraft mc = Minecraft.getMinecraft();
      EntityPlayerSP me = mc.thePlayer;
      if (me == null || me.isInvisible()) return;
      float[] v = HAND_SAMPLE;
      armLift = 0F;
      armPair = true;
      float x = v[0], y = v[1], z = v[2];
      float roll = v[9];
      boolean slim = "slim".equals(me.getSkinType());
      float rightMiddle = slim ? -0.5F : -1F;
      float leftMiddle = slim ? 0.5F : 1F;
      boolean rightSleeve = me.isWearing(EnumPlayerModelParts.RIGHT_SLEEVE);
      boolean leftSleeve = me.isWearing(EnumPlayerModelParts.LEFT_SLEEVE);
      drawArm(me, 0.36F + x, -0.95F + y, -0.85F + z, 0.62F, -1.75F, -0.45F, roll, rightMiddle, false, rightSleeve);
      drawArm(me, -0.36F - x, -0.95F + y, -0.85F + z, -0.62F, -1.75F, -0.45F, -roll, leftMiddle, true, leftSleeve);
    } catch (Throwable error) {
      Cbui.reportOnce("inspect", error);
    }
  }

  private static void drawArm(EntityPlayerSP me, float hx, float hy, float hz, float ex, float ey, float ez,
      float roll, float middle, boolean left, boolean sleeve) {
    Minecraft mc = Minecraft.getMinecraft();
    mc.getTextureManager().bindTexture(me.getLocationSkin());
    RenderPlayer rp = (RenderPlayer) mc.getRenderManager().<net.minecraft.client.entity.AbstractClientPlayer>getEntityRenderObject(me);
    ModelPlayer model = rp.getMainModel();
    ModelRenderer arm = left ? model.bipedLeftArm : model.bipedRightArm;
    ModelRenderer wear = left ? model.bipedLeftArmwear : model.bipedRightArmwear;
    ARM_HAND[0] = hx; ARM_HAND[1] = hy; ARM_HAND[2] = hz;
    ARM_ELBOW[0] = ex; ARM_ELBOW[1] = ey; ARM_ELBOW[2] = ez;
    InspectArm.matrix(ARM_HAND, ARM_ELBOW, roll, ARM_SCALE, InspectArm.reach(ARM_HAND, ARM_ELBOW, ARM_SCALE, armLift),
        middle, ARM_MATRIX);
    if (armPair) { // the two arms touch, they do not pass through each other
      ARM_MATRIX[12] += (left ? -1 : 1) * InspectArm.across(ARM_MATRIX, middle, left);
    } else {
      ARM_BUFFER.clear();
      GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, ARM_BUFFER);
      ARM_BUFFER.get(ARM_VIEW);
      System.arraycopy(ARM_MATRIX, 0, ARM_PLACED, 0, 16);
      InspectArm.behind(ARM_VIEW, ARM_PLACED, BEHIND, ARM_MATRIX);
    }
    ARM_BUFFER.clear();
    ARM_BUFFER.put(ARM_MATRIX);
    ARM_BUFFER.flip();
    GlStateManager.color(1F, 1F, 1F, 1F);
    GlStateManager.pushMatrix();
    try {
      if (!armPair) GlStateManager.loadIdentity();
      GlStateManager.multMatrix(ARM_BUFFER);
      renderPart(arm);
      if (sleeve) renderPart(wear);
    } finally {
      GlStateManager.popMatrix();
    }
  }

  private static void renderPart(ModelRenderer part) {
    float rpx = part.rotationPointX, rpy = part.rotationPointY, rpz = part.rotationPointZ;
    float rax = part.rotateAngleX, ray = part.rotateAngleY, raz = part.rotateAngleZ;
    float ox = part.offsetX, oy = part.offsetY, oz = part.offsetZ;
    boolean show = part.showModel, hidden = part.isHidden;
    try {
      part.rotationPointX = 0F; part.rotationPointY = 0F; part.rotationPointZ = 0F;
      part.rotateAngleX = 0F; part.rotateAngleY = 0F; part.rotateAngleZ = 0F;
      part.offsetX = 0F; part.offsetY = 0F; part.offsetZ = 0F;
      part.showModel = true;
      part.isHidden = false;
      part.render(0.0625F);
    } finally {
      part.rotationPointX = rpx; part.rotationPointY = rpy; part.rotationPointZ = rpz;
      part.rotateAngleX = rax; part.rotateAngleY = ray; part.rotateAngleZ = raz;
      part.offsetX = ox; part.offsetY = oy; part.offsetZ = oz;
      part.showModel = show;
      part.isHidden = hidden;
    }
  }

  private static void transform(float[] v, int kind, InspectMove move) {
    float[] p = pivot(kind, move);
    float x = v[0];
    float y = v[1];
    float z = v[2];
    float rx = shortAngle(v[3]);
    float ry = shortAngle(v[4]);
    float rz = shortAngle(v[5]);
    GlStateManager.translate(p[0] + x, p[1] + y, p[2] + z);
    GlStateManager.rotate(rz, 0F, 0F, 1F);
    GlStateManager.rotate(ry, 0F, 1F, 0F);
    GlStateManager.rotate(rx, 1F, 0F, 0F);
    GlStateManager.translate(-p[0], -p[1], -p[2]);
  }

  private static float shortAngle(float angle) {
    return angle - 360F * Math.round(angle / 360F);
  }

  /** Test aid: changes a grip point at run time; returns "ok" or the error text. */
  public static String tryGrip(String kind, String xyz) {
    try {
      if (kind == null) return "kind is null";
      float[] target = gripTarget(kind.trim().toLowerCase(Locale.ROOT));
      if (target == null) return "unknown kind: " + kind;
      float[] v = parsePoint(xyz);
      if (v == null) return "bad point: " + xyz;
      target[0] = v[0];
      target[1] = v[1];
      target[2] = v[2];
      return "ok";
    } catch (Throwable error) {
      return error.getMessage() == null ? error.toString() : error.getMessage();
    }
  }

  /** Test aid: changes the arm's elbow point at run time; returns "ok" or the error text. */
  public static String tryElbow(String xyz) {
    try {
      float[] v = parsePoint(xyz);
      if (v == null) return "bad point: " + xyz;
      ELBOW_BASE[0] = v[0];
      ELBOW_BASE[1] = v[1];
      ELBOW_BASE[2] = v[2];
      return "ok";
    } catch (Throwable error) {
      return error.getMessage() == null ? error.toString() : error.getMessage();
    }
  }

  /** Test aid: changes the arm's scale at run time; returns "ok" or the error text. */
  public static String tryScale(String n) {
    try {
      if (n == null) return "scale is null";
      float s = Float.parseFloat(n.trim());
      if (Float.isNaN(s) || Float.isInfinite(s)) return "bad scale: " + n;
      ARM_SCALE = s;
      return "ok";
    } catch (Throwable error) {
      return error.getMessage() == null ? error.toString() : error.getMessage();
    }
  }

  private static float[] gripTarget(String kind) {
    if ("handle".equals(kind)) return GRIP_HANDLE;
    if ("bow".equals(kind)) return GRIP_BOW;
    if ("flat".equals(kind)) return GRIP_FLAT;
    if ("blocks".equals(kind)) return GRIP_BLOCKS;
    if ("toss".equals(kind)) return MIDDLE_ITEM;
    if ("tossblocks".equals(kind)) return MIDDLE_BLOCKS;
    return null;
  }

  private static float[] parsePoint(String text) {
    if (text == null) return null;
    String[] parts = text.split(",");
    if (parts.length != 3) return null;
    float[] out = new float[3];
    for (int i = 0; i < 3; i++) {
      try {
        out[i] = Float.parseFloat(parts[i].trim());
      } catch (NumberFormatException error) {
        return null;
      }
      if (Float.isNaN(out[i]) || Float.isInfinite(out[i])) return null;
    }
    return out;
  }
}
