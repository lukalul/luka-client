package dev.fastpacks.mix;

/** A small picture to show for a look, ready to be uploaded as a texture. */
public final class Picture {
    /** What it shows, e.g. "Diamond sword". */
    public final String label;
    /** 1 to 128. */
    public final int width, height;
    /** Row by row from the top left, 0xAARRGGBB, not premultiplied. Do not change it. */
    public final int[] argb;

    Picture(String label, int width, int height, int[] argb) {
        this.label = label;
        this.width = width;
        this.height = height;
        this.argb = argb;
    }
}
