package dev.fastpacks.mix;

/** Receives the looks of a part while the packs are read. Called on a worker thread, one call at a time. */
public interface LookListener {
    /** The whole list so far, in the order of the packs; {@code finished} is true in the last call. */
    void looks(Part part, java.util.List<Look> looks, int packsDone, int packsTotal, boolean finished);
}
