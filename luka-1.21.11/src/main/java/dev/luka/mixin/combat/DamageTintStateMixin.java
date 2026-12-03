package dev.luka.mixin.combat;

import dev.luka.module.combat.TintState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** DamageTint: two extra fields on every living entity's render state. */
@Mixin(LivingEntityRenderState.class)
public abstract class DamageTintStateMixin implements TintState {
    @Unique private int luka$kind;
    @Unique private float luka$strength = 1f;

    @Override
    public int luka$tintKind() {
        return luka$kind;
    }

    @Override
    public float luka$tintStrength() {
        return luka$strength;
    }

    @Override
    public void luka$setTint(int kind, float strength) {
        luka$kind = kind;
        luka$strength = strength;
    }
}
