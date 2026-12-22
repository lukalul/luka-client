package dev.fastpacks.mix;

import java.io.File;
import java.util.Collections;
import java.util.List;

/** Where and how a mix is written. */
public final class BuildOptions {
    public final File target;
    /** The text under the pack's name in the game's list. */
    public String description = "Made with the luka Pack Maker";
    /** Whether an existing target may be replaced; otherwise it is an error. */
    public boolean replace;
    /**
     * The packs that will be on below the mix, strongest first. Areas of a shared sheet that were not chosen (the hunger bar
     * when only hearts were) come from the first of them that has the sheet, else from the game's own.
     */
    public List<File> below = Collections.emptyList();

    /** Textures the player drew; they beat every choice. */
    public List<Drawn.Item> drawn = Collections.emptyList();

    public BuildOptions(File target) {
        this.target = target.getAbsoluteFile();
    }
}
