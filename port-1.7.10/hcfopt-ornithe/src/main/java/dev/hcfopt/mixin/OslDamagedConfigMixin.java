package dev.hcfopt.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.hcfopt.DamagedConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** See {@link DamagedConfig}: a settings file that cannot be read is set aside instead of stopping the game. */
@Pseudo
@Mixin(targets = "net.ornithemc.osl.config.impl.ScopedConfigManager", remap = false)
public abstract class OslDamagedConfigMixin {
  @WrapOperation(method = "guardRead", require = 0, remap = false, at = @At(value = "INVOKE", remap = false,
      target = "Lnet/ornithemc/osl/config/impl/ScopedConfigManager;read(Lnet/ornithemc/osl/config/api/config/Config;Lnet/ornithemc/osl/config/api/serdes/SerializationSettings;Lnet/ornithemc/osl/config/api/serdes/FileSerializerType;)V"))
  private void hcfopt$read(@Coerce Object manager, @Coerce Object config, @Coerce Object settings, @Coerce Object type, Operation<Void> read) {
    try {
      read.call(manager, config, settings, type);
    } catch (RuntimeException e) {
      DamagedConfig.setAside(manager, config, e);
    }
  }
}
