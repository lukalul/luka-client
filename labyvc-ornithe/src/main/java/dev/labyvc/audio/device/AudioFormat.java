package dev.labyvc.audio.device;

import java.util.Objects;

public final class AudioFormat {
    public ChannelMode channels;
    public int sampleRate;
    public String field12;

    public AudioFormat(ChannelMode channels, int sampleRate) {
        this.channels = channels;
        this.sampleRate = sampleRate;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (other == null || getClass() != other.getClass()) return false;
        AudioFormat f = (AudioFormat) other;
        return channels == f.channels && sampleRate == f.sampleRate;
    }

    @Override
    public int hashCode() { return Objects.hash(sampleRate, channels); }
}
