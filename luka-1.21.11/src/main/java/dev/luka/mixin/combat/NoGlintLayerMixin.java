package dev.luka.mixin.combat;

import dev.luka.module.combat.NoGlintModule;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** No Glint: an item layer gets no foil when its display context says the shine is hidden. */
@Mixin(targets = "net.minecraft.client.renderer.item.ItemStackRenderState$LayerRenderState")
public abstract class NoGlintLayerMixin {
    // the outer ItemStackRenderState: synthetic, unnamed in Mojang's mappings (this$0 on 26.3)
    @Shadow @Final ItemStackRenderState field_55345;

    @ModifyVariable(method = "setFoilType", at = @At("HEAD"), argsOnly = true, require = 0)
    private ItemStackRenderState.FoilType luka$noGlint(ItemStackRenderState.FoilType foil) {
        try {
            Object owner = field_55345;
            if (owner instanceof NoGlintModule.ContextAccess access) return NoGlintModule.foil(foil, access.luka$displayContext());
        } catch (Throwable t) {
            dev.luka.Luka.report("no glint item", t);
        }
        return foil;
    }
}
