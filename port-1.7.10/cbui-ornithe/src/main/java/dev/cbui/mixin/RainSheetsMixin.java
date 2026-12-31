package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.cbui.Cbui;
import dev.cbui.Profiler;
import dev.cbui.render.RainSheets;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Rain and snow by {@link RainSheets}; the game's own drawing, with every hook in it, when that steps back. */
@Mixin(EntityRenderer.class)
public abstract class RainSheetsMixin {
  @Shadow private int rendererUpdateCount;
  @Shadow @Final private int[] lightmapColors;

  @WrapMethod(method = "renderRainSnow", require = 0)
  private void cbui$sheets(float partialTicks, Operation<Void> original) {
    boolean drawn = false;
    Profiler.gpuBegin(Profiler.GpuPhase.WEATHER);
    try {
      drawn = RainSheets.draw(partialTicks, rendererUpdateCount, lightmapColors);
    } catch (Throwable error) {
      Cbui.reportOnce("rain", error);
    } finally {
      Profiler.gpuEnd(Profiler.GpuPhase.WEATHER);
    }
    if (!drawn) original.call(partialTicks);
  }
}
