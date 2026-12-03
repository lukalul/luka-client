package dev.luka.module.render;

/**
 * Added to MutableComponent by TagTextMixin and to Entity by EntityTagMixin (2026-12-03, "Fast name tags"): a name tag's
 * component carries its measured width and laid-out text; an entity keeps the component it showed last frame.
 */
public interface TagText {
    NameTagCache.Entry luka$tagCache();

    void luka$setTagCache(NameTagCache.Entry entry);

    /** Entity side: the name tag (slot 0) or score line (slot 1) shown last frame. */
    interface Holder {
        net.minecraft.network.chat.Component luka$lastTag(int slot);

        void luka$setLastTag(int slot, net.minecraft.network.chat.Component tag);
    }
}
