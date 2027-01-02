package dev.cbui.config;

import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;

/**
 * Borderless fullscreen: drops the window frame and stretches the window over the primary monitor (GLFW, via reflection).
 * It follows real fullscreen without the player having to leave it first: switching borderless on while the game is fullscreen leaves
 * fullscreen and then applies it; pressing F11 (or the Video Settings switch) while borderless is on goes to real fullscreen, and leaving
 * fullscreen puts the borderless window back.
 */
public final class Borderless {
  private static int[] saved;
  /** The borderless geometry is on the window right now. */
  private static boolean applied;
  private static boolean want;
  /** Borderless was just switched on: it still has to take effect (after leaving fullscreen if needed). */
  private static boolean pendingEnable;
  private static boolean wasFullscreen;
  private static long lastToggle;
  /** The player chose a normal window with F11 while the setting is on; F11 again brings the borderless window back. */
  private static boolean windowed;
  /** Set while this class itself calls the game's fullscreen toggle, so the F11 hook lets that call through. */
  public static volatile boolean internalToggle;

  private Borderless() {}

  // ---- Vulkan renderer: the window is pylon's SDL window, not GLFW. SDL has borderless fullscreen itself
  // ("fullscreen desktop"): pylon uses it for the game's fullscreen unless its exclusive mode is on. So there borderless
  // means the game's fullscreen in that mode, F11 switches between it and a normal window, and with the setting off
  // F11 gives exclusive fullscreen as in vanilla.
  private static Object pylonDisplay;
  private static Method pylonSetExclusive;
  private static Boolean pylonExclusive;

  /** pylon's window, once it exists; null when the game does not run on pylon. */
  private static Object pylon() {
    if (pylonDisplay != null || !Resolution.PYLON) return pylonDisplay;
    try {
      Class<?> c = Class.forName("pl.tomgirl.pylon.window.DisplaySdl");
      Object d = c.getMethod("instance").invoke(null);
      if (d == null || !(Boolean) c.getMethod("isCreated").invoke(d)) return null;
      pylonSetExclusive = c.getMethod("setExclusiveFullscreen", boolean.class);
      pylonDisplay = d;
      return d;
    } catch (Throwable notPylon) {
      return null;
    }
  }

  private static void pylonExclusive(Object display, boolean exclusive) throws Exception {
    exclusive &= !LinuxWindow.wayland();
    if (pylonExclusive != null && pylonExclusive == exclusive) return;
    pylonSetExclusive.invoke(display, exclusive);
    pylonExclusive = exclusive;
  }

  /** Wayland: fullscreen is the borderless kind from now on, also when the game started in the other one. */
  static void neverExclusive(Object display, Minecraft mc) throws Exception {
    pylon();
    boolean again = mc.isFullScreen() && (Boolean) display.getClass().getMethod("isExclusiveFullscreen").invoke(display);
    pylonExclusive(display, false);
    if (!again) return;
    org.lwjgl.opengl.Display.setFullscreen(false);
    org.lwjgl.opengl.Display.setFullscreen(true);
  }

  private static void pylonToggle(Minecraft mc) {
    internalToggle = true;
    try { mc.toggleFullscreen(); } finally { internalToggle = false; }
  }

  private static void pylonSync(Object display, Minecraft mc) throws Exception {
    pylonExclusive(display, !want);
    if (want && pendingEnable) {
      // start-up with the setting on
      pendingEnable = false;
      if (!mc.isFullScreen()) pylonToggle(mc);
      applied = true;
    } else if (swapKind) {
      // the switch changed while fullscreen: stay fullscreen, in the other kind (pylon picks the kind when entering)
      swapKind = false;
      if (mc.isFullScreen()) {
        pylonToggle(mc);
        pylonToggle(mc);
      }
      applied = want && mc.isFullScreen();
    }
    pylonNudge(display, mc);
  }


  // ---- Vulkan window on Windows: 1 px taller than the monitor. SDL's borderless fullscreen covers the monitor exactly,
  // and Windows and screen-capture tools take a window like that for exclusive fullscreen: Discord's whole-screen share
  // then captures through a path that holds the game's frames back (FPS drops to a fraction). Shifted up 1 px and 1 px
  // taller it still covers the whole screen and the taskbar, like the OpenGL window's borderless, and is not taken for
  // exclusive fullscreen. Off with -Dluka.borderless.exact=true.
  private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
  private static final boolean NUDGE = WINDOWS && !Boolean.getBoolean("luka.borderless.exact");
  private static Method nudgeIsExclusive, nudgeHandle, nudgeProps, nudgePointer, nudgeGetRect, nudgeSetPos, nudgeMonitor,
      nudgeMonitorInfo, nudgeRectCalloc, nudgeInfoCalloc, nudgeMinimised;
  private static long nudgeLast, nudgeWindowStart;
  private static int nudgeCount;
  private static boolean nudgeOff;
  /** The fullscreen window was seen standing wrong in the check before this one. */
  private static boolean strayed;

  /**
   * Where a fullscreen window has to stand, {left, top, width, height}, or null when it stands right. Both rectangles are
   * {left, top, right, bottom}. {@code taller}: the 1 px taller window described above.
   * Entering fullscreen can leave the window at its old place with the new size. The graphics card still fills the whole
   * screen with it, but every click counts from the window's corner: no button answers where it is seen.
   */
  public static int[] place(int[] monitor, int[] window, boolean taller) {
    int up = taller ? 1 : 0;
    if (window[0] == monitor[0] && window[1] == monitor[1] - up && window[2] == monitor[2] && window[3] == monitor[3]) return null;
    return new int[] {monitor[0], monitor[1] - up, monitor[2] - monitor[0], monitor[3] - monitor[1] + up};
  }

  private static void pylonNudge(Object display, Minecraft mc) {
    if (!WINDOWS || nudgeOff) return;
    long now = System.nanoTime();
    if (now - nudgeLast < 250_000_000L) return;
    nudgeLast = now;
    Object rect = null, info = null;
    try {
      if (nudgeHandle == null) {
        Class<?> c = display.getClass();
        nudgeIsExclusive = c.getMethod("isExclusiveFullscreen");
        nudgeHandle = c.getMethod("getHandle");
        nudgeProps = Class.forName("org.lwjgl.sdl.SDLVideo").getMethod("SDL_GetWindowProperties", long.class);
        nudgePointer = Class.forName("org.lwjgl.sdl.SDLProperties").getMethod("SDL_GetPointerProperty", int.class, CharSequence.class, long.class);
        Class<?> user32 = Class.forName("org.lwjgl.system.windows.User32");
        Class<?> rectClass = Class.forName("org.lwjgl.system.windows.RECT");
        Class<?> infoClass = Class.forName("org.lwjgl.system.windows.MONITORINFOEX");
        nudgeGetRect = user32.getMethod("GetWindowRect", java.nio.IntBuffer.class, long.class, rectClass);
        nudgeSetPos = user32.getMethod("SetWindowPos", java.nio.IntBuffer.class, long.class, long.class, int.class, int.class, int.class, int.class, int.class);
        nudgeMinimised = user32.getMethod("IsIconic", long.class);
        nudgeMonitor = user32.getMethod("MonitorFromWindow", long.class, int.class);
        nudgeMonitorInfo = user32.getMethod("GetMonitorInfo", long.class, infoClass);
        nudgeRectCalloc = rectClass.getMethod("calloc");
        nudgeInfoCalloc = infoClass.getMethod("calloc");
      }
      if (!mc.isFullScreen()) {
        strayed = false;
        return;
      }
      boolean exclusive = (Boolean) nudgeIsExclusive.invoke(display);
      long handle = (Long) nudgeHandle.invoke(display);
      if (handle == 0) return;
      int props = (Integer) nudgeProps.invoke(null, handle);
      long hwnd = (Long) nudgePointer.invoke(null, props, "SDL.window.win32.hwnd", 0L);
      if (hwnd == 0 || (Boolean) nudgeMinimised.invoke(null, hwnd)) return;
      long monitor = (Long) nudgeMonitor.invoke(null, hwnd, 2); // MONITOR_DEFAULTTONEAREST
      rect = nudgeRectCalloc.invoke(null);
      info = nudgeInfoCalloc.invoke(null);
      info.getClass().getMethod("cbSize", int.class).invoke(info, info.getClass().getField("SIZEOF").getInt(null));
      if (!(Boolean) nudgeMonitorInfo.invoke(null, monitor, info)) return;
      if (!(Boolean) nudgeGetRect.invoke(null, null, hwnd, rect)) return;
      Object m = info.getClass().getMethod("rcMonitor").invoke(info);
      int ml = side(m, "left"), mt = side(m, "top"), mr = side(m, "right"), mb = side(m, "bottom");
      int wl = side(rect, "left"), wt = side(rect, "top"), wr = side(rect, "right"), wb = side(rect, "bottom");
      int[] to = place(new int[] {ml, mt, mr, mb}, new int[] {wl, wt, wr, wb}, NUDGE && want && !exclusive);
      boolean exact = wl == ml && wt == mt && wr == mr && wb == mb;
      if (to == null) {
        strayed = false;
        return;
      }
      if (!exact) {
        // a window on its way into fullscreen may be seen halfway: only one that is still wrong at the next look is moved
        if (!strayed) {
          strayed = true;
          return;
        }
        strayed = false;
        org.apache.logging.log4j.LogManager.getLogger("luka").info("Fullscreen: the window stood at " + wl + "," + wt + " " + (wr - wl) + "x" + (wb - wt)
            + ", put at " + to[0] + "," + to[1] + " " + to[2] + "x" + to[3]);
      }
      if (now - nudgeWindowStart > 10_000_000_000L) {
        nudgeWindowStart = now;
        nudgeCount = 0;
      }
      if (++nudgeCount > 8) {
        // something puts the exact size back each time: stop instead of fighting over the window
        nudgeOff = true;
        org.apache.logging.log4j.LogManager.getLogger("luka").info("Borderless: the window keeps returning to another place or size; leaving it");
        return;
      }
      // SWP_NOZORDER | SWP_NOACTIVATE | SWP_NOOWNERZORDER
      nudgeSetPos.invoke(null, null, hwnd, 0L, to[0], to[1], to[2], to[3], 0x0004 | 0x0010 | 0x0200);
    } catch (Throwable ignored) {
      // not on pylon's SDL window, or LWJGL without these calls: leave the window as it is
      nudgeOff = true;
    } finally {
      free(rect);
      free(info);
    }
  }

  private static int side(Object rect, String name) throws Exception {
    return (Integer) rect.getClass().getMethod(name).invoke(rect);
  }

  private static void free(Object struct) {
    if (struct == null) return;
    try { struct.getClass().getMethod("free").invoke(struct); } catch (Throwable ignored) { }
  }

  /** The borderless setting changed (menu switch, or the saved setting at start-up). */
  /** At start-up, with the setting saved on: the borderless fullscreen from the first frames, as before. */
  public static void startup() {
    want = true;
    pendingEnable = true;
    windowed = false;
    sync();
  }

  /**
   * The Video Settings switch. luka V2 (the fullscreen state stays when borderless fullscreen is
   * toggled): it only picks the kind of fullscreen. In a window nothing changes now (F11 or Fullscreen then uses the
   * chosen kind); in fullscreen the game stays fullscreen and changes kind.
   */
  public static void apply(boolean on) {
    Minecraft mc = Minecraft.getMinecraft();
    boolean full = mc != null && (mc.isFullScreen() || applied);
    want = on;
    windowed = false;
    if (pylon() != null) {
      pendingEnable = false;
      swapKind = full;
    } else {
      pendingEnable = on && full;          // real fullscreen -> the borderless window
      returnToFullscreen = !on && applied; // the borderless window -> real fullscreen
    }
    sync();
  }

  /** pylon: the next sync re-enters fullscreen in the newly chosen kind (exclusive or borderless). */
  private static boolean swapKind;
  /** No pylon: leaving the borderless window goes to real fullscreen, not to a window. */
  private static boolean returnToFullscreen;

  /**
   * F11 with the setting on. In real fullscreen it leaves fullscreen (the borderless window returns by itself); otherwise it switches
   * between the borderless window and a normal window. False when the game should handle F11 itself.
   */
  public static boolean userToggle() {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      if (pylon() != null) return false;   // the game's own F11 already switches borderless fullscreen and a window
      if (mc.isFullScreen()) return false;
      if (applied) {
        setBorderless(false);
        applied = false;
        windowed = true;
      } else {
        windowed = false;
        applied = setBorderless(true);
        pendingEnable = !applied;
      }
      return true;
    } catch (Throwable t) {
      return false;
    }
  }

  /** Once per frame with the setting off: only the place of the fullscreen window is looked after. */
  public static void keepPlace() {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      Object display = mc == null ? null : pylon();
      if (display != null) pylonNudge(display, mc);
    } catch (Throwable ignored) {
      // no window yet: the next frame looks again
    }
  }

  /** Once per frame. */
  public static void tick() {
    sync();
  }

  private static void sync() {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      if (mc == null) return;
      Object display = pylon();
      if (display != null) {
        pylonSync(display, mc);
        return;
      }
      boolean fullscreen = mc.isFullScreen();
      if (!want) {
        if (applied) {
          setBorderless(false);
          applied = false;
          if (returnToFullscreen && !fullscreen) {
            long now = System.currentTimeMillis();
            lastToggle = now;
            internalToggle = true;
            try { mc.toggleFullscreen(); } finally { internalToggle = false; }
            fullscreen = true;
          }
        }
        returnToFullscreen = false;
        wasFullscreen = fullscreen;
        return;
      }
      if (pendingEnable) {
        if (fullscreen) {
          // leave real fullscreen first; the window is restyled on a later frame once it is windowed
          long now = System.currentTimeMillis();
          if (now - lastToggle > 1000) {
            lastToggle = now;
            internalToggle = true;
            try { mc.toggleFullscreen(); } finally { internalToggle = false; }
          }
          return;
        }
        applied = setBorderless(true);
        pendingEnable = !applied;
        wasFullscreen = false;
        return;
      }
      if (fullscreen != wasFullscreen) {
        wasFullscreen = fullscreen;
        if (fullscreen) {
          // the player chose real fullscreen (F11 or Video Settings): leave it alone, the borderless frame is gone with it
          applied = false;
          saved = null;
          lwjgl2Saved = null;
        } else {
          windowed = false;
          applied = setBorderless(true);
        }
      }
    } catch (Throwable ignored) {
      // no window yet, or not running on GLFW: try again next frame
    }
  }

  private static boolean setBorderless(boolean on) {
    try {
      Class.forName("org.lwjgl.glfw.GLFW");
    } catch (Throwable noGlfw) {
      return setBorderlessLwjgl2(on);
    }
    try {
      long window = (Long) Class.forName("org.lwjgl.opengl.Display").getMethod("getHandle").invoke(null);
      if (window == 0) return false;
      Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
      Method attrib = glfw.getMethod("glfwSetWindowAttrib", long.class, int.class, int.class);
      Method setPos = glfw.getMethod("glfwSetWindowPos", long.class, int.class, int.class);
      Method setSize = glfw.getMethod("glfwSetWindowSize", long.class, int.class, int.class);
      if (linux()) return cover(glfw, window, on);
      if (on) {
        long monitor = (Long) glfw.getMethod("glfwGetPrimaryMonitor").invoke(null);
        Object mode = glfw.getMethod("glfwGetVideoMode", long.class).invoke(null, monitor);
        int w = (Integer) mode.getClass().getMethod("width").invoke(mode);
        int h = (Integer) mode.getClass().getMethod("height").invoke(mode);
        if (saved == null) saved = windowRect(glfw, window);
        attrib.invoke(null, window, 0x20005, 0); // GLFW_DECORATED
        if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
          // 1 px taller than the monitor and shifted up 1 px. It still covers the taskbar,
          // but is not an exact monitor match, so Windows/Discord do not treat it as exclusive fullscreen.
          setPos.invoke(null, window, 0, -1);
          setSize.invoke(null, window, w, h + 1);
        } else {
          // cover the monitor exactly; the primary one need not start at 0,0
          int[] mx = new int[1], my = new int[1];
          try {
            glfw.getMethod("glfwGetMonitorPos", long.class, int[].class, int[].class).invoke(null, monitor, mx, my);
          } catch (Throwable ignored) {
            mx[0] = 0;
            my[0] = 0;
          }
          setPos.invoke(null, window, mx[0], my[0]);
          setSize.invoke(null, window, w, h);
        }
      } else {
        attrib.invoke(null, window, 0x20005, 1);
        int[] r = saved != null ? saved : new int[] {100, 100, 1280, 720};
        saved = null;
        setSize.invoke(null, window, r[2], r[3]);
        setPos.invoke(null, window, r[0], r[1]);
      }
      return true;
    } catch (Throwable ignored) {
      return false;
    }
  }

  // ---- OpenGL on 1.7.10: real LWJGL 2, no GLFW. Its only fullscreen is exclusive (a display mode change and a window that
  // covers the monitor exactly), which Discord's whole-screen share slows down. Borderless restyles LWJGL 2's own window
  // instead, through the Win32 calls LWJGL 2 already has (WindowsDisplay), the same way the GLFW path does: no frame, 1 px
  // taller than the monitor and shifted up 1 px, so it is not taken for exclusive fullscreen. The window stays resizable,
  // so the game sees the new size the normal way (Display.wasResized). Windows only; elsewhere the setting does nothing here.
  /** style, extended style, left, top, right, bottom of the normal window, for putting it back. */
  private static long[] lwjgl2Saved;
  private static final int WS_CAPTION = 0x00C00000, WS_THICKFRAME = 0x00040000, WS_SYSMENU = 0x00080000,
      WS_MINIMIZEBOX = 0x00020000, WS_MAXIMIZEBOX = 0x00010000, WS_MAXIMIZE = 0x01000000, WS_POPUP = 0x80000000;
  private static final int WS_EX_FRAME = 0x00000001 | 0x00000100 | 0x00000200 | 0x00020000; // DLGMODALFRAME, WINDOWEDGE, CLIENTEDGE, STATICEDGE
  // SWP_NOOWNERZORDER | SWP_FRAMECHANGED | SWP_SHOWWINDOW
  private static final long SWP_FLAGS = 0x0200 | 0x0020 | 0x0040;

  private static boolean setBorderlessLwjgl2(boolean on) {
    if (!System.getProperty("os.name", "").toLowerCase().contains("win")) return false;
    try {
      Class<?> display = Class.forName("org.lwjgl.opengl.Display");
      if (!(Boolean) display.getMethod("isCreated").invoke(null)) return false;
      Method implM = display.getDeclaredMethod("getImplementation");
      implM.setAccessible(true);
      Object impl = implM.invoke(null);
      Class<?> wd = Class.forName("org.lwjgl.opengl.WindowsDisplay");
      if (!wd.isInstance(impl)) return false;
      Method hwndM = wd.getDeclaredMethod("getHwnd");
      Method getLong = wd.getDeclaredMethod("getWindowLongPtr", long.class, int.class);
      Method setLong = wd.getDeclaredMethod("setWindowLongPtr", long.class, int.class, long.class);
      Method setPos = wd.getDeclaredMethod("setWindowPos", long.class, long.class, int.class, int.class, int.class, int.class, long.class);
      Method getRect = wd.getDeclaredMethod("getWindowRect", long.class, java.nio.IntBuffer.class);
      for (Method m : new Method[] {hwndM, getLong, setLong, setPos, getRect}) m.setAccessible(true);
      long hwnd = (Long) hwndM.invoke(impl);
      if (hwnd == 0) return false;
      if (on) {
        Object mode = display.getMethod("getDesktopDisplayMode").invoke(null);
        int w = (Integer) mode.getClass().getMethod("getWidth").invoke(mode);
        int h = (Integer) mode.getClass().getMethod("getHeight").invoke(mode);
        long style = (Long) getLong.invoke(null, hwnd, -16);  // GWL_STYLE
        long ex = (Long) getLong.invoke(null, hwnd, -20);     // GWL_EXSTYLE
        if (lwjgl2Saved == null) {
          java.nio.IntBuffer r = org.lwjgl.BufferUtils.createIntBuffer(4);
          if (!(Boolean) getRect.invoke(impl, hwnd, r)) return false;
          lwjgl2Saved = new long[] {style, ex, r.get(0), r.get(1), r.get(2), r.get(3)};
        }
        long popup = (style & ~(long) (WS_CAPTION | WS_THICKFRAME | WS_SYSMENU | WS_MINIMIZEBOX | WS_MAXIMIZEBOX | WS_MAXIMIZE)) | (WS_POPUP & 0xFFFFFFFFL);
        setLong.invoke(null, hwnd, -16, popup);
        setLong.invoke(null, hwnd, -20, ex & ~(long) WS_EX_FRAME);
        setPos.invoke(null, hwnd, 0L, 0, -1, w, h + 1, SWP_FLAGS);
      } else {
        long[] s = lwjgl2Saved;
        lwjgl2Saved = null;
        if (s == null) {
          long style = (Long) getLong.invoke(null, hwnd, -16);
          s = new long[] {(style & ~(WS_POPUP & 0xFFFFFFFFL)) | WS_CAPTION | WS_THICKFRAME | WS_SYSMENU | WS_MINIMIZEBOX | WS_MAXIMIZEBOX,
              (Long) getLong.invoke(null, hwnd, -20), 100, 100, 100 + 1280, 100 + 720};
        }
        setLong.invoke(null, hwnd, -16, s[0] & ~(long) WS_MAXIMIZE);
        setLong.invoke(null, hwnd, -20, s[1]);
        setPos.invoke(null, hwnd, 0L, (int) s[2], (int) s[3], (int) (s[4] - s[2]), (int) (s[5] - s[3]), SWP_FLAGS);
      }
      return true;
    } catch (Throwable ignored) {
      return false;
    }
  }

  private static boolean linux() {
    return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux");
  }

  /**
   * Linux: the window becomes fullscreen at the desktop's own resolution and stays up when another window gets the focus.
   * Wayland lets no program place its windows, so a frameless window there leaves the panels visible.
   */
  private static boolean cover(Class<?> glfw, long window, boolean on) throws ReflectiveOperationException {
    Method setMonitor = glfw.getMethod("glfwSetWindowMonitor", long.class, long.class, int.class, int.class, int.class, int.class, int.class);
    if (on) {
      long monitor = (Long) glfw.getMethod("glfwGetPrimaryMonitor").invoke(null);
      Object mode = glfw.getMethod("glfwGetVideoMode", long.class).invoke(null, monitor);
      int w = (Integer) mode.getClass().getMethod("width").invoke(mode);
      int h = (Integer) mode.getClass().getMethod("height").invoke(mode);
      int rate = (Integer) mode.getClass().getMethod("refreshRate").invoke(mode);
      if (saved == null) saved = windowRect(glfw, window);
      glfw.getMethod("glfwSetWindowAttrib", long.class, int.class, int.class).invoke(null, window, 0x20006, 0); // GLFW_AUTO_ICONIFY
      setMonitor.invoke(null, window, monitor, 0, 0, w, h, rate);
    } else {
      int[] r = saved != null ? saved : new int[] {100, 100, 1280, 720};
      saved = null;
      setMonitor.invoke(null, window, 0L, r[0], r[1], r[2], r[3], -1);
    }
    return true;
  }

  private static int[] windowRect(Class<?> glfw, long window) {
    try {
      int[] x = new int[1], y = new int[1], w = new int[1], h = new int[1];
      glfw.getMethod("glfwGetWindowPos", long.class, int[].class, int[].class).invoke(null, window, x, y);
      glfw.getMethod("glfwGetWindowSize", long.class, int[].class, int[].class).invoke(null, window, w, h);
      return new int[] {x[0], y[0], w[0], h[0]};
    } catch (Throwable t) {
      return null;
    }
  }
}
