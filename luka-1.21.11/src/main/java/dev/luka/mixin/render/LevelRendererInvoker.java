package dev.luka.mixin.render;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** One section meshed again at once ("important"; Sodium and VulkanMod take this call over): a baked chest that opens or shuts. */
@Mixin(LevelRenderer.class)
public interface LevelRendererInvoker {
    @Invoker("setSectionDirty") void luka$setSectionDirty(int x, int y, int z, boolean important);
}
