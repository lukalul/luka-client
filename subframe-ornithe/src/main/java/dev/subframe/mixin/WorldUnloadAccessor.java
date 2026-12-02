package dev.subframe.mixin;

import java.util.List;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The world's queue of entities from unloaded chunks, emptied at the start of every tick (Replay.flushUnloads). */
@Mixin(World.class)
public interface WorldUnloadAccessor {
    @Accessor("unloadedEntityList") List<Entity> subframe$unloaded();

    @Invoker("onEntityRemoved") void subframe$onEntityRemoved(Entity entity);
}
