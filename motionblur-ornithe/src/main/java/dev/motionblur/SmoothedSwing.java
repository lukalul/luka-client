package dev.motionblur;

/** What the swing smoothing adds to every living thing (see mixin.SmoothSwingMixin), for the replay viewer. */
public interface SmoothedSwing {
    /** Takes in the swing of the tick that was just set. {@code jumped}: it does not follow on the tick before. */
    void motionblur$swingTick(boolean jumped);
}
