package dev.luka.mixin.render;

import dev.luka.module.render.NameTagCache;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** "Fast name tags": an entity shows last frame's name tag component while the new one is equal to it (NameTagCache.stable). */
@Mixin(EntityRenderer.class)
public abstract class NameTagStableMixin<T extends Entity> {
    @Shadow protected abstract Component getNameTag(T entity);

    @Redirect(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;getNameTag(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/network/chat/Component;"),
            require = 0)
    private Component luka$stableTag(EntityRenderer<T, ?> self, T entity) {
        Component fresh = this.getNameTag(entity);
        try {
            return NameTagCache.stable(entity, 0, fresh);
        } catch (Throwable t) {
            dev.luka.Luka.report("name tag cache", t);
            return fresh;
        }
    }
}
