package dev.luka.mixin.render;

import dev.luka.module.render.GuiItemCache;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** "Fast inventory items": a slot's unchanged stack keeps its resolved item render state (GuiItemCache). */
@Mixin(GuiGraphics.class)
public abstract class GuiItemCacheMixin {
    private static final String RENDER = "renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;III)V";

    @Redirect(method = RENDER, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;isEmpty()Z", ordinal = 0), require = 0)
    private boolean luka$begin(ItemStack stack) {
        try {
            GuiItemCache.begin(stack);
        } catch (Throwable t) {
            dev.luka.Luka.report("gui item cache", t);
        }
        return stack.isEmpty();
    }

    @Redirect(method = RENDER, at = @At(value = "INVOKE", target = "Lnet/minecraft/network/chat/Component;toString()Ljava/lang/String;"), require = 0)
    private String luka$name(net.minecraft.network.chat.Component name) {
        return GuiItemCache.name(name);
    }

    @Redirect(method = RENDER, at = @At(value = "NEW", target = "()Lnet/minecraft/client/renderer/item/TrackingItemStackRenderState;"), require = 0)
    private TrackingItemStackRenderState luka$state() {
        return GuiItemCache.newState();
    }

    @Redirect(method = RENDER, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;updateForTopItem(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/ItemOwner;I)V"),
            require = 0)
    private void luka$resolve(ItemModelResolver resolver, ItemStackRenderState state, ItemStack stack, ItemDisplayContext context, Level level,
            ItemOwner owner, int seed) {
        GuiItemCache.resolve(resolver, (TrackingItemStackRenderState) state, stack, context, level, owner, seed);
    }
}
