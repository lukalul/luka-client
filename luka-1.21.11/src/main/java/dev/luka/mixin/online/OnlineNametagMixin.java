package dev.luka.mixin.online;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.module.online.RankIcon;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The luka mark beside luka players' nametags. Runs just before the name line is submitted (the second submitNameTag
 * call; the first is the score line), so the pose already has the score line's shift, and a nametag cancelled at HEAD
 * (Nametags' hide) gets no mark either. 1.21.11: players' labels are AvatarRenderer.submitNameTag (26.3: submitNameDisplay);
 * its y offset is -10 with deadmau5 ears, else 0.
 */
@Mixin(AvatarRenderer.class)
public abstract class OnlineNametagMixin {
    @Inject(method = "submitNameTag(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitNameTag(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/phys/Vec3;ILnet/minecraft/network/chat/Component;ZIDLnet/minecraft/client/renderer/state/CameraRenderState;)V",
                    ordinal = 1),
            require = 0)
    private void luka$onlineIcon(AvatarRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        RankIcon.submit(state, pose, collector, camera, state.showExtraEars ? -10 : 0);
    }
}
