package dev.hcfopt.mixin;

import dev.hcfopt.ArmorNames;
import net.minecraft.client.renderer.entity.RenderBiped;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The texture's name of a worn armor piece, asked for each piece and its shine in every frame, is put together once. */
@Mixin(RenderBiped.class)
abstract class ArmorNameMixin {
    @Redirect(method = "m_87412186(Lnet/minecraft/item/ItemArmor;ILjava/lang/String;)Lnet/minecraft/util/ResourceLocation;", require = 0,
        at = @At(value = "INVOKE", target = "Ljava/lang/String;format(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;"))
    private static String hcfopt$keptName(String pattern, Object[] parts) {
        return ArmorNames.format(pattern, parts);
    }
}
