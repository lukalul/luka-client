package dev.cbui.config;

import java.lang.reflect.Method;
import java.util.Locale;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.client.Minecraft;

/**
 * Linux, Vulkan renderer (pylon's SDL window) on a Wayland desktop:
 * <ul>
 *   <li>The game draws every pixel of a scaled desktop (125 %, 150 % ...). Without pylon's high density switch it draws
 *       fewer, and the desktop enlarges the picture, which looks blurred. X11 windows are not affected by the switch.</li>
 *   <li>Programs cannot change the monitor's mode there. SDL only pretends, by enlarging a smaller picture, so fullscreen
 *       is always the borderless kind, at the screen's full size. The Resolution setting works in it as in borderless.</li>
 *   <li>Copy and paste use the desktop's own clipboard ({@code ClipboardMixin}).</li>
 * </ul>
 */
public final class LinuxWindow implements PreLaunchEntrypoint {
  private static final boolean LINUX = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
  private static final String DENSE = "pylon.highDpi";
  private static boolean done = !LINUX, wayland;
  private static Method getText, setText;

  @Override public void onPreLaunch() {
    if (!LINUX || System.getProperty(DENSE) != null) return;
    System.setProperty(DENSE, "true");
    if (Resolution.PYLON) try {
      // another mod may have made pylon's window object before this, and it reads the property only then
      Class<?> c = Class.forName("pl.tomgirl.pylon.window.DisplaySdl");
      c.getMethod("setHighPixelDensity", boolean.class).invoke(c.getMethod("instance").invoke(null), true);
    } catch (Throwable opened) {
      // the window is open already, or this pylon has no such switch: it stays as it is
    }
  }

  /** The game runs in a Wayland window; false until that is known. */
  static boolean wayland() { return wayland; }

  /**
   * The desktop's clipboard, null when this is not a Wayland window. Java's own goes through X11, and what it copies there
   * does not reach the other windows.
   */
  public static String clipboard() {
    if (!wayland) return null;
    try {
      if (getText == null) getText = Class.forName("org.lwjgl.sdl.SDLClipboard").getMethod("SDL_GetClipboardText");
      String text = (String) getText.invoke(null);
      return text == null ? "" : text;
    } catch (Throwable notSdl) {
      return null;
    }
  }

  /** Puts text on the desktop's clipboard; false when this is not a Wayland window. */
  public static boolean copy(String text) {
    if (!wayland || text == null || text.isEmpty()) return false;
    try {
      if (setText == null) setText = Class.forName("org.lwjgl.sdl.SDLClipboard").getMethod("SDL_SetClipboardText", CharSequence.class);
      return (Boolean) setText.invoke(null, text);
    } catch (Throwable notSdl) {
      return false;
    }
  }

  /** Once per frame, until the window is there. */
  public static void frame() {
    if (done) return;
    try {
      Object display = Resolution.pylon();
      Minecraft mc = Minecraft.getMinecraft();
      if (display == null) {
        done = !Resolution.PYLON;
        return;
      }
      String driver = (String) Class.forName("org.lwjgl.sdl.SDLVideo").getMethod("SDL_GetCurrentVideoDriver").invoke(null);
      wayland = "wayland".equals(driver);
      done = true;
      org.apache.logging.log4j.LogManager.getLogger("luka").info("Window system: " + driver);
      if (wayland) Borderless.neverExclusive(display, mc);
    } catch (Throwable notSdl) {
      done = true;
    }
  }
}
