package dev.fastpacks.mix;

/** What the painter starts from. */
public final class Original {
    public final Texture texture;
    /** The picture to draw on: what the player drew before, the look that was asked for, or what is in use. */
    public final Drawing drawing;
    /** The same texture without the player's drawing, as the choices and packs have it. */
    public final Drawing plain;
    /** Where {@link #drawing} comes from: a pack's name, or null for the game's own or an empty picture. */
    public final String from;
    /** Whether it is the player's own drawing. */
    public final boolean own;
    /** The whole sheet around an area, or null. */
    final Png sheet;

    Original(Texture texture, Drawing drawing, Drawing plain, String from, boolean own, Png sheet) {
        this.texture = texture;
        this.drawing = drawing;
        this.plain = plain;
        this.from = from;
        this.own = own;
        this.sheet = sheet;
    }

    /** The drawing put together as the game shows it (hearts on their backgrounds, the hotbar with its frame), or null for a file of its own. */
    public Picture shown(Drawing d) {
        return texture.sheet() ? Previews.board(texture, d, sheet) : null;
    }
}
