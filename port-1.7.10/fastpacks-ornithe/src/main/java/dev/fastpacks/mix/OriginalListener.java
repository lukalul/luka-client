package dev.fastpacks.mix;

import java.io.IOException;

/** Gets what {@link PackMaker#open} read. Called on a worker thread. */
public interface OriginalListener {
    void opened(Original original);

    void failed(IOException error);
}
