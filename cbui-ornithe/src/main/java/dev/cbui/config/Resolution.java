package dev.cbui.config;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.DisplayMode;
import org.lwjgl.opengl.GL11;

/**
 * The Resolution row in Video Settings, on the Vulkan renderer's window (pylon). The normal renderer's window (LWJGL) has
 * the stretched sizes only: the window reports the chosen size to everything outside the library ({@code LwjglDisplayMixin}),
 * the mouse is converted where it is read ({@code LwjglMouseMixin}).
 * <ul>
 *   <li>Exclusive fullscreen (Borderless off): the monitor switches to that mode, as Argentum and OptiFine do it.</li>
 *   <li>Borderless: the monitor keeps its own mode. The window reports the chosen size to the game instead
 *       ({@code PylonDisplayMixin}), so the game, its menus and the mouse all work at that size, and the renderer stretches the
 *       picture over the screen. It looks like the same resolution in exclusive fullscreen.</li>
 * </ul>
 * A normal window is not affected. "Native" ({@link GlobalOptions#resolution} empty) is the monitor's own resolution.
 * <p>
 * Stretched sizes ("1440x1080 stretched"): the game is drawn at that size in every window mode (a normal window,
 * borderless and fullscreen, where the monitor keeps its own mode) and the picture is stretched over the whole window, for
 * a 4:3 or other narrow picture on a wide screen. The window reports the size to the game ({@code PylonDisplayMixin}), the
 * mouse follows (pylon maps it from the real window), and the picture is stretched by the Vulkan renderer, or on the normal
 * renderer by drawing the game's framebuffer over the real window ({@code StretchBlitMixin}). Any "WxH stretched" in the
 * saved setting works, also one that is not in the list.
 */
public final class Resolution {
  /** Size the borderless window reports to the game, 0 for its real size. Read by PylonDisplayMixin. */
  public static volatile int borderlessWidth, borderlessHeight;
  /** The chosen size is a stretched one: reported in every window mode, not only borderless. Read by PylonDisplayMixin. */
  public static volatile boolean stretched;
  /** The window's real size, as the window would report it without this setting (kept by PylonDisplayMixin). */
  public static volatile int realWidth, realHeight;
  /** Suffix of the stretched choices. */
  public static final String STRETCHED = " stretched";
  private static boolean resizedForStretch;

  private static Object pylon;
  private static boolean pylonChecked;
  private static String appliedExclusive;
  private static Method isExclusive;

  private Resolution() {}

  /** On pylon's window (the Vulkan renderer) every choice works; on LWJGL's the stretched ones, drawn from the game's framebuffer. */
  public static boolean supported() {
    return window() == WINDOW_PYLON || window == WINDOW_LWJGL && !Minecraft.isRunningOnMac && OpenGlHelper.isFramebufferEnabled();
  }

  private static final int WINDOW_PYLON = 1, WINDOW_LWJGL = 2;
  private static int window;

  /** Whose window the game runs in, 0 before there is one. pylon can be among the mods without its window being used. */
  private static int window() {
    if (window == 0) window = pylon() != null ? WINDOW_PYLON : Display.isCreated() ? WINDOW_LWJGL : 0;
    return window;
  }

  /** LWJGL's window reports the chosen size now. Read by LwjglDisplayMixin and LwjglMouseMixin; always off on pylon. */
  public static volatile boolean lwjgl;

  /** A mouse position in the real window as one in the size the game is drawn at. */
  public static int toGameX(int x) { return lwjgl && realWidth > 0 ? (int) ((x + 0.5f) * borderlessWidth / realWidth) : x; }
  public static int toGameY(int y) { return lwjgl && realHeight > 0 ? (int) ((y + 0.5f) * borderlessHeight / realHeight) : y; }
  /** The way back, for code that puts the pointer somewhere. */
  public static int toWindowX(int x) { return lwjgl && borderlessWidth > 0 ? Math.round((x + 0.5f) * realWidth / borderlessWidth - 0.5f) : x; }
  public static int toWindowY(int y) { return lwjgl && borderlessHeight > 0 ? Math.round((y + 0.5f) * realHeight / borderlessHeight - 0.5f) : y; }

  /** Whether pylon is among the mods, asked once: without it, looking for its class went through every jar in every frame. */
  static final boolean PYLON = isPylonLoaded();

  private static boolean isPylonLoaded() {
    try { return net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("pylon"); } catch (Throwable t) { return false; }
  }

  private static Object pylon() {
    if (pylon != null || !PYLON) return pylon;
    try {
      Class<?> c = Class.forName("pl.tomgirl.pylon.window.DisplaySdl");
      Object d = c.getMethod("instance").invoke(null);
      if (d == null || !(Boolean) c.getMethod("isCreated").invoke(d)) return null;
      pylon = d;
      return d;
    } catch (Throwable notPylon) {
      return null;
    }
  }

  /**
   * "Native", then stretched sizes at the monitor's height (4:3, 5:4, 16:10, and the usual smaller 4:3 ones), then every size
   * the monitor offers, largest first.
   */
  public static String[] choices() {
    List<String> out = new ArrayList<>();
    out.add("Native");
    try {
      DisplayMode desktop = Display.getDesktopDisplayMode();
      int h = desktop == null ? 0 : desktop.getHeight(), w = desktop == null ? 0 : desktop.getWidth();
      if (h >= 480) {
        int[][] ratios = {{4, 3}, {5, 4}, {16, 10}};
        for (int[] r : ratios) {
          int sw = (h * r[0] / r[1]) & ~1;
          if (sw < w) addStretched(out, sw, h);
        }
        for (int sh : new int[] {960, 768}) if (sh < h) addStretched(out, (sh * 4 / 3) & ~1, sh);
      }
    } catch (Throwable ignored) {
      // no desktop mode: no stretched sizes
    }
    if (window() == WINDOW_PYLON) try {
      DisplayMode[] modes = Display.getAvailableDisplayModes();
      List<int[]> sizes = new ArrayList<>();
      for (DisplayMode m : modes) {
        if (m.getWidth() < 640 || m.getHeight() < 480) continue;
        boolean seen = false;
        for (int[] s : sizes) if (s[0] == m.getWidth() && s[1] == m.getHeight()) { seen = true; break; }
        if (!seen) sizes.add(new int[] {m.getWidth(), m.getHeight()});
      }
      sizes.sort((a, b) -> a[0] != b[0] ? b[0] - a[0] : b[1] - a[1]);
      for (int[] s : sizes) out.add(s[0] + "x" + s[1]);
    } catch (Throwable ignored) {
      // no list of modes: only Native
    }
    String saved = GlobalOptions.resolution;
    if (saved != null && !saved.isEmpty() && !out.contains(saved)) out.add(saved);
    return out.toArray(new String[0]);
  }

  /** The row's index for the saved setting. */
  public static int index(String[] choices) {
    String saved = GlobalOptions.resolution;
    if (saved == null || saved.isEmpty()) return 0;
    for (int i = 0; i < choices.length; i++) if (choices[i].equals(saved)) return i;
    return 0;
  }

  /** The row was changed. */
  public static void choose(String choice) {
    GlobalOptions.resolution = choice == null || "Native".equals(choice) ? "" : choice;
    frame();
  }

  /** Test aid: {@code callstatic dev.cbui.config.Resolution choose 1440x1080 stretched} (the words come apart). */
  public static String choose(String size, String suffix) {
    choose(size + " " + suffix);
    return status();
  }

  /** Test aid: what the setting does right now. */
  public static String status() {
    Minecraft mc = Minecraft.getMinecraft();
    return "setting='" + GlobalOptions.resolution + "' stretched=" + stretched + " game=" + (mc == null ? "?" : mc.displayWidth + "x" + mc.displayHeight)
        + " window=" + realWidth + "x" + realHeight + " blit=" + blitWidth(mc == null ? 0 : mc.displayWidth) + "x" + blitHeight(mc == null ? 0 : mc.displayHeight);
  }

  private static void addStretched(List<String> out, int w, int h) {
    String s = w + "x" + h + STRETCHED;
    if (!out.contains(s)) out.add(s);
  }

  /** The saved setting is a stretched size. */
  public static boolean isStretched(String text) {
    return text != null && text.endsWith(STRETCHED) && parse(text) != null;
  }

  private static int[] parse(String text) {
    if (text == null || text.isEmpty()) return null;
    if (text.endsWith(STRETCHED)) text = text.substring(0, text.length() - STRETCHED.length());
    int x = text.indexOf('x');
    if (x <= 0) return null;
    try {
      int w = Integer.parseInt(text.substring(0, x).trim()), h = Integer.parseInt(text.substring(x + 1).trim());
      return w >= 320 && h >= 240 ? new int[] {w, h} : null;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /** Every frame (and when the setting changes): keeps the window and the game at the chosen resolution. */
  public static void frame() {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      if (window() == WINDOW_LWJGL) {
        lwjglFrame(mc);
        return;
      }
      Object display = pylon();
      if (mc == null || display == null) return;
      Class<?> c = display.getClass();
      if (isExclusive == null) isExclusive = c.getMethod("isExclusiveFullscreen");
      int[] size = parse(GlobalOptions.resolution);
      boolean stretch = size != null && isStretched(GlobalOptions.resolution);
      boolean exclusive = (Boolean) isExclusive.invoke(display);
      boolean fullscreen = mc.isFullScreen();

      // exclusive fullscreen: the monitor's mode (pylon picks the highest refresh rate for that size)
      // (a stretched size keeps the monitor's own mode: the picture is stretched, the screen does not switch)
      String wantExclusive = size == null || stretch ? "" : GlobalOptions.resolution;
      if (!wantExclusive.equals(appliedExclusive)) {
        Method setMode = c.getMethod("setFullscreenDisplayMode", DisplayMode.class);
        setMode.invoke(display, wantExclusive.isEmpty() ? null : new DisplayMode(size[0], size[1]));
        appliedExclusive = wantExclusive;
        boolean modeDiffers = wantExclusive.isEmpty() || realWidth != size[0] || realHeight != size[1];
        if (exclusive && fullscreen && modeDiffers) {
          // enter fullscreen again so the new mode takes effect (also at start-up, when the game went fullscreen before
          // this setting was read)
          Display.setFullscreen(false);
          Display.setFullscreen(true);
        }
      }

      // borderless: the window reports the chosen size while it is borderless fullscreen (PylonDisplayMixin checks that
      // itself, so a switch to a normal window never sees the chosen size); the renderer stretches it over the screen
      stretched = stretch;
      borderlessWidth = size == null ? 0 : size[0];
      borderlessHeight = size == null ? 0 : size[1];

      // in fullscreen the game does not follow size changes by itself. Not while SubFrame renders a replay (it sets
      // luka.rendering): the render sets the game to the video's size on purpose, and resizing it back every frame made
      // new framebuffers every frame (renders of a few minutes, and the editor's render game, slowed to a crawl)
      // a normal window follows size changes only when the window is resized, so a stretched size (and going back from one)
      // is applied here too
      boolean follow = fullscreen || stretch || resizedForStretch;
      resizedForStretch = stretch;
      if (follow && System.getProperty("luka.rendering") == null) {
        int w = Display.getWidth(), h = Display.getHeight();
        if (w > 0 && h > 0 && (w != mc.displayWidth || h != mc.displayHeight))
          ((dev.cbui.mixin.MinecraftResizeInvoker) mc).cbui$resize(w, h);
      }
    } catch (Throwable ignored) {
      // window not ready: next frame
    }
  }

  /** {@link #frame} on LWJGL's window. */
  private static void lwjglFrame(Minecraft mc) {
    if (mc == null) return;
    boolean stretch = isStretched(GlobalOptions.resolution) && supported() && System.getProperty("luka.rendering") == null;
    if (!stretch && !lwjgl) return;
    int[] size = stretch ? parse(GlobalOptions.resolution) : null;
    borderlessWidth = size == null ? 0 : size[0];
    borderlessHeight = size == null ? 0 : size[1];
    stretched = lwjgl = stretch;
    int w = Display.getWidth(), h = Display.getHeight();
    if (System.getProperty("luka.rendering") == null && w > 0 && h > 0 && (w != mc.displayWidth || h != mc.displayHeight))
      ((dev.cbui.mixin.MinecraftResizeInvoker) mc).cbui$resize(w, h);
    // the picture is scaled to the window: smooth instead of uneven pixels (a new framebuffer starts with nearest)
    net.minecraft.client.shader.Framebuffer fb = mc.getFramebuffer();
    int filter = stretch && (realWidth != borderlessWidth || realHeight != borderlessHeight) ? GL11.GL_LINEAR : GL11.GL_NEAREST;
    if (fb != null && fb.framebufferTexture >= 0 && fb.framebufferFilter != filter) fb.setFramebufferFilter(filter);
  }

  private static int vulkan = -1;

  /**
   * The normal renderer draws the game's framebuffer to the window at the game's size; while the window reports a chosen
   * size this is the width to draw at instead (the window's real width, so the picture is stretched over it).
   */
  public static int blitWidth(int width) {
    int[] s = blitSize();
    return s == null ? width : Math.round(width * (float) s[0] / s[2]);
  }

  /** As {@link #blitWidth}, the height. */
  public static int blitHeight(int height) {
    int[] s = blitSize();
    return s == null ? height : Math.round(height * (float) s[1] / s[3]);
  }

  /** {real width, real height, game width, game height} while the picture must be stretched by the game, else null. */
  private static int[] blitSize() {
    int bw = borderlessWidth, bh = borderlessHeight, rw = realWidth, rh = realHeight;
    if (bw <= 0 || rw <= 0 || rh <= 0 || (rw == bw && rh == bh)) return null;
    if (vulkan < 0) {
      try { vulkan = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("astatine") ? 1 : 0; } catch (Throwable t) { vulkan = 0; }
    }
    if (vulkan == 1 || System.getProperty("luka.rendering") != null) return null;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc == null || mc.displayWidth != bw || mc.displayHeight != bh) return null;
    return new int[] {rw, rh, bw, bh};
  }
}
