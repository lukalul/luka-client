package dev.envoy.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import org.lwjgl.opengl.GL11;

import dev.envoy.module.waypoint.WaypointState;
import dev.envoy.module.waypoint.LocalWaypoints;
import dev.envoy.EnvoySettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;
import dev.envoy.platform.RenderWorldLastEvent;

/**
 * Draws the Apollo waypoints: a colored vertical beam (beacon) at the block, and a label (name +
 * distance) projected to the screen, clamped to the edge when the waypoint is off-screen.
 */
public final class WaypointRenderer {

    private static final float BEAM_HALF_WIDTH = 0.15F;
    private static final float BEAM_HEIGHT = 300.0F;
    private static final float BEAM_ALPHA = 0.4F;
    private static final float EDGE_MARGIN = 16.0F;
    private static final double LABEL_HEIGHT = 1.6D;
    private static final float TEXT_SCALE = 0.75F;
    private static final float DIST_SCALE = 0.8F;
    private static final double PAD = 2.0D;
    private static final ResourceLocation FONT = new ResourceLocation("textures/font/ascii.png");
    /** Letter widths: the game searches a list for each letter it is asked about. One is asked again per frame, so a new font is noticed. */
    private static final int[] WIDTHS = new int[127];
    private static int nextWidth = -1;
    /** The letters' corners, given to the game in one piece: corner by corner took most of the time a label needs. */
    private static int[] corners = new int[4096];
    private static int filled;

    private static void widths(FontRenderer font) {
        if (nextWidth < 0) {
            for (char c = ' '; c < 127; c++) {
                WIDTHS[c] = font.getCharWidth(c);
            }
            nextWidth = ' ';
        }
        WIDTHS[nextWidth] = font.getCharWidth((char) nextWidth);
        nextWidth = nextWidth == 126 ? ' ' : nextWidth + 1;
    }

    public void onRenderWorld(RenderWorldLastEvent event) {
        if (WaypointState.all().isEmpty() && LocalWaypoints.shown().isEmpty()) {
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();
        Entity viewer = mc.getRenderViewEntity();
        if (viewer == null) {
            return;
        }

        RenderManager renderManager = mc.getRenderManager();

        Vec3 camera = new Vec3(renderManager.viewerPosX, renderManager.viewerPosY, renderManager.viewerPosZ);
        ScaledResolution resolution = new ScaledResolution(mc);

        // the camera the frame is drawn from (interpolated), not the entity's last tick position
        double vx = viewer.lastTickPosX + (viewer.posX - viewer.lastTickPosX) * event.partialTicks;
        double vy = viewer.lastTickPosY + (viewer.posY - viewer.lastTickPosY) * event.partialTicks + viewer.getEyeHeight();
        double vz = viewer.lastTickPosZ + (viewer.posZ - viewer.lastTickPosZ) * event.partialTicks;

        MatrixSnapshot matrices = MatrixSnapshot.capture();
        List<ScreenTag> labels = new ArrayList<ScreenTag>();
        List<WaypointState.Waypoint> displayed = new ArrayList<WaypointState.Waypoint>(EnvoySettings.waypointShowServer ? WaypointState.all() : java.util.Collections.<WaypointState.Waypoint>emptyList());
        displayed.addAll(LocalWaypoints.shown());
        for (WaypointState.Waypoint waypoint : displayed) {
            if (waypoint.hidden || !WaypointState.inCurrentWorld(waypoint)) {
                continue;
            }
            double cx = waypoint.x + 0.5D - camera.xCoord;
            double cy = waypoint.y - camera.yCoord;
            double cz = waypoint.z + 0.5D - camera.zCoord;
            double dx = waypoint.x + 0.5D - vx;
            double dy = waypoint.y + 0.5D - vy;
            double dz = waypoint.z + 0.5D - vz;
            double exactDistance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (EnvoySettings.waypointMaxDistance > 0 && exactDistance > EnvoySettings.waypointMaxDistance) continue;

            if (EnvoySettings.waypointBeam && waypoint.showBeam) {
                addBeam(matrices, cx, cy, cz, waypoint.colorArgb, exactDistance);
            }
            if (waypoint.highlightBlock) {
                endBeams();
                renderBlockHighlight(waypoint.x - camera.xCoord, waypoint.y - camera.yCoord,
                    waypoint.z - camera.zCoord, waypoint.colorArgb, waypoint.lineWidth);
            }

            boolean drawName = EnvoySettings.waypointName && waypoint.showText;
            boolean drawDistance = EnvoySettings.waypointDistance && waypoint.showDistance;
            if (!drawName && !drawDistance) {
                continue;
            }
            ProjectedPoint screen = matrices.toScreen(cx, cy + LABEL_HEIGHT, cz, resolution);
            // a label is only drawn while its waypoint is inside the view: nothing behind the camera, nothing off the edges
            if (screen != null && !screen.behind && screen.x >= 0.0D && screen.x <= resolution.getScaledWidth()
                && screen.y >= 0.0D && screen.y <= resolution.getScaledHeight()) {
                labels.add(new ScreenTag(screen.x, screen.y, screen.behind, waypoint, (int) Math.round(exactDistance),
                    drawName, drawDistance));
            }
        }

        endBeams();
        if (labels.isEmpty()) {
            return;
        }

        int screenWidth = resolution.getScaledWidth();
        int screenHeight = resolution.getScaledHeight();
        setupOverlay(resolution);
        FontRenderer font = mc.fontRendererObj;
        float scale = Math.max(0.5F, Math.min(3.0F, EnvoySettings.waypointTextScale)) * TEXT_SCALE;

        // size each label, keep it on screen, then push overlapping ones apart so names stay readable
        for (ScreenTag label : labels) {
            label.measure(font, scale);
            double halfW = label.width / 2.0D;
            label.x = Math.max(EDGE_MARGIN + halfW, Math.min(screenWidth - EDGE_MARGIN - halfW, label.x));
            label.y = Math.max(EDGE_MARGIN + label.height, Math.min(screenHeight - EDGE_MARGIN - 6.0D, label.y));
        }
        Collections.sort(labels, new Comparator<ScreenTag>() {
            public int compare(ScreenTag a, ScreenTag b) {
                return Double.compare(a.y, b.y);
            }
        });
        for (int i = 0; i < labels.size(); i++) {
            ScreenTag cur = labels.get(i);
            for (int pass = 0; pass < 4; pass++) {
                boolean moved = false;
                for (int j = 0; j < i; j++) {
                    ScreenTag other = labels.get(j);
                    if (Math.abs(cur.x - other.x) < (cur.width + other.width) / 2.0D + 2.0D
                        && cur.y - cur.height < other.y + 6.0D && cur.y + 6.0D > other.y - other.height) {
                        cur.y = other.y + 6.0D + cur.height + 2.0D;
                        moved = true;
                    }
                }
                if (!moved) break;
            }
        }
        drawLabels(labels, font, scale);
        cleanupOverlay();
    }

    /** One waypoint's text box and marker, positioned in scaled screen coordinates (sub-pixel, so it moves smoothly). */
    private static final class ScreenTag {
        double x;
        double y;
        final boolean offScreen;
        final WaypointState.Waypoint waypoint;
        final int distance;
        final boolean drawName;
        final boolean drawDistance;
        float nameWidth;
        float distWidth;
        int nameSize;
        int distSize;
        double width;
        double height;
        String distText;

        ScreenTag(double x, double y, boolean offScreen, WaypointState.Waypoint waypoint, int distance,
              boolean drawName, boolean drawDistance) {
            this.x = x;
            this.y = y;
            this.offScreen = offScreen;
            this.waypoint = waypoint;
            this.distance = distance;
            this.drawName = drawName;
            this.drawDistance = drawDistance;
        }

        void measure(FontRenderer font, float scale) {
            distText = distance >= 1000 ? (distance + 50) / 1000 + "." + (distance + 50) / 100 % 10 + "km" : distance + "m";
            nameSize = drawName ? font.getStringWidth(waypoint.name) : 0;
            distSize = drawDistance ? font.getStringWidth(distText) : 0;
            nameWidth = nameSize * scale;
            distWidth = distSize * scale * DIST_SCALE;
            width = Math.max(nameWidth, distWidth) + PAD * 2.0D;
            height = (drawName ? 9.0D * scale : 0.0D) + (drawDistance ? 9.0D * scale * DIST_SCALE : 0.0D) + PAD * 2.0D;
        }

        /** Only letters of the game's first font page: those of all labels go out in one draw. */
        boolean plain() {
            return (!drawName || plain(waypoint.name, nameSize)) && (!drawDistance || plain(distText, distSize));
        }

        /** A width other than the sum of its letters: another font or colour codes, which the game's own drawing knows. */
        private static boolean plain(String text, int size) {
            int sum = 0;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c > 126 || c < ' ') {
                    return false;
                }
                sum += WIDTHS[c];
            }
            return sum == size;
        }

        void shapes(WorldRenderer t) {
            int rgb = waypoint.colorArgb & 0xFFFFFF;
            double left = x - width / 2.0D;
            double top = y - height - 4.0D;
            if (EnvoySettings.waypointLabelBackground) {
                fillRect(t, left, top, left + width, top + height, ((int) (EnvoySettings.waypointLabelBackgroundOpacity * 255.0F) & 0xFF) << 24);
            }
            fillRect(t, left, top + height - 1.0D, left + width, top + height, 0xFF000000 | rgb);
            if (EnvoySettings.waypointMarker) {
                if (!offScreen) {
                    diamond(t, x, y, 3.0D, 0xFF000000 | rgb);
                } else {
                    diamond(t, x, y + 4.0D, 2.5D, 0xFF000000 | rgb);
                }
            }
        }

        void letters(float scale) {
            double top = y - height - 4.0D + PAD;
            for (int pass = EnvoySettings.waypointTextShadow ? 1 : 0; pass >= 0; pass--) {
                double at = top;
                if (drawName) {
                    letters(waypoint.name, x - nameWidth / 2.0D, at, scale, waypoint.colorArgb & 0xFFFFFF, pass);
                    at += 9.0D * scale;
                }
                if (drawDistance) {
                    letters(distText, x - distWidth / 2.0D, at, scale * DIST_SCALE, 0xE0E0E0, pass);
                }
            }
        }

        /** Through the game's own text drawing: other font pages, colour codes, icons. */
        void text(FontRenderer font, float scale) {
            double top = y - height - 4.0D + PAD;
            if (drawName) {
                text(font, waypoint.name, x - nameWidth / 2.0D, top, scale, 0xFF000000 | waypoint.colorArgb & 0xFFFFFF);
                top += 9.0D * scale;
            }
            if (drawDistance) {
                text(font, distText, x - distWidth / 2.0D, top, scale * DIST_SCALE, 0xFFE0E0E0);
            }
        }

        /** The game's own letters (a 16x16 grid in the font picture) into the running batch. */
        private static void letters(String text, double x, double y, float scale, int rgb, int shadow) {
            int argb = shadow == 0 ? rgb : (rgb & 0xFCFCFC) >> 2;
            // the vertex format keeps red in the lowest byte
            int color = 0xFF000000 | (argb & 255) << 16 | argb & 0xFF00 | argb >> 16 & 255;
            float left = (float) x + shadow * scale;
            float top = (float) y + shadow * scale;
            float bottom = top + 7.99F * scale;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                int advance = WIDTHS[c];
                if (c != ' ') {
                    float wide = advance - 1.01F;
                    float u = c % 16 / 16.0F;
                    float v = c / 16 / 16.0F;
                    float right = left + wide * scale;
                    corner(left, top, u, v, color);
                    corner(left, bottom, u, v + 7.99F / 128.0F, color);
                    corner(right, bottom, u + wide / 128.0F, v + 7.99F / 128.0F, color);
                    corner(right, top, u + wide / 128.0F, v, color);
                }
                left += advance * scale;
            }
        }

        private static void corner(float x, float y, float u, float v, int color) {
            if (filled + 6 > corners.length) {
                corners = java.util.Arrays.copyOf(corners, corners.length * 2);
            }
            corners[filled] = Float.floatToRawIntBits(x);
            corners[filled + 1] = Float.floatToRawIntBits(y);
            corners[filled + 2] = 0;
            corners[filled + 3] = Float.floatToRawIntBits(u);
            corners[filled + 4] = Float.floatToRawIntBits(v);
            corners[filled + 5] = color;
            filled += 6;
        }

        private static void text(FontRenderer font, String text, double tx, double ty, float scale, int color) {
            GlStateManager.pushMatrix();
            GlStateManager.translate((float) tx, (float) ty, 0.0F);
            GlStateManager.scale(scale, scale, 1.0F);
            font.drawString(text, 0, 0, color, EnvoySettings.waypointTextShadow);
            GlStateManager.popMatrix();
        }
    }

    private static void fillRect(WorldRenderer t, double x1, double y1, double x2, double y2, int argb) {
        quad(t, x1, y1, x2, y1, x2, y2, x1, y2, argb);
    }

    private static void diamond(WorldRenderer t, double cx, double cy, double r, int argb) {
        quad(t, cx, cy - r, cx + r, cy, cx, cy + r, cx - r, cy, argb);
    }

    private static void quad(WorldRenderer t, double x1, double y1, double x2, double y2, double x3, double y3, double x4, double y4, int argb) {
        t.pos(x1, y1, 0.0D).color(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24).endVertex();
        t.pos(x4, y4, 0.0D).color(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24).endVertex();
        t.pos(x3, y3, 0.0D).color(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24).endVertex();
        t.pos(x2, y2, 0.0D).color(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24).endVertex();
    }

    /**
     * All labels in two draws, their boxes and then their letters: they never overlap. The game draws a text letter by
     * letter, and three labels in view took a fifth of the frame rate.
     */
    private static void drawLabels(List<ScreenTag> labels, FontRenderer font, float scale) {
        if (labels.isEmpty()) {
            return;
        }
        boolean unicode = font.getUnicodeFlag(), letters = false;
        widths(font);
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        WorldRenderer t = Tessellator.getInstance().getWorldRenderer();
        t.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (ScreenTag label : labels) {
            label.shapes(t);
            letters |= !unicode && label.plain();
        }
        Tessellator.getInstance().draw();
        GlStateManager.enableTexture2D();
        if (letters) {
            GlStateManager.enableAlpha();
            Minecraft.getMinecraft().getTextureManager().bindTexture(FONT);
            filled = 0;
            for (ScreenTag label : labels) {
                if (label.plain()) {
                    label.letters(scale);
                }
            }
            t.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR);
            t.addVertexData(java.util.Arrays.copyOf(corners, filled));
            Tessellator.getInstance().draw();
        }
        // the batches change the colour without the game's own record of it knowing
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        for (ScreenTag label : labels) {
            if (unicode || !label.plain()) {
                label.text(font, scale);
            }
        }
        GlStateManager.disableBlend();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void beamVertex(double x, double y, double z, float r, float g, float b, float a) {
        GL11.glColor4f(r, g, b, a);
        GL11.glVertex3d(x, y, z);
    }

    /** Inside glBegin: beams follow each other in one batch, with one change of the drawing state for all of them. */
    private static boolean beams;

    private static void addBeam(MatrixSnapshot matrices, double rx, double ry, double rz, int argb, double distance) {
        float r = ((argb >> 16) & 0xFF) / 255.0F;
        float g = ((argb >> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;
        float alpha = Math.max(0.0F, Math.min(1.0F, EnvoySettings.waypointBeamOpacity));
        // fades out as you walk up to it, and gets wider with distance so it stays visible far away
        alpha *= (float) Math.max(0.0D, Math.min(1.0D, (distance - 2.0D) / 10.0D));
        // right above or below it the camera is inside the beam, which would fill the whole picture
        alpha *= (float) Math.max(0.0D, Math.min(1.0D, (Math.sqrt(rx * rx + rz * rz) - 1.0D) / 3.0D));
        if (alpha <= 0.0F) {
            return;
        }
        float half = (float) Math.min(1.2D, Math.max(BEAM_HALF_WIDTH, distance * 0.002D)) * EnvoySettings.waypointBeamWidth;

        if (!matrices.sees(rx, ry, rz, half)) {
            return;
        }
        if (!beams) {
            beams = true;
            GlStateManager.disableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.disableCull();
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0); // additive turned every beam white against a bright sky
            GlStateManager.depthMask(false);
            GlStateManager.disableDepth();
            // plain GL immediate mode: one beam is 8 vertices, no buffer round trip
            GlStateManager.shadeModel(GL11.GL_SMOOTH); // a flat shade model left by another pass turns the fade into one colour (the last vertex: fully transparent)
            GL11.glBegin(GL11.GL_QUADS);
        }
        double top = ry + BEAM_HEIGHT;
        beamVertex(rx - half, ry, rz, r, g, b, alpha);
        beamVertex(rx + half, ry, rz, r, g, b, alpha);
        beamVertex(rx + half, top, rz, r, g, b, 0.0F);
        beamVertex(rx - half, top, rz, r, g, b, 0.0F);
        beamVertex(rx, ry, rz - half, r, g, b, alpha);
        beamVertex(rx, ry, rz + half, r, g, b, alpha);
        beamVertex(rx, top, rz + half, r, g, b, 0.0F);
        beamVertex(rx, top, rz - half, r, g, b, 0.0F);
    }

    private static void endBeams() {
        if (!beams) {
            return;
        }
        beams = false;
        GL11.glEnd();
        // the last vertex left the current colour fully transparent, and GlStateManager's cache still says white, so its color(1,1,1,1) below would do nothing
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);

        GlStateManager.enableDepth();
        GlStateManager.depthMask(true);
        GlStateManager.enableCull();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void renderBlockHighlight(double rx, double ry, double rz, int argb, float lineWidth) {
        float r = ((argb >> 16) & 0xFF) / 255.0F;
        float g = ((argb >> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;

        GlStateManager.pushMatrix();
        GlStateManager.translate(rx, ry, rz);
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
        GlStateManager.depthMask(false);
        GlStateManager.disableDepth();
        GL11.glLineWidth(lineWidth <= 0.0F ? 2.0F : lineWidth);

        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer worldRenderer = tessellator.getWorldRenderer();
        worldRenderer.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        edge(worldRenderer, 0, 0, 0, 1, 0, 0, r, g, b);
        edge(worldRenderer, 1, 0, 0, 1, 0, 1, r, g, b);
        edge(worldRenderer, 1, 0, 1, 0, 0, 1, r, g, b);
        edge(worldRenderer, 0, 0, 1, 0, 0, 0, r, g, b);
        edge(worldRenderer, 0, 1, 0, 1, 1, 0, r, g, b);
        edge(worldRenderer, 1, 1, 0, 1, 1, 1, r, g, b);
        edge(worldRenderer, 1, 1, 1, 0, 1, 1, r, g, b);
        edge(worldRenderer, 0, 1, 1, 0, 1, 0, r, g, b);
        edge(worldRenderer, 0, 0, 0, 0, 1, 0, r, g, b);
        edge(worldRenderer, 1, 0, 0, 1, 1, 0, r, g, b);
        edge(worldRenderer, 1, 0, 1, 1, 1, 1, r, g, b);
        edge(worldRenderer, 0, 0, 1, 0, 1, 1, r, g, b);
        tessellator.draw();

        GlStateManager.enableDepth();
        GlStateManager.depthMask(true);
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GL11.glLineWidth(1.0F);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.popMatrix();
    }

    private static void edge(WorldRenderer wr, double x1, double y1, double z1,
                             double x2, double y2, double z2, float r, float g, float b) {
        wr.pos(x1, y1, z1).color(r, g, b, 1.0F).endVertex();
        wr.pos(x2, y2, z2).color(r, g, b, 1.0F).endVertex();
    }

    private static final class ProjectedPoint {
        final double x, y;
        final boolean behind;
        ProjectedPoint(double x, double y, boolean behind) { this.x = x; this.y = y; this.behind = behind; }
    }

    private static final class MatrixSnapshot {
        final float[] model = new float[16];
        final float[] projection = new float[16];

        static MatrixSnapshot capture() {
            Projection.ensure();
            MatrixSnapshot result = new MatrixSnapshot();
            for (int i = 0; i < 16; i++) {
                result.model[i] = Projection.MODELVIEW.get(i);
                result.projection[i] = Projection.PROJECTION.get(i);
            }
            return result;
        }

        /** Any of a beam (this wide, from here up) inside the view: false when all its corners lie beyond one edge of the picture. */
        boolean sees(double x, double y, double z, double half) {
            int all = 31;
            for (int corner = 0; corner < 8 && all != 0; corner++) {
                float px = (float) (x + ((corner & 1) == 0 ? -half : half));
                float pz = (float) (z + ((corner & 2) == 0 ? -half : half));
                float py = (float) (y + ((corner & 4) == 0 ? 0 : BEAM_HEIGHT));
                float ex = model[0] * px + model[4] * py + model[8] * pz + model[12];
                float ey = model[1] * px + model[5] * py + model[9] * pz + model[13];
                float ez = model[2] * px + model[6] * py + model[10] * pz + model[14];
                float ew = model[3] * px + model[7] * py + model[11] * pz + model[15];
                float cx = projection[0] * ex + projection[4] * ey + projection[8] * ez + projection[12] * ew;
                float cy = projection[1] * ex + projection[5] * ey + projection[9] * ez + projection[13] * ew;
                float cw = projection[3] * ex + projection[7] * ey + projection[11] * ez + projection[15] * ew;
                all &= (cx < -cw ? 1 : 0) | (cx > cw ? 2 : 0) | (cy < -cw ? 4 : 0) | (cy > cw ? 8 : 0) | (cw <= 0.0F ? 16 : 0);
            }
            return all == 0;
        }

        ProjectedPoint toScreen(double x, double y, double z, ScaledResolution resolution) {
        float ex = model[0] * (float) x + model[4] * (float) y + model[8] * (float) z + model[12];
        float ey = model[1] * (float) x + model[5] * (float) y + model[9] * (float) z + model[13];
        float ez = model[2] * (float) x + model[6] * (float) y + model[10] * (float) z + model[14];
        float ew = model[3] * (float) x + model[7] * (float) y + model[11] * (float) z + model[15];

        float cx = projection[0] * ex + projection[4] * ey + projection[8] * ez + projection[12] * ew;
        float cy = projection[1] * ex + projection[5] * ey + projection[9] * ez + projection[13] * ew;
        float cw = projection[3] * ex + projection[7] * ey + projection[11] * ez + projection[15] * ew;

        if (Math.abs(cw) <= 1.0E-4F) {
            return null;
        }

        boolean behind = cw < 0.0F;
        float ndcX = cx / cw;
        float ndcY = cy / cw;
        if (behind) {
            // behind the camera: point the label towards where the waypoint is and park it on the screen edge
            ndcX = -ndcX;
            ndcY = -ndcY;
            float m = Math.max(Math.abs(ndcX), Math.abs(ndcY));
            if (m < 1.0E-4F) {
                ndcX = 0.0F;
                ndcY = -1.0F;
                m = 1.0F;
            }
            ndcX = ndcX / m * 10.0F;
            ndcY = ndcY / m * 10.0F;
        }
        double screenX = (ndcX + 1.0D) / 2.0D * resolution.getScaledWidth();
        double screenY = (1.0D - ndcY) / 2.0D * resolution.getScaledHeight();
        return new ProjectedPoint(screenX, screenY, behind);
        }
    }

    private static void setupOverlay(ScaledResolution resolution) {
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glOrtho(0.0D, resolution.getScaledWidth(), resolution.getScaledHeight(), 0.0D, -1.0D, 1.0D);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();

        GlStateManager.disableDepth();
        GlStateManager.disableLighting();
    }

    private static void cleanupOverlay() {
        GlStateManager.enableDepth();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();
    }
}
