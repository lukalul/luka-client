package dev.subframe;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * The replay viewer: the recorded game with a timeline at the bottom. Space pauses, Left/Right jump 5 s, I and O mark the
 * range to render, Esc opens the menu (render settings, Render, Exit). While a render runs nothing of this screen is drawn
 * (it would end up in the video); the window title shows the progress and Esc cancels.
 */
public final class ReplayScreen extends Screen {
    private static final int PURPLE = 0xFF8942DA;
    private static final int[] FPS = {30, 60, 120, 240};
    private static final int[] SUBFRAMES = {1, 4, 8, 16, 32};
    private final Replay replay;
    private boolean menu;
    private boolean dragging, looking;

    ReplayScreen(Replay replay) {
        super(Component.literal("Replay"));
        this.replay = replay;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
    }

    private int barX0() {
        return 12;
    }

    private int barX1() {
        return width - 12;
    }

    private int barY() {
        return height - 18;
    }

    @Override
    protected void init() {
        Screen o = replay.overlay();
        if (o != null) {
            o.init(width, height);
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        Screen o = replay.overlay();
        if (o != null && replay.joined()) {
            try {
                if (o.width != width || o.height != height) {
                    o.init(width, height);
                }
                o.renderBackground(g, -1000, -1000, delta);
                o.render(g, -1000, -1000, delta); // the mouse is not recorded: kept off every slot
            } catch (Throwable t) {
                SubFrameMod.LOG.debug("SubFrame: drawing " + o.getClass().getSimpleName() + " failed: " + t);
            }
            g.nextStratum();
        }
        if (replay.output != null || !replay.joined()) {
            return;
        }
        Recording rec = replay.rec;
        double total = rec.seconds();
        double now = replay.seconds();
        int x0 = barX0(), x1 = barX1(), y = barY();
        String left = (replay.playing ? "▶" : "❚❚") + "  " + clock(now) + " / " + clock(total);
        String helpText = (replay.freecam ? "WASD/Space/Shift fly · drag look · F back · P pause" : "F free cam · Space pause")
                + " · ←→ 5 s · I/O · Esc menu";
        boolean twoLines = font.width(left) + font.width(helpText) + 20 > x1 - x0;
        g.fill(0, y - (twoLines ? 28 : 16), width, height, 0x90000000);
        g.fill(x0, y, x1, y + 5, 0xFF404040);
        if (replay.markIn >= 0 || replay.markOut >= 0) {
            long a = replay.markIn >= 0 ? replay.markIn : rec.start(), b = replay.markOut >= 0 ? replay.markOut : rec.end();
            g.fill(xOf(a), y, xOf(b), y + 5, 0xFF5A3C8A);
        }
        for (long m : replay.markers) {
            int mx0 = xOf(m);
            g.fill(mx0, y - 3, mx0 + 1, y + 8, 0xFFFF4040); // a death ([ and ] jump to them)
        }
        int px = xOf(replay.time);
        g.fill(x0, y + 1, px, y + 4, PURPLE);
        g.fill(px - 1, y - 2, px + 2, y + 7, 0xFFFFFFFF);
        g.drawString(font, left, x0, y - 12, 0xFFFFFFFF, true);
        g.drawString(font, helpText, x1 - font.width(helpText), y - (twoLines ? 24 : 12), 0xFFB0B0B0, true);
        if (replay.lastError != null) {
            g.drawCenteredString(font, replay.lastError, width / 2, 8, 0xFFFFD060);
        }
        if (menu) {
            drawMenu(g, mx, my);
        }
    }

    private int xOf(long t) {
        Recording rec = replay.rec;
        double f = (t - rec.start()) / (double) Math.max(1, rec.end() - rec.start());
        return barX0() + (int) Math.round(Math.max(0, Math.min(1, f)) * (barX1() - barX0()));
    }

    private static String clock(double s) {
        int m = (int) (s / 60);
        return String.format("%d:%04.1f", m, s - m * 60);
    }

    // ---- menu --------------------------------------------------------------------------------------------------------

    private String[] menuLabels() {
        return new String[]{
                "RESUME",
                "RENDER VIDEO",
                "Video fps: " + SubFrameMod.outputFps,
                "Frame blending: " + (SubFrameMod.blend && SubFrameMod.subframes > 1 ? SubFrameMod.subframes + " subframes" : "off"),
                "Range: " + (replay.markIn >= 0 || replay.markOut >= 0 ? "marked (I/O)" : "whole recording"),
                "Output: " + (SubFrameMod.outputPng ? "PNG frames" : "video (ffmpeg)"),
                "EXIT REPLAY"};
    }

    private int menuX() {
        return width / 2 - 90;
    }

    private int menuY(int i) {
        return height / 2 - 70 + i * 24;
    }

    private void drawMenu(GuiGraphics g, int mx, int my) {
        String[] labels = menuLabels();
        g.fill(menuX() - 8, menuY(0) - 22, menuX() + 188, menuY(labels.length) + 2, 0xD0101014);
        g.drawCenteredString(font, replay.rec.file.getName(), width / 2, menuY(0) - 15, 0xFFB0B0B0);
        for (int i = 0; i < labels.length; i++) {
            int x = menuX(), y = menuY(i);
            boolean over = mx >= x && mx < x + 180 && my >= y && my < y + 20;
            g.fill(x, y, x + 180, y + 20, over ? 0xC0402060 : 0xA0202020);
            if (over) g.fill(x, y + 19, x + 180, y + 20, PURPLE);
            g.drawCenteredString(font, labels[i], x + 90, y + 6, 0xFFFFFFFF);
        }
    }

    private void menuClick(int i) {
        switch (i) {
            case 0 -> menu = false;
            case 1 -> {
                menu = false;
                String name = replay.rec.file.getName().replace(".sfr", "");
                File out = new File(new File(SubFrameMod.dir(), "renders"),
                        name + "-" + new SimpleDateFormat("HHmmss").format(new Date()) + (SubFrameMod.outputPng ? "-frames" : ".mp4"));
                replay.lastError = null;
                replay.startRender(out);
            }
            case 2 -> {
                SubFrameMod.outputFps = next(FPS, SubFrameMod.outputFps);
                SubFrameMod.saveConfig();
            }
            case 3 -> {
                int s = SubFrameMod.blend ? SubFrameMod.subframes : 1;
                s = next(SUBFRAMES, s);
                SubFrameMod.blend = s > 1;
                SubFrameMod.subframes = Math.max(1, s);
                SubFrameMod.saveConfig();
            }
            case 4 -> {
                replay.markIn = -1;
                replay.markOut = -1;
            }
            case 5 -> {
                SubFrameMod.outputPng = !SubFrameMod.outputPng;
                SubFrameMod.saveConfig();
            }
            case 6 -> replay.stop();
            default -> {
            }
        }
    }

    private static int next(int[] values, int now) {
        for (int v : values) {
            if (v > now) return v;
        }
        return values[0];
    }

    // ---- input -------------------------------------------------------------------------------------------------------

    @Override
    public boolean keyPressed(KeyEvent e) {
        int k = e.key();
        if (replay.output != null) {
            if (k == InputConstants.KEY_ESCAPE) {
                replay.output.cancel("Render cancelled");
                replay.renderFinished("Render cancelled");
            }
            return true;
        }
        if (k == InputConstants.KEY_ESCAPE) {
            menu = !menu;
            return true;
        }
        if (menu) {
            return true;
        }
        Recording rec = replay.rec;
        if ((k == InputConstants.KEY_SPACE && !replay.freecam) || k == InputConstants.KEY_P) {
            replay.togglePause(); // Space flies up with the free camera on: P pauses then
        } else if (k == InputConstants.KEY_LEFT) {
            replay.seek(replay.time - 5_000_000_000L);
        } else if (k == InputConstants.KEY_RIGHT) {
            replay.seek(replay.time + 5_000_000_000L);
        } else if (k == InputConstants.KEY_I) {
            replay.markIn = replay.time;
            if (replay.markOut >= 0 && replay.markOut <= replay.markIn) replay.markOut = -1;
        } else if (k == InputConstants.KEY_O) {
            replay.markOut = replay.time;
            if (replay.markIn >= 0 && replay.markIn >= replay.markOut) replay.markIn = -1;
        } else if (k == InputConstants.KEY_LBRACKET || k == InputConstants.KEY_RBRACKET) {
            replay.jumpMarker(k == InputConstants.KEY_RBRACKET);
        } else if (k == InputConstants.KEY_F) {
            replay.toggleFreecam();
        } else if (k == InputConstants.KEY_W || k == InputConstants.KEY_A || k == InputConstants.KEY_S || k == InputConstants.KEY_D
                || k == InputConstants.KEY_LSHIFT || k == InputConstants.KEY_LCONTROL || k == InputConstants.KEY_SPACE) {
            return true; // the free camera reads these as held keys
        } else if (k == InputConstants.KEY_R) {
            replay.seek(replay.markIn >= 0 ? replay.markIn : rec.start());
            replay.playing = true;
        } else {
            return super.keyPressed(e);
        }
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        if (replay.output != null || e.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return true;
        }
        int mx = (int) e.x(), my = (int) e.y();
        if (menu) {
            String[] labels = menuLabels();
            for (int i = 0; i < labels.length; i++) {
                if (mx >= menuX() && mx < menuX() + 180 && my >= menuY(i) && my < menuY(i) + 20) {
                    menuClick(i);
                    return true;
                }
            }
            return true;
        }
        if (my >= barY() - 4 && my <= barY() + 9) {
            dragging = true;
            seekTo(mx);
            return true;
        }
        looking = replay.freecam;
        return looking;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        dragging = false;
        looking = false;
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (dragging && !menu && replay.output == null) {
            seekTo((int) e.x());
        } else if (looking && replay.freecam && !menu) {
            replay.look(dx, dy);
        }
        return true;
    }

    /** WASD etc. move the free camera only while this screen has the keyboard (no menu, no render). */
    boolean takesCameraKeys() {
        return !menu && replay.output == null;
    }

    private void seekTo(int mx) {
        Recording rec = replay.rec;
        double f = (mx - barX0()) / (double) (barX1() - barX0());
        replay.seek(rec.start() + (long) (Math.max(0, Math.min(1, f)) * (rec.end() - rec.start())));
    }

    // for the bot
    public boolean rendering() {
        return replay.output != null;
    }

    public String status() {
        return String.format("time=%.2f/%.2f playing=%s rendering=%s error=%s", replay.seconds(), replay.rec.seconds(), replay.playing,
                replay.output != null, replay.lastError);
    }
}
