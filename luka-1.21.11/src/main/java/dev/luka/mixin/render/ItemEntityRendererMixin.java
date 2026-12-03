package dev.luka.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.Luka;
import dev.luka.module.render.DroppedItemTweaks;
import dev.luka.module.render.ItemSizeState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Dropped Item Tweaks. Extraction: size and copy count from the real stack. Submit: no bob (sin pinned to -1, so the bob
 * term 0.1 * sin + 0.1 is 0), nothing drawn at size 0, and the model scaled so its foot stays where vanilla puts it.
 */
@Mixin(ItemEntityRenderer.class)
public abstract class ItemEntityRendererMixin {
    private static final String SUBMIT = "submit(Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V";

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void luka$extract(ItemEntity entity, ItemEntityRenderState state, float partial, CallbackInfo ci) {
        try {
            ItemStack stack = entity.getItem();
            ((ItemSizeState) state).luka$setSize(DroppedItemTweaks.sizeFor(stack));
            state.count = DroppedItemTweaks.copies(stack, state.count);
        } catch (Throwable t) {
            Luka.report("Dropped Item Tweaks extract", t);
        }
    }

    @Inject(method = SUBMIT, at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$hide(ItemEntityRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (DroppedItemTweaks.active() != null && ((ItemSizeState) state).luka$size() <= 0f) ci.cancel();
    }

    @Redirect(method = SUBMIT, at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;sin(D)F"), require = 0)
    private float luka$bob(double angle) {
        return DroppedItemTweaks.holdStill() ? -1f : Mth.sin(angle);
    }

    /**
     * Right after vanilla lifted the model so its lowest point (minY) sits 1/16 above the entity: scaling by f around that
     * point would move the foot to (f - 1) * minY, so it is lifted back by (1 - f) * minY first.
     */
    @Inject(method = SUBMIT, at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V",
            ordinal = 0, shift = At.Shift.AFTER), require = 0)
    private void luka$resize(ItemEntityRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        try {
            if (DroppedItemTweaks.active() == null) return;
            float f = ((ItemSizeState) state).luka$size();
            if (f <= 0f || Math.abs(f - 1f) < 1e-3f) return;
            AABB box = state.item.getModelBoundingBox();
            float minY = box == null ? 0f : (float) box.minY;
            pose.translate(0f, (1f - f) * minY, 0f);
            pose.scale(f, f, f);
        } catch (Throwable t) {
            Luka.report("Dropped Item Tweaks size", t);
        }
    }
}
