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
      target = "Lnet/minecraft/world/biome/WorldChunkManager;getTemperatureAtHeight(FI)F"), require = 0)
  private float cbui$temperature(float real) {
    return CustomWeatherModule.columnTemperature(real);
  }

  @ModifyExpressionValue(method = "renderRainSnow", at = @At(value = "INVOKE",
      target = "Lnet/minecraft/world/World;getPrecipitationHeight(Lnet/minecraft/util/BlockPos;)Lnet/minecraft/util/BlockPos;"), require = 0)
  private BlockPos cbui$ground(BlockPos real) {
    int y = CustomWeatherModule.columnGround(real.getY(), Minecraft.getMinecraft().getRenderViewEntity());
    return y == real.getY() ? real : new BlockPos(real.getX(), y, real.getZ());
  }

  @Inject(method = "addRainParticles", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$groundRain(CallbackInfo callback) {
    if (CustomWeatherModule.skipGroundRain()) callback.cancel();
  }
}
