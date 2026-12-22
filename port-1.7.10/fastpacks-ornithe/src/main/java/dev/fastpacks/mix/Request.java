package dev.fastpacks.mix;

import java.util.concurrent.atomic.AtomicBoolean;

/** A running piece of work; cancel it when its result is no longer wanted. */
public final class Request {
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private volatile boolean finished;

    Request() {}

    /** Stops the work soon; its listener is not called again, except for a call that is already running. */
    public void cancel() {
        cancelled.set(true);
    }

    public boolean cancelled() {
        return cancelled.get();
    }

    public boolean finished() {
        return finished;
    }

    void finish() {
        finished = true;
    }
}
