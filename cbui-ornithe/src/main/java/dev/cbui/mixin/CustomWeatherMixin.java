package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cbui.feature.customweather.CustomWeatherModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.util.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Custom Weather: only the falling rain and snow (renderRainSnow) and the ground splashes with the rain sound
 * (addRainParticles) are steered; the world's rain strength itself is never changed. Decisions live in the module.
 */
@Mixin(EntityRenderer.class)
public abstract class CustomWeatherMixin {
  @ModifyExpressionValue(method = "renderRainSnow", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/multiplayer/WorldClient;getRainStrength(F)F"), require = 0)
  private float cbui$strength(float real) {
    return CustomWeatherModule.drawnStrength(real);
  }

  @ModifyExpressionValue(method = "renderRainSnow", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/world/biome/BiomeGenBase;canRain()Z"), require = 0)
  private boolean cbui$biome(boolean real) {
    return CustomWeatherModule.biomeFalls(real);
  }

  @ModifyExpressionValue(method = "renderRainSnow", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/world/biome/WorldChunkManager;getTemperatureAtHeight(FI)F"), require = 0)
  private float cbui$temperature(float real) {
    return CustomWeatherModule.columnTemperature(real);
  }

  @ModifyExpressionValue(method = "renderRainSnow", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/world/World;getPrecipitationHeight(Lnet/minecraft/util/BlockPos;)Lnet/minecraft/util/BlockPos;"), require = 0)
  private BlockPos cbui$ground(BlockPos real) {
    int y = CustomWeatherModule.columnGround(real.getX(), real.getY(), real.getZ(), Minecraft.getMinecraft().getRenderViewEntity());
    // the game only reads getY() of this value right away, so one reused position serves every column (render thread only)
    return y == real.getY() ? real : cbui$column.set(real.getX(), y, real.getZ());
  }

  @org.spongepowered.asm.mixin.Unique private final BlockPos.MutableBlockPos cbui$column = new BlockPos.MutableBlockPos();

  /** The first alpha test set up for the rain and snow (the second one, at the end, puts the game's value back). */
  @org.spongepowered.asm.mixin.injection.ModifyArg(method = "renderRainSnow", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/renderer/GlStateManager;alphaFunc(IF)V", ordinal = 0), index = 1, require = 0)
  private float cbui$alphaCutoff(float cutoff) {
    return CustomWeatherModule.alphaCutoff(cutoff);
  }

  @Inject(method = "addRainParticles", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$groundRain(CallbackInfo callback) {
    if (CustomWeatherModule.skipGroundRain()) callback.cancel();
  }

  /** The rain strength the splash count (100 x strength squared) and the rain sound are worked out from: Intensity. */
  @ModifyExpressionValue(method = "addRainParticles", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/client/multiplayer/WorldClient;getRainStrength(F)F"), require = 0)
  private float cbui$splashStrength(float real) {
    return CustomWeatherModule.splashStrength(real);
  }
}
