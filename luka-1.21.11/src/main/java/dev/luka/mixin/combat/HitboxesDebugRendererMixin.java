package dev.luka.mixin.combat;

import dev.luka.module.combat.HitboxesModule;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.debug.DebugRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hitboxes: luka's boxes are emitted as gizmos right after the game's debug renderers (a gizmo collector is active then). */
@Mixin(DebugRenderer.class)
public abstract class HitboxesDebugRendererMixin {
    @Inject(method = "emitGizmos", at = @At("TAIL"), require = 0)
    private void luka$hitboxes(Frustum frustum, double x, double y, double z, float partial, CallbackInfo ci) {
        try {
            HitboxesModule.emit(partial, frustum);
        } catch (Throwable t) {
            dev.luka.Luka.report("hitboxes hook", t);
        }
    }
}
