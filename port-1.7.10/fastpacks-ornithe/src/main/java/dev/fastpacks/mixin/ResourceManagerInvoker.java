package dev.fastpacks.mixin;

import net.minecraft.client.resources.SimpleReloadableResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(SimpleReloadableResourceManager.class)
public interface ResourceManagerInvoker {
    @Invoker("clearResources")
    void fastpacks$clear();
}
