package dev.fastpacks.scene;

import java.io.File;
import java.util.List;

/** Where the scene gets its pictures from. Every call returns at once: reading goes on elsewhere. Client thread only. */
public interface SceneSource {
    /** What is known so far of a pile of packs. */
    final class Scene {
        /** Null while it is being read: the one shown before stays until then. */
        public final SceneArt art;
        public final SkyArt sky;

        public Scene(SceneArt art, SkyArt sky) {
            this.art = art;
            this.sky = sky;
        }
    }

    /**
     * The same objects again for as long as nothing new is known, so the caller sees by {@code ==} whether it has to upload.
     *
     * @param packs the strongest first; what none of them has comes from the game itself; may be empty
     */
    Scene scene(List<File> packs);

    /** Packs that are likely to be asked for next (the rows around the mouse), the likeliest first. */
    void soon(List<File> packs);

    void close();
}
