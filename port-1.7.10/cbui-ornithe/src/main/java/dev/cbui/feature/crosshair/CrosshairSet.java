package dev.cbui.feature.crosshair;

import dev.cbui.hud.Setting;

/** The settings of one crosshair profile (Default, Ally or Foe). The module creates the rows in menu order. */
final class CrosshairSet {
  static final String IMPORTED = "Imported art";
  static final String CUSTOM = "Custom (canvas)";
  /**
   * "Imported art" was removed 2026-12-09. It stays last in the list only so an old saved value still loads; the
   * module turns it into a drawing (or Cross) on the next tick (CrosshairModule.sync).
   */
  static final String[] SHAPES = {"Cross", "Diagonal cross", "Dot", "Circle", "Box", CUSTOM, IMPORTED};
  /** Index of "Custom (canvas)" in SHAPES. */
  static final int CUSTOM_INDEX = 5;
  static final String[] CANVASES = {"Small", "Medium", "Large", "Huge"};

  /** 0 = Default, 1 = Ally, 2 = Foe; also the index of the imported art file. */
  final int slot;
  final String title;

  Setting.Toggle on;
  Setting.Choice shape;
  Setting.Color colour;
  Setting.Toggle chroma;
  Setting.Slider reach;
  Setting.Slider lineWidth;
  Setting.Slider gap;
  Setting.Toggle keepMiddle;
  Setting.Choice canvas;
  Setting.Slider turn;
  Setting.Toggle border;
  Setting.Slider borderWidth;
  Setting.Color borderColour;
  Setting.Toggle invert;
  Setting.Color invertTint;
  Setting.Toggle lowHealth;
  Setting.Slider lowHealthAt;
  Setting.Color lowHealthColour;
  Setting.Toggle bowSpread;
  Setting.Slider spread;
  Setting.Toggle ownSize;
  Setting.Slider size;
  Setting.Toggle exact;
  Setting.Toggle thirdPerson;
  /** Null on versions without spectator mode. */
  Setting.Toggle spectator;
  /** The hand-painted canvas as text (see CrosshairCanvas); a hidden row so it saves with the config. */
  Setting.Text drawing;
  /** Works as a button: switching it on opens the canvas editor and it turns itself back off. */
  Setting.Toggle editDrawing;

  private String drawnText;
  private int drawnColour;
  private CrosshairArt.Picture drawnPicture;

  CrosshairSet(int slot, String title) {
    this.slot = slot;
    this.title = title;
  }

  /** Number of cells along one side of the drawing area of a built-in shape. */
  int canvasCells() {
    String c = canvas.get();
    if ("Small".equals(c)) return 7;
    if ("Large".equals(c)) return 31;
    if ("Huge".equals(c)) return 63;
    return 15;
  }

  /** The painted canvas as a picture in the profile colour; rebuilt only when the text or colour changes. */
  CrosshairArt.Picture drawn() {
    String text = drawing.get();
    int colour = base();
    if (drawnPicture == null || !text.equals(drawnText) || colour != drawnColour) {
      CrosshairCanvas canvas = CrosshairCanvas.decode(text);
      drawnPicture = new CrosshairArt.Picture(canvas.size, canvas.argb(colour));
      drawnText = text;
      drawnColour = colour;
    }
    return drawnPicture;
  }

  /** The colour its picture is made with: white in chroma, which colours it while drawing. */
  int base() {
    return chroma.get() ? 0xFFFFFFFF : colour.get();
  }

  private String shapeKey, shapeText;

  /**
   * What the canvas shows, as canvas text: the player's drawing, or the built-in shape the profile uses with its reach,
   * width and gap. The first change made to it becomes the drawing.
   */
  String shown() {
    int shape = shapeIndex();
    if (shape >= CUSTOM_INDEX) return drawing.get();
    int cells = canvasCells();
    String key = shape + "/" + cells + "/" + reach.get() + "/" + lineWidth.get() + "/" + gap.get() + "/" + keepMiddle.get();
    if (!key.equals(shapeKey)) {
      CrosshairCanvas c = new CrosshairCanvas(cells);
      int[] grid = CrosshairShapes.grid(shape, cells, Math.round(reach.get()), Math.round(lineWidth.get()),
          Math.round(gap.get()), keepMiddle.get(), 0xFFFFFFFF);
      for (int i = 0; i < grid.length; i++) c.cells[i] = grid[i] != 0;
      shapeText = c.encode();
      shapeKey = key;
    }
    return shapeText;
  }

  int shapeIndex() {
    String s = shape.get();
    for (int i = 0; i < SHAPES.length; i++) if (SHAPES[i].equals(s)) return i;
    return 0;
  }
}
