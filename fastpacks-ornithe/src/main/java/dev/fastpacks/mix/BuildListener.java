package dev.fastpacks.mix;

/** Follows a build. Called on a worker thread. */
public interface BuildListener {
    void progress(int done, int total);

    /** The finished pack is in place. */
    void built(BuildResult result);

    /** Nothing was written. */
    void failed(java.io.IOException error);
}
