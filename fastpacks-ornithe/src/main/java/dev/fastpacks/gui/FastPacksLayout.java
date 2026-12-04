package dev.fastpacks.gui;

/** Pure GUI-coordinate layout used by the screen and its headless self-check. */
public final class FastPacksLayout {
    public static final int ROW_HEIGHT = 40;
    public final Rect title, search, breadcrumb, availableHeading, selectedHeading;
    /** One row of buttons (2026-12-04, owner: "remove a lot of the buttons"): Open pack folder, Done, Folders... */
    public final Rect availableList, selectedList, openFolder, done, folders;

    private FastPacksLayout(int width, int height) {
        int m = 6, gap = 4, mid = width / 2;
        title = new Rect(m, 3, width - m, 13);
        int searchWidth = Math.min(220, Math.max(80, width - 2 * m));
        search = new Rect((width - searchWidth) / 2, 16, (width + searchWidth) / 2, 32);
        breadcrumb = new Rect(m, 36, width - m, 46);
        availableHeading = new Rect(m, 49, mid - gap, 59);
        selectedHeading = new Rect(mid + gap, 49, width - m, 59);
        int listBottom = Math.max(61, height - 29);
        availableList = new Rect(m, 61, mid - gap, listBottom);
        selectedList = new Rect(mid + gap, 61, width - m, listBottom);

        int lowerY = height - 24;
        int third = Math.max(1, (width - 2 * m - 2 * gap) / 3);
        openFolder = new Rect(m, lowerY, m + third, lowerY + 20);
        done = new Rect(m + third + gap, lowerY, m + 2 * third + gap, lowerY + 20);
        folders = new Rect(m + 2 * third + 2 * gap, lowerY, width - m, lowerY + 20);
    }

    public static FastPacksLayout calculate(int width, int height) { return new FastPacksLayout(width, height); }

    public static final class Rect {
        public final int left, top, right, bottom;
        Rect(int left, int top, int right, int bottom) { this.left=left; this.top=top; this.right=right; this.bottom=bottom; }
        public int width() { return Math.max(0, right-left); }
        public int height() { return Math.max(0, bottom-top); }
        public boolean contains(int x,int y) { return x>=left&&x<right&&y>=top&&y<bottom; }
        public boolean overlaps(Rect r) { return left<r.right&&right>r.left&&top<r.bottom&&bottom>r.top; }
    }
}
