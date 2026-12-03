package dev.subframe;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** The list of recordings (luka's title screen REPLAYS, or F8 there): click one to watch it. */
public final class ReplayManagerScreen extends Screen {
    private static final int ROW = 22, PURPLE = 0xFF8942DA;
    private final Screen parent;
    private final List<File> files = new ArrayList<>();
    private int scroll;
    private String message;
    private File confirmDelete;

    public ReplayManagerScreen(Screen parent) {
        super(Component.literal("Replays"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        files.clear();
        File[] list = SubFrameMod.dir().listFiles((d, n) -> n.endsWith(".sfr"));
        if (list != null) {
            files.addAll(Arrays.asList(list));
            files.sort(Comparator.comparingLong(File::lastModified).reversed());
        }
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
    }

    private int listTop() {
        return 40;
    }

    private int listBottom() {
        return height - 40;
    }

    private int maxScroll() {
        return Math.max(0, files.size() * ROW - (listBottom() - listTop()));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xF0101014);
        g.drawCenteredString(font, "REPLAYS", width / 2, 14, 0xFFFFFFFF);
        int x0 = width / 2 - 160, x1 = width / 2 + 160;
        if (files.isEmpty()) {
            g.drawCenteredString(font, "No recordings yet. In a world, F6 starts recording and F7 saves it.", width / 2, height / 2 - 10, 0xFFB0B0B0);
        }
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        g.enableScissor(0, listTop(), width, listBottom());
        for (int i = 0; i < files.size(); i++) {
            int y = listTop() + i * ROW - scroll;
            if (y + ROW < listTop() || y > listBottom()) {
                continue;
            }
            File f = files.get(i);
            boolean over = mx >= x0 && mx < x1 && my >= y && my < y + ROW - 2 && my >= listTop() && my < listBottom();
            g.fill(x0, y, x1, y + ROW - 2, over ? 0x60FFFFFF : 0x30FFFFFF);
            g.drawString(font, f.getName(), x0 + 6, y + 6, 0xFFFFFFFF, true);
            String info = fmt.format(new Date(f.lastModified())) + "  " + String.format("%.1f MB", f.length() / 1048576.0);
            g.drawString(font, info, x1 - 26 - font.width(info), y + 6, 0xFFB0B0B0, true);
            boolean overX = mx >= x1 - 20 && mx < x1 - 4 && my >= y && my < y + ROW - 2;
            g.drawString(font, confirmDelete == f ? "?" : "x", x1 - 14, y + 6, overX ? 0xFFFF5555 : 0xFF909090, true);
        }
        g.disableScissor();
        int by = height - 30;
        button(g, mx, my, width / 2 - 154, by, 100, "BACK");
        button(g, mx, my, width / 2 - 50, by, 100, "OPEN FOLDER");
        button(g, mx, my, width / 2 + 54, by, 100, "REFRESH");
        if (message != null) {
            g.drawCenteredString(font, message, width / 2, height - 44, 0xFFFF6060);
        }
    }

    private void button(GuiGraphics g, int mx, int my, int x, int y, int w, String label) {
        boolean over = mx >= x && mx < x + w && my >= y && my < y + 20;
        g.fill(x, y, x + w, y + 20, over ? 0xC0402060 : 0xA0202020);
        if (over) g.fill(x, y + 19, x + w, y + 20, PURPLE);
        g.drawCenteredString(font, label, x + w / 2, y + 6, 0xFFFFFFFF);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (e.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }
        int mx = (int) e.x(), my = (int) e.y();
        int by = height - 30;
        if (my >= by && my < by + 20) {
            if (mx >= width / 2 - 154 && mx < width / 2 - 54) {
                onClose();
                return true;
            }
            if (mx >= width / 2 - 50 && mx < width / 2 + 50) {
                net.minecraft.util.Util.getPlatform().openFile(SubFrameMod.dir());
                return true;
            }
            if (mx >= width / 2 + 54 && mx < width / 2 + 154) {
                message = null;
                init();
                return true;
            }
        }
        int x0 = width / 2 - 160, x1 = width / 2 + 160;
        if (mx >= x0 && mx < x1 && my >= listTop() && my < listBottom()) {
            int i = (my - listTop() + scroll) / ROW;
            if (i >= 0 && i < files.size()) {
                File f = files.get(i);
                if (mx >= x1 - 20) {
                    if (confirmDelete == f) {
                        f.delete();
                        new File(f.getPath() + ".range").delete();
                        confirmDelete = null;
                        init();
                    } else {
                        confirmDelete = f;
                        message = "Click ? to delete " + f.getName();
                    }
                    return true;
                }
                confirmDelete = null;
                message = "Opening " + f.getName() + "...";
                String err = Replay.start(f, this);
                message = err;
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) (dy * ROW)));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (e.key() == InputConstants.KEY_ESCAPE) {
            onClose();
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    /** For the bot and other mods: how many recordings the list shows. */
    public int count() {
        return files.size();
    }

    /** For the bot: opens the newest recording; null or an error. */
    public String openNewest() {
        init();
        if (files.isEmpty()) {
            return "no recordings";
        }
        return Replay.start(files.get(0), this);
    }
}
