package dev.luka.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.blockentity.AbstractSignRenderer;
import net.minecraft.client.resources.model.Material;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.WoodType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The sign renderer's own model, texture, scale and placement, so a baked sign board matches it exactly (SignBake). */
@Mixin(AbstractSignRenderer.class)
public interface SignRendererInvoker {
    @Invoker("getSignModel") Model.Simple luka$signModel(BlockState state, WoodType wood);
    @Invoker("getSignMaterial") Material luka$signMaterial(WoodType wood);
    @Invoker("getSignModelRenderScale") float luka$modelScale();
    @Invoker("translateSign") void luka$translateSign(PoseStack poseStack, float yRotation, BlockState state);
}
