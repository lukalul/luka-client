package dev.cbui.gui;

/** Minecraft-free responsive geometry for the modules panel. */
public final class ModulesLayout {
  public final int panelX, panelY, panelWidth, panelHeight, toolbarY, contentTop;
  public final int columns, gap, inset, cardWidth, cardHeight, cardPitchX, cardPitchY;
  /**
   * Short screens (under 300 GUI units: 720p and 1440p on Auto GUI scale give 240): less room above the toolbar and a
   * smaller chip row, so a card and a half still show. {@link #strip} is the height of the search area and the category
   * chips at the panel top.
   */
  public final boolean compact;
  public final int strip;
  /** The category chip row (always shown; it scrolls sideways when the chips do not fit): top (from panelY) and height. */
  public final int chipY, chipHeight;

  private ModulesLayout(
      int panelX,
      int panelY,
      int panelWidth,
      int panelHeight,
      int toolbarY,
      int contentTop,
      int columns,
      int gap,
      int inset,
      int cardWidth,
      int cardHeight,
      int cardPitchX,
      int cardPitchY,
      boolean compact) {
    this.panelX = panelX;
    this.panelY = panelY;
    this.panelWidth = panelWidth;
    this.panelHeight = panelHeight;
    this.toolbarY = toolbarY;
    this.contentTop = contentTop;
    this.columns = columns;
    this.gap = gap;
    this.inset = inset;
    this.cardWidth = cardWidth;
    this.cardHeight = cardHeight;
    this.cardPitchX = cardPitchX;
    this.cardPitchY = cardPitchY;
    this.compact = compact;
    this.chipY = compact ? 26 : 28;
    this.chipHeight = compact ? 12 : 15;
    this.strip = compact ? 41 : 49;
  }

  /** Card height: preview (28), name, one row of buttons. */
  public static final int CARD_HEIGHT = 70;

  public static ModulesLayout fit(int width, int height) {
    int outside = width < 240 ? 4 : 6;
    // 400 wide holds four card columns (UI review 2026-12-03: only 6 of 63 cards fitted at GUI scale Large)
    int panelWidth = Math.min(400, Math.max(180, width - outside * 2));
    boolean compact = height < 300;
    // The whole block (logo, toolbar, panel) is centred on tall windows; the panel height is capped so it never stretches to the bottom edge.
    // Room above the toolbar for the luka logo (drawn 31 above it): at GUI scale 3 on 1080p the panel used to take it.
    int top = height < 150 ? 5 : compact ? 34 : 42;
    int panelH = Math.max(64, Math.min(400, height - outside - top - 33));
    int toolbar = height < 150 ? 5 : Math.max(top, (height - 33 - panelH) / 2);
    int panelY = height < 150 ? 31 : toolbar + 33;
    int bottom = Math.max(panelY + 70, height < 150 ? height - outside : panelY + panelH);
    if (bottom > height - outside) bottom = height - outside;
    int panelHeight = Math.max(64, bottom - panelY);
    if (panelY + panelHeight > height - outside)
      panelY = Math.max(31, height - outside - panelHeight);
    int inset = 4, gap = 4, columns = panelWidth >= 364 ? 4 : panelWidth >= 276 ? 3 : panelWidth >= 184 ? 2 : 1;
    int cardWidth = (panelWidth - inset * 2 - gap * (columns - 1)) / columns;
    // one button row under the preview and the name (the card itself opens its options): 70 high, so three rows of
    // four cards fit at GUI scale Large on 1080p
    int cardHeight = CARD_HEIGHT;
    return new ModulesLayout(
        (width - panelWidth) / 2,
        panelY,
        panelWidth,
        panelHeight,
        toolbar,
        panelY + 30,
        columns,
        gap,
        inset,
        cardWidth,
        cardHeight,
        cardWidth + gap,
        cardHeight + gap,
        compact);
  }

  public int cardX(int index) {
    return panelX + inset + (index % columns) * cardPitchX;
  }

  public int cardY(int index) {
    return contentTop + inset + (index / columns) * cardPitchY;
  }

  public int rowsFor(int count) {
    return (count + columns - 1) / columns;
  }

  public int contentHeight(int count) {
    return inset + rowsFor(count) * cardPitchY;
  }

  public boolean valid(int screenWidth, int screenHeight) {
    return panelX >= 0
        && panelY >= 0
        && panelX + panelWidth <= screenWidth
        && panelY + panelHeight <= screenHeight
        && columns >= 1
        && cardWidth >= 70
        && cardX(columns - 1) + cardWidth <= panelX + panelWidth;
  }
}
