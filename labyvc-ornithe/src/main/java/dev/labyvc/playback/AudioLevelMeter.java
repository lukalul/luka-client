package dev.labyvc.playback;

import dev.labyvc.util.Timer;

public class AudioLevelMeter {
    public float[] levels = new float[0];
    public Timer timer = new Timer(0L);
    public boolean secondHalf;
}
