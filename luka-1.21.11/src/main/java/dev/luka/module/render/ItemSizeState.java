package dev.luka.module.render;

/** Added to ItemEntityRenderState by a mixin: the Dropped Item Tweaks size worked out during extraction (1 = vanilla). */
public interface ItemSizeState {
    float luka$size();

    void luka$setSize(float size);
}
