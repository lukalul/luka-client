package dev.fastpacks.mixin;

import net.minecraft.client.renderer.texture.TextureMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(TextureMap.class)
public interface SheetInvoker {
    @Invoker("initMissingImage")
    void fastpacks$missing();
}
