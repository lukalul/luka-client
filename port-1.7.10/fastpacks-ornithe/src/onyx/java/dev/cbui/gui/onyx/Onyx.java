package dev.cbui.gui.onyx;

import net.minecraft.util.ResourceLocation;

/**
 * The outline of luka's shared menu drawing (the cbui mod), only so the Pack Maker screen compiles without building cbui first.
 * It is not part of this mod's jar: in the game the real class is used, and without cbui the screen is not offered.
 */
public final class Onyx {
  public static final class Theme {
    public boolean glass, light;
    public int dim, panel, line, text, muted, accent, button, primary, primaryText, selected, off, field, card, cardOn;
    public float r, rs;
  }

  public static native Theme theme();
  public static native void recover();
  public static native void begin();
  public static native void end();
  public static native float k();
  public static native float unitsPerGui();
  public static native float width();
  public static native float height();
  public static native float units(int gui);
  public static native boolean inside(float px, float py, float x, float y, float w, float h);
  public static native void rect(float x, float y, float w, float h, int argb);
  public static native void round(float x, float y, float w, float h, float r, int argb);
  public static native void outline(float x, float y, float w, float h, float r, float t, int argb);
  public static native void image(ResourceLocation texture, float x, float y, float w, float h, float u0, float v0, float u1, float v1);
  public static native void image(ResourceLocation texture, float x, float y, float w, float h, float u0, float v0, float u1, float v1, int argb);
  public static native void clip(float x, float y, float w, float h);
  public static native void unclip();
  public static native void circle(float cx, float cy, float r, int argb);
  public static native void chevron(float cx, float cy, float open, int argb);
  public static native void backArrow(float cx, float cy, int argb);
  public static native void imageRound(ResourceLocation texture, float x, float y, float w, float h, float u0, float v0, float u1, float v1, float r);
  public static native int fade(int argb, float f);
  public static native void slider(Theme th, float x, float y, float w, float f, boolean hover);
  public static native void gradientAcross(float x, float y, float w, float h, int left, int right);
  public static native float scaleFor(int w, int h);
  public static native void toggle(Theme th, float x, float y, float t);
  public static native void button(Theme th, float x, float y, float w, float h, String label, boolean primary, boolean hover);
  public static native void label(String str, float x, float y, float w, float h, float size, boolean bold, int argb);
  public static native void field(Theme th, float x, float y, float w, float h, String text, String hint, boolean focused, boolean blink);
  public static native void field(Theme th, float x, float y, float w, float h, String text, String hint, boolean focused, boolean blink, boolean all);
  public static native void panel(Theme th, float x, float y, float w, float h, float r);
  public static native int mix(int a, int b, float t);
  public static native int alpha(int argb, int a);
  public static native float text(String str, float x, float y, float size, boolean bold, int argb);
  public static native float width(String str, float size, boolean bold);
  public static native void centred(String str, float cx, float y, float size, boolean bold, int argb);
  public static native void right(String str, float rx, float y, float size, boolean bold, int argb);
  public static native String fit(String str, float size, boolean bold, float max);
}
