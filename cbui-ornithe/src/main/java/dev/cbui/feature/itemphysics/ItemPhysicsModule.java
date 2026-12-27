package dev.cbui.feature.itemphysics;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.item.EntityItem;

/**
 * Item Physics: a dropped item tumbles while it falls and lies on the ground instead of floating and spinning. Only the
 * picture changes; where the item is and when it is picked up stay the game's own.
 */
public final class ItemPhysicsModule extends FeatureModule {
  /** Degrees of tumbling per tick at a slider of 100, and how much of the way to rest an item goes per tick once it lies. */
  private static final float RATE = 16f, SETTLE = 0.45f;

  private final Setting.Slider spin = add(new Setting.Slider("Tumble speed", 100, 0, 300, 10, "How fast an item turns while it falls. 0: it falls flat"));
  private final Setting.Toggle anyWay = add(new Setting.Toggle("Lie in any direction", true, "Off: all items point the same way"));

  /** Per item: the angle it has tumbled to, and the time it was last drawn (ticks). Dropped with the item. */
  private final Map<EntityItem, float[]> tumbles = new WeakHashMap<>();

  public ItemPhysicsModule() { super("Item Physics", false); }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() { return "dropped items ground drop realistic flat 3d"; }

  /** The module when it is switched on, otherwise null. */
  public static ItemPhysicsModule active() {
    try {
      ItemPhysicsModule module = Features.get(ItemPhysicsModule.class);
      return module != null && module.enabled() ? module : null;
    } catch (Throwable failure) {
      return null;
    }
  }

  /**
   * Called with the matrix at the item's place, upright, right before the game turns it by {@code spun} degrees.
   *
   * @param flat a picture item, which lies on its side; blocks stand on their bottom
   * @param centre how high above that place's own zero the item's middle is drawn
   * @param foot how far that place is above the ground
   * @param size the item's height
   * @param copies how many are drawn for the stack
   */
  public void lay(EntityItem item, float partialTicks, boolean flat, float centre, float foot, float size, int copies, float spun) {
    float now = item.ticksExisted + partialTicks;
    float[] t = tumbles.get(item);
    boolean lies = item.onGround;
    if (t == null) tumbles.put(item, t = new float[] {lies ? 0f : hash(item.getEntityId() * 31) * 360f, now});
    float passed = Math.max(0f, Math.min(5f, now - t[1]));
    t[1] = now;
    if (lies) {
      // on to the nearest side it can lie on; a pile keeps its top up
      float step = flat ? 180f : copies > 1 ? 360f : 90f, rest = Math.round(t[0] / step) * step;
      t[0] = Math.abs(rest - t[0]) < 0.5f ? rest % 360f : rest + (t[0] - rest) * (float) Math.pow(1f - SETTLE, passed);
    } else {
      double fast = Math.sqrt(item.motionX * item.motionX + item.motionY * item.motionY + item.motionZ * item.motionZ);
      float pace = item.isInWater() ? 0.2f : (float) Math.max(0.35, Math.min(1.8, 0.35 + fast * 2.5));
      t[0] = (t[0] + RATE * pace * spin.get() / 100f * passed) % 360f;
    }
    float thick = flat ? size / 16f : size;
    // the middle's height above the ground: half its thickness when it lies, enough for its corners while it turns
    float turning = Math.abs((float) Math.sin(Math.toRadians(t[0] * (flat ? 1f : 2f))));
    float high = thick / 2f + turning * (flat ? (size - thick) / 2f : size * 0.207f) + (flat ? (copies - 1) * STACK * size / 2f : 0f) + 0.004f;
    GlStateManager.translate(0f, high - foot, 0f);
    if (anyWay.get()) GlStateManager.rotate(hash(item.getEntityId()) * 360f, 0f, 1f, 0f);
    if (t[0] != 0f) GlStateManager.rotate(t[0], 1f, 0f, 0f);
    if (flat) GlStateManager.rotate(90f, 1f, 0f, 0f);
    GlStateManager.translate(0f, -centre, 0f);
    GlStateManager.rotate(-spun, 0f, 1f, 0f);
  }

  /** How far apart the pictures of a stack are, for an item one high. */
  private static final float STACK = 0.09375f;

  /** Always the same number from 0 to 1 for an item. */
  private static float hash(int id) {
    int h = id * 0x9E3779B1;
    return ((h ^ h >>> 15) & 0xFFFF) / 65536f;
  }
}
