package dev.luka.module.combat;

/** Added to LivingEntityRenderState by a mixin: what DamageTint decided for this entity in this frame. */
public interface TintState {
    int luka$tintKind();

    float luka$tintStrength();

    void luka$setTint(int kind, float strength);
}
