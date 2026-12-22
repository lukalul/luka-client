package dev.envoy.render;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/**
 * The drawing state everything Envoy draws in the world starts from and leaves behind. After the world pass the game has
 * lighting, fog, colour material, logic operations and the light map's texture units off anyway, so nothing is read back
 * and restored: a question to the driver makes the game wait until all of the frame so far is worked off (a dozen of them
 * took an eighth of the frame rate). Every value goes to the driver and to the game's own notes about it, so the two agree
 * even when another mod changed one of them behind the game's back.
 */
public final class LightmapGuard {
    private LightmapGuard() { }

    public static void begin() {
        GlStateManager.disableLighting(); GL11.glDisable(GL11.GL_LIGHTING);
        GlStateManager.disableFog(); GL11.glDisable(GL11.GL_FOG);
        GlStateManager.disableColorMaterial(); GL11.glDisable(GL11.GL_COLOR_MATERIAL);
        GlStateManager.disableColorLogic(); GL11.glDisable(GL11.GL_COLOR_LOGIC_OP);
        for (int unit = 2; unit > 0; unit--) {
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit + unit);
            GlStateManager.disableTexture2D(); GL11.glDisable(GL11.GL_TEXTURE_2D);
        }
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_MODULATE);
        GL11.glColorMask(true, true, true, true);
        blending();
        GlStateManager.color(1, 1, 1, 1);
    }

    public static void end() {
        // the overlay comes next: with lighting on, hearts, food and hotbar are dark whenever no hand is drawn in between
        GlStateManager.disableLighting(); GL11.glDisable(GL11.GL_LIGHTING);
        blending();
    }

    private static void blending() {
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1F); GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
    }
}
