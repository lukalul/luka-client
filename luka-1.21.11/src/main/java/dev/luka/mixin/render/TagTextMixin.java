package dev.luka.mixin.render;

import dev.luka.module.render.NameTagCache;
import dev.luka.module.render.TagText;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** "Fast name tags": a name tag component carries its kept width and layout (NameTagCache.Entry; null on every other component). */
@Mixin(MutableComponent.class)
public abstract class TagTextMixin implements TagText {
    @Unique private NameTagCache.Entry luka$tag;

    @Override public NameTagCache.Entry luka$tagCache() { return luka$tag; }

    @Override public void luka$setTagCache(NameTagCache.Entry entry) { luka$tag = entry; }
}
