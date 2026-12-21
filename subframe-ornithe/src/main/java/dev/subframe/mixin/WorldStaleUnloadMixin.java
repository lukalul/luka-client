package dev.subframe.mixin;

import dev.subframe.StaleUnloads;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Before the tick takes unloaded chunks' entities out of the world: entries for an id now used by another entity go (StaleUnloads). */
@Mixin(World.class)
public abstract class WorldStaleUnloadMixin {
    @Inject(method = "updateEntities", at = @At("HEAD"), require = 0)
    private void subframe$dropStaleUnloads(CallbackInfo ci) {
        World self = (World) (Object) this;
        if (self instanceof WorldClient) {
            StaleUnloads.drop(self, ((WorldUnloadAccessor) self).subframe$unloaded());
            StaleUnloads.dropDead(self);
        }
    }
}
