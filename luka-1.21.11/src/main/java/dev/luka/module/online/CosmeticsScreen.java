package dev.luka.module.online;

import com.mojang.blaze3d.platform.InputConstants;
import dev.luka.Luka;
import dev.luka.gui.Txt;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The cape screen (port of 1.8.9's CosmeticsScreen, account list only: 1.21.11 has no cape library). A grid of the
 * capes on luka online (owned ones first, the others dimmed); click one you own to wear it, NO CAPE to take it off. The
 * preview shows you from behind wearing the cape under the mouse (drag to turn), or the picture when not in a world.
 * Says plainly why the list is empty: Luka Online off, offline account, not signed in, or no capes on the service yet.
 */
public final class CosmeticsScreen extends Screen {
    private static final int CELL_W = 46, CELL_H = 62, GAP = 4, PREVIEW_W = 100;

    private record Hit(int x, int y, int w, int h, Runnable action) { }

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private int px, py, pw, ph;
    private int firstRow;
    private boolean askedSignedIn;
    private float spin = 180f; // shown from behind; dragging turns the player
    private boolean dragging;
    private double dragX;

    public CosmeticsScreen(Screen parent) {
        super(Component.literal("Capes"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        pw = Math.min(width - 16, 380);
        ph = Math.min(240, height - 20);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        askedSignedIn = false;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    private static LukaOnlineModule module() { return LukaOnlineModule.get(); }

    /** Why the list is empty, or "" when it is not. */
    private static String problem() {
        LukaOnlineModule m = module();
        if (m == null || !m.enabled()) return "Capes come with Luka Online: switch on the Luka Online card in the luka menu.";
        if (LukaNet.needsMicrosoftAccount()) return "Capes need a Microsoft account: offline accounts cannot sign in to luka online.";
        if (!LukaNet.connected()) return "Not signed in to luka online (" + LukaNet.status() + "). Capes show once you are.";
        if (LukaNet.capesUnavailable()) return "Capes are not on luka online yet.";
        if (!LukaNet.capesLoaded()) return "Loading your capes...";
        if (LukaNet.capes().isEmpty()) return "No capes on luka online yet.";
        return "";
    }

    /** The capes in grid order: owned first. */
    private static List<LukaNet.CapeEntry> entries() {
        List<LukaNet.CapeEntry> out = new ArrayList<>();
        for (LukaNet.CapeEntry c : LukaNet.capes()) if (c.owned) out.add(c);
        for (LukaNet.CapeEntry c : LukaNet.capes()) if (!c.owned) out.add(c);
        return out;
    }

    private static LukaNet.CapeEntry find(String id) {
        if (id == null || id.isEmpty()) return null;
        for (LukaNet.CapeEntry c : LukaNet.capes()) if (c.id.equals(id)) return c;
        return null;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        try {
            // asked once per opened screen, as soon as luka online is signed in (LukaNet spaces out failed tries)
            if (LukaNet.connected() && !LukaNet.capesLoaded() && !askedSignedIn) {
                askedSignedIn = true;
                LukaNet.refreshCapes();
            }
            hits.clear();
            g.fill(px, py, px + pw, py + ph, FriendsScreen.PANEL);
            g.fill(px, py, px + pw, py + 24, FriendsScreen.HEADER);
            RankIcon.blit(g, px + 7, py + 5, 14, 0xD9C2FF, 1f);
            g.drawString(font, Txt.seq("Capes"), px + 26, py + 8, FriendsScreen.ACCENT, true);
            String problem = problem();
            LukaNet.CapeEntry worn = find(LukaNet.selectedCape());
            String state = !problem.isEmpty() ? "" : worn == null ? "No cape" : "Wearing: " + worn.name;
            if (!state.isEmpty()) g.drawString(font, Txt.seq(cut(state, pw / 2)), px + pw - 8 - Txt.width(font, cut(state, pw / 2)), py + 8, FriendsScreen.DIM, false);

            int gridX = px + 8, gridTop = py + 30, gridBottom = py + ph - 28, gridW = pw - 16 - PREVIEW_W - 6;
            LukaNet.CapeEntry hovered = null;
            if (!problem.isEmpty()) {
                wrap(g, problem, gridX + 4, gridTop + 16, gridW - 8, FriendsScreen.DIM);
            } else {
                hovered = drawGrid(g, entries(), worn, gridX, gridTop, gridW, gridBottom, mx, my);
            }
            drawPreview(g, hovered != null ? hovered : worn, px + pw - 8 - PREVIEW_W, gridTop, PREVIEW_W, gridBottom - gridTop);

            g.fill(px, py + ph - 24, px + pw, py + ph, FriendsScreen.HEADER);
            String note = LukaNet.lastAction();
            LukaOnlineModule m = module();
            if (note.isEmpty() || note.equals("...")) {
                LocalPlayer player = minecraft.player;
                if (worn != null && player != null && player.getSkin().cape() != null) note = "Your Minecraft cape shows instead";
                else if (m != null && m.enabled() && !m.showCapes()) note = "Show luka capes is off in Luka Online";
                else note = "";
            }
            if (!note.isEmpty()) g.drawString(font, Txt.seq(cut(note, pw - 150)), px + 8, py + ph - 16, 0xFFD9C2FF, false);
            boolean canEquip = problem.isEmpty();
            if (canEquip) button(g, "No cape", px + pw - 128, py + ph - 20, 66, 15, mx, my, worn == null, () -> {
                if (!LukaNet.selectedCape().isEmpty()) LukaNet.equipCape(null);
            });
            button(g, "Done", px + pw - 56, py + ph - 20, 48, 15, mx, my, false, this::onClose);
        } catch (Throwable t) {
            Luka.report("cape screen", t);
            onClose();
        }
    }

    /** The cape grid; returns the cape under the mouse (null when none). */
    private LukaNet.CapeEntry drawGrid(GuiGraphics g, List<LukaNet.CapeEntry> list, LukaNet.CapeEntry worn, int x0, int top, int w, int bottom, int mx, int my) {
        int columns = Math.max(1, (w + GAP) / (CELL_W + GAP));
        int rowsFit = Math.max(1, (bottom - top + GAP) / (CELL_H + GAP));
        int rows = (list.size() + columns - 1) / columns;
        firstRow = Math.max(0, Math.min(firstRow, rows - rowsFit));
        LukaNet.CapeEntry hovered = null;
        for (int i = firstRow * columns; i < list.size() && i < (firstRow + rowsFit) * columns; i++) {
            LukaNet.CapeEntry c = list.get(i);
            int row = i / columns - firstRow, col = i % columns;
            int cx = x0 + col * (CELL_W + GAP), cy = top + row * (CELL_H + GAP);
            boolean over = FriendsScreen.in(mx, my, cx, cy, CELL_W, CELL_H), active = worn != null && worn.id.equals(c.id);
            if (over) hovered = c;
            g.fill(cx, cy, cx + CELL_W, cy + CELL_H, active ? 0xFF3B2A57 : over && c.owned ? FriendsScreen.ROW_HOVER : FriendsScreen.ROW_BG);
            if (active) g.fill(cx, cy + CELL_H - 2, cx + CELL_W, cy + CELL_H, FriendsScreen.ACCENT);
            int alpha = c.owned ? 0xFF : 0x60;
            if (!drawCapeFront(g, c.ref, cx + (CELL_W - 25) / 2, cy + 4, 25, 40, alpha)) {
                g.fill(cx + (CELL_W - 25) / 2, cy + 4, cx + (CELL_W + 25) / 2, cy + 44, 0x40FFFFFF);
            }
            g.drawCenteredString(font, Txt.seq(cut(c.name, CELL_W - 4)), cx + CELL_W / 2, cy + 47, c.owned ? FriendsScreen.TEXT : 0xFF6C6478);
            if (c.owned) hits.add(new Hit(cx, cy, CELL_W, CELL_H, () -> {
                if (!c.id.equals(LukaNet.selectedCape())) LukaNet.equipCape(c.id);
            }));
        }
        if (rows > rowsFit) {
            int track = bottom - top, thumb = Math.max(12, track * rowsFit / rows);
            int ty = top + (track - thumb) * firstRow / Math.max(1, rows - rowsFit);
            g.fill(x0 + w + 1, ty, x0 + w + 3, ty + thumb, FriendsScreen.ACCENT);
        }
        if (hovered != null && !hovered.owned) {
            String why = "rank".equals(hovered.kind) ? "Comes with a rank" : "Not yours yet";
            g.drawString(font, Txt.seq(why), x0, bottom - 9, FriendsScreen.DIM, false);
        }
        return hovered;
    }

    /** The outside of the cape (its 10 x 16 front in the 64 x 32 layout) at w x h; false while the picture loads. */
    private static boolean drawCapeFront(GuiGraphics g, LukaNet.CapeRef ref, int x, int y, int w, int h, int alpha) {
        Identifier id = RemoteCapes.texture(ref);
        int tw = RemoteCapes.width(ref);
        if (id == null || tw < 64) return false;
        int s = tw / 64;
        g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, s, s, w, h, 10 * s, 16 * s, tw, tw / 2, alpha << 24 | 0xFFFFFF);
        return true;
    }

    /** You from behind wearing this cape (none: no luka cape), or the picture alone outside a world. */
    private void drawPreview(GuiGraphics g, LukaNet.CapeEntry cape, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, FriendsScreen.ROW_BG);
        LocalPlayer player = minecraft.player;
        if (player == null) {
            if (cape != null && !drawCapeFront(g, cape.ref, x + (w - 50) / 2, y + (h - 80) / 2, 50, 80, 0xFF)) {
                g.drawCenteredString(font, Txt.seq("Loading..."), x + w / 2, y + h / 2 - 4, FriendsScreen.DIM);
            }
            return;
        }
        RemoteCapes.preview(true, cape == null ? null : cape.ref);
        try {
            EntityRenderer<? super LocalPlayer, ?> renderer = minecraft.getEntityRenderDispatcher().getRenderer(player);
            EntityRenderState state = renderer.createRenderState(player, 1f);
            state.lightCoords = 15728880;
            state.shadowPieces.clear();
            state.outlineColor = 0;
            state.nameTag = null;
            if (state instanceof LivingEntityRenderState living) {
                living.bodyRot = 180f + spin;
                living.yRot = 0f;
                living.xRot = 0f;
                living.boundingBoxWidth /= living.scale;
                living.boundingBoxHeight /= living.scale;
                living.scale = 1f;
            }
            float size = Math.min(w * 0.55f, h * 0.42f);
            Vector3f offset = new Vector3f(0f, state.boundingBoxHeight / 2f + 0.0625f, 0f);
            Quaternionf rotation = new Quaternionf().rotateZ((float) Math.PI);
            g.submitEntityRenderState(state, size, offset, rotation, new Quaternionf(), x, y, x + w, y + h);
        } finally {
            RemoteCapes.preview(false, null);
        }
        g.drawCenteredString(font, Txt.seq("drag to turn"), x + w / 2, y + h - 10, 0xFF6C6478);
    }

    private String cut(String s, int width) {
        while (Txt.width(font, s) > width && s.length() > 3) s = s.substring(0, s.length() - 4) + "...";
        return s;
    }

    /** Draws text broken into lines that fit the width. */
    private void wrap(GuiGraphics g, String text, int x, int y, int width, int color) {
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String next = line.length() == 0 ? word : line + " " + word;
            if (Txt.width(font, next) > width && line.length() > 0) {
                g.drawString(font, Txt.seq(line.toString()), x, y, color, false);
                y += 11;
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(next);
            }
        }
        if (line.length() > 0) g.drawString(font, Txt.seq(line.toString()), x, y, color, false);
    }

    private void button(GuiGraphics g, String label, int x, int y, int w, int h, int mx, int my, boolean active, Runnable action) {
        boolean over = FriendsScreen.in(mx, my, x, y, w, h);
        g.fill(x, y, x + w, y + h, over ? 0xFF6A50D0 : active ? 0xFF54409F : 0xFF2E2838);
        g.drawCenteredString(font, Txt.seq(label), x + w / 2, y + (h - 8) / 2, FriendsScreen.TEXT);
        hits.add(new Hit(x, y, w, h, action));
    }

    private boolean inPreview(double mx, double my) {
        return FriendsScreen.in(mx, my, px + pw - 8 - PREVIEW_W, py + 30, PREVIEW_W, ph - 58);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        try {
            if (e.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(e, doubleClick);
            for (int i = hits.size() - 1; i >= 0; i--) {
                Hit h = hits.get(i);
                if (FriendsScreen.in(e.x(), e.y(), h.x, h.y, h.w, h.h)) {
                    h.action.run();
                    return true;
                }
            }
            if (inPreview(e.x(), e.y())) {
                dragging = true;
                dragX = e.x();
                return true;
            }
        } catch (Throwable t) {
            Luka.report("cape screen click", t);
        }
        return super.mouseClicked(e, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (dragging) {
            spin = (spin + (float) (e.x() - dragX) * 2f) % 360f;
            dragX = e.x();
            return true;
        }
        return super.mouseDragged(e, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        dragging = false;
        return super.mouseReleased(e);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (sy != 0) firstRow = Math.max(0, firstRow + (sy > 0 ? -1 : 1));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (e.isEscape()) {
            onClose();
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
