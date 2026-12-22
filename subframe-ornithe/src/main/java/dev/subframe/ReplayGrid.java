package dev.subframe;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/** The replay list's tiles: a picture of each recording with its length, its name, and when and how big it is. */
final class ReplayGrid {
    private static final int GAP = 6, SMALLEST = 116, CAPTION = 25;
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
            String size = ReplayManagerScreen.bytes(file.length()), more = video ? size + ", rendered" : size;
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

    private final List<Tile> tiles = new ArrayList<Tile>();
    private int x, top, bottom, cols, tileW, tileH, width;
    private float scroll, target;
    private long last;
    /** The mouse holds the scroll bar: where on its handle, else -1. */
    private int held = -1;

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
            tiles.add(new Tile(f, rendered.contains(f.getName())));
        }
    }

    void layout(int width, int top, int bottom) {
        this.width = width;
        this.top = top;
        this.bottom = bottom;
        int room = Math.min(width - 32, 900);
        cols = Math.max(1, (room + GAP) / (SMALLEST + GAP));
        tileW = (room - GAP * (cols - 1)) / cols;
        tileH = tileW * 9 / 16 + CAPTION;
        x = (width - (tileW * cols + GAP * (cols - 1))) / 2;
        clamp();
        scroll = target;
    }

    private int content() {
        int rows = (tiles.size() + cols - 1) / cols;
        return rows * (tileH + GAP) - GAP;
    }

    private void clamp() {
        target = Math.max(0, Math.min(target, content() - (bottom - top)));
    }

    int columns() {
        return cols;
    }

    int scrolled() {
        return Math.round(target);
    }

    void scrollBy(int px) {
        target += px;
        clamp();
    }

    void scrollTo(int px) {
        target = px;
        clamp();
        scroll = target;
    }

    /** Brings a tile into view. */
    void show(int i) {
        if (i < 0) {
            return;
        }
        int y = i / cols * (tileH + GAP);
        if (y < target) {
            target = y;
        } else if (y + tileH > target + bottom - top) {
            target = y + tileH - (bottom - top);
        }
        clamp();
    }

    /** The tile under the mouse, or -1. */
    int at(int mx, int my) {
        if (my < top || my >= bottom || mx < x) {
            return -1;
        }
        int c = (mx - x) / (tileW + GAP), y = my - top + Math.round(scroll), r = y / (tileH + GAP);
        if (c >= cols || (mx - x) % (tileW + GAP) >= tileW || y % (tileH + GAP) >= tileH) {
            return -1;
        }
        int i = r * cols + c;
        return i < tiles.size() ? i : -1;
    }

    private int barX() {
        return x + tileW * cols + GAP * (cols - 1) + 5;
    }

    private int barH() {
        return Math.max(16, (bottom - top) * (bottom - top) / Math.max(1, content()));
    }

    private int barY() {
        int free = content() - (bottom - top);
        return top + (free <= 0 ? 0 : Math.round(scroll * (bottom - top - barH()) / free));
    }

    /** A press on the scroll bar; true when it was one. */
    boolean press(int mx, int my) {
        if (content() <= bottom - top || mx < barX() - 3 || mx > barX() + 6 || my < top || my >= bottom) {
            return false;
        }
        held = my >= barY() && my < barY() + barH() ? my - barY() : barH() / 2;
        return true;
    }

    void draw(FontRenderer font, int mx, int my, int selected) {
        long now = System.nanoTime();
        float passed = Math.min(0.1f, (now - last) / 1e9f);
        last = now;
        if (held >= 0) {
            if (Mouse.isButtonDown(0)) {
                int free = content() - (bottom - top), way = bottom - top - barH();
                target = way <= 0 ? 0 : (float) (my - held - top) * free / way;
                clamp();
                scroll = target;
            } else {
                held = -1;
            }
        }
        scroll += (target - scroll) * (1 - (float) Math.exp(-passed * 22));
        if (Math.abs(target - scroll) < 0.4f) {
            scroll = target;
        }
        int over = held >= 0 ? -1 : at(mx, my), from = Math.round(scroll);
        Minecraft mc = Minecraft.getMinecraft();
        double k = mc.displayWidth / (double) Math.max(1, width);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(0, mc.displayHeight - (int) Math.round(bottom * k), mc.displayWidth, (int) Math.round((bottom - top) * k));
        for (int i = from / (tileH + GAP) * cols; i < tiles.size(); i++) {
            int tx = x + i % cols * (tileW + GAP), ty = top + i / cols * (tileH + GAP) - from;
            if (ty >= bottom) {
                break;
            }
            tile(font, tiles.get(i), tx, ty, i == over, i == selected);
        }
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        if (content() > bottom - top) {
            int bx = barX(), by = barY();
            Gui.drawRect(bx, top, bx + 3, bottom, 0x50000000);
            Gui.drawRect(bx, by, bx + 3, by + barH(), held >= 0 ? 0xFFFFFFFF : 0xA0FFFFFF);
        }
    }

    private void tile(FontRenderer font, Tile t, int tx, int ty, boolean over, boolean picked) {
        int ph = tileH - CAPTION;
        Gui.drawRect(tx, ty, tx + tileW, ty + tileH, picked ? 0xF0F4F5F8 : over ? 0xF02B2D35 : 0xC80E0F14);
        ResourceLocation picture = picture(t);
        if (picture != null) {
            StudioThumbs.blit(picture, tx, ty, tx + tileW, ty + ph, 0, 1, 255);
        } else {
            Gui.drawRect(tx, ty, tx + tileW, ty + ph, 0xFF17181D);
            String none = "No picture yet";
            font.drawString(none, tx + (tileW - font.getStringWidth(none)) / 2, ty + ph / 2 - 4, 0xFF5E626C);
        }
        if (t.length == null) {
            Double s = RecordingLength.of(t.file);
            t.length = s == null ? null : s < 0 ? "" : String.format(Locale.ROOT, "%d:%02d", Math.round(s) / 60, Math.round(s) % 60);
        }
        if (t.length != null && !t.length.isEmpty()) {
            int w = font.getStringWidth(t.length);
            Gui.drawRect(tx + tileW - w - 7, ty + ph - 13, tx + tileW - 2, ty + ph - 2, 0xC8000000);
            font.drawString(t.length, tx + tileW - w - 4, ty + ph - 11, 0xFFFFFFFF);
        }
        font.drawString(fit(font, t.title), tx + 5, ty + ph + 4, picked ? 0xFF111216 : 0xFFF0F1F4);
        font.drawString(fit(font, t.line), tx + 5, ty + ph + 14, picked ? 0xFF565A64 : 0xFF9498A3);
        GL11.glColor4f(1, 1, 1, 1);
    }

    private String fit(FontRenderer font, String s) {
        int room = tileW - 10;
        return font.getStringWidth(s) <= room ? s : font.trimStringToWidth(s, room - font.getStringWidth("...")) + "...";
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
