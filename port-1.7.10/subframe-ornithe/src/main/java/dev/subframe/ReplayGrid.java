package dev.subframe;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.util.ResourceLocation;

/** The replay list's pictures: each recording with its length, its name, and when and how big it is. */
final class ReplayGrid {
    private static final float GAP = 14, SMALLEST = 158, CAPTION = 42;
    private static final Pattern MADE = Pattern.compile("(rec|clip)-(\\d{8}-\\d{6})(.*)");

    private static final class Tile {
        final File file;
        final String title, line;
        String cover;
        StudioThumbs.Strip strip;
        long looked;
        String length;

        Tile(File file, boolean video) {
            this.file = file;
            String base = file.getName().replaceAll("\\.sfr$", "");
            Matcher m = MADE.matcher(base);
            String size = ReplayManagerScreen.bytes(file.length()), more = video ? size + ", exported" : size;
            Date made = null;
            if (m.matches()) {
                try {
                    made = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).parse(m.group(2));
                } catch (java.text.ParseException named) {
                    // a name like that by chance
                }
            }
            if (made != null) {
                String rest = m.group(3).replaceAll("^[-_ ]+", "");
                title = when(made) + (rest.isEmpty() ? "" : " " + rest);
                line = ("clip".equals(m.group(1)) ? "Clip, " : "") + more;
            } else {
                title = base;
                line = when(new Date(file.lastModified())) + ", " + more;
            }
        }
    }

    interface Pick {
        void run(File f);
    }

    private final Map<File, Tile> tiles = new HashMap<File, Tile>();
    final Ui.Scroll scroll = new Ui.Scroll();
    private int cols = 1;
    private float tileH = 100, view = 100;

    /** "Today 05:59", "Yesterday 23:10", "9 Dec 02:36", "9 Dec 2025". */
    static String when(Date d) {
        Calendar now = Calendar.getInstance(), then = Calendar.getInstance();
        then.setTime(d);
        String time = new SimpleDateFormat("HH:mm", Locale.ROOT).format(d);
        boolean year = now.get(Calendar.YEAR) == then.get(Calendar.YEAR);
        if (year && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)) {
            return "Today " + time;
        }
        now.add(Calendar.DAY_OF_YEAR, -1);
        if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)) {
            return "Yesterday " + time;
        }
        return new SimpleDateFormat(year ? "d MMM HH:mm" : "d MMM yyyy", Locale.ENGLISH).format(d);
    }

    /** What the list calls a recording: its name, or when it was made for one that was never renamed. */
    static String title(File f) {
        return new Tile(f, false).title;
    }

    void files(List<File> files, java.util.Set<String> rendered) {
        tiles.clear();
        for (File f : files) {
            tiles.put(f, new Tile(f, rendered.contains(f.getName())));
        }
    }

    private Tile tile(File f) {
        Tile t = tiles.get(f);
        if (t == null) {
            tiles.put(f, t = new Tile(f, false));
        }
        return t;
    }

    String titleOf(File f) {
        return tile(f).title;
    }

    /** When it was made and how big it is. */
    String lineOf(File f) {
        return tile(f).line;
    }

    int columns() {
        return cols;
    }

    /** Brings a picture into view. */
    void show(int i) {
        float y = i / cols * (tileH + GAP);
        if (y < scroll.to) {
            scroll.by(y - scroll.to);
        } else if (y + tileH > scroll.to + view) {
            scroll.by(y + tileH - view - scroll.to);
        }
    }

    void draw(Ui ui, float x, float y, float w, float h, List<File> files, File selected, final Pick pick) {
        float room = w - 12; // the scroll bar's place
        cols = Math.max(1, (int) ((room + GAP) / (SMALLEST + GAP)));
        float tw = (room - GAP * (cols - 1)) / cols, ph = tw * 9 / 16;
        tileH = ph + CAPTION;
        view = h;
        int rows = (files.size() + cols - 1) / cols;
        ui.scroll(scroll, x, y, w, h, rows * (tileH + GAP) - GAP + 4);
        for (int i = (int) (scroll.at / (tileH + GAP)) * cols; i < files.size(); i++) {
            float tx = x + 2 + i % cols * (tw + GAP), ty = y + 2 + i / cols * (tileH + GAP) - scroll.at;
            if (ty >= y + h) {
                break;
            }
            final File f = files.get(i);
            Tile t = tile(f);
            boolean on = f.equals(selected), over = ui.hover(tx, ty, tw, tileH);
            picture(ui, f, tx, ty, tw - 2, ph);
            if (on || over) {
                ui.outline(tx - 2, ty - 2, tw + 2, ph + 4, Ui.rs + 2, on ? 2 : 1, on ? Ui.accent : Ui.alpha(Ui.text, 0x50));
            }
            String length = length(f);
            if (length != null && !length.isEmpty()) {
                float lw = ui.width(length, 12, false) + 12;
                ui.round(tx + tw - lw - 8, ty + ph - 24, lw, 18, 5, 0xC0000000);
                ui.mid(length, tx + tw - lw - 2, ty + ph - 15, 12, false, 0xFFFFFFFF);
            }
            ui.mid(ui.fit(t.title, 13.5f, false, tw - 4), tx + 1, ty + ph + 14, 13.5f, false, on ? Ui.ink() : Ui.text);
            ui.mid(ui.fit(t.line, 12, false, tw - 4), tx + 1, ty + ph + 31, 12, false, Ui.faint);
            ui.hit(tx, ty, tw, tileH, () -> pick.run(f));
        }
        ui.scrollEnd(scroll);
    }

    /** "1:05", "" when the file cannot be read, null while it is being read. */
    String length(File f) {
        Tile t = tile(f);
        if (t.length == null) {
            Double s = RecordingLength.of(f);
            t.length = s == null ? null : s < 0 ? "" : ReplayControls.clock((long) (Math.round(s) * 1e9));
        }
        return t.length;
    }

    /** The recording's picture in a box, or an empty box while it has none. */
    void picture(Ui ui, File f, float x, float y, float w, float h) {
        ResourceLocation picture = picture(tile(f));
        if (picture == null) {
            ui.round(x, y, w, h, Ui.rs, Ui.card);
            ui.icon("film", x + w / 2 - 11, y + h / 2 - 11, 22, Ui.fade(Ui.faint, 0.6f));
            return;
        }
        // the pictures are 16:9: a lower box shows their middle
        float cut = Math.max(0, (1 - h / w * 16 / 9) / 2);
        ui.image(picture, x, y, w, h, 0, cut, 1, 1 - cut, Ui.rs);
    }

    private static ResourceLocation picture(Tile t) {
        long now = System.currentTimeMillis();
        if (t.cover == null && t.strip == null && now - t.looked > 1000) {
            t.looked = now;
            File own = ReplayCovers.file(t.file);
            if (own.isFile()) {
                t.cover = own.getPath();
            } else {
                t.strip = StudioThumbs.finished(t.file);
            }
        }
        return t.cover != null ? StudioThumbs.picture(t.cover) : t.strip != null ? StudioThumbs.at(t.strip, Math.min(3, t.strip.count - 1)) : null;
    }
}
