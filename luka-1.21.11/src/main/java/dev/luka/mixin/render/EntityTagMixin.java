package dev.luka.mixin.render;

import dev.luka.module.render.TagText;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** "Fast name tags": the name tag and score line component an entity showed last frame (NameTagCache.stable). */
@Mixin(Entity.class)
public abstract class EntityTagMixin implements TagText.Holder {
    @Unique private Component luka$tag0, luka$tag1;

    @Override public Component luka$lastTag(int slot) { return slot == 0 ? luka$tag0 : luka$tag1; }

    @Override
    public void luka$setLastTag(int slot, Component tag) {
        if (slot == 0) luka$tag0 = tag; else luka$tag1 = tag;
    }
}
