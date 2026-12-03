package dev.luka.mixin.render;

import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.blockentity.BedRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The bed renderer's own head and foot models, so a baked bed matches them exactly (BlockEntityBake). */
@Mixin(BedRenderer.class)
public interface BedRendererAccessor {
    @Accessor("headModel") Model.Simple luka$headModel();
    @Accessor("footModel") Model.Simple luka$footModel();
}
