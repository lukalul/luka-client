package dev.subframe;

/** A small card with a red dot and "REC" in the corner while a take is being recorded. */
final class RecIndicator {
    private static final Ui UI = new Ui();

    static void render() {
        try {
            renderImpl();
        } catch (Throwable t) {
            SubFrameMod.problem("onOverlay", t);
        }
    }

    private static void renderImpl() {
        // not drawn in the pixel-diff test, whose live frames must match the replay exactly
        if (!SubFrameMod.showIndicator || SubFrameMod.captureLive || !Recorder.isCapturing()) {
            return;
        }
        UI.begin(null, 0, 0);
        try {
            float w = 34 + UI.width("REC", 12, true);
            UI.round(8, 8, w, 22, Math.min(7, Ui.rs), Ui.alpha(Ui.panel, 0xD0));
            UI.circle(20, 19, 4, Ui.RED);
            UI.mid("REC", 30, 19, 12, true, Ui.text);
        } finally {
            UI.end();
        }
    }
}
