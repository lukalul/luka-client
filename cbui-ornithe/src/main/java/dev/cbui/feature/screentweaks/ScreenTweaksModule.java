package dev.cbui.feature.screentweaks;

import dev.cbui.feature.FeatureModule;
import dev.cbui.hud.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

/**
 * Tweaks for menus and container screens:
 * <ul>
 * <li>Keep screens open: a close-window packet resets the open container but leaves a non-container screen (chat, luka's
 * menus) on screen ({@code ScreenTweaksNetHandlerMixin}).</li>
 * <li>Keep open when warped: joining another world keeps the chat or menu ({@code WarpNetHandlerMixin}).</li>
 * <li>Keep cursor: a screen that opens shortly after another one closed puts the cursor back where it was instead of the
 * window centre ({@code ScreenTweaksMinecraftMixin}).</li>
 * <li>Click outside to close: a left click outside a container's box with an empty cursor closes it
 * ({@code ScreenTweaksContainerMixin}).</li>
 * <li>Background and texture opacity, title and inventory label colours ({@code ScreenTweaksScreenMixin},
 * {@code ScreenTweaksContainerMixin}, {@code ScreenTweaksLayersMixin}).</li>
 * <li>Sizes: container screens and the bottom HUD each at a size of their own ({@link ScreenSizes}).</li>
 * </ul>
 * Opacity 100%, the 0x404040 colours and size 1 are vanilla, so those rows change nothing until they are moved.
 */
public final class ScreenTweaksModule extends FeatureModule {
  /** The colour vanilla draws container titles and the "Inventory" label in. */
  public static final int VANILLA_LABEL = 0xFF404040;
  /** How long after a screen closed a newly opened screen still gets the old cursor position. */
  private static final long REOPEN_WINDOW_MS = 1000L;

  private static volatile ScreenTweaksModule instance;

  /** Alpha factor for the container texture while a background layer draws; 1 everywhere else. */
  private static float textureAlpha = 1f;

  private static int cursorX, cursorY, cursorDisplayW, cursorDisplayH;
  private static long closedAt;

  private final Setting.Toggle keepScreens = grouped("Screens", add(new Setting.Toggle("Keep screens open", true,
      "When the server closes a container, chat or a menu you have open stays open")));
  private final Setting.Toggle keepOnWarp = grouped("Screens", add(new Setting.Toggle("Keep open when warped", true,
      "Sent to another lobby or server while typing or in a menu: the chat with your text, or the menu, stays open")));
  private final Setting.Toggle keepCursor = grouped("Screens", add(new Setting.Toggle("Keep cursor when reopening", false,
      "A screen that opens right after another one closed keeps the cursor where it was instead of centring it")));
  private final Setting.Toggle clickOut = grouped("Containers", add(new Setting.Toggle("Click outside to close", false,
      "A left click outside a container closes it. Only with nothing on the cursor, so no items are dropped")));
  private final Setting.Slider backgroundOpacity = grouped("Containers", add(new Setting.Slider("Background opacity (%)", 100, 0, 100, 5,
      "The dark shade drawn over the world behind containers")));
  private final Setting.Slider textureOpacity = grouped("Containers", add(new Setting.Slider("Texture opacity (%)", 100, 0, 100, 5,
      "The container picture itself (slots, frame)")));
  private final Setting.Color titleColour = grouped("Text", add(new Setting.Color("Title colour", VANILLA_LABEL,
      "The container name, for example Chest")));
  private final Setting.Color inventoryColour = grouped("Text", add(new Setting.Color("Inventory label colour", VANILLA_LABEL,
      "The Inventory label above your own slots")));
  private final Setting.Slider containerSize = grouped("Sizes", add(new Setting.Slider("Inventory size", 1f,
      ScreenSizes.SMALLEST, ScreenSizes.LARGEST, ScreenSizes.STEP,
      "Size of the inventory, chests, furnaces and every other container. 1 is the game's own size, 0.5 is half of it."
          + " A size too big for the window is lowered. Applies when a container opens")));
  private final Setting.Slider hotbarSize = grouped("Sizes", add(new Setting.Slider("Hotbar size", 1f,
      ScreenSizes.SMALLEST, ScreenSizes.LARGEST, ScreenSizes.STEP,
      "Size of the hotbar, the held item name and the health, food, armour and XP bars, kept at the bottom centre."
          + " 1 is the game's own size, 0.5 is half of it")));
  /** The sizes as they were saved before the sliders (a GUI scale); taken over once, then left at Game. */
  private final Setting.Choice oldContainerSize = grouped("Sizes", Setting.showWhen(add(new Setting.Choice("Inventory & containers",
      ScreenSizes.GAME, ScreenSizes.OLD_SIZES)), () -> false));
  private final Setting.Choice oldHotbarSize = grouped("Sizes", Setting.showWhen(add(new Setting.Choice("Hotbar & bars",
      ScreenSizes.GAME, ScreenSizes.OLD_SIZES)), () -> false));
  private final Setting.Toggle hideFood = grouped("Bars", add(new Setting.Toggle("Hide hunger bar", false,
      "The hunger icons above the hotbar are not drawn (a ridden animal's health still is)")));
  private final Setting.Toggle hideArmour = grouped("Bars", add(new Setting.Toggle("Hide armor bar", false,
      "The armour icons above the health bar are not drawn")));

  public ScreenTweaksModule() {
    super("Screen Tweaks", true);
    instance = this;
  }

  @Override public String category() { return "UTILITY"; }

  @Override public String searchWords() {
    return "warp lobby server switch typing chat stays open container chest inventory gui menu cursor mouse click outside close opacity transparent background title label colour color"
        + " size scale gui scale hotbar health food armour armor xp bars bigger smaller hide hunger bar armor bar";
  }

  private static ScreenTweaksModule active() {
    ScreenTweaksModule m = instance;
    return m != null && m.enabled() ? m : null;
  }

  // ---- bars ----

  /** True when the hunger icons should not be drawn. */
  public static boolean hideFoodBar() {
    ScreenTweaksModule m = active();
    return m != null && m.hideFood.get();
  }

  /** True when the armour icons should not be drawn. */
  public static boolean hideArmourBar() {
    ScreenTweaksModule m = active();
    return m != null && m.hideArmour.get();
  }

  /**
   * False for an icon of a hidden bar. The bars are told apart by where the icon sits in the game's icon sheet, which
   * stays the same whatever other mods do to the drawing code: hunger icons are the 9x9 row at 27, armour icons the
   * first three 9x9 cells of the row at 9 (a ridden animal's hearts share that row further right).
   */
  public static boolean drawBarIcon(int u, int v, int width, int height) {
    if (width != 9 || height != 9) return true;
    if (v == 27) return !hideFoodBar();
    if (v == 9 && u <= 34) return !hideArmourBar();
    return true;
  }

  // ---- sizes ----

  /** Size of container screens as a share of the game's GUI size. */
  static float containerSize() {
    ScreenTweaksModule m = active();
    return m == null ? 1f : size(m.containerSize, m.oldContainerSize);
  }

  /** Size of the bottom HUD as a share of the game's GUI size. */
  static float hotbarSize() {
    ScreenTweaksModule m = active();
    return m == null ? 1f : size(m.hotbarSize, m.oldHotbarSize);
  }

  private static float size(Setting.Slider slider, Setting.Choice old) {
    if (!ScreenSizes.GAME.equals(old.get())) {
      slider.set(ScreenSizes.fromOld(old.get()));
      old.set(ScreenSizes.GAME);
    }
    return slider.get();
  }

  // ---- keep screens open ----

  /**
   * Called where a close-window packet would close the current screen. When the open screen is not a container and the
   * setting is on, does the container part of the close (cursor stack cleared, inventory container back) and returns true
   * so the screen stays; otherwise returns false and the vanilla close runs.
   */
  public static boolean keepScreenOnServerClose() {
    try {
      ScreenTweaksModule m = active();
      if (m == null || !m.keepScreens.get()) return false;
      Minecraft mc = Minecraft.getMinecraft();
      GuiScreen screen = mc.currentScreen;
      if (screen == null || screen instanceof GuiContainer || mc.thePlayer == null) return false;
      mc.thePlayer.inventory.setItemStack(null);
      mc.thePlayer.openContainer = mc.thePlayer.inventoryContainer;
      return true;
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("screen tweaks keep screen", error);
      return false;
    }
  }

  /**
   * Asked where joining a world or arriving in it would put another screen (or none) in place of the open one. Only the
   * chat, luka's own menus and the options screens stay: they hold nothing of the world that is left.
   */
  public static boolean keepScreenOnWarp() {
    try {
      ScreenTweaksModule m = active();
      Minecraft mc = Minecraft.getMinecraft();
      return m != null && m.keepOnWarp.get() && mc.theWorld != null && staysOpen(mc.currentScreen);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("screen tweaks keep on warp", error);
      return false;
    }
  }

  private static boolean staysOpen(GuiScreen screen) {
    if (screen == null || screen instanceof GuiContainer || screen instanceof net.minecraft.client.gui.GuiMainMenu
        || screen instanceof net.minecraft.client.gui.GuiSleepMP) return false;
    return screen instanceof net.minecraft.client.gui.GuiChat || screen instanceof net.minecraft.client.gui.GuiIngameMenu
        || screen instanceof net.minecraft.client.gui.GuiOptions || screen instanceof net.minecraft.client.gui.GuiControls
        || screen instanceof net.minecraft.client.gui.GuiVideoSettings || screen instanceof net.minecraft.client.gui.ScreenChatOptions
        || screen instanceof net.minecraft.client.gui.GuiScreenResourcePacks
        || screen.getClass().getName().startsWith("dev.cbui.gui.");
  }

  // ---- keep cursor ----

  /** A screen is about to be closed or replaced: remembers where the cursor is. */
  public static void screenClosing() {
    try {
      ScreenTweaksModule m = active();
      if (m == null || !m.keepCursor.get() || !Mouse.isCreated() || Mouse.isGrabbed()) return;
      cursorX = Mouse.getX();
      cursorY = Mouse.getY();
      cursorDisplayW = Display.getWidth();
      cursorDisplayH = Display.getHeight();
      closedAt = System.currentTimeMillis();
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("screen tweaks cursor", error);
    }
  }

  /**
   * The mouse was just released for a newly opened screen. Vanilla moves the cursor to the window centre before it
   * releases the mouse, but GLFW (under legacy-lwjgl3 and the Vulkan renderer) puts the cursor back where it was before
   * the mouse was grabbed, so the screen opened wherever the cursor last was. The centre is set again here, after the
   * release. With "Keep cursor when reopening" on and a screen closed less than a second ago, the cursor goes back to
   * where it was then instead (same window size only).
   */
  public static void cursorReleased(GuiScreen screen) {
    long at = closedAt;
    closedAt = 0L;
    try {
      if (screen == null || !Mouse.isCreated() || Mouse.isGrabbed() || !Display.isActive()) return;
      ScreenTweaksModule m = active();
      boolean keep = m != null && m.keepCursor.get() && at != 0L && System.currentTimeMillis() - at <= REOPEN_WINDOW_MS
          && Display.getWidth() == cursorDisplayW && Display.getHeight() == cursorDisplayH;
      if (keep) {
        Mouse.setCursorPosition(cursorX, cursorY);
      } else {
        Mouse.setCursorPosition(Display.getWidth() / 2, Display.getHeight() / 2);
      }
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("screen tweaks cursor", error);
    }
  }

  // ---- click outside to close ----

  /** True when a left click outside a container should close it. */
  public static boolean clickOutToClose() {
    ScreenTweaksModule m = active();
    return m != null && m.clickOut.get();
  }

  // ---- background shade ----

  /** One of the two colours of the shade behind a container, with its alpha scaled by the background opacity. */
  public static int shade(int argb) {
    ScreenTweaksModule m = active();
    if (m == null) return argb;
    float k = m.backgroundOpacity.get() / 100f;
    if (k >= 1f) return argb;
    int alpha = Math.round((argb >>> 24) * Math.max(0f, k));
    return (alpha << 24) | (argb & 0x00FFFFFF);
  }

  // ---- texture opacity ----

  /** Right before a container's background layer draws. */
  public static void beginTexture() {
    ScreenTweaksModule m = active();
    float k = m == null ? 1f : Math.max(0f, Math.min(1f, m.textureOpacity.get() / 100f));
    textureAlpha = k;
    if (k < 1f) {
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
      GlStateManager.color(1f, 1f, 1f, k);
    }
  }

  /** Alpha for a colour call inside a background layer: scaled by the texture opacity, with blending on. */
  public static float textureAlpha(float alpha) {
    float k = textureAlpha;
    if (k >= 1f) return alpha;
    GlStateManager.enableBlend();
    return alpha * k;
  }

  /** Right after a container's background layer drew: back to opaque drawing with blending off, as vanilla left it. */
  public static void endTexture() {
    if (textureAlpha >= 1f) return;
    textureAlpha = 1f;
    GlStateManager.color(1f, 1f, 1f, 1f);
    GlStateManager.disableBlend();
  }

  /** Before the entity preview in a background layer: drawn opaque, it is not part of the texture. */
  public static void entityStart() {
    if (textureAlpha >= 1f) return;
    GlStateManager.color(1f, 1f, 1f, 1f);
    GlStateManager.disableBlend();
  }

  /** After the entity preview: translucent drawing again for the rest of the layer. */
  public static void entityEnd() {
    float k = textureAlpha;
    if (k >= 1f) return;
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.color(1f, 1f, 1f, k);
  }

  // ---- label colours ----

  /**
   * Colour for a label a container draws in its foreground layer. Only the vanilla label colour is replaced: the player
   * inventory's name gets the inventory label colour, any other label (the container name) the title colour.
   */
  public static int labelColour(String text, int colour) {
    if ((colour & 0x00FFFFFF) != (VANILLA_LABEL & 0x00FFFFFF)) return colour;
    ScreenTweaksModule m = active();
    if (m == null) return colour;
    int title = m.titleColour.get(), inventory = m.inventoryColour.get();
    if (title == VANILLA_LABEL && inventory == VANILLA_LABEL) return colour;
    return text != null && text.equals(inventoryName()) ? inventory : title;
  }

  private static String inventoryName() {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      if (mc.thePlayer == null) return null;
      return mc.thePlayer.inventory.getDisplayName().getUnformattedText();
    } catch (Throwable error) {
      return null;
    }
  }

  // the menu shows the main rows first, the rest folded (2026-12-09)
  {
    fold("Text", "Sizes");
  }
}
