package dev.hcfopt.mixin;

import dev.hcfopt.NoLock;
import java.util.Map;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReadWriteLock;
import net.minecraft.entity.DataWatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The watched values of an entity (sneaking, burning, health, ...) are asked for many times per entity and frame. There
 * are at most 32, so they are read from an array instead of a hash map behind a lock.
 */
@Mixin(DataWatcher.class)
abstract class EntityFlagsMixin {
    @Shadow private ReadWriteLock lock;

    /** What the map holds, filled when first asked; an entry goes when its value is added again. */
    @Unique private final Object[] hcfopt$kept = new Object[32];

    @Redirect(method = "getWatchedObject", require = 0, at = @At(value = "INVOKE",
        target = "Ljava/util/concurrent/locks/ReadWriteLock;readLock()Ljava/util/concurrent/locks/Lock;"))
    private Lock hcfopt$noLock(ReadWriteLock both) {
        return NoLock.INSTANCE;
    }

    @Redirect(method = "getWatchedObject", require = 0,
        at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object hcfopt$fromArray(Map<Object, Object> map, Object key) {
        int id = (Integer) key;
        Object[] kept = this.hcfopt$kept;
        Object value = id >= 0 && id < kept.length ? kept[id] : null;
        if (value != null) return value;
        Lock read = this.lock.readLock();
        read.lock();
        try {
            value = map.get(key);
            if (id >= 0 && id < kept.length) kept[id] = value;
            return value;
        } finally {
            read.unlock();
        }
    }

    @Inject(method = "addObject", at = @At("RETURN"), require = 0)
    private void hcfopt$added(int id, Object value, CallbackInfo ci) {
        if (id >= 0 && id < this.hcfopt$kept.length) this.hcfopt$kept[id] = null;
    }

    @Inject(method = "addObjectByDataType", at = @At("RETURN"), require = 0)
    private void hcfopt$addedByType(int id, int type, CallbackInfo ci) {
        if (id >= 0 && id < this.hcfopt$kept.length) this.hcfopt$kept[id] = null;
    }
}
