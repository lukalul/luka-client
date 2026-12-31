package dev.schematics.gui;

import dev.cbui.gui.onyx.Onyx;
import dev.schematics.Building;
import dev.schematics.Guide;
import dev.schematics.Needs;
import dev.schematics.Schematics;
import dev.schematics.Settings;
import dev.schematics.Share;
import dev.schematics.States;
import java.awt.Desktop;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** The saved buildings at the left; at the right the one standing in the world: where it stands, how it is shown and what it still needs. */
public final class SchematicsScreen extends GuiScreen {
    private static final float SIDE = 250, ROW = 44, GAP = 10, NEED = 40;
    private static final String[] LAYERS = {"All of it", "Up to a layer", "One layer"};

    private static final class Hit {
        final float x, y, w, h;
        final Runnable action;

        Hit(float x, float y, float w, float h, Runnable action) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.action = action;
        }
    }

    private static final class Icon {
        final ItemStack item;
        final float x, y;

        Icon(ItemStack item, float x, float y) {
            this.item = item;
            this.x = x;
            this.y = y;
        }
    }

    private final GuiScreen parent;
    private List<Hit> hits = new ArrayList<Hit>();
    private final List<Icon> icons = new ArrayList<Icon>();
    private List<Schematics.Entry> files = Collections.emptyList();
    private boolean listed, closed;
    private String search = "", name, status = "";
    private final ScrollGrip listBar = new ScrollGrip(), sideBar = new ScrollGrip();
    private float px, py, scroll, scrollTo, all, room = 1, sideScroll, sideScrollTo, sideAll, sideRoom = 1, sideX, sideY;
    /** The slider while it is dragged. */
    private float dragX = -1, dragW;
    private long last, counted;
    private Needs needs, counting;

    public SchematicsScreen(GuiScreen parent) {
        this.parent = parent;
    }

    @Override public void initGui() {
        Keyboard.enableRepeatEvents(true);
        closed = false;
        if (Schematics.first() != null && Schematics.second() != null && name == null) name = "";
        list();
    }

    @Override public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        closed = true;
        if (dragX >= 0) Schematics.look();
        dragX = -1;
        if (Schematics.picking() == Schematics.NOTHING) Schematics.forgetCorners();
    }

    @Override public boolean doesGuiPauseGame() {
        return false;
    }

    private void list() {
        Schematics.list(new Schematics.Listing() {
            @Override public void files(List<Schematics.Entry> found) {
                files = found;
                listed = true;
            }
        });
    }

    // ---- drawing

    private void hit(float x, float y, float w, float h, float top, float bottom, Runnable action) {
        float y0 = Math.max(y, top), y1 = Math.min(y + h, bottom);
        if (y1 > y0) hits.add(new Hit(x, y0, w, y1 - y0, action));
    }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        try {
            draw(mouseX, mouseY);
        } catch (Throwable error) {
            Onyx.recover();
            Schematics.LOG.error("The Schematics screen failed", error);
            mc.displayGuiScreen(parent);
        }
    }

    private void draw(int mouseX, int mouseY) {
        long now = System.currentTimeMillis();
        float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        px = Onyx.units(mouseX);
        py = Onyx.units(mouseY);
        if (dragX >= 0) drag();
        scrollTo = Math.max(0, Math.min(Math.max(0, all - room), scrollTo));
        sideScrollTo = Math.max(0, Math.min(Math.max(0, sideAll - sideRoom), sideScrollTo));
        scroll += (scrollTo - scroll) * Math.min(1, dt * 16);
        sideScroll += (sideScrollTo - sideScroll) * Math.min(1, dt * 16);
        boolean blink = (now / 500) % 2 == 0;
        icons.clear();

        Onyx.begin();
        Onyx.Theme th = Onyx.theme();
        float sw = Onyx.width(), sh = Onyx.height();
        Onyx.rect(0, 0, sw, sh, th.dim);
        float w = Math.max(560, Math.min(960, sw - 40)), h = Math.max(320, Math.min(620, sh - 40)), x = (sw - w) / 2, y = (sh - h) / 2;
        hits = new ArrayList<Hit>();
        Onyx.panel(th, x, y, w, h, th.r);
        hits.add(new Hit(x, y, w, h, null));
        side(th, x, y, h, blink);
        Onyx.rect(x + SIDE, y + 1, 1, h - 2, th.line);
        Building b = Schematics.building();
        if (b == null) nothing(th, x + SIDE, y, w - SIDE, h);
        else building(th, b, x + SIDE + 22, y + 20, w - SIDE - 50, h - 40);
        if (name != null) nameBox(th, sw, sh, blink);
        Onyx.end();
        if (name == null) items();
    }

    /** The items go on top, in the game's own way of drawing them. */
    private void items() {
        if (icons.isEmpty()) return;
        float per = Onyx.units(1000) / 1000f;
        RenderHelper.enableGUIStandardItemLighting();
        GlStateManager.enableRescaleNormal();
        for (Icon i : icons) {
            GlStateManager.pushMatrix();
            GlStateManager.translate(i.x / per, i.y / per, 0);
            float k = 24 / per / 16;
            GlStateManager.scale(k, k, 1);
            itemRender.renderItemAndEffectIntoGUI(i.item, 0, 0);
            GlStateManager.popMatrix();
        }
        GlStateManager.disableRescaleNormal();
        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableLighting();
        GlStateManager.color(1, 1, 1, 1);
    }

    private boolean over(float x, float y, float w, float h) {
        return name == null && Onyx.inside(px, py, x, y, w, h);
    }

    private void button(Onyx.Theme th, float x, float y, float w, float h, String label, boolean primary, float top, float bottom, Runnable action) {
        Onyx.button(th, x, y, w, h, label, primary, over(x, y, w, h) && py >= top && py < bottom);
        hit(x, y, w, h, top, bottom, action);
    }

    private void side(Onyx.Theme th, float x, float y, float h, boolean blink) {
        float nx = x + 14, w = SIDE - 28;
        Onyx.backArrow(x + 24, y + 30, over(x + 12, y + 14, 200, 30) ? th.text : th.muted);
        Onyx.text("Schematics", x + 38, y + 18, 18, true, th.text);
        hits.add(new Hit(x + 12, y + 14, 200, 30, new Runnable() { @Override public void run() { mc.displayGuiScreen(parent); } }));
        Onyx.field(th, nx, y + 56, w, 34, search, "Search", name == null, blink);
        float top = y + 102, bottom = y + h - 104;
        sideX = x;
        sideY = top;
        sideRoom = bottom - top;
        Onyx.clip(x + 6, top, SIDE - 8, sideRoom);
        String q = search.trim().toLowerCase(Locale.ROOT);
        float ry = top - sideScroll;
        int shown = 0;
        for (final Schematics.Entry f : files) {
            if (!q.isEmpty() && !f.path.toLowerCase(Locale.ROOT).contains(q)) continue;
            shown++;
            if (ry + ROW >= top && ry <= bottom) {
                boolean hover = over(nx, ry, w, ROW) && py >= top && py < bottom;
                if (hover) Onyx.round(nx, ry, w, ROW - 2, th.rs, Onyx.fade(th.selected, 0.7f));
                int cut = f.path.lastIndexOf('/');
                String title = f.path.substring(cut + 1, f.path.length() - ".schematic".length()), sub = (cut < 0 ? "" : f.path.substring(0, cut) + "  ·  ") + size(f.size);
                Onyx.text(Onyx.fit(title, 13.5f, false, w - 20), nx + 10, ry + 5, 13.5f, false, th.text);
                Onyx.text(Onyx.fit(sub, 11.5f, false, w - 20), nx + 10, ry + 23, 11.5f, false, th.muted);
                hit(nx, ry, w, ROW, top, bottom, new Runnable() {
                    @Override public void run() {
                        status = "";
                        scrollTo = 0;
                        Schematics.load(f.path);
                    }
                });
            }
            ry += ROW;
        }
        sideAll = ry + sideScroll - top;
        if (shown == 0 && listed) {
            Onyx.centred(files.isEmpty() ? "No schematics yet" : "Nothing found", x + SIDE / 2, top + 24, 13, false, th.muted);
            if (files.isEmpty()) {
                Onyx.centred("Put .schematic files", x + SIDE / 2, top + 44, 12, false, th.muted);
                Onyx.centred("in the folder", x + SIDE / 2, top + 60, 12, false, th.muted);
            }
        }
        Onyx.unclip();
        float held = bar(th, sideBar, x + SIDE - 12, 12, x + SIDE - 7, top, sideRoom, sideAll, sideScroll);
        if (sideBar.held()) sideScroll = sideScrollTo = held;
        float by = y + h - 92;
        button(th, nx, by, w, 34, "Save from the world", false, by, by + 34, new Runnable() { @Override public void run() { Schematics.pick(Schematics.FIRST); } });
        button(th, nx, by + 42, w, 34, "Open the folder", false, by + 42, by + 76, new Runnable() {
            @Override public void run() {
                Schematics.folder().mkdirs();
                try {
                    Desktop.getDesktop().open(Schematics.folder());
                } catch (IOException | RuntimeException error) {
                    status = "The folder is " + Schematics.folder().getPath();
                }
            }
        });
    }

    private static String size(long bytes) {
        return bytes < 1024 * 1024 ? Math.max(1, bytes / 1024) + " KB" : String.format(Locale.ROOT, "%.1f MB", bytes / 1048576f);
    }

    private String message() {
        return Schematics.busy ? "One moment..." : !Schematics.problem.isEmpty() ? Schematics.problem : status;
    }

    private void nothing(Onyx.Theme th, float x, float y, float w, float h) {
        String say = message();
        float cx = x + w / 2, cy = y + h / 2;
        Onyx.centred(Onyx.fit(say.isEmpty() ? "No building in the world" : say, 16, true, w - 40), cx, cy - 30, 16, true, !Schematics.problem.isEmpty() ? 0xFFFF8A8A : th.text);
        Onyx.centred(Onyx.fit("Pick one at the left. It shows as see-through blocks to build along.", 13, false, w - 40), cx, cy - 2, 13, false, th.muted);
        Onyx.centred(Onyx.fit("Only you see it, and you place every block yourself.", 13, false, w - 40), cx, cy + 18, 13, false, th.muted);
        needs = counting = null;
    }

    private void building(final Onyx.Theme th, final Building b, float x, float y, float w, float h) {
        // the head stays, the rest scrolls
        button(th, x + w - 90, y, 90, 34, "Remove", false, y, y + 34, new Runnable() { @Override public void run() { Schematics.remove(); } });
        float head = 104;
        if (Share.team()) {
            button(th, x + w - 90 - GAP - 80, y, 80, 34, "Team", false, y, y + 34, new Runnable() { @Override public void run() { Share.open(SchematicsScreen.this); } });
            head += 80 + GAP;
        }
        Onyx.text(Onyx.fit(b.shape.name, 22, true, w - head), x, y - 3, 22, true, th.text);
        String say = message();
        if (say.isEmpty()) {
            say = b.shape.width + " × " + b.shape.height + " × " + b.shape.length + "  ·  " + number(b.shape.blocks) + (b.shape.blocks == 1 ? " block" : " blocks");
            if (b.shape.unknown > 0) say += "  ·  " + number(b.shape.unknown) + " unknown ones left out";
        }
        Onyx.text(Onyx.fit(say, 13, false, w - head), x, y + 26, 13, false, !Schematics.problem.isEmpty() ? 0xFFFF8A8A : th.muted);
        float top = y + 54, bottom = y + h;
        room = bottom - top;
        Onyx.clip(x - 4, top, w + 8, room);
        float at = top - scroll, half = (w - GAP) / 2, third = (w - GAP * 2) / 3;

        at = guide(th, x, at, w, top, bottom);

        at = title(th, "Place", x, at);
        String[] moves = {"Left", "Forward", "Up", "Right", "Back", "Down"};
        final int[][] by = {{-1, 0, 0}, {0, 0, 1}, {0, 1, 0}, {1, 0, 0}, {0, 0, -1}, {0, -1, 0}};
        for (int i = 0; i < 6; i++) {
            final int[] m = by[i];
            button(th, x + (i % 3) * (third + GAP), at + (i / 3) * 40, third, 32, moves[i], false, top, bottom, new Runnable() {
                @Override public void run() {
                    int n = isShiftKeyDown() ? 10 : 1;
                    Schematics.move(m[0] * n, m[1] * n, m[2] * n);
                    recount();
                }
            });
        }
        at += 80;
        Onyx.text("Hold Shift to move 10 blocks.", x, at, 12, false, th.muted);
        at += 24;
        button(th, x, at, half, 32, "Bring to me", false, top, bottom, new Runnable() { @Override public void run() { Schematics.toPlayer(); recount(); } });
        button(th, x + half + GAP, at, half, 32, "Click where it goes", false, top, bottom, new Runnable() { @Override public void run() { Schematics.pick(Schematics.PLACE); } });
        at += 40;
        String[] turns = {"Turn right", "Mirror east-west", "Mirror north-south"};
        final int[] how = {States.TURN, States.FLIP_X, States.FLIP_Z};
        for (int i = 0; i < 3; i++) {
            final int one = how[i];
            button(th, x + i * (third + GAP), at, third, 32, turns[i], false, top, bottom, new Runnable() { @Override public void run() { Schematics.change(one); } });
        }
        at += 50;

        at = title(th, "Show", x, at);
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            float bx = x + i * (third + GAP);
            boolean on = b.layerMode == i;
            button(th, bx, at, third, 32, LAYERS[i], on, top, bottom, new Runnable() { @Override public void run() { Schematics.layer(mode, b.layer); } });
        }
        at += 42;
        if (b.layerMode != Building.ALL) {
            Onyx.text("Layer " + (b.layer + 1) + " of " + b.shape.height, x, at + 7, 13.5f, false, th.text);
            for (int i = 0; i < 2; i++) {
                final int d = i == 0 ? -1 : 1;
                button(th, x + w - 80 + i * 42, at, 38, 32, i == 0 ? "-" : "+", false, top, bottom, new Runnable() {
                    @Override public void run() { Schematics.layer(b.layerMode, b.layer + d * (isShiftKeyDown() ? 10 : 1)); }
                });
            }
            at += 42;
        }
        at = toggle(th, "Show the building", Settings.on, x, at, w, top, bottom, new Runnable() { @Override public void run() { Schematics.on(!Settings.on); } });
        at = toggle(th, "Show where the block in your hand goes", Settings.held, x, at, w, top, bottom, new Runnable() {
            @Override public void run() { Settings.held = !Settings.held; Settings.save(); }
        });
        at = toggle(th, "Mark wrong blocks (red), and wrongly turned ones (orange)", Settings.wrong, x, at, w, top, bottom, new Runnable() {
            @Override public void run() { Settings.wrong = !Settings.wrong; Schematics.look(); }
        });
        at = toggle(th, "Mark blocks that are not part of it (pink)", Settings.extra, x, at, w, top, bottom, new Runnable() {
            @Override public void run() { Settings.extra = !Settings.extra; Schematics.look(); }
        });
        Onyx.text("How solid it looks", x, at + 6, 13.5f, false, th.text);
        final float sx = x + w - 230, slider = 180, sy = at + 8;
        Onyx.slider(th, sx, sy, slider, (Settings.solid - 0.2f) / 0.8f, dragX >= 0 || over(sx - 6, at, slider + 12, 30) && py >= top && py < bottom);
        Onyx.right(Math.round(Settings.solid * 100) + "%", x + w, at + 6, 13, false, th.muted);
        hit(sx - 8, at, slider + 16, 30, top, bottom, new Runnable() {
            @Override public void run() {
                dragX = sx;
                dragW = slider;
                drag();
            }
        });
        at += 46;

        at = title(th, "Blocks it still needs", x, at);
        at = needed(th, b, x, at, w, top, bottom);
        all = at + scroll - top;
        Onyx.unclip();
        float held = bar(th, listBar, x + w + 7, 15, x + w + 12, top, room, all, scroll);
        if (listBar.held()) scroll = scrollTo = held;
    }

    /** The way through the building: on or off, how far it is, and the filler block. */
    private float guide(Onyx.Theme th, float x, float y, float w, float top, float bottom) {
        y = title(th, "Build guide", x, y);
        y = toggle(th, "Show me what to place next, and where to stand", Settings.guide, x, y, w, top, bottom, new Runnable() {
            @Override public void run() { Schematics.guide(!Settings.guide); }
        });
        if (Settings.guide) {
            float f = Schematics.thinking();
            Object[] says = Schematics.says();
            String line = !Settings.on ? "Turn on \"Show the building\" to see it." : !Schematics.guideProblem().isEmpty() ? Schematics.guideProblem()
                : f < 1 ? "Working out the best order: " + Math.round(f * 100) + "%" : says == null ? "" : says[1] + "  ·  " + Math.round((Float) says[3] * 100) + "% done";
            Onyx.text(Onyx.fit(line, 12.5f, false, w - 256), x, y + 8, 12.5f, false, Schematics.guideProblem().isEmpty() ? th.muted : 0xFFFF8A8A);
            button(th, x + w - 246, y, 100, 30, "Skip step", false, top, bottom, new Runnable() { @Override public void run() { Schematics.skip(); } });
            button(th, x + w - 140, y, 140, 30, "Start from here", false, top, bottom, new Runnable() { @Override public void run() { Schematics.restart(); } });
            y += 38;
        }
        y = toggle(th, "Use filler blocks to climb and to hold loose parts", Settings.fill, x, y, w, top, bottom, new Runnable() {
            @Override public void run() {
                Settings.fill = !Settings.fill;
                Settings.save();
                Schematics.restart();
            }
        });
        if (Settings.fill) {
            ItemStack now = Guide.filler();
            Onyx.text("Filler block", x, y + 10, 13.5f, false, th.text);
            if (y + 4 >= top && y + 28 <= bottom) icons.add(new Icon(now, x + 96, y + 5));
            Onyx.text(Onyx.fit(now.getDisplayName(), 13.5f, false, 150), x + 128, y + 10, 13.5f, true, th.text);
            // another one: any full block of the hotbar
            float ix = x + w;
            boolean some = false;
            for (int i = 8; i >= 0; i--) {
                final ItemStack s = mc.thePlayer.inventory.mainInventory[i];
                if (!Guide.fits(s) || s.getItem() == now.getItem() && s.getMetadata() == now.getMetadata()) continue;
                ix -= 34;
                if (ix < x + 290) break;
                some = true;
                boolean hover = over(ix, y + 1, 32, 32) && py >= top && py < bottom;
                Onyx.round(ix, y + 1, 32, 32, th.rs, hover ? th.selected : Onyx.fade(th.selected, 0.5f));
                if (y + 4 >= top && y + 30 <= bottom) icons.add(new Icon(s, ix + 4, y + 5));
                hit(ix, y + 1, 32, 32, top, bottom, new Runnable() { @Override public void run() { Guide.filler(s); } });
            }
            y += 38;
            Onyx.text(some ? "Click a block of your hotbar to fill with that one. The guide tells you when to break them again." : "Put another block in your hotbar to pick it here. The guide tells you when to break them again.", x, y, 12, false, th.muted);
            y += 26;
        }
        return y + 14;
    }

    private static float title(Onyx.Theme th, String text, float x, float y) {
        Onyx.text(text, x, y, 15, true, th.text);
        return y + 28;
    }

    private float toggle(Onyx.Theme th, String text, boolean on, float x, float y, float w, float top, float bottom, Runnable action) {
        Onyx.text(Onyx.fit(text, 13.5f, false, w - 60), x, y + 6, 13.5f, false, th.text);
        Onyx.toggle(th, x + w - 38, y + 5, on ? 1 : 0);
        hit(x, y, w, 32, top, bottom, action);
        return y + 34;
    }

    /** Counts again at once, the old list staying until the new one is there. */
    private void recount() {
        counting = null;
        counted = 0;
    }

    private float needed(Onyx.Theme th, Building b, float x, float y, float w, float top, float bottom) {
        if (needs != null && !needs.of(b)) needs = null;
        if (counting != null && !counting.of(b)) counting = null;
        if (counting == null && System.currentTimeMillis() - counted > 1500) counting = new Needs(b);
        if (counting != null) {
            counting.step(3_000_000L);
            if (counting.rows() != null) {
                needs = counting;
                counting = null;
                counted = System.currentTimeMillis();
            }
        }
        if (needs == null) {
            Onyx.text("Counting...", x, y, 13, false, th.muted);
            return y + 30;
        }
        int cols = w > 520 ? 2 : 1, i = 0;
        float cw = (w - GAP * (cols - 1)) / cols;
        int fill = Schematics.fillersLeft();
        if (fill > 0) {
            ItemStack s = Guide.filler();
            if (y + 4 >= top && y + 30 <= bottom) icons.add(new Icon(s, x, y + 5));
            String count = number(fill);
            int have = have(s);
            Onyx.right(count, x + cw - 4, y + 1, 13.5f, true, th.text);
            Onyx.text(Onyx.fit(s.getDisplayName(), 13.5f, false, cw - 46 - Onyx.width(count, 13.5f, true)), x + 34, y + 1, 13.5f, false, th.text);
            Onyx.text("filler, you get it back  ·  you have " + number(have), x + 34, y + 18, 11.5f, false, have >= fill ? th.accent : th.muted);
            i++;
        }
        for (Needs.Row r : needs.rows()) {
            int left = r.all - r.placed;
            if (left <= 0) continue;
            float cx = x + (i % cols) * (cw + GAP), cy = y + (i / cols) * NEED;
            i++;
            if (cy + NEED < top || cy > bottom) continue;
            int have = have(r.item);
            // an item is drawn whole or not at all: nothing cuts it at the edges
            if (cy + 4 >= top && cy + 30 <= bottom) icons.add(new Icon(r.item, cx, cy + 5));
            String count = number(left);
            Onyx.right(count, cx + cw - 4, cy + 1, 13.5f, true, th.text);
            Onyx.text(Onyx.fit(r.name, 13.5f, false, cw - 46 - Onyx.width(count, 13.5f, true)), cx + 34, cy + 1, 13.5f, false, th.text);
            Onyx.text(number(r.placed) + " of " + number(r.all) + " placed  ·  you have " + number(have), cx + 34, cy + 18, 11.5f, false, have >= left ? th.accent : th.muted);
        }
        if (i == 0) {
            Onyx.text("Everything stands.", x, y, 13, false, th.muted);
            return y + 30;
        }
        return y + ((i + cols - 1) / cols) * NEED;
    }

    private int have(ItemStack item) {
        int n = 0;
        for (ItemStack s : mc.thePlayer.inventory.mainInventory)
            if (s != null && s.getItem() == item.getItem() && (!item.getHasSubtypes() || s.getMetadata() == item.getMetadata())) n += s.stackSize;
        return n;
    }

    private static String number(int n) {
        return String.format(Locale.ROOT, "%,d", n);
    }

    private float bar(Onyx.Theme th, ScrollGrip grip, float from, float wide, float x, float y, float room, float all, float at) {
        float h = Math.max(30, room * room / Math.max(1, all));
        at = grip.place(from, y, wide, room, h, at, all <= room + 1 ? 0 : all - room);
        if (all <= room + 1) return at;
        boolean lit = grip.held() || grip.over(px, py);
        Onyx.round(lit ? x - 1 : x, y + (room - h) * at / (all - room), lit ? 6 : 4, h, lit ? 3 : 2, Onyx.fade(th.muted, lit ? 1 : 0.6f));
        return at;
    }

    private void drag() {
        float f = Math.max(0, Math.min(1, (px - dragX) / dragW)), solid = 0.2f + Math.round(f * 16) / 20f;
        if (Math.abs(solid - Settings.solid) > 0.001f) {
            Settings.solid = solid;
            Schematics.look();
        }
        if (!Mouse.isButtonDown(0)) dragX = -1;
    }

    private void nameBox(Onyx.Theme th, float sw, float sh, boolean blink) {
        Onyx.rect(0, 0, sw, sh, 0x80000000);
        hits.add(new Hit(0, 0, sw, sh, null));
        float w = 400, h = 176, x = (sw - w) / 2, y = (sh - h) / 2;
        Onyx.panel(th, x, y, w, h, th.r);
        Onyx.text("Name of the building", x + 20, y + 16, 17, true, th.text);
        BlockPos a = Schematics.first(), b = Schematics.second();
        if (a != null && b != null) Onyx.text((Math.abs(a.getX() - b.getX()) + 1) + " × " + (Math.abs(a.getY() - b.getY()) + 1) + " × " + (Math.abs(a.getZ() - b.getZ()) + 1), x + 20, y + 40, 12.5f, false, th.muted);
        Onyx.field(th, x + 20, y + 66, w - 40, 38, name, "Name", true, blink);
        float by = y + 122;
        Onyx.button(th, x + w - 120, by, 100, 36, "Save", true, Onyx.inside(px, py, x + w - 120, by, 100, 36));
        hits.add(new Hit(x + w - 120, by, 100, 36, new Runnable() { @Override public void run() { save(); } }));
        Onyx.button(th, x + w - 228, by, 100, 36, "Cancel", false, Onyx.inside(px, py, x + w - 228, by, 100, 36));
        hits.add(new Hit(x + w - 228, by, 100, 36, new Runnable() { @Override public void run() { cancel(); } }));
    }

    private void cancel() {
        name = null;
        Schematics.forgetCorners();
    }

    private void save() {
        String as = name.trim();
        if (as.isEmpty() || Schematics.first() == null || Schematics.second() == null) return;
        // a name of its own when there is one already: nothing saved is ever written over
        String free = as;
        for (int i = 2; new java.io.File(Schematics.folder(), free + ".schematic").exists(); i++) free = as + " " + i;
        final String saved = free;
        status = "Saving...";
        Schematics.saveCorners(free, new Schematics.Answer() {
            @Override public void done(String problem) {
                status = problem == null ? "Saved as " + saved + "." : problem;
                if (!closed) list();
            }
        });
        cancel();
    }

    // ---- input

    @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
        if (button != 0) return;
        px = Onyx.units(mouseX);
        py = Onyx.units(mouseY);
        if (name == null && (listBar.press(px, py) || sideBar.press(px, py))) return;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!Onyx.inside(px, py, h.x, h.y, h.w, h.h)) continue;
            if (h.action != null) {
                h.action.run();
                mc.getSoundHandler().playSound(PositionedSoundRecord.create(new ResourceLocation("gui.button.press"), 1));
            }
            return;
        }
        mc.displayGuiScreen(parent); // beside the panel
    }

    @Override protected void mouseClickMove(int mouseX, int mouseY, int button, long since) {
        listBar.drag(Onyx.units(mouseY));
        sideBar.drag(Onyx.units(mouseY));
    }

    @Override protected void mouseReleased(int mouseX, int mouseY, int state) {
        super.mouseReleased(mouseX, mouseY, state);
        if (state >= 0) {
            listBar.release();
            sideBar.release();
        }
    }

    @Override public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0 || name != null) return;
        if (px < sideX + SIDE) sideScrollTo -= Math.signum(wheel) * 66;
        else scrollTo -= Math.signum(wheel) * 80;
    }

    @Override protected void keyTyped(char c, int key) {
        boolean typed = c >= 32 && c != 127;
        if (name != null) {
            if (key == Keyboard.KEY_ESCAPE) cancel();
            else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) save();
            else if (key == Keyboard.KEY_BACK) name = name.isEmpty() ? name : name.substring(0, name.length() - 1);
            else if (typed && name.length() < 60 && "\\/:*?\"<>|".indexOf(c) < 0) name += c;
            return;
        }
        if (key == Keyboard.KEY_ESCAPE) {
            if (search.isEmpty()) mc.displayGuiScreen(parent);
            else search = "";
        } else if (key == Keyboard.KEY_BACK) search = search.isEmpty() ? search : search.substring(0, search.length() - 1);
        else if (typed && search.length() < 60) {
            search += c;
            sideScrollTo = 0;
        }
    }
}
