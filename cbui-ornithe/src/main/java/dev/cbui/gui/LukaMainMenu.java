package dev.cbui.gui;

import dev.cbui.Cbui;
import dev.cbui.font.LukaFontRenderer;
import dev.cbui.font.Fonts;
import dev.cbui.render.Draw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiSelectWorld;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.Project;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;

/**
 * luka's title screen: a slowly turning panorama (blurred like the vanilla title screen), the luka logo with a ring that swings back and
 * forth, SINGLEPLAYER / MULTIPLAYER under it, a thin bar of text buttons along the top, a power icon at the top right (quit, two clicks)
 * and the usual footer. The layout,
 * logo, colours and animation follow luka's own look; the entries for this client's extras sit in the top bar next to OPTIONS.
 * Subclasses {@link GuiMainMenu} so other code that expects the title screen type keeps working; everything is drawn here.
 */
public class LukaMainMenu extends GuiMainMenu {
    // luka V2: one mark everywhere, the purple circle "L"
    private static final ResourceLocation MARK = new ResourceLocation("cbui", "logo_mark.png");
    private static final ResourceLocation[] PANORAMA = new ResourceLocation[6];
    static {
        for (int i = 0; i < 6; i++) PANORAMA[i] = new ResourceLocation("cbui", "panorama/" + i + ".png");
    }
    private static final int RED = 0xFF8942DA;
    private static final float RADIUS = 27;

    private static boolean introPlayed;

    private final List<Button> mainButtons = new ArrayList<>();
    private final List<Button> topButtons = new ArrayList<>();
    private net.minecraft.client.shader.Framebuffer panoramaImage, panoramaCopy;
    private long openedAt;
    private int panoramaTicks;
    private boolean intro;
    private boolean panoramaFailed;
    private static final String SEND_LOGS = "SEND LOGS";
    private float logsX, logsW;
    /** Screen pixels per GUI unit, and the middle column (logo, box, buttons) on a whole screen pixel; set by {@link #layout()}. */
    private int guiFactor = 1;
    private float centerX;
    /** Quitting takes a second click within 3 s; the first one turns the power icon red and says so. */
    private final TwoStep quitConfirm = new TwoStep();
    private static final String QUIT = "quit";

    @Override public void initGui() {
        try {
            openedAt = System.currentTimeMillis();
            intro = !introPlayed;
            panoramaImage = new net.minecraft.client.shader.Framebuffer(256, 256, false);
            panoramaCopy = new net.minecraft.client.shader.Framebuffer(256, 256, false);
            panoramaImage.setFramebufferFilter(9729);
            panoramaCopy.setFramebufferFilter(9729);

            mainButtons.clear();
            topButtons.clear();
            mainButtons.add(new Button("SINGLEPLAYER", () -> mc.displayGuiScreen(new GuiSelectWorld(this))));
            mainButtons.add(new Button("MULTIPLAYER", () -> mc.displayGuiScreen(new GuiMultiplayer(this))));
            topButtons.add(new Button("OPTIONS", () -> mc.displayGuiScreen(new GuiOptions(this, mc.gameSettings))));
            // one button for the luka menu (MODULES and MODS opened the same menu); MODS is a filter inside it
            topButtons.add(new Button("MODS", () -> mc.displayGuiScreen(new ModuleMenu(this))));
            if (dev.cbui.Release.SOCIAL) {
                if (dev.cbui.Release.COSMETICS) topButtons.add(new Button("COSMETICS", () -> mc.displayGuiScreen(new CosmeticsScreen(this))));
                topButtons.add(new Button("FRIENDS", () -> mc.displayGuiScreen(new FriendsScreen(this))));
            }
            if (classExists("dev.subframe.ReplayManagerScreen")) topButtons.add(new Button("REPLAYS", () -> openScreen("dev.subframe.ReplayManagerScreen")));
            layout();
        } catch (Throwable error) { fallback("initialization", error); }
    }

    private void layout() {
        // The GUI width is the window width divided by the GUI scale, rounded up, so width / 2 can sit up to a GUI unit right of
        // the window's middle and land between screen pixels. The column is placed on the window's middle pixel instead; the
        // box (140) and the buttons (100) are whole GUI units wide, so both edges of each land on whole screen pixels too.
        guiFactor = Math.max(1, new net.minecraft.client.gui.ScaledResolution(mc).getScaleFactor());
        centerX = mc.displayWidth > 0 ? (mc.displayWidth / 2) / (float) guiFactor : width / 2f;
        float bx = centerX - 50;
        mainButtons.get(0).set(bx, height / 2f + 5, 100, 12);
        mainButtons.get(1).set(bx, height / 2f + 24, 100, 12);
        LukaFontRenderer font = Fonts.regular();
        float limit = width - 40;
        float x = 124;
        for (int i = 0; i < topButtons.size(); i++) {
            Button b = topButtons.get(i);
            float w = font.getStringWidth(b.label) + 12;
            b.set(x, 6, w, 20);
            x += w + 2;
        }
        while (topButtons.size() > 3 && topButtons.get(topButtons.size() - 1).x + topButtons.get(topButtons.size() - 1).w > limit) topButtons.remove(topButtons.size() - 1);
    }

    @Override public void onGuiClosed() {
        try {
            if (panoramaImage != null) panoramaImage.deleteFramebuffer();
            if (panoramaCopy != null) panoramaCopy.deleteFramebuffer();
        } catch (Throwable ignored) { }
        panoramaImage = panoramaCopy = null;
    }

    @Override public void updateScreen() { panoramaTicks++; }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        // luka V2: the font is asked for once, before the first title screen is shown
        if (dev.cbui.config.GlobalOptions.uiFont < 0) { mc.displayGuiScreen(new FontChoiceScreen(this)); return; }
        if (FeedbackScreen.show(this)) return;
        try {
            long now = System.currentTimeMillis();
            float intro = this.intro ? Math.min(1f, (now - openedAt) / 750f) : 1f;
            float slide = intro * intro * (3 - 2 * intro);

            GlStateManager.disableAlpha();
            drawBackground(partialTicks);
            GlStateManager.enableAlpha();
            drawGradientRect(0, 0, width, height, 0x5FFFFFFF, 0x2FFFFFFF);
            drawGradientRect(0, 0, width, 160, 0xDF000000, 0);

            drawTopBar(mouseX, mouseY, now);

            Button multi = mainButtons.get(1);
            // float edges (drawRect would cut them to whole GUI units): the box keeps the same 20-unit margin on both sides of the buttons
            Draw.gradientH(centerX - 70, (int)(height / 2f - 80), centerX + 70, (int)(multi.y + multi.h + 14), 0x2F000000, 0x2F000000);
            for (Button b : mainButtons) b.drawGradient(mouseX, mouseY, now, guiFactor);
            drawLogo(now, slide);

            LukaFontRenderer small = Fonts.regular();
            String version = "luka " + displayVersion();
            small.drawStringWithShadow(version, 5, height - 14, 0x70FFFFFF);
            // SEND LOGS, bottom right: opens SendLogsScreen
            int logsText = small.getStringWidth(SEND_LOGS);
            logsW = logsText + 6;
            logsX = width - 5 - logsText - 3;
            boolean overLogs = Draw.inside(mouseX, mouseY, logsX, height - 17, logsW, 13);
            small.drawStringWithShadow(SEND_LOGS, width - 5 - logsText, height - 14, overLogs ? 0xFFD9C2FF : 0x90FFFFFF);
            // the notice is centred under the column; if it would touch the version or SEND LOGS it moves up one row
            String legal = "luka is not affiliated with Mojang or Microsoft.";
            float half = small.getStringWidth(legal) / 2f;
            boolean fits = centerX - half >= 5 + small.getStringWidth(version) + 8 && centerX + half <= logsX - 8;
            drawCentredOnPixels(small, legal, centerX, fits ? height - 14 : height - 26, 0x70FFFFFF, true, guiFactor);

            if (this.intro && now - openedAt < 400) drawRect(0, 0, width, height, ((int)(255 * (1f - (now - openedAt) / 400f)) << 24));
            if (this.intro && now - openedAt > 1200) introPlayed = true;
        } catch (Throwable error) { fallback("drawing", error); }
    }

    private void drawTopBar(int mouseX, int mouseY, long now) {
        boolean overTitle = mouseX < topButtons.get(0).x && mouseY < 30;
        GlStateManager.color(1, 1, 1, 1);
        Fonts.bold(15).drawString("luka", 8, 8, overTitle ? RED : 0xFFD9C2FF);
        for (Button b : topButtons) b.drawText(mouseX, mouseY, now);

        // account name, top right; a click opens the account switcher. While AccountLauncher reports progress or an error,
        // that text is shown in its place.
        String pending = dev.cbui.account.AccountLauncher.status;
        String shown = pending.isEmpty() ? mc.getSession().getUsername() : pending;
        LukaFontRenderer font = Fonts.regular();
        float shownW = font.getStringWidth(shown);
        float nameLeft = width - 35 - shownW;
        Button last = topButtons.get(topButtons.size() - 1);
        // no room between the last top button and the power icon: the name goes on a row under the bar, right-aligned,
        // so the account switcher can always be reached
        boolean inBar = last.x + last.w + 10 < nameLeft;
        if (!inBar) nameLeft = width - 7 - shownW;
        float nameTextY = inBar ? 11 : 31;
        nameX = nameLeft - 4;
        nameY = nameTextY - 7;
        nameW = shownW + 8;
        nameH = inBar ? 22 : 13;
        boolean overName = Draw.inside(mouseX, mouseY, nameX, nameY, nameW, nameH);
        font.drawStringWithShadow(shown, nameLeft, nameTextY, overName ? 0xFFD9C2FF : 0xFFFFFFFF);
        boolean overQuit = Draw.inside(mouseX, mouseY, width - 30, 7, 23, 17);
        boolean armed = quitConfirm.armed(QUIT);
        drawPower(width - 19.5f, 16, armed ? 0xFFFF5A6E : overQuit ? 0xFFFFFFFF : 0xFFBFBFBF);
        if (overQuit || armed) Draw.rect(width - 30, 25, width - 7, 26, armed ? 0xFFFF5A6E : RED);
        if (armed) {
            String hint = "Click again to quit";
            font.drawStringWithShadow(hint, width - 7 - font.getStringWidth(hint), inBar ? 30 : 44, 0xFFFF8A9A);
        }
    }

    /** A power symbol (a ring open at the top with a bar through the gap), drawn from small round dots so it needs no texture. */
    private static void drawPower(float cx, float cy, int color) {
        float r = 5.2f, dot = 0.85f;
        for (int deg = 40; deg <= 320; deg += 8) {
            double a = Math.toRadians(deg);
            float x = cx + (float) Math.sin(a) * r, y = cy - (float) Math.cos(a) * r;
            Draw.rounded(x - dot, y - dot, x + dot, y + dot, dot, color);
        }
        Draw.rounded(cx - dot, cy - r - 1.5f, cx + dot, cy + 0.5f, dot, color);
    }

    private void drawLogo(long now, float slide) {
        float x0 = centerX - RADIUS;
        float y0 = height / 2f - RADIUS - 35 * slide;
        // the same mark as the corner, the Mods menu and the launcher; it breathes slowly inside a soft purple halo
        float pulse = 0.5f - 0.5f * MathHelper.cos((now % 4000L) / 4000f * 2f * (float) Math.PI);
        float cx = x0 + RADIUS, cy = y0 + RADIUS;
        for (int i = 4; i >= 1; i--) {
            float r = RADIUS + i * 2.5f + pulse * 2f;
            Draw.rounded(cx - r, cy - r, cx + r, cy + r, r, ((int) ((3 + 3 * pulse) * (5 - i)) << 24) | 0x9E59FF);
        }
        float half = RADIUS * (1f + 0.03f * pulse);
        Draw.texture(MARK, cx - half, cy - half, half * 2, half * 2, 1f);
        if (slide < 1f) {
            float bx = centerX - 80, by = height - 40;
            Draw.rounded(bx, by, bx + 160, by + 10, 8, (((int)(255 * (1f - slide))) << 24) | (RED & 0xFFFFFF));
        }
    }

    // ---- background: the vanilla title screen's panorama + blur, with luka's own six pictures ----

    /** The title background drawn for a screen opened over the title, at that screen's size (made again if this screen
     *  was closed); {@link #releaseBackdrop} when that screen closes. */
    public void drawBackdrop(int w, int h, float partialTicks) {
        width = w;
        height = h;
        if (panoramaImage == null && !panoramaFailed) {
            try {
                panoramaImage = new net.minecraft.client.shader.Framebuffer(256, 256, false);
                panoramaCopy = new net.minecraft.client.shader.Framebuffer(256, 256, false);
                panoramaImage.setFramebufferFilter(9729);
                panoramaCopy.setFramebufferFilter(9729);
            } catch (Throwable error) { panoramaFailed = true; Cbui.reportOnce("menu panorama", error); }
        }
        drawBackground(partialTicks);
    }

    /** Only for its background, drawn behind the game's own menus. */
    public static LukaMainMenu forBackdrop(net.minecraft.client.Minecraft game) {
        LukaMainMenu menu = new LukaMainMenu();
        menu.mc = game;
        return menu;
    }

    /** The backdrop turns on: one tick. */
    public void tickBackdrop() { panoramaTicks++; }

    public void releaseBackdrop() {
        try {
            if (panoramaImage != null) panoramaImage.deleteFramebuffer();
            if (panoramaCopy != null) panoramaCopy.deleteFramebuffer();
        } catch (Throwable ignored) { }
        panoramaImage = panoramaCopy = null;
    }

    /** Backgrounds of six pictures each, taken in the game, and where each one starts (degrees). */
    private static final String[] SCENES = {"valley", "night", "snow", "canyon"};
    private static final float[] SCENE_YAW = {68f, 68f, 68f, 68f, 0f};
    private static final ResourceLocation[][] SCENE = new ResourceLocation[SCENES.length + 1][6];
    static {
        for (int n = 0; n < SCENES.length; n++)
            for (int i = 0; i < 6; i++) SCENE[n][i] = new ResourceLocation("cbui", "panorama/" + SCENES[n] + "_" + i + ".jpg");
        for (int i = 0; i < 6; i++) SCENE[SCENES.length][i] = new ResourceLocation("textures/gui/title/background/panorama_" + i + ".png");
    }
    private static boolean valleyFailed;

    private static String scene() {
        return dev.cbui.gui.onyx.OnyxOptions.text("titleScene", "valley").toLowerCase(java.util.Locale.ROOT);
    }

    /** The chosen set of pictures (the last one is Minecraft's own or the resource pack's), or -1 for the violet background. */
    private static int pictures() {
        String scene = scene();
        for (int n = 0; n < SCENES.length; n++) if (SCENES[n].equals(scene)) return valleyFailed ? -1 : n;
        return "violet".equals(scene) || valleyFailed ? -1 : "minecraft".equals(scene) ? SCENES.length : 0;
    }

    /** The scene, sharp and turning slowly: one draw per side, no blur passes. */
    private void drawScene(int scene, float partialTicks) {
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        GlStateManager.matrixMode(5889);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        Project.gluPerspective(72f, Math.max(1, mc.displayWidth) / (float) Math.max(1, mc.displayHeight), 0.05f, 10f);
        GlStateManager.matrixMode(5888);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.rotate(180f, 1f, 0f, 0f);
        GlStateManager.disableBlend();
        GlStateManager.disableAlpha();
        GlStateManager.disableCull();
        GlStateManager.disableDepth();
        GlStateManager.depthMask(false);
        // starts beside the sun and turns once in about ten minutes
        GlStateManager.rotate(4f, 1f, 0f, 0f);
        GlStateManager.rotate(SCENE_YAW[scene] - (panoramaTicks + partialTicks) * 0.03f, 0f, 1f, 0f);
        try {
            for (int face = 0; face < 6; face++) {
                GlStateManager.pushMatrix();
                if (face == 1) GlStateManager.rotate(90f, 0f, 1f, 0f);
                if (face == 2) GlStateManager.rotate(180f, 0f, 1f, 0f);
                if (face == 3) GlStateManager.rotate(-90f, 0f, 1f, 0f);
                if (face == 4) GlStateManager.rotate(90f, 1f, 0f, 0f);
                if (face == 5) GlStateManager.rotate(-90f, 1f, 0f, 0f);
                mc.getTextureManager().bindTexture(SCENE[scene][face]);
                wr.begin(7, DefaultVertexFormats.POSITION_TEX);
                double e = 1.001, a = scene < SCENES.length ? 1 / 1024.0 : 1 / 256.0, b = 1 - a; // a pixel in: the game's clamping mixes black into the very edge
                wr.pos(-e, -e, 1).tex(a, a).endVertex();
                wr.pos(e, -e, 1).tex(b, a).endVertex();
                wr.pos(e, e, 1).tex(b, b).endVertex();
                wr.pos(-e, e, 1).tex(a, b).endVertex();
                tessellator.draw();
                GlStateManager.popMatrix();
            }
        } finally {
            GlStateManager.matrixMode(5889);
            GlStateManager.popMatrix();
            GlStateManager.matrixMode(5888);
            GlStateManager.popMatrix();
            GlStateManager.depthMask(true);
            GlStateManager.enableCull();
            GlStateManager.enableBlend();
            GlStateManager.enableDepth();
        }
    }

    protected void drawBackground(float partialTicks) {
        int scene = pictures();
        if (scene >= 0) {
            try { drawScene(scene, partialTicks); return; }
            catch (Throwable error) { valleyFailed = true; Cbui.reportOnce("menu valley", error); }
        }
        if (!panoramaFailed) {
            try { renderSkybox(partialTicks); return; }
            catch (Throwable error) { panoramaFailed = true; Cbui.reportOnce("menu panorama", error); mc.getFramebuffer().bindFramebuffer(true); GlStateManager.viewport(0, 0, mc.displayWidth, mc.displayHeight); }
        }
        drawGradientRect(0, 0, width, height, 0xFF100C13, 0xFF211A29);
    }

    private void renderSkybox(float partialTicks) {
        panoramaImage.bindFramebuffer(true);
        drawPanorama(partialTicks);
        for (int i = 0; i < 7; i++) rotateAndBlur();
        mc.getFramebuffer().bindFramebuffer(true);
        GlStateManager.viewport(0, 0, mc.displayWidth, mc.displayHeight);
        panoramaImage.bindFramebufferTexture();
        GlStateManager.disableBlend();
        GlStateManager.color(1f, 1f, 1f, 1f);
        float f = width > height ? 120f / width : 120f / height;
        float f1 = height * f / 256f;
        float f2 = width * f / 256f;
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
        wr.pos(0, height, zLevel).tex(0.5f - f1, 0.5f + f2).color(1f, 1f, 1f, 1f).endVertex();
        wr.pos(width, height, zLevel).tex(0.5f - f1, 0.5f - f2).color(1f, 1f, 1f, 1f).endVertex();
        wr.pos(width, 0, zLevel).tex(0.5f + f1, 0.5f - f2).color(1f, 1f, 1f, 1f).endVertex();
        wr.pos(0, 0, zLevel).tex(0.5f + f1, 0.5f + f2).color(1f, 1f, 1f, 1f).endVertex();
        tessellator.draw();
        panoramaImage.unbindFramebufferTexture();
    }

    private void drawPanorama(float partialTicks) {
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        GlStateManager.matrixMode(5889);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        Project.gluPerspective(120f, 1f, 0.05f, 10f);
        GlStateManager.matrixMode(5888);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.rotate(180f, 1f, 0f, 0f);
        GlStateManager.rotate(90f, 0f, 0f, 1f);
        GlStateManager.enableBlend();
        GlStateManager.disableAlpha();
        GlStateManager.disableCull();
        GlStateManager.depthMask(false);
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        int passes = 8;
        for (int k = 0; k < passes * passes; k++) {
            GlStateManager.pushMatrix();
            float tx = ((float)(k % passes) / passes - 0.5f) / 64f;
            float ty = ((float)(k / passes) / passes - 0.5f) / 64f;
            GlStateManager.translate(tx, ty, 0f);
            GlStateManager.rotate(MathHelper.sin((panoramaTicks + partialTicks) / 400f) * 25f + 20f, 1f, 0f, 0f);
            GlStateManager.rotate(-(panoramaTicks + partialTicks) * 0.1f, 0f, 1f, 0f);
            for (int face = 0; face < 6; face++) {
                GlStateManager.pushMatrix();
                if (face == 1) GlStateManager.rotate(90f, 0f, 1f, 0f);
                if (face == 2) GlStateManager.rotate(180f, 0f, 1f, 0f);
                if (face == 3) GlStateManager.rotate(-90f, 0f, 1f, 0f);
                if (face == 4) GlStateManager.rotate(90f, 1f, 0f, 0f);
                if (face == 5) GlStateManager.rotate(-90f, 1f, 0f, 0f);
                mc.getTextureManager().bindTexture(PANORAMA[face]);
                wr.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
                int alpha = 255 / (k + 1);
                wr.pos(-1, -1, 1).tex(0, 0).color(255, 255, 255, alpha).endVertex();
                wr.pos(1, -1, 1).tex(1, 0).color(255, 255, 255, alpha).endVertex();
                wr.pos(1, 1, 1).tex(1, 1).color(255, 255, 255, alpha).endVertex();
                wr.pos(-1, 1, 1).tex(0, 1).color(255, 255, 255, alpha).endVertex();
                tessellator.draw();
                GlStateManager.popMatrix();
            }
            GlStateManager.popMatrix();
            GlStateManager.colorMask(true, true, true, false);
        }
        wr.setTranslation(0, 0, 0);
        GlStateManager.colorMask(true, true, true, true);
        GlStateManager.matrixMode(5889);
        GlStateManager.popMatrix();
        GlStateManager.matrixMode(5888);
        GlStateManager.popMatrix();
        GlStateManager.depthMask(true);
        GlStateManager.enableCull();
        GlStateManager.enableDepth();
    }

    private void rotateAndBlur() {
        // copy the picture so far, then blend the copy back over it, slightly shifted: the two framebuffers stand in for a copy of the screen
        panoramaCopy.bindFramebuffer(true);
        panoramaImage.bindFramebufferTexture();
        GlStateManager.disableBlend();
        GlStateManager.disableAlpha();
        GlStateManager.disableCull();
        GlStateManager.color(1f, 1f, 1f, 1f);
        Tessellator copyTessellator = Tessellator.getInstance();
        WorldRenderer copy = copyTessellator.getWorldRenderer();
        copy.begin(7, DefaultVertexFormats.POSITION_TEX);
        copy.pos(0, height, zLevel).tex(0f, 0f).endVertex();
        copy.pos(width, height, zLevel).tex(1f, 0f).endVertex();
        copy.pos(width, 0, zLevel).tex(1f, 1f).endVertex();
        copy.pos(0, 0, zLevel).tex(0f, 1f).endVertex();
        copyTessellator.draw();
        panoramaImage.unbindFramebufferTexture();
        panoramaImage.bindFramebuffer(true);
        panoramaCopy.bindFramebufferTexture();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.colorMask(true, true, true, false);
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
        GlStateManager.disableAlpha();
        int layers = 3;
        for (int j = 0; j < layers; j++) {
            float alpha = 1f / (j + 1);
            float shift = (float)(j - layers / 2) / 256f;
            wr.pos(width, height, zLevel).tex(0f + shift, 1f).color(1f, 1f, 1f, alpha).endVertex();
            wr.pos(width, 0, zLevel).tex(1f + shift, 1f).color(1f, 1f, 1f, alpha).endVertex();
            wr.pos(0, 0, zLevel).tex(1f + shift, 0f).color(1f, 1f, 1f, alpha).endVertex();
            wr.pos(0, height, zLevel).tex(0f + shift, 0f).color(1f, 1f, 1f, alpha).endVertex();
        }
        tessellator.draw();
        panoramaCopy.unbindFramebufferTexture();
        GlStateManager.enableCull();
        GlStateManager.enableAlpha();
        GlStateManager.colorMask(true, true, true, true);
    }

    // ---- input ----

    private float nameX, nameY, nameW, nameH;

    @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
        try {
            if (button != 0) return;
            if (nameW > 0 && Draw.inside(mouseX, mouseY, nameX, nameY, nameW, nameH)) { click(null); openAccounts(); return; }
            for (Button b : mainButtons) if (b.inside(mouseX, mouseY)) { click(b); return; }
            for (Button b : topButtons) if (b.inside(mouseX, mouseY)) { click(b); return; }
            if (Draw.inside(mouseX, mouseY, width - 30, 7, 23, 17)) { click(null); if (quitConfirm.click(QUIT)) mc.shutdown(); return; }
            if (logsW > 0 && Draw.inside(mouseX, mouseY, logsX, height - 17, logsW, 13)) { click(null); mc.displayGuiScreen(new SendLogsScreen(this)); }
        } catch (Throwable error) { fallback("mouse input", error); }
    }

    /** The launcher's account window does the picking and signing in; the in-game screen is only the fallback when there is no launcher. */
    protected void openAccounts() {
        if (dev.cbui.account.AccountLauncher.busy()) return;
        if (!dev.cbui.account.AccountLauncher.open()) mc.displayGuiScreen(new AccountScreen(this));
    }

    private void click(Button b) {
        mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.create(new ResourceLocation("gui.button.press"), 1.0f));
        if (b != null) b.action.run();
    }

    @Override protected void keyTyped(char typedChar, int keyCode) {
        // Escape does nothing here: the luka menu is the title screen
    }

    private void unusedKeyHook(int keyCode) {
        try { if (keyCode == -1) { Cbui.openVanillaMenuOnce(); mc.displayGuiScreen(new GuiMainMenu()); } }
        catch (Throwable error) { fallback("keyboard input", error); }
    }

    protected void fallback(String area, Throwable error) {
        Cbui.reportOnce("main-menu " + area, error);
        Cbui.openVanillaMenuOnce();
        mc.displayGuiScreen(new GuiMainMenu());
    }

    // ---- optional entries ----

    protected static boolean classExists(String name) {
        try { Class.forName(name, false, LukaMainMenu.class.getClassLoader()); return true; } catch (Throwable ignored) { return false; }
    }

    protected void openScreen(String name) {
        try {
            Class<?> type = Class.forName(name);
            Object instance = null;
            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                Class<?>[] p = constructor.getParameterTypes();
                if (p.length == 0) { constructor.setAccessible(true); instance = constructor.newInstance(); break; }
                if (p.length == 1 && GuiScreen.class.isAssignableFrom(p[0])) { constructor.setAccessible(true); instance = constructor.newInstance(this); break; }
            }
            if (!(instance instanceof GuiScreen)) throw new IllegalStateException(name + " has no supported GuiScreen constructor");
            mc.displayGuiScreen((GuiScreen)instance);
        } catch (Throwable error) { Cbui.reportOnce("optional screen " + name, error); }
    }


    /**
     * Draws {@code text} centred on {@code centre} with its left edge on a whole screen pixel ({@code factor} = screen pixels per
     * GUI unit). Minecraft's font counts an empty column after the last letter in its string width (one GUI unit times the
     * font's own scale, which is lineHeight / 9); that column is left out, so the visible letters are what gets centred.
     * The fraction is applied as a matrix shift because the Minecraft-font path rounds its x to whole GUI units.
     */
    private static void drawCentredOnPixels(LukaFontRenderer font, String text, float centre, float y, int color, boolean shadow, int factor) {
        int ink = font.getStringWidth(text);
        if (LukaFontRenderer.minecraft) ink -= Math.max(1, font.lineHeight() / 9);
        float left = (Math.round(centre * factor) - ink * factor / 2) / (float) factor;
        GlStateManager.pushMatrix();
        GlStateManager.translate(left, 0f, 0f);
        try {
            if (shadow) font.drawStringWithShadow(text, 0, y, color);
            else font.drawString(text, 0, y, color);
        } finally {
            GlStateManager.popMatrix();
        }
    }

    /** One clickable label: either a dark gradient bar or a plain text entry for the top bar. */
    private static final class Button {
        final String label;
        final Runnable action;
        float x, y, w, h;
        private float hover;
        private long lastFrame;

        Button(String label, Runnable action) { this.label = label; this.action = action; }

        void set(float x, float y, float w, float h) { this.x = x; this.y = y; this.w = w; this.h = h; }
        boolean inside(int mx, int my) { return mx >= x && mx < x + w && my >= y && my < y + h; }

        private void fade(boolean over, long now) {
            float dt = lastFrame == 0 ? 0 : Math.min(100, now - lastFrame) / 150f;
            lastFrame = now;
            hover = over ? Math.min(1f, hover + dt) : Math.max(0f, hover - dt);
        }

        void drawGradient(int mx, int my, long now, int factor) {
            fade(inside(mx, my), now);
            int left = Draw.lerpColor(0xFF262626, 0xFF7550A0, hover);
            int mid = Draw.lerpColor(0xFF2A2A2A, 0xFF7A55A5, hover);
            int right = Draw.lerpColor(0xFF323232, 0xFF8C64B9, hover);
            Draw.gradientH(x, y, x + w / 2f, y + h, left, mid);
            Draw.gradientH(x + w / 2f, y, x + w, y + h, mid, right);
            drawCentredOnPixels(Fonts.regular(), label, x + w / 2f, y + 0.5f, 0xFFFFFFFF, false, factor);
        }

        void drawText(int mx, int my, long now) {
            fade(inside(mx, my), now);
            LukaFontRenderer font = Fonts.regular();
            font.drawCentered(label, x + w / 2f, y + 6, Draw.lerpColor(0xFFFFFFFF, RED, hover));
            if (hover > 0.01f) Draw.rect(x + 4, y + 17, x + w - 4, y + 18, (((int)(255 * hover)) << 24) | (RED & 0xFFFFFF));
        }
    }

  /** The luka release the launcher installed (its update list), else the number this build was made with. */
  protected static String displayVersion() {
    String v = dev.cbui.report.LogSender.lukaVersion();
    return v.isEmpty() ? Cbui.VERSION : v;
  }
}
