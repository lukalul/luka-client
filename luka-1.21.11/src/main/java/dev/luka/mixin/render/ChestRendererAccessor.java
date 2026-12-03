package dev.luka.mixin.render;

import net.minecraft.client.model.object.chest.ChestModel;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The chest renderer's own models and Christmas switch, so a baked chest matches them exactly (BlockEntityBake). */
@Mixin(ChestRenderer.class)
public interface ChestRendererAccessor {
    @Accessor("singleModel") ChestModel luka$singleModel();
    @Accessor("doubleLeftModel") ChestModel luka$doubleLeftModel();
    @Accessor("doubleRightModel") ChestModel luka$doubleRightModel();
    @Accessor("xmasTextures") boolean luka$xmasTextures();
}
