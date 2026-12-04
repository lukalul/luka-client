package dev.labyvc.audio.filter.impl;

final class FilterParameters {
    private final int frequency;
    private final int duration;

    FilterParameters(int frequency, int duration) {
        this.frequency = frequency;
        this.duration = duration;
    }

    public int frequency() { return frequency; }
    public int duration() { return duration; }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof FilterParameters)) return false;
        FilterParameters p = (FilterParameters) other;
        return frequency == p.frequency && duration == p.duration;
    }

    @Override
    public int hashCode() { return duration + 31 * frequency; }

    @Override
    public String toString() {
        return "FilterParameters[frequency=" + frequency + ", duration=" + duration + "]";
    }
}
