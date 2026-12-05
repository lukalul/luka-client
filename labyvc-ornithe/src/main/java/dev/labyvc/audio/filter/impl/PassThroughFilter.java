package dev.labyvc.audio.filter.impl;

import dev.labyvc.audio.filter.AudioFilter;

public final class PassThroughFilter extends AudioFilter {
    public boolean enabled;
    public String name;
    public void process(short[] samples, int offset, int length) {}
    public boolean isFinished() { return true; }
    public boolean isActive() { return false; }
}
