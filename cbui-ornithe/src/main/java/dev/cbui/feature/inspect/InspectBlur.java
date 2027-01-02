package dev.cbui.feature.inspect;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Tells the motion blur mod that an inspect is being drawn, for its "Inspect only" row. */
final class InspectBlur {
  private static boolean looked;
  private static MethodHandle inspecting;

  private InspectBlur() {}

  static void drawn() {
    try {
      if (!looked) {
        looked = true;
        inspecting = MethodHandles.publicLookup().findStatic(
            Class.forName("dev.motionblur.HandBlur"), "inspecting", MethodType.methodType(void.class));
      }
      if (inspecting != null) inspecting.invokeExact();
    } catch (Throwable none) {
      inspecting = null; // the motion blur mod is not installed, or an older one
    }
  }
}
