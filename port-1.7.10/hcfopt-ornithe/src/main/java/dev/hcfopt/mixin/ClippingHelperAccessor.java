package dev.hcfopt.mixin;

import net.minecraft.client.renderer.culling.ClippingHelperImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The view planes the game computed for this frame (ClippingHelperImpl.getInstance() would compute them again). */
@Mixin(ClippingHelperImpl.class)
public interface ClippingHelperAccessor {
    @Accessor("instance")
    static ClippingHelperImpl hcfopt$current() {
        throw new AssertionError();
    }
}
