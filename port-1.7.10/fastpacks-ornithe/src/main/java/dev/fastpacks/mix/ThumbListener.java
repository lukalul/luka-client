package dev.fastpacks.mix;

/** Gets the small pictures of textures one by one. Called on a worker thread. */
public interface ThumbListener {
    void thumb(Texture texture, Picture picture);
}
