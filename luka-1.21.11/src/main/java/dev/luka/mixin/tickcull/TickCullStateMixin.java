package dev.luka.mixin.tickcull;

import dev.luka.perf.TickCull;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** A living entity's render state remembers, for its one frame, which entity it was made from (TickCull's "drawn" mark). */
@Mixin(LivingEntityRenderState.class)
public abstract class TickCullStateMixin implements TickCull.StateLink {
    @Unique private LivingEntity luka$source;

    @Override
    public LivingEntity luka$source() {
        return luka$source;
    }

    @Override
    public void luka$setSource(LivingEntity entity) {
        luka$source = entity;
    }
}
