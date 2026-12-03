package dev.luka.mixin.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.module.combat.OldAnimationsModule;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Old Animations, block hitting in first person. In renderArmWithItem's "using an item" branch vanilla places the arm
 * (applyItemArmTransform call 1: block, bow and other uses, call 2: eat/drink) and then the use pose, without the swing. 1.7 laid
 * the swing in between; so does this. (Call 0 is the charged crossbow.)
 */
@Mixin(ItemInHandRenderer.class)
public abstract class OldAnimationsHandMixin {
    @Shadow
    private void applyItemArmAttackTransform(PoseStack pose, HumanoidArm arm, float swing) { }

    @Inject(method = "renderArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;applyItemArmTransform(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/HumanoidArm;F)V",
            ordinal = 1, shift = At.Shift.AFTER), require = 0)
    private void luka$blockHitUse(AbstractClientPlayer player, float partial, float pitch, InteractionHand hand, float swing, ItemStack stack,
            float equip, PoseStack pose, SubmitNodeCollector collector, int light, CallbackInfo ci) {
        luka$swing(player, hand, swing, pose);
    }

    @Inject(method = "renderArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;applyItemArmTransform(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/HumanoidArm;F)V",
            ordinal = 2, shift = At.Shift.AFTER), require = 0)
    private void luka$blockHitEat(AbstractClientPlayer player, float partial, float pitch, InteractionHand hand, float swing, ItemStack stack,
            float equip, PoseStack pose, SubmitNodeCollector collector, int light, CallbackInfo ci) {
        luka$swing(player, hand, swing, pose);
    }

    private void luka$swing(AbstractClientPlayer player, InteractionHand hand, float swing, PoseStack pose) {
        try {
            if (!OldAnimationsModule.blockHitPose(player, swing)) return;
            HumanoidArm main = player.getMainArm();
            if (player.getUsedItemHand() != hand || main == null) return;
            HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? main : main.getOpposite();
            applyItemArmAttackTransform(pose, arm, swing);
        } catch (Throwable t) {
            dev.luka.Luka.report("old animations block hit", t);
        }
    }
}
