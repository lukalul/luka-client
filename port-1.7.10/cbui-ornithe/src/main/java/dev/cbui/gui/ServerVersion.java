package dev.cbui.gui;

import dev.cbui.Cbui;

import java.lang.reflect.Method;

/**
 * The 1.7 / 1.8 choice of the home screens: which version the next server join speaks. The work is done by the
 * protocol17 mod, found by name; without it there is no choice and nothing is shown.
 */
public final class ServerVersion {
  private static Method legacy, setLegacy;
  private static boolean looked;

  private ServerVersion() {}

  public static boolean there() {
    if (!looked) {
      looked = true;
      try {
        Class<?> mod = Class.forName("dev.protocol17.P17");
        legacy = mod.getMethod("legacy");
        setLegacy = mod.getMethod("setLegacy", boolean.class);
      } catch (Throwable none) {
        legacy = setLegacy = null;
      }
    }
    return setLegacy != null;
  }

  /** True when the next server join speaks 1.7. */
  public static boolean old() {
    if (!there()) return false;
    try {
      return Boolean.TRUE.equals(legacy.invoke(null));
    } catch (Throwable error) {
      return failed(error);
    }
  }

  public static void old(boolean on) {
    if (!there()) return;
    try {
      setLegacy.invoke(null, on);
    } catch (Throwable error) {
      failed(error);
    }
  }

  private static boolean failed(Throwable error) {
    setLegacy = null;
    Cbui.reportOnce("server version", error);
    return false;
  }
}
