package dev.cbui.config;

import java.lang.reflect.Method;

/**
 * Video Settings > Performance is the one place for these limits: "Block entity distance" also sets hcfopt's per-type
 * block-entity distances and bakeplus's beacon and spawner-mob cutoffs, "Dropped item distance" hcfopt's drawn-item cap.
 * Pushed at the first tick and whenever a value changes (menu, preset, profile, import), by class-name strings only
 * (no compile-time link between the mods; the names are in keep-shipped.pro). A mod that is not installed is skipped;
 * each mod scales its own defaults, so without luka they keep them.
 */
public final class SiblingLimits {
  private static final String HCFOPT = "dev.hcfopt.HcfOptApi", BAKEPLUS = "dev.bakeplus.BakePlusConfig";
  private static Method hcfopt, bakeplus;
  private static boolean hcfoptGone, bakeplusGone;
  private static int pushedTile = Integer.MIN_VALUE, pushedItem = Integer.MIN_VALUE;

  /** Video Settings > Item stitching: hcfopt keeps the shapes of held and dropped items. */
  public static final String STITCHING = "item_stitching";
  private static boolean pushedStitching = true, stitchingGone;

  private SiblingLimits() {}

  private static void syncStitching() {
    boolean on = GlobalOptions.animationEnabled(STITCHING);
    if (stitchingGone || on == pushedStitching) return;
    pushedStitching = on;
    try {
      find(HCFOPT).getMethod("itemStitching", boolean.class).invoke(null, on);
    } catch (ClassNotFoundException absent) {
      stitchingGone = true;
    } catch (Throwable error) {
      stitchingGone = true;
      dev.cbui.Cbui.reportOnce("item stitching", error);
    }
  }

  /** Called every client tick; does nothing unless a value changed since the last push. */
  public static void sync() {
    syncStitching();
    int tile = GlobalOptions.tileDistance, item = GlobalOptions.itemDistance;
    if (tile == pushedTile && item == pushedItem) return;
    pushedTile = tile;
    pushedItem = item;
    if (!hcfoptGone) {
      try {
        if (hcfopt == null) hcfopt = find(HCFOPT).getMethod("followLuka", int.class, int.class);
        hcfopt.invoke(null, tile, item);
      } catch (ClassNotFoundException absent) {
        hcfoptGone = true;
      } catch (Throwable error) {
        hcfoptGone = true;
        dev.cbui.Cbui.reportOnce("hcfopt limits", error);
      }
    }
    if (!bakeplusGone) {
      try {
        if (bakeplus == null) bakeplus = find(BAKEPLUS).getMethod("followLuka", int.class);
        bakeplus.invoke(null, tile);
      } catch (ClassNotFoundException absent) {
        bakeplusGone = true;
      } catch (Throwable error) {
        bakeplusGone = true;
        dev.cbui.Cbui.reportOnce("bakeplus limits", error);
      }
    }
  }

  private static Class<?> find(String name) throws ClassNotFoundException {
    return Class.forName(name, true, SiblingLimits.class.getClassLoader());
  }
}
