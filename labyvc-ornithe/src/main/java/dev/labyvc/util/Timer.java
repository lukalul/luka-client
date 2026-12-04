package dev.labyvc.util;

public class Timer {
    public long lastMs = System.currentTimeMillis();

    public Timer() {}
    public Timer(long lastMs) { this.lastMs = lastMs; }

    public void reset() { lastMs = System.currentTimeMillis(); }

    public boolean hasElapsed(long millis) { return lastMs + millis <= System.currentTimeMillis(); }
}
