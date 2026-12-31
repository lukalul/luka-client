package dev.fastpacks.gui;

import dev.fastpacks.FastPacks;
import dev.fastpacks.index.PackIndex;
import dev.fastpacks.pack.ExtraPacks;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;

/**
 * Extra pack folders: paste a folder's path to add it, remove one
 * with its button. Their packs show in the pack list under "@<folder name>", read only.
 */
final class GuiPackFolders extends GuiScreen {
    private static final int ADD = 0, DONE = 1, REMOVE = 100;
    private final GuiScreen parent;
    private final PackIndex index;
    private GuiTextField path;
    private FastPacksLayout.Rect box;
    private List<String> folders = new ArrayList<String>();
    private String error = "";

    GuiPackFolders(GuiScreen parent, PackIndex index) {
        this.parent = parent;
        this.index = index;
    }

    private File root() {
        return mc.getResourcePackRepository().getDirResourcepacks();
    }

    @Override
    public void initGui() {
        try {
            Keyboard.enableRepeatEvents(true);
            buttonList.clear();
            folders = ExtraPacks.userFolders(root());
            int top = height / 2 - 20 - folders.size() * 12;
            for (int i = 0; i < folders.size(); i++)
                buttonList.add(new Finish.Button(REMOVE + i, at(width / 2 + 128, top + i * 24, 60), "Remove", false));
            int y = top + folders.size() * 24 + 10;
            String typed = path == null ? "" : path.getText();
            box = at(width / 2 - 188, y, 312);
            FastPacksLayout.Rect in = Finish.inside(box);
            path = new GuiTextField(0, fontRendererObj, in.left, in.top, in.width(), in.height());
            path.setMaxStringLength(400);
            path.setText(typed);
            path.setFocused(true);
            buttonList.add(new Finish.Button(ADD, at(width / 2 + 128, y, 60), "Add", false));
            buttonList.add(new Finish.Button(DONE, at(width / 2 - 50, y + 44, 100), "Done", true));
        } catch (Throwable t) {
            fail("pack folders init", t);
        }
    }

    private static FastPacksLayout.Rect at(int x, int y, int width) {
        return new FastPacksLayout.Rect(x, y, x + width, y + 20);
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        try {
            if (b.id == DONE) {
                mc.displayGuiScreen(parent);
            } else if (b.id == ADD) {
                add();
            } else if (b.id >= REMOVE && b.id - REMOVE < folders.size()) {
                List<String> next = new ArrayList<String>(folders);
                next.remove(b.id - REMOVE);
                save(next);
            }
        } catch (Throwable t) {
            fail("pack folders button", t);
        }
    }

    private void add() {
        String p = path.getText().trim();
        if (p.length() > 1 && p.startsWith("\"") && p.endsWith("\"")) p = p.substring(1, p.length() - 1).trim(); // "Copy as path" adds quotes
        String why = ExtraPacks.checkNewFolder(root(), p);
        if (why != null) {
            error = why;
            return;
        }
        List<String> next = new ArrayList<String>(folders);
        next.add(new File(p).getAbsolutePath());
        path.setText("");
        save(next);
    }

    private void save(List<String> next) {
        try {
            ExtraPacks.saveUserFolders(root(), next);
            error = "";
            index.refresh(true);
            initGui();
        } catch (Exception e) {
            FastPacks.reportOnce("save pack folders", e);
            error = "Could not save the list";
        }
    }

    @Override
    protected void keyTyped(char c, int k) {
        try {
            if (k == Keyboard.KEY_ESCAPE) {
                mc.displayGuiScreen(parent);
                return;
            }
            if (k == Keyboard.KEY_RETURN) {
                add();
                return;
            }
            path.textboxKeyTyped(c, k);
        } catch (Throwable t) {
            fail("pack folders keyboard", t);
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int b) {
        try {
            super.mouseClicked(x, y, b);
            path.mouseClicked(x, y, b);
            if (box.contains(x, y)) path.setFocused(true);
        } catch (Throwable t) {
            fail("pack folders mouse", t);
        }
    }

    @Override
    public void drawScreen(int x, int y, float p) {
        try {
            drawDefaultBackground();
            int top = height / 2 - 20 - folders.size() * 12;
            drawCenteredString(fontRendererObj, "Extra pack folders", width / 2, top - 36, 0xffffff);
            drawCenteredString(fontRendererObj, Finish.fit(fontRendererObj, "Their packs show in the list under @<folder name>. luka only reads them.", width - 8), width / 2, top - 22, 0xa0a0a0);
            for (int i = 0; i < folders.size(); i++) {
                String f = folders.get(i);
                boolean there = new File(f).isDirectory();
                // a long path keeps its end, the folder's own name
                String missing = there ? "" : "  (missing)";
                int room = 304 - fontRendererObj.getStringWidth(missing);
                String shown = fontRendererObj.trimStringToWidth(f, room, true);
                if (shown.length() < f.length()) shown = "..." + fontRendererObj.trimStringToWidth(f, room - fontRendererObj.getStringWidth("..."), true);
                if (Finish.there()) Finish.row(width / 2 - 192, top + i * 24, width / 2 + 124, top + i * 24 + 20, false, false);
                drawString(fontRendererObj, shown + missing, width / 2 - 188, top + i * 24 + 6, there ? 0xffffff : 0xff7777);
            }
            if (folders.isEmpty()) drawCenteredString(fontRendererObj, "No extra folders yet", width / 2, top + 2, 0xa0a0a0);
            int fieldY = top + folders.size() * 24 + 10;
            drawString(fontRendererObj, "Folder path (paste with Ctrl+V):", width / 2 - 188, fieldY - 11, 0xa0a0a0);
            Finish.field(box, path);
            drawCenteredString(fontRendererObj, error, width / 2, fieldY + 28, 0xff5555);
            super.drawScreen(x, y, p);
        } catch (Throwable t) {
            fail("pack folders draw", t);
        }
    }

    private void fail(String where, Throwable t) {
        try {
            FastPacks.openVanilla(mc, parent, where, t);
        } catch (Throwable ignored) {
            FastPacks.reportOnce(where, t);
        }
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }
}
