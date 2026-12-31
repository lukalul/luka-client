package dev.fastpacks.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.fastpacks.LivePacks;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.resources.IReloadableResourceManager;
import dev.fastpacks.FastPacks;
import dev.fastpacks.MixSlot;
import dev.fastpacks.gui.GuiFastResourcePacks;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenResourcePacks;
import net.minecraft.client.resources.IResourcePack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow private GuiScreen currentScreen;

    @ModifyVariable(method = "displayGuiScreen", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private GuiScreen fastpacks$replacePackScreen(GuiScreen screen) {
        if (FastPacks.consumeVanillaFallback()) return screen;
        if (!(screen instanceof GuiScreenResourcePacks) || screen instanceof GuiFastResourcePacks) return screen;
        try { return new GuiFastResourcePacks(currentScreen); }
        catch (Throwable t) { FastPacks.reportOnce("screen hook", t); return screen; }
    }

    /** The mix gets a place of its own among the packs the game reads from. */
    @ModifyArg(method = "refreshResources", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/IReloadableResourceManager;reloadResources(Ljava/util/List;)V"), require = 0)
    private List<IResourcePack> fastpacks$mixSlot(List<IResourcePack> packs) {
        try {
            return MixSlot.into(packs, ((Minecraft) (Object) this).getResourcePackRepository());
        } catch (Throwable t) {
            FastPacks.reportOnce("place of the mix", t);
            return packs;
        }
    }

    /** Other packs that were made ready in the background (see LivePacks). */
    @WrapOperation(method = "refreshResources", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/IReloadableResourceManager;reloadResources(Ljava/util/List;)V"), require = 0)
    private void fastpacks$live(IReloadableResourceManager manager, List<IResourcePack> packs, Operation<Void> reload) {
        MixSlot.reads(packs);
        if (!LivePacks.take(manager, packs)) reload.call(manager, packs);
    }

    @WrapOperation(method = "refreshResources", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderGlobal;loadRenderers()V"), require = 0)
    private void fastpacks$world(RenderGlobal world, Operation<Void> load) {
        if (!LivePacks.keepsWorld()) load.call(world);
    }
}
