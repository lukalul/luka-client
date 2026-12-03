package dev.luka.mixin.move;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Skips the Sodium / VulkanMod hooks when that mod is not installed: @Pseudo alone still logs an
 * "Error loading class" warning at every start, which reads like a problem in a player's log.
 */
public final class MovePlugin implements IMixinConfigPlugin {
    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".SodiumBlockRendererMixin")) return FabricLoader.getInstance().isModLoaded("sodium");
        if (mixinClassName.endsWith(".VulkanModBlockRendererMixin")) return FabricLoader.getInstance().isModLoaded("vulkanmod");
        return true;
    }

    @Override public void onLoad(String mixinPackage) { }
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
}
