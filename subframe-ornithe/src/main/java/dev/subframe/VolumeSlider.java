package dev.subframe;

/** The volumes of a replay's sounds (the game's, the desktop's, the microphone's), 0 to 2, in the viewer and in its videos. */
final class VolumeSlider {
    static final int GAME = 0, DESKTOP = 1, MIC = 2;

    private VolumeSlider() {}

    static float get(int which) {
        return which == GAME ? SubFrameMod.volGame : which == DESKTOP ? SubFrameMod.volDesktop : SubFrameMod.volMic;
    }

    static void set(int which, float v) {
        if (which == GAME) SubFrameMod.volGame = v;
        else if (which == DESKTOP) SubFrameMod.volDesktop = v;
        else SubFrameMod.volMic = v;
    }
}
