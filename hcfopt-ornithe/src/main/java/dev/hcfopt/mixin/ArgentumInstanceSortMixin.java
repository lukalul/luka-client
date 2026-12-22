package dev.hcfopt.mixin;

import dev.hcfopt.FarFirst;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Argentum draws see-through body parts far to near and swaps their whole data while sorting: with many players that was 15 % of a frame. */
@Pseudo
@Mixin(targets = "dev.rdh.argentum.api.render.instancing.InstanceDataBuffer", remap = false)
public abstract class ArgentumInstanceSortMixin {
    @Shadow(remap = false) @Final private int stride;
    @Shadow(remap = false) @Final private int positionOffset;
    @Shadow(remap = false) private int[] data;
    @Shadow(remap = false) private int count;
    @Unique private FarFirst hcfopt$order;

    @Inject(method = "sortBackToFront", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void hcfopt$sortKeys(CallbackInfo ci) {
        if (!FarFirst.enabled) return;
        if (hcfopt$order == null) hcfopt$order = new FarFirst();
        data = hcfopt$order.sort(data, count, stride, positionOffset);
        ci.cancel();
    }
}
