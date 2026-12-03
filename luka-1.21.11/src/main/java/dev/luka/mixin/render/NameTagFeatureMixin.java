package dev.luka.mixin.render;

import dev.luka.module.render.NameTagCache;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.NameTagFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Comparator;
import java.util.List;

/** "Fast name tags": the see-through pass is sorted far-first without boxing each distance (same order). */
@Mixin(NameTagFeatureRenderer.class)
public abstract class NameTagFeatureMixin {
    @SuppressWarnings({"unchecked", "rawtypes"})
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Ljava/util/List;sort(Ljava/util/Comparator;)V"), require = 0)
    private void luka$sort(List list, Comparator vanilla) {
        list.sort(NameTagCache.on() ? NameTagCache.FAR_FIRST : vanilla);
    }
}
