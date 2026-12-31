package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cbui.feature.customweather.CustomWeatherModule;
import dev.cbui.feature.fogcontrol.FogControlModule;
import net.minecraft.entity.Entity;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Ambiance: how much rain and thunder darken the sky and the light of the client world, and the sky's own colour. */
@Mixin(World.class)
public abstract class AmbianceWorldMixin {
  @ModifyReturnValue(method = "getRainStrength", at = @At("RETURN"), require = 0)
  private float cbui$rain(float real) {
    return CustomWeatherModule.worldRain(this, real);
  }

  @ModifyReturnValue(method = "getWeightedThunderStrength", at = @At("RETURN"), require = 0)
  private float cbui$thunder(float real) {
    return CustomWeatherModule.worldThunder(this, real);
  }

  @ModifyReturnValue(method = "getSkyColor", at = @At("RETURN"), require = 0)
  private Vec3 cbui$sky(Vec3 real, Entity viewer, float partialTicks) {
    return FogControlModule.skyColour((World) (Object) this, real, partialTicks);
  }
}
