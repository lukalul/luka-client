package dev.cbui;

import dev.cbui.config.GlobalOptions;
import dev.cbui.config.Resolution;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import org.apache.logging.log4j.LogManager;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

/**
 * Watches mouse presses on screens: logs when Windows saw presses the game did not, and when the menu receives a click
 * at a different place than the pointer was drawn. Windows calls go through java.lang.foreign by reflection because
 * this mod is compiled for Java 8.
 */
public final class ClickWatch {
  private static final Judge judge = new Judge();
  private static volatile boolean saw;
  private static boolean disabled;
  private static boolean initialised;

  private static Object arena;
  private static Method allocate;
  private static Object javaInt, javaShort;
  private static Method segGetInt, segSetInt, segGetShort, segOfAddress, segAddress;
  private static Object pointA, pointB, rectSeg, pidSeg, sizeSeg, text;

  private static MethodHandle getAsyncKeyState, getSystemMetrics, getCursorPos, clientToScreen, getClientRect,
      getForegroundWindow, windowFromPoint, getTopWindow, getWindow, isWindowVisible, isIconic, getWindowLongW, getAncestor,
      getWindowThreadProcessId, getCurrentProcessId, getClassNameW, openProcess, queryFullProcessImageNameW, closeHandle;

  private static long lastWrong;

  private ClickWatch() {}

  /** Notes a left-button press event the screen received. */
  public static void sawPress() {
    saw = true;
  }

  /** Once per game tick. */
  public static void tick() {
    if (disabled) return;
    long now = System.currentTimeMillis();
    try {
      if (System.getProperty("luka.rendering") != null) {
        saw = false;
        judge.tick(false, false, false, now);
        return;
      }
      Minecraft mc = Minecraft.getMinecraft();
      if (mc == null) { judge.tick(false, false, false, now); return; }
      GuiScreen screen = mc.currentScreen;
      if (screen == null) {
        saw = false;
        judge.tick(false, false, false, now);
        return;
      }
      if (!init()) { judge.tick(false, false, false, now); return; }
      boolean may = false, down = false;
      try {
        may = mayJudge();
        down = windowsDown();
      } catch (Throwable nativeError) {
        disabled = true;
        return;
      }
      boolean gameSaw = saw || Mouse.isButtonDown(0);
      saw = false;
      if (judge.tick(may, down, gameSaw, now)) {
        try {
          report(mc, screen);
        } catch (Throwable nativeError) {
          disabled = true;
        }
      }
    } catch (Throwable ignored) {
      // not a native failure: leave the watch running
    }
  }

  /** The menu received a click at a different place than the pointer was drawn. */
  public static void wrongPlace(GuiScreen screen, int mouseX, int mouseY, float px, float py) {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      if (mc == null || screen == null) return;
      int[] scaled = scaled(mc);
      int scaledWidth = scaled[0], scaledHeight = scaled[1];
      int width = screen.width, height = screen.height;
      long now = System.currentTimeMillis();
      if (now - lastWrong >= 60_000L) {
        lastWrong = now;
        String line = "Clicks: the menu got the click at another place"
            + " click=" + mouseX + "," + mouseY
            + " pointer=" + px + "," + py
            + " screen=" + width + "x" + height
            + " scaled=" + scaledWidth + "x" + scaledHeight
            + " display=" + mc.displayWidth + "x" + mc.displayHeight
            + " window=" + Display.getWidth() + "x" + Display.getHeight()
            + " guiScale=" + mc.gameSettings.guiScale;
        LogManager.getLogger("luka").warn(line);
      }
      if (width != scaledWidth || height != scaledHeight) {
        screen.setWorldAndResolution(mc, scaledWidth, scaledHeight);
      }
    } catch (Throwable ignored) {
      // never throw from the click path
    }
  }

  private static int[] scaled(Minecraft mc) throws Throwable {
    Class<?> type = Class.forName("net.minecraft.client.gui.ScaledResolution");
    Object resolution;
    try {
      resolution = type.getConstructor(Minecraft.class).newInstance(mc);
    } catch (NoSuchMethodException older) {
      resolution = type.getConstructor(Minecraft.class, int.class, int.class).newInstance(mc, mc.displayWidth, mc.displayHeight);
    }
    int width = (Integer) type.getMethod("getScaledWidth").invoke(resolution);
    int height = (Integer) type.getMethod("getScaledHeight").invoke(resolution);
    return new int[] {width, height};
  }

  private static boolean init() {
    if (initialised) return !disabled;
    initialised = true;
    try {
      if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
        disabled = true;
        return false;
      }
      Class<?> linkerType;
      try {
        linkerType = Class.forName("java.lang.foreign.Linker");
      } catch (ClassNotFoundException olderJava) {
        disabled = true;
        return false;
      }
      Class<?> arenaType = Class.forName("java.lang.foreign.Arena");
      Class<?> lookupType = Class.forName("java.lang.foreign.SymbolLookup");
      Class<?> descriptorType = Class.forName("java.lang.foreign.FunctionDescriptor");
      Class<?> layoutType = Class.forName("java.lang.foreign.MemoryLayout");
      Class<?> valueLayoutType = Class.forName("java.lang.foreign.ValueLayout");
      Class<?> segmentType = Class.forName("java.lang.foreign.MemorySegment");
      Class<?> optionType = Class.forName("java.lang.foreign.Linker$Option");

      Object linker = linkerType.getMethod("nativeLinker").invoke(null);
      arena = arenaType.getMethod("global").invoke(null);
      allocate = arenaType.getMethod("allocate", long.class);
      Object user32 = lookupType.getMethod("libraryLookup", String.class, arenaType).invoke(null, "user32", arena);
      Object kernel32 = lookupType.getMethod("libraryLookup", String.class, arenaType).invoke(null, "kernel32", arena);
      Method find = lookupType.getMethod("find", String.class);
      Object address = valueLayoutType.getField("ADDRESS").get(null);
      javaInt = valueLayoutType.getField("JAVA_INT").get(null);
      javaShort = valueLayoutType.getField("JAVA_SHORT").get(null);
      Object javaLong = valueLayoutType.getField("JAVA_LONG").get(null);
      Method describe = descriptorType.getMethod("of", layoutType, Array.newInstance(layoutType, 0).getClass());
      Object noOptions = Array.newInstance(optionType, 0);
      Method downcall = linkerType.getMethod("downcallHandle", segmentType, descriptorType, noOptions.getClass());

      segGetInt = segmentType.getMethod("get", Class.forName("java.lang.foreign.ValueLayout$OfInt"), long.class);
      segSetInt = segmentType.getMethod("set", Class.forName("java.lang.foreign.ValueLayout$OfInt"), long.class, int.class);
      segGetShort = segmentType.getMethod("get", Class.forName("java.lang.foreign.ValueLayout$OfShort"), long.class);
      segOfAddress = segmentType.getMethod("ofAddress", long.class);
      segAddress = segmentType.getMethod("address");

      getAsyncKeyState = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "GetAsyncKeyState", javaShort, javaInt);
      getSystemMetrics = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "GetSystemMetrics", javaInt, javaInt);
      getCursorPos = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "GetCursorPos", javaInt, address);
      clientToScreen = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "ClientToScreen", javaInt, address, address);
      getClientRect = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "GetClientRect", javaInt, address, address);
      getForegroundWindow = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "GetForegroundWindow", address);
      windowFromPoint = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "WindowFromPoint", address, javaLong);
      getTopWindow = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "GetTopWindow", address, address);
      getWindow = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "GetWindow", address, address, javaInt);
      isWindowVisible = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "IsWindowVisible", javaInt, address);
      isIconic = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "IsIconic", javaInt, address);
      getAncestor = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "GetAncestor", address, address, javaInt);
      getWindowLongW = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "GetWindowLongW", javaInt, address, javaInt);
      getWindowThreadProcessId = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "GetWindowThreadProcessId", javaInt, address, address);
      getClassNameW = handle(downcall, linker, user32, find, describe, layoutType, noOptions, "GetClassNameW", javaInt, address, address, javaInt);
      getCurrentProcessId = handle(downcall, linker, kernel32, find, describe, layoutType, noOptions, "GetCurrentProcessId", javaInt);
      openProcess = handle(downcall, linker, kernel32, find, describe, layoutType, noOptions, "OpenProcess", address, javaInt, javaInt, javaInt);
      queryFullProcessImageNameW = handle(downcall, linker, kernel32, find, describe, layoutType, noOptions, "QueryFullProcessImageNameW", javaInt, address, javaInt, address, address);
      closeHandle = handle(downcall, linker, kernel32, find, describe, layoutType, noOptions, "CloseHandle", javaInt, address);

      pointA = allocate.invoke(arena, 8L);
      pointB = allocate.invoke(arena, 8L);
      rectSeg = allocate.invoke(arena, 16L);
      pidSeg = allocate.invoke(arena, 4L);
      sizeSeg = allocate.invoke(arena, 4L);
      text = allocate.invoke(arena, 1026L);
      return true;
    } catch (Throwable error) {
      disabled = true;
      return false;
    }
  }

  private static MethodHandle handle(Method downcall, Object linker, Object library, Method find, Method describe,
      Class<?> layoutType, Object noOptions, String name, Object ret, Object... args) throws Throwable {
    Object symbol = ((Optional<?>) find.invoke(library, name)).get();
    Object argArray = Array.newInstance(layoutType, args.length);
    for (int i = 0; i < args.length; i++) Array.set(argArray, i, args[i]);
    Object descriptor = describe.invoke(null, ret, argArray);
    return (MethodHandle) downcall.invoke(linker, symbol, descriptor, noOptions);
  }

  private static long addressOf(Object segment) throws Throwable {
    if (segment == null) return 0L;
    return (Long) segAddress.invoke(segment);
  }

  private static Object segmentOf(long address) throws Throwable {
    return segOfAddress.invoke(null, address);
  }

  private static int getInt(Object segment, long offset) throws Throwable {
    return (Integer) segGetInt.invoke(segment, javaInt, offset);
  }

  private static void setInt(Object segment, long offset, int value) throws Throwable {
    segSetInt.invoke(segment, javaInt, offset, value);
  }

  private static short getShort(Object segment, long offset) throws Throwable {
    return (Short) segGetShort.invoke(segment, javaShort, offset);
  }

  private static int currentPid() throws Throwable {
    return (Integer) getCurrentProcessId.invokeWithArguments();
  }

  private static long foregroundWindow() throws Throwable {
    return addressOf(getForegroundWindow.invokeWithArguments());
  }

  private static long topWindow() throws Throwable {
    return addressOf(getTopWindow.invokeWithArguments(segmentOf(0L)));
  }

  private static long nextWindow(long hwnd) throws Throwable {
    return addressOf(getWindow.invokeWithArguments(segmentOf(hwnd), 2));
  }

  private static long ownerOf(long hwnd) throws Throwable {
    return addressOf(getWindow.invokeWithArguments(segmentOf(hwnd), 4));
  }

  private static boolean isVisible(long hwnd) throws Throwable {
    return ((Integer) isWindowVisible.invokeWithArguments(segmentOf(hwnd))) != 0;
  }

  private static boolean isMinimised(long hwnd) throws Throwable {
    return ((Integer) isIconic.invokeWithArguments(segmentOf(hwnd))) != 0;
  }

  private static int processIdOf(long hwnd) throws Throwable {
    if (hwnd == 0) return 0;
    setInt(pidSeg, 0, 0);
    getWindowThreadProcessId.invokeWithArguments(segmentOf(hwnd), pidSeg);
    return getInt(pidSeg, 0);
  }

  private static boolean getCursorPos() throws Throwable {
    return ((Integer) getCursorPos.invokeWithArguments(pointA)) != 0;
  }

  private static boolean clientToScreen(long hwnd, Object point) throws Throwable {
    return ((Integer) clientToScreen.invokeWithArguments(segmentOf(hwnd), point)) != 0;
  }

  private static boolean getClientRect(long hwnd) throws Throwable {
    return ((Integer) getClientRect.invokeWithArguments(segmentOf(hwnd), rectSeg)) != 0;
  }

  private static long windowFromPoint(int x, int y) throws Throwable {
    long packed = ((long) y << 32) | (x & 0xffffffffL);
    Object at = windowFromPoint.invokeWithArguments(packed);
    return addressOf(at) == 0 ? 0 : addressOf(getAncestor.invokeWithArguments(at, 2)); // GA_ROOT: the window, not a part of it
  }

  private static boolean windowsDown() throws Throwable {
    int vk = ((Integer) getSystemMetrics.invokeWithArguments(23)) != 0 ? 0x02 : 0x01;
    short state = (Short) getAsyncKeyState.invokeWithArguments(vk);
    return (state & 0x8000) != 0;
  }

  private static long gameWindow() throws Throwable {
    int pid = currentPid();
    long hwnd = topWindow();
    for (int i = 0; i < 4096 && hwnd != 0; i++) {
      if (isVisible(hwnd) && ownerOf(hwnd) == 0 && processIdOf(hwnd) == pid) return hwnd;
      hwnd = nextWindow(hwnd);
    }
    return 0;
  }

  private static boolean mayJudge() throws Throwable {
    if (Mouse.isGrabbed()) return false;
    if (!getCursorPos()) return false;
    int cx = getInt(pointA, 0), cy = getInt(pointA, 4);
    long under = windowFromPoint(cx, cy);
    boolean ours = under != 0 && processIdOf(under) == currentPid();
    // a press on another window is that window's, unless the window can be see-through and so hide itself over the game
    if (!ours && !(Display.isFullscreen() && under != 0 && layered(under))) return false;
    long hwnd = gameWindow();
    if (hwnd == 0 || isMinimised(hwnd)) return false;
    if (!getClientRect(hwnd)) return false;
    int cw = getInt(rectSeg, 8), ch = getInt(rectSeg, 12);
    if (cw <= 0 || ch <= 0) return false;
    setInt(pointB, 0, 0);
    setInt(pointB, 4, 0);
    if (!clientToScreen(hwnd, pointB)) return false;
    int ox = getInt(pointB, 0), oy = getInt(pointB, 4);
    return cx >= ox && cx < ox + cw && cy >= oy && cy < oy + ch;
  }

  private static boolean layered(long hwnd) throws Throwable {
    return (((Integer) getWindowLongW.invokeWithArguments(segmentOf(hwnd), -20)) & 0x80000) != 0; // GWL_EXSTYLE, WS_EX_LAYERED
  }

  private static String className(long hwnd) throws Throwable {
    if (hwnd == 0) return "none";
    Object buffer = text;
    int length = (Integer) getClassNameW.invokeWithArguments(segmentOf(hwnd), buffer, 256);
    if (length <= 0) return "?";
    return wideString(buffer, length);
  }

  private static String exeName(long hwnd) throws Throwable {
    if (hwnd == 0) return "none";
    int pid = processIdOf(hwnd);
    if (pid == 0) return "?";
    long process = addressOf(openProcess.invokeWithArguments(0x1000, 0, pid));
    if (process == 0) return "?";
    try {
      Object buffer = text;
      setInt(sizeSeg, 0, 512);
      int ok = (Integer) queryFullProcessImageNameW.invokeWithArguments(segmentOf(process), 0, buffer, sizeSeg);
      if (ok == 0) return "?";
      String path = wideString(buffer, 512);
      int slash = Math.max(path.lastIndexOf('\\'), path.lastIndexOf('/'));
      return slash >= 0 ? path.substring(slash + 1) : path;
    } finally {
      closeHandle.invokeWithArguments(segmentOf(process));
    }
  }

  private static String wideString(Object buffer, int maxChars) throws Throwable {
    char[] chars = new char[maxChars];
    int length = 0;
    while (length < maxChars) {
      short value = getShort(buffer, length * 2L);
      if (value == 0) break;
      chars[length++] = (char) value;
    }
    return new String(chars, 0, length);
  }

  private static void report(Minecraft mc, GuiScreen screen) throws Throwable {
    long hwnd = gameWindow();
    long fg = foregroundWindow();
    boolean ours = hwnd != 0 && hwnd == fg;
    int left = 0, top = 0, right = 0, bottom = 0;
    if (hwnd != 0 && getClientRect(hwnd)) {
      left = getInt(rectSeg, 0);
      top = getInt(rectSeg, 4);
      right = getInt(rectSeg, 8);
      bottom = getInt(rectSeg, 12);
    }
    int cursorX = 0, cursorY = 0;
    boolean haveCursor = getCursorPos();
    if (haveCursor) {
      cursorX = getInt(pointA, 0);
      cursorY = getInt(pointA, 4);
    }
    int pointerX = cursorX, pointerY = cursorY;
    if (haveCursor && hwnd != 0) {
      setInt(pointB, 0, 0);
      setInt(pointB, 4, 0);
      if (clientToScreen(hwnd, pointB)) {
        pointerX = cursorX - getInt(pointB, 0);
        pointerY = cursorY - getInt(pointB, 4);
      }
    }
    long under = haveCursor ? windowFromPoint(cursorX, cursorY) : 0;
    String line = "Clicks: 3 presses did not reach the game"
        + " screen=" + screen.getClass().getName()
        + " active=" + Display.isActive()
        + " fullscreen=" + Display.isFullscreen()
        + " mcFullScreen=" + mc.isFullScreen()
        + " grabbed=" + Mouse.isGrabbed()
        + " display=" + mc.displayWidth + "x" + mc.displayHeight
        + " window=" + Display.getWidth() + "x" + Display.getHeight()
        + " client=" + left + "," + top + "," + right + "," + bottom
        + " foreground=" + ours
        + " fg=" + className(fg) + "/" + exeName(fg)
        + " under=" + className(under) + "/" + exeName(under)
        + " pointer=" + pointerX + "," + pointerY
        + " borderless=" + GlobalOptions.borderless
        + " resolution=" + Resolution.status();
    LogManager.getLogger("luka").warn(line);
  }

  /** Presses Windows saw and the game did not. Plain Java, no game or Windows classes. */
  public static final class Judge {
    private boolean prevMay = true;
    private boolean prevDown;
    private boolean prevSaw;
    private boolean inPress;
    private boolean arrived;
    private long releaseAt = -1;
    private int lost;
    private long lastReport = Long.MIN_VALUE;

    public boolean tick(boolean mayJudge, boolean windowsDown, boolean gameSaw, long nowMs) {
      if (!mayJudge) {
        inPress = false;
        arrived = false;
        releaseAt = -1;
        lost = 0;
        prevMay = false;
        prevDown = windowsDown;
        prevSaw = gameSaw;
        return false;
      }
      boolean press = windowsDown && !prevDown && prevMay;
      if (press) {
        boolean due = inPress && finish(nowMs);
        inPress = true;
        arrived = prevSaw || gameSaw;
        releaseAt = -1;
        prevMay = true;
        prevDown = windowsDown;
        prevSaw = gameSaw;
        return due;
      }
      if (inPress) {
        if (gameSaw) arrived = true;
        if (!windowsDown && releaseAt < 0) releaseAt = nowMs;
        if (releaseAt >= 0 && nowMs - releaseAt > 250L) {
          boolean due = finish(nowMs);
          prevMay = true;
          prevDown = windowsDown;
          prevSaw = gameSaw;
          return due;
        }
      }
      prevMay = true;
      prevDown = windowsDown;
      prevSaw = gameSaw;
      return false;
    }

    private boolean finish(long nowMs) {
      if (arrived) lost = 0;
      else lost++;
      inPress = false;
      arrived = false;
      releaseAt = -1;
      if (lost >= 3 && (lastReport == Long.MIN_VALUE || nowMs - lastReport >= 60_000L)) {
        lastReport = nowMs;
        lost = 0;
        return true;
      }
      return false;
    }
  }
}
