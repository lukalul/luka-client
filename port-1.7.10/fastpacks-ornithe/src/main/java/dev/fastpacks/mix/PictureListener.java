package dev.fastpacks.mix;

/** Receives the pictures of a look, once, on a worker thread. */
public interface PictureListener {
    /** Empty when the look has nothing to draw. */
    void pictures(Look look, java.util.List<Picture> pictures);
}
