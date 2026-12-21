package dev.subframe;

import java.util.Iterator;
import java.util.List;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;

/**
 * The game compares entities by their id. When a chunk unloads, its entities wait on the world's unloaded list until
 * the next tick takes them out of the world. If within that tick the server removes such an entity and spawns a new
 * one with the same id (a new round, a respawn), the waiting entry stands for the new entity too: the tick took the new
 * one out of the drawn list and out of the client's entity set, and it stayed invisible while still in the world.
 * Entries whose id now belongs to another entity are dropped here, before the tick reads the list; only that stale
 * entity itself leaves the entity list.
 */
public final class StaleUnloads {
    private StaleUnloads() {
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void drop(World world, List unloaded) {
        if (world == null || unloaded == null || unloaded.isEmpty()) {
            return;
        }
        for (Iterator it = unloaded.iterator(); it.hasNext(); ) {
            Entity e = (Entity) it.next();
            Entity now = world.getEntityByID(e.getEntityId());
            if (now != null && now != e) {
                it.remove();
                List loaded = world.loadedEntityList;
                for (int i = loaded.size() - 1; i >= 0; i--) {
                    if (loaded.get(i) == e) {
                        loaded.remove(i);
                    }
                }
            }
        }
    }

    /**
     * The same for removed entities still in the drawn list: the tick would take them out by id as well, and with them
     * the new entity's place in the client's entity set (a player who later walks out of view then never comes back).
     * A stale one leaves the drawn list and its chunk here (it was put in the chunk first, so it is the one removed).
     */
    @SuppressWarnings("rawtypes")
    public static void dropDead(World world) {
        if (world == null) {
            return;
        }
        List loaded = world.loadedEntityList;
        for (int i = loaded.size() - 1; i >= 0; i--) {
            Entity e = (Entity) loaded.get(i);
            if (!e.isDead) {
                continue;
            }
            Entity now = world.getEntityByID(e.getEntityId());
            if (now == null || now == e) {
                continue;
            }
            if (e.addedToChunk && world.getChunkProvider().chunkExists(e.chunkCoordX, e.chunkCoordZ)) {
                world.getChunkFromChunkCoords(e.chunkCoordX, e.chunkCoordZ).removeEntity(e);
            }
            loaded.remove(i);
        }
    }
}
