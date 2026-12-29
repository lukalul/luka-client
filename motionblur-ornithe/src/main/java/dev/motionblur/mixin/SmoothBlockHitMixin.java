package dev.motionblur.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.motionblur.MotionBlurSettings;
import dev.motionblur.PoseEase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.EnumAction;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Block-hits: the sword moves between its normal and its blocking place instead of jumping there, and the dip of the hand
 * on a right click takes a tick instead of one frame. Only for items that block. Adapted from framejob by Z1xus (MIT
 * licence, see META-INF/LICENSE.framejob), ported to the MCP names used here.
 */
@Mixin(ItemRenderer.class)
public abstract class SmoothBlockHitMixin {
    @Shadow
    private Minecraft mc;
    @Shadow
    private ItemStack itemToRender;
    @Shadow
    private float equippedProgress;

    @Unique
    private final PoseEase framejob$pose = new PoseEase();
    @Unique
    private int framejob$ticks;
    @Unique
    private float framejob$heldHeight;
    @Unique
    private boolean framejob$dropped;

    @Inject(method = {"resetEquippedProgress", "resetEquippedProgress2"}, at = @At("HEAD"), require = 0)
    private void framejob$holdHeight(CallbackInfo ci) {
        this.framejob$heldHeight = this.equippedProgress;
    }

    @Inject(method = {"resetEquippedProgress", "resetEquippedProgress2"}, at = @At("TAIL"), require = 0)
    private void framejob$deferDrop(CallbackInfo ci) {
        if (!MotionBlurSettings.smoothBlocks || !this.framejob$canBlock()) return;
        this.equippedProgress = this.framejob$heldHeight;
        this.framejob$dropped = true;
    }

    @Inject(method = "updateEquippedItem", at = @At("RETURN"), require = 0)
    private void framejob$advance(CallbackInfo ci) {
        this.framejob$ticks++;
        if (this.framejob$dropped) {
            this.equippedProgress = 0;
            this.framejob$dropped = false;
        }
        if (!this.framejob$canBlock()) this.framejob$pose.forget();
    }

    @WrapOperation(method = "renderItemInFirstPerson", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/ItemRenderer;renderItem(Lnet/minecraft/entity/EntityLivingBase;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/renderer/block/model/ItemCameraTransforms$TransformType;)V"), require = 0)
    private void framejob$easeBlocking(ItemRenderer renderer, EntityLivingBase entity, ItemStack stack, ItemCameraTransforms.TransformType type, Operation<Void> original,
                                       @Local(argsOnly = true) float partialTicks) {
        if ((MotionBlurSettings.smoothBlocks || MotionBlurSettings.replay) && this.framejob$canBlock())
            this.framejob$pose.arm(this.mc.thePlayer != null && this.mc.thePlayer.getItemInUseCount() > 0, this.framejob$ticks + (double) partialTicks);
        try {
            original.call(renderer, entity, stack, type);
        } finally {
            PoseEase.disarm();
        }
    }

    @Unique
    private boolean framejob$canBlock() {
        return this.itemToRender != null && this.itemToRender.getItemUseAction() == EnumAction.BLOCK;
    }
}
