package dev.luka.mixin.combat;

import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Hitboxes' "Arrows stuck in blocks": whether an arrow has landed (the method is protected). */
@Mixin(AbstractArrow.class)
public interface ArrowGroundAccessor {
    @Invoker("isInGround")
    boolean luka$inGround();
}
