package dev.cbui.render;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Clock for the enchantment shine. In a SubFrame replay or render it is the recorded time (SubFrameMod.glintMillis),
 * so the shine moves at its real speed in high-frame-rate videos; otherwise the game's wall clock. Asked for every
 * enchanted item drawn, so SubFrame's clock is a constant method handle the JIT can inline (no reflection, no boxing).
 */
public final class GlintClock {
  private static final MethodHandle SUBFRAME = find();

  private GlintClock() {
  }

  private static MethodHandle find() {
    try {
      return MethodHandles.publicLookup().findStatic(Class.forName("dev.subframe.SubFrameMod"), "glintMillis",
          MethodType.methodType(long.class));
    } catch (Throwable noSubFrame) {
      return null;
    }
  }

  public static long now() {
    if (SUBFRAME != null) {
      try { return (long) SUBFRAME.invokeExact(); } catch (Throwable ignored) { }
    }
    return net.minecraft.client.Minecraft.getSystemTime();
  }
}
