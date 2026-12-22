package dev.hcfopt;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;

/** A lock that never holds anyone, for places that no longer need one (EntityFlagsMixin). */
public final class NoLock implements Lock {
    public static final NoLock INSTANCE = new NoLock();

    private NoLock() { }

    @Override public void lock() { }

    @Override public void lockInterruptibly() { }

    @Override public boolean tryLock() {
        return true;
    }

    @Override public boolean tryLock(long time, TimeUnit unit) {
        return true;
    }

    @Override public void unlock() { }

    @Override public Condition newCondition() {
        throw new UnsupportedOperationException();
    }
}
