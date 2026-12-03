package dev.subframe;

import java.io.IOException;

/** Where finished frames go: ffmpeg (a video) or PNG files. */
interface FrameOut {
    void write(byte[] rgb) throws IOException, InterruptedException;

    /** Waits until everything is written; 0 when it all went well. */
    int close();

    void abort();
}
