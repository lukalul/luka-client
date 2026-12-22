package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.feature.customweather.CustomWeatherModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.world.World;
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
      target = "Lnet/minecraft/world/biome/BiomeGenBase;canSpawnLightningBolt()Z"), require = 0)
  private boolean cbui$biome(boolean real) {
    return CustomWeatherModule.biomeFalls(real);
  }

  @ModifyExpressionValue(method = "renderRainSnow", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/world/biome/WorldChunkManager;getTemperatureAtHeight(FI)F"), require = 0)
  private float cbui$temperature(float real) {
    return CustomWeatherModule.columnTemperature(real);
  }

  /** Wrapped instead of only reading the result: the column's x and z decide whether Intensity leaves it out. */
  @WrapOperation(method = "renderRainSnow", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/world/World;getPrecipitationHeight(II)I"), require = 0)
  private int cbui$ground(World world, int x, int z, Operation<Integer> original) {
    int real = original.call(world, x, z);
    return CustomWeatherModule.columnGround(x, real, z, Minecraft.getMinecraft().renderViewEntity);
  }

  /** The first alpha test set up for the rain and snow (the second one, at the end, puts the game's value back). */
  @org.spongepowered.asm.mixin.injection.ModifyArg(method = "renderRainSnow", at = @At(value = "INVOKE",
      target = "Lorg/lwjgl/opengl/GL11;glAlphaFunc(IF)V", ordinal = 0, remap = false), index = 1, require = 0)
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
