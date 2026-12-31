package dev.schematics.gui;

/** Holds a scroll bar with the mouse: a press on the handle takes it, a press above or below brings the handle to the pointer. */
public final class ScrollGrip {
  private float x, y, w, room, handle, most, at, grip, to;
  private boolean held, let, drawn, there;

  /**
   * Where the bar is this frame: the area that takes the pointer, the handle's height and how far the list can scroll.
   * Answers how far it is scrolled: {@code at}, or what the pointer asks for while it holds the bar.
   */
  public float place(float x, float y, float w, float room, float handle, float at, float most) {
    if (let && drawn) held = let = false;
    there = most > 0 && room > handle;
    if (!there) {
      held = let = false;
      return at;
    }
    this.x = x;
    this.y = y;
    this.w = w;
    this.room = room;
    this.handle = handle;
    this.most = most;
    if (held) at = Math.max(0, Math.min(most, (to - grip - y) * most / (room - handle)));
    drawn = true;
    return this.at = at;
  }

  /** True when the press was on the bar: nothing else takes it then. */
  public boolean press(float mx, float my) {
    held = over(mx, my);
    if (!held) return false;
    float top = y + (room - handle) * at / most;
    let = drawn = false;
    grip = my >= top && my < top + handle ? my - top : handle / 2;
    to = my;
    return true;
  }

  public void drag(float my) {
    if (!held || let) return;
    to = my;
    drawn = false;
  }

  /** Lets go once the last place asked for was drawn: a click shorter than a frame counts too. */
  public void release() { let = held; }

  /** The bar is not on this page until it is placed again. */
  public void gone() { there = false; }

  public boolean held() { return held; }

  public boolean over(float mx, float my) { return there && mx >= x && mx < x + w && my >= y && my < y + room; }
}
