package dev.luka.module.online;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.luka.Luka;
import dev.luka.gui.Tex;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/** The small luka mark left of a luka player's nametag, in the launcher logo's purple (#9655F5), no badge behind it. */
public final class RankIcon {
    /** The mark scaled down cleanly for nametag size (40 x 40, white on transparent, tinted when drawn). */
    static final String LOGO = "logo_white_40.png";
    private static final int LOGO_SIZE = 40;
    /** The launcher logo's purple. */
    static final int PURPLE = 0x9655F5;

    private RankIcon() { }

    /** The mark tinted with a colour (0xRRGGBB) in a screen, size x size at (x, y). */
    public static void blit(GuiGraphics g, int x, int y, int size, int rgb, float alpha) {
        Identifier id = Tex.get(LOGO);
        if (id == null) return;
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255)));
        g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, 0f, 0f, size, size, LOGO_SIZE, LOGO_SIZE, LOGO_SIZE, LOGO_SIZE, a << 24 | rgb & 0xFFFFFF);
    }

    /** Whether this render state is another player who uses luka (and the icons are on). */
    static boolean wanted(EntityRenderState state) {
        if (!(state instanceof AvatarRenderState avatar) || state.nameTag == null) return false;
        LukaOnlineModule module = LukaOnlineModule.get();
        if (module == null || !module.enabled() || !module.showIcons() || !LukaNet.connected()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        Entity e = mc.level.getEntity(avatar.id);
        if (!(e instanceof Player)) return false; // mannequins are avatars too
        UUID id = e.getUUID();
        return LukaNet.info(id) != null;
    }

    /**
     * Called from EntityRenderer.submitNameDisplay just before the name line is submitted (the pose already holds the
     * score line's shift). Builds the same transform vanilla's submitNameTag does (attachment + 0.5 up, facing the
     * camera, 0.025 scale) and submits a 10 x 10 quad ending 1 unit left of the text, from y = offset - 1 (the text
     * background's height). Two passes like the name: a faint see-through one and the solid one; sneaking players
     * (discrete) only get the faint solid one, as vanilla does with their name.
     */
    public static void submit(EntityRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera, int offset) {
        try {
            if (state.nameTagAttachment == null || camera == null || !wanted(state)) return;
            Identifier id = Tex.get(LOGO);
            if (id == null) return;
            float x0 = -Minecraft.getInstance().font.width(state.nameTag) / 2f - 11f, y0 = offset - 1f;
            pose.pushPose();
            pose.translate(state.nameTagAttachment.x, state.nameTagAttachment.y + 0.5, state.nameTagAttachment.z);
            pose.mulPose(camera.orientation);
            pose.scale(0.025f, -0.025f, 0.025f);
            int light = state.lightCoords;
            int faint = 0x59 << 24 | PURPLE, solid = 0xFF << 24 | PURPLE;
            if (state.isDiscrete) {
                collector.submitCustomGeometry(pose, RenderTypes.text(id), (p, vc) -> quad(p, vc, x0, y0, faint, light));
            } else {
                int lit = LightTexture.lightCoordsWithEmission(light, 2);
                collector.submitCustomGeometry(pose, RenderTypes.text(id), (p, vc) -> quad(p, vc, x0, y0, solid, lit));
                collector.submitCustomGeometry(pose, RenderTypes.textSeeThrough(id), (p, vc) -> quad(p, vc, x0, y0, faint, light));
            }
            pose.popPose();
        } catch (Throwable t) {
            Luka.report("nametag luka icon", t);
        }
    }

    private static void quad(PoseStack.Pose p, VertexConsumer vc, float x0, float y0, int argb, int light) {
        float x1 = x0 + 10f, y1 = y0 + 10f;
        vc.addVertex(p, x0, y0, 0f).setColor(argb).setUv(0f, 0f).setLight(light);
        vc.addVertex(p, x0, y1, 0f).setColor(argb).setUv(0f, 1f).setLight(light);
        vc.addVertex(p, x1, y1, 0f).setColor(argb).setUv(1f, 1f).setLight(light);
        vc.addVertex(p, x1, y0, 0f).setColor(argb).setUv(1f, 0f).setLight(light);
    }
}
