package dev.fastpacks.gui;

/** Pure GUI-coordinate layout used by the screen and its headless self-check. */
public final class FastPacksLayout {
    public static final int ROW_HEIGHT = 40;
    /** Path row: back arrow, folder path, extra pack folders icon. */
    public final Rect scene, day, night, packLabel;
    public final Rect title, search, back, breadcrumb, folders, availableHeading, selectedHeading;
    /** Bottom row of buttons: Open pack folder, Random pack, Pack Maker, Done. */
    public final Rect availableList, selectedList, openFolder, random, maker, done;

    private FastPacksLayout(int width, int height) {
        int full = width;
        if (width >= 420) width = width * 3 / 5;
        int m = 6, gap = 4, mid = width / 2;
        scene = new Rect(width, 4, Math.max(width,full-m), height-29);
        night = new Rect(scene.right-41, 9, scene.right-5, 25);
        day = new Rect(night.left-31, 9, night.left-1, 25);
        packLabel = new Rect(scene.left+5, 9, day.left-4, 25);
        title = new Rect(m, 3, width - m, 13);
        int searchWidth = Math.min(220, Math.max(80, width - 2 * m));
        search = new Rect((width - searchWidth) / 2, 16, (width + searchWidth) / 2, 32);
        back = new Rect(m, 33, m + 15, 48);
        folders = new Rect(width - m - 17, 33, width - m, 48);
        breadcrumb = new Rect(back.right + 4, 36, folders.left - 4, 46);
        availableHeading = new Rect(m, 49, mid - gap, 59);
        selectedHeading = new Rect(mid + gap, 49, width - m, 59);
        int listBottom = Math.max(61, height - 29);
        availableList = new Rect(m, 61, mid - gap, listBottom);
        selectedList = new Rect(mid + gap, 61, width - m, listBottom);

        width = full;
        int lowerY = height - 24;
        int part = Math.max(1, (width - 2 * m - 3 * gap) / 4);
        openFolder = new Rect(m, lowerY, m + part, lowerY + 20);
        random = new Rect(openFolder.right + gap, lowerY, openFolder.right + gap + part, lowerY + 20);
        maker = new Rect(random.right + gap, lowerY, random.right + gap + part, lowerY + 20);
        done = new Rect(maker.right + gap, lowerY, width - m, lowerY + 20);
    }

    public static FastPacksLayout calculate(int width, int height) { return new FastPacksLayout(width, height); }

    public static final class Rect {
        public final int left, top, right, bottom;
        public Rect(int left, int top, int right, int bottom) { this.left=left; this.top=top; this.right=right; this.bottom=bottom; }
        public int width() { return Math.max(0, right-left); }
        public int height() { return Math.max(0, bottom-top); }
        public boolean contains(int x,int y) { return x>=left&&x<right&&y>=top&&y<bottom; }
        public boolean overlaps(Rect r) { return left<r.right&&right>r.left&&top<r.bottom&&bottom>r.top; }
    }
}
