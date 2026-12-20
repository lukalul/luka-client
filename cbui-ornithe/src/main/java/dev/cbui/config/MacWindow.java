package dev.cbui.config;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import net.minecraft.client.Minecraft;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.input.Mouse;

/**
 * macOS, Vulkan renderer (pylon's SDL window): keeps the size pylon hands to the game equal to the size SDL reports for the
 * window, and writes the window, screen and pointer numbers to the log, so a menu whose pointer and picture do not line up
 * can be traced. Does nothing on other systems or without pylon.
 * <p>
 * pylon remembers the window size from SDL's resize events. If one is missed (macOS moves and resizes fullscreen windows
 * itself, for example below the camera housing), the game keeps drawing and mapping the pointer for the old size. When
 * SDL's size differs from pylon's for a few frames in a row, pylon is told to read the size again.
 */
public final class MacWindow {
  private static final Logger LOG = LogManager.getLogger("luka");
  private static final boolean MAC = System.getProperty("os.name", "").toLowerCase().startsWith("mac");
  /** -Dluka.macWindowTest=true: the log lines on any system (the size fix stays macOS only). */
  private static final boolean LOG_ONLY = !MAC && Boolean.getBoolean("luka.macWindowTest");
  private static final int MAX_CLICK_LINES = 25;

  private static boolean failed;
  private static Object display;
  private static Method getHandle, resync;
  private static Field width, height, fbWidth, fbHeight;
  private static Method getWindowSize, getWindowSizeInPixels, getWindowPosition, getWindowFlags, getSafeArea,
      getDisplayForWindow, getDisplayBounds, getUsableBounds, getDensity, getDisplayScale, getMouseState, getGlobalMouse;
  private static Method rectCreate, rectX, rectY, rectW, rectH;

  private static final IntBuffer A = ints(), B = ints();
  private static final FloatBuffer FX = floats(), FY = floats();

  private static String lastState;
  private static int mismatchFrames;
  private static int resyncs;
  private static boolean wasDown;
  private static int clickLines;

  private MacWindow() {}

  private static IntBuffer ints() {
    return ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asIntBuffer();
  }

  private static FloatBuffer floats() {
    return ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asFloatBuffer();
  }

  private static boolean ready() {
    if (!MAC && !LOG_ONLY || failed) return false;
    if (display != null) return true;
    try {
      Class<?> c = Class.forName("pl.tomgirl.pylon.window.DisplaySdl");
      Object d = c.getMethod("instance").invoke(null);
      if (d == null || !(Boolean) c.getMethod("isCreated").invoke(d)) return false;
      getHandle = c.getMethod("getHandle");
      resync = c.getDeclaredMethod("updateSizeAfterModeChange");
      resync.setAccessible(true);
      width = field(c, "width");
      height = field(c, "height");
      fbWidth = field(c, "framebufferWidth");
      fbHeight = field(c, "framebufferHeight");
      Class<?> v = Class.forName("org.lwjgl.sdl.SDLVideo");
      Class<?> m = Class.forName("org.lwjgl.sdl.SDLMouse");
      Class<?> r = Class.forName("org.lwjgl.sdl.SDL_Rect");
      getWindowSize = v.getMethod("SDL_GetWindowSize", long.class, IntBuffer.class, IntBuffer.class);
      getWindowSizeInPixels = v.getMethod("SDL_GetWindowSizeInPixels", long.class, IntBuffer.class, IntBuffer.class);
      getWindowPosition = v.getMethod("SDL_GetWindowPosition", long.class, IntBuffer.class, IntBuffer.class);
      getWindowFlags = v.getMethod("SDL_GetWindowFlags", long.class);
      getSafeArea = v.getMethod("SDL_GetWindowSafeArea", long.class, r);
      getDisplayForWindow = v.getMethod("SDL_GetDisplayForWindow", long.class);
      getDisplayBounds = v.getMethod("SDL_GetDisplayBounds", int.class, r);
      getUsableBounds = v.getMethod("SDL_GetDisplayUsableBounds", int.class, r);
      getDensity = v.getMethod("SDL_GetWindowPixelDensity", long.class);
      getDisplayScale = v.getMethod("SDL_GetWindowDisplayScale", long.class);
      getMouseState = m.getMethod("SDL_GetMouseState", FloatBuffer.class, FloatBuffer.class);
      getGlobalMouse = m.getMethod("SDL_GetGlobalMouseState", FloatBuffer.class, FloatBuffer.class);
      rectCreate = r.getMethod("create");
      rectX = r.getMethod("x");
      rectY = r.getMethod("y");
      rectW = r.getMethod("w");
      rectH = r.getMethod("h");
      display = d;
      LOG.info("mac window: watching the window size and pointer");
      return true;
    } catch (ClassNotFoundException notPylon) {
      failed = true;
    } catch (Throwable t) {
      failed = true;
      LOG.warn("mac window: not available ({})", t.toString());
    }
    return false;
  }

  private static Field field(Class<?> c, String name) throws NoSuchFieldException {
    Field f = c.getDeclaredField(name);
    f.setAccessible(true);
    return f;
  }

  /** Once per frame, also in menus. */
  public static void frame() {
    if (!ready()) return;
    try {
      long window = (Long) getHandle.invoke(display);
      if (window == 0) return;
      getWindowSize.invoke(null, window, A, B);
      int sdlW = A.get(0), sdlH = B.get(0);
      getWindowSizeInPixels.invoke(null, window, A, B);
      int sdlPw = A.get(0), sdlPh = B.get(0);
      int pw = width.getInt(display), ph = height.getInt(display);
      int pfw = fbWidth.getInt(display), pfh = fbHeight.getInt(display);

      String state = describe(window, sdlW, sdlH, sdlPw, sdlPh, pw, ph, pfw, pfh);
      if (!state.equals(lastState)) {
        lastState = state;
        LOG.info("mac window: {}", state);
      }

      boolean off = sdlW > 0 && sdlH > 0 && (sdlW != pw || sdlH != ph || sdlPw != pfw || sdlPh != pfh);
      mismatchFrames = off ? mismatchFrames + 1 : 0;
      if (MAC && mismatchFrames >= 3 && resyncs < 50) {
        mismatchFrames = 0;
        resyncs++;
        LOG.info("mac window: size out of step (sdl {}x{} / {}x{} px, game {}x{} / {}x{} px), reading it again",
            sdlW, sdlH, sdlPw, sdlPh, pw, ph, pfw, pfh);
        resync.invoke(display);
      }

      clicks(window, sdlW, sdlH);
    } catch (Throwable t) {
      failed = true;
      LOG.warn("mac window: stopped ({})", t.toString());
    }
  }

  private static String describe(long window, int sdlW, int sdlH, int sdlPw, int sdlPh, int pw, int ph, int pfw, int pfh)
      throws Exception {
    Minecraft mc = Minecraft.getMinecraft();
    getWindowPosition.invoke(null, window, A, B);
    int x = A.get(0), y = B.get(0);
    long flags = (Long) getWindowFlags.invoke(null, window);
    Object safe = rectCreate.invoke(null);
    boolean hasSafe = (Boolean) getSafeArea.invoke(null, window, safe);
    int id = (Integer) getDisplayForWindow.invoke(null, window);
    Object bounds = rectCreate.invoke(null);
    Object usable = rectCreate.invoke(null);
    boolean hasBounds = (Boolean) getDisplayBounds.invoke(null, id, bounds);
    boolean hasUsable = (Boolean) getUsableBounds.invoke(null, id, usable);
    float density = (Float) getDensity.invoke(null, window);
    float scale = (Float) getDisplayScale.invoke(null, window);
    return "sdl " + sdlW + "x" + sdlH + " at " + x + "," + y + " (" + sdlPw + "x" + sdlPh + " px, density " + density
        + ", scale " + scale + ", fullscreen " + ((flags & 0x1L) != 0) + ", borderless " + ((flags & 0x10L) != 0)
        + ", high density " + ((flags & 0x2000L) != 0) + ")"
        + " safe " + (hasSafe ? rect(safe) : "?")
        + " display " + (hasBounds ? rect(bounds) : "?") + " usable " + (hasUsable ? rect(usable) : "?")
        + " | pylon " + pw + "x" + ph + " / " + pfw + "x" + pfh + " px | game " + mc.displayWidth + "x" + mc.displayHeight;
  }

  private static String rect(Object r) throws Exception {
    return rectX.invoke(r) + "," + rectY.invoke(r) + " " + rectW.invoke(r) + "x" + rectH.invoke(r);
  }

  /** On each left press in a menu: where SDL, pylon and the game each put the pointer. */
  private static void clicks(long window, int sdlW, int sdlH) throws Exception {
    Minecraft mc = Minecraft.getMinecraft();
    boolean down = Mouse.isButtonDown(0);
    boolean press = down && !wasDown;
    wasDown = down;
    if (!press || mc.currentScreen == null || clickLines >= MAX_CLICK_LINES) return;
    clickLines++;
    getMouseState.invoke(null, FX, FY);
    float wx = FX.get(0), wy = FY.get(0);
    getGlobalMouse.invoke(null, FX, FY);
    float gx = FX.get(0), gy = FY.get(0);
    getWindowPosition.invoke(null, window, A, B);
    int x = A.get(0), y = B.get(0);
    int guiH = mc.currentScreen.height, guiW = mc.currentScreen.width;
    int dh = Math.max(1, mc.displayHeight), dw = Math.max(1, mc.displayWidth);
    int lx = Mouse.getX(), ly = Mouse.getY();
    int guiX = lx * guiW / dw;
    int guiY = guiH - ly * guiH / dh - 1;
    LOG.info("mac window: press in {} | sdl window {},{} global {},{} (window at {},{}, {}x{}) | lwjgl {},{} of {}x{}"
            + " | from the top {} | gui {},{} of {}x{}",
        mc.currentScreen.getClass().getSimpleName(), f(wx), f(wy), f(gx), f(gy), x, y, sdlW, sdlH, lx, ly, dw, dh,
        dh - 1 - ly, guiX, guiY, guiW, guiH);
  }

  private static String f(float v) {
    return String.valueOf(Math.round(v * 10) / 10f);
  }
}
