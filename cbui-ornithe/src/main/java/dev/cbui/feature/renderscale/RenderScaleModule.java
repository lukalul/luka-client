package dev.cbui.feature.renderscale;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Card "Render Scale": the 3D world is drawn at a percentage of the window size and then stretched over the window, while the HUD
 * and menus stay at full resolution. Below 100 % for FPS on a weak graphics card, above 100 % for smoother edges (and sharper F2
 * screenshots). 100 % changes nothing. The drawing itself is in {@link RenderScale}. The same two rows are on Video Settings > Quality.
 */
public final class RenderScaleModule extends FeatureModule {
  static final String SMOOTH = "Smooth", PIXELATED = "Pixelated";
  private static final String SCALE_NAME = "Render scale", FILTER_NAME = "Upscale filter";
  private static final String SCALE_TIP = "The 3D world is drawn at this percent of the window size, then stretched to fit. The HUD and menus stay sharp."
      + " Below 100 gives more FPS on a weak graphics card; above 100 smooths edges but costs FPS and video memory. 100 is off";
  private static final String FILTER_TIP = "How a world drawn below 100 % is stretched: Smooth blends neighbouring pixels, Pixelated keeps hard square pixels."
      + " Above 100 % it is always smooth";

  private final Setting.Slider scale = add(new Setting.Slider(SCALE_NAME, 100, 25, 200, 5, SCALE_TIP));
  private final Setting.Choice filter = add(Setting.tip(new Setting.Choice(FILTER_NAME, SMOOTH, SMOOTH, PIXELATED), FILTER_TIP));

  public RenderScaleModule() { super("Render Scale", true); }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() { return "resolution upscale downscale supersampling antialiasing render resolution fps"; }

  /** Hidden on a Vulkan renderer too old to scale the world itself (see RenderScale). */
  @Override public boolean visible() { return false; } // since 2026-12-09 only on Video Settings > Quality (same two rows)

  /** The world's size as a fraction of the window this frame; 1 means unchanged. */
  float factor() {
    if (!enabled()) return 1f;
    float percent = Math.round(scale.get());
    return percent == 100f ? 1f : percent / 100f;
  }

  boolean pixelated() { return PIXELATED.equals(filter.get()); }

  /** The two Video Settings rows: copies of this card's settings, written back by {@link #applyVideoRow}. */
  public static List<Setting<?>> videoRows() {
    RenderScaleModule module = Features.get(RenderScaleModule.class);
    if (module == null || !RenderScale.rendererSupported()) return Collections.emptyList();
    List<Setting<?>> rows = new ArrayList<>();
    Setting.Slider row = new Setting.Slider(SCALE_NAME, 100, 25, 200, 5, SCALE_TIP);
    row.set(module.enabled() ? module.scale.get() : 100f);
    rows.add(row);
    Setting.Choice choice = Setting.tip(new Setting.Choice(FILTER_NAME, SMOOTH, SMOOTH, PIXELATED), FILTER_TIP);
    choice.set(module.filter.get());
    rows.add(choice);
    return rows;
  }

  /** True when the row is one of the Video Settings rows above. Applies it to the card if so. */
  public static boolean applyVideoRow(Setting<?> s) {
    boolean isScale = SCALE_NAME.equals(s.name()) && s instanceof Setting.Slider;
    boolean isFilter = FILTER_NAME.equals(s.name()) && s instanceof Setting.Choice;
    if (!isScale && !isFilter) return false;
    RenderScaleModule module = Features.get(RenderScaleModule.class);
    if (module == null) return true;
    if (isFilter) {
      module.filter.set(String.valueOf(s.get()));
    } else {
      module.scale.set((Float) s.get());
      // moving the slider on Video Settings is a clear wish to use it, even if the card was switched off
      if (Math.round(module.scale.get()) != 100 && !module.enabled()) module.enabled(true);
    }
    return true;
  }
}
