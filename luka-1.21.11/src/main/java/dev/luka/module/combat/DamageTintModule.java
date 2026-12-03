package dev.luka.module.combat;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import com.mojang.blaze3d.platform.NativeImage;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Recolours the red overlay a mob or player gets while it is hurt or dying. The game takes that colour from a 16x16 overlay
 * texture (rows 0-7 are "hurt"; vanilla uses row 3, red at 30 %). luka repaints those rows: row 3 regular hits, row 0 critical
 * hits, row 1 hits while blocking, and each column a step of the fade (column 0 full strength). The overlay coordinates of each
 * entity are then pointed at the right row and column. With the default settings the picture is the game's own.
 */
public final class DamageTintModule extends Module {
    /** The flash the game paints by itself (red, about 30 %). */
    public static final int GAME_FLASH = 0x4DFF0000;
    static final int REGULAR = 0, CRITICAL = 1, BLOCKED = 2;
    private static final int ROW_REGULAR = 3, ROW_CRITICAL = 0, ROW_BLOCKED = 1;
    private static final int VANILLA_PIXEL = 0xB2FF0000;

    private final Setting.Color colour = add(new Setting.Color("Hurt overlay colour", GAME_FLASH,
            "Tint on a mob or player taking damage; alpha sets strength"));
    private final Setting.Toggle fade = add(new Setting.Toggle("Fade the overlay", false, "Let the tint die away instead of cutting off"));
    private final Setting.Slider fadeTicks = add(new Setting.Slider("Fade length (ticks)", 10, 1, 10, 1,
            "Over how many final ticks of the hurt animation the tint fades"));
    private final Setting.Toggle fadeOnDeath = add(new Setting.Toggle("Fade on death too", false,
            "Also fade the tint while an entity is dying (needs Fade the overlay)"));
    private final Setting.Toggle byKind = add(new Setting.Toggle("Colour by hit kind", false, "Pick the tint from how the hit landed"));
    private final Setting.Color regular = add(new Setting.Color("Regular hit", GAME_FLASH, "Tint for ordinary hits and anything not recognised"));
    private final Setting.Color critical = add(new Setting.Color("Critical hit", 0x66CFA62B, "Tint when the hit threw critical sparkles"));
    private final Setting.Color blocked = add(new Setting.Color("Hit while blocking", 0x99000000, "Tint for a player struck while blocking"));

    private static DamageTintModule instance;
    /** entity id -> (tick << 2 | kind) of its last hurt; and entity id -> tick of its last critical-hit sparkles. */
    private final Int2LongOpenHashMap hurts = new Int2LongOpenHashMap(), crits = new Int2LongOpenHashMap();
    private long ticks;
    private String painted = "";

    public DamageTintModule() {
        super("DamageTint", "VISUALS", "Colour of the hurt flash on entities", true);
        instance = this;
    }

    static DamageTintModule active() {
        DamageTintModule m = instance;
        return m != null && m.enabled() ? m : null;
    }

    @Override
    public void tick() {
        ticks++;
        if (ticks % 200 == 0) {
            hurts.int2LongEntrySet().removeIf(e -> ticks - (e.getLongValue() >> 2) > 100);
            crits.int2LongEntrySet().removeIf(e -> ticks - e.getLongValue() > 100);
        }
        try {
            repaint();
        } catch (Throwable t) {
            Luka.report("damage tint texture", t);
        }
    }

    @Override
    protected void onDisable() {
        hurts.clear();
        crits.clear();
    }

    // ---------------------------------------------------------------- the overlay texture

    private void repaint() {
        if (mc.gameRenderer == null) return;
        boolean on = enabled();
        String want = on ? colour.get() + "/" + byKind.on() + "/" + regular.get() + "/" + critical.get() + "/" + blocked.get() : "vanilla";
        if (want.equals(painted)) return;
        OverlayTexture overlay = mc.gameRenderer.overlayTexture();
        if (!(overlay instanceof OverlayTextureAccess access)) return;
        DynamicTexture texture = access.luka$texture();
        NativeImage pixels = texture == null ? null : texture.getPixels();
        if (pixels == null) return;
        for (int v = 0; v < 8; v++) {
            int argb = !on ? -1 : !byKind.on() ? colour.get() : v == ROW_CRITICAL ? critical.get() : v == ROW_BLOCKED ? blocked.get()
                    : v == ROW_REGULAR ? regular.get() : regular.get();
            for (int u = 0; u < 16; u++) {
                pixels.setPixel(u, v, argb == -1 ? VANILLA_PIXEL : pixel(argb, 1f - Math.min(u, 15) / 15f));
            }
        }
        texture.upload();
        painted = want;
    }

    /** The overlay pixel for a luka colour: the shader keeps (pixel alpha) of the model's own colour. */
    private static int pixel(int argb, float strength) {
        int a = Math.round((argb >>> 24) * strength);
        return (255 - a) << 24 | (argb & 0xFFFFFF);
    }

    // ---------------------------------------------------------------- per entity

    /** LivingEntityRenderer.render TAIL. */
    public static void extract(LivingEntity entity, LivingEntityRenderState state, float partial) {
        if (!(state instanceof TintState tint)) return;
        DamageTintModule m = active();
        if (m == null || entity == null) {
            tint.luka$setTint(REGULAR, 1f);
            return;
        }
        try {
            tint.luka$setTint(m.kindOf(entity), m.strength(entity, partial));
        } catch (Throwable t) {
            tint.luka$setTint(REGULAR, 1f);
            Luka.report("damage tint extract", t);
        }
    }

    /** LivingEntityRenderer.getOverlayCoords RETURN: the overlay coords to use, or the vanilla ones. */
    public static int overlay(LivingEntityRenderState state, int vanilla) {
        DamageTintModule m = active();
        if (m == null || state == null || !state.hasRedOverlay || !(state instanceof TintState tint)) return vanilla;
        int kind = m.byKind.on() ? tint.luka$tintKind() : REGULAR;
        int v = kind == CRITICAL ? ROW_CRITICAL : kind == BLOCKED ? ROW_BLOCKED : ROW_REGULAR;
        int u = Math.round((1f - clamp(tint.luka$tintStrength())) * 15f);
        return OverlayTexture.pack(u, v);
    }

    private int kindOf(LivingEntity entity) {
        long rec = hurts.getOrDefault(entity.getId(), -1L);
        return rec < 0 ? REGULAR : (int) (rec & 3);
    }

    private float strength(LivingEntity entity, float partial) {
        if (!fade.on()) return 1f;
        float length = Math.max(1f, fadeTicks.get());
        if (entity.deathTime > 0) {
            if (!fadeOnDeath.on()) return 1f;
            return clamp(1f - Math.max(0f, entity.deathTime - 1 + partial) / length);
        }
        return clamp((entity.hurtTime - partial) / length);
    }

    private static float clamp(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }

    // ---------------------------------------------------------------- packets (main thread)

    /** After ClientPacketListener handled a damage event. */
    public static void damaged(Entity entity) {
        DamageTintModule m = active();
        if (m == null || !(entity instanceof LivingEntity)) return;
        int kind = REGULAR;
        if (entity instanceof Player p && p.isBlocking()) kind = BLOCKED;
        else if (m.ticks - m.crits.getOrDefault(entity.getId(), -100L) <= 1) kind = CRITICAL;
        m.hurts.put(entity.getId(), m.ticks << 2 | kind);
    }

    /** After ClientPacketListener handled an animate packet with critical-hit sparkles. */
    public static void critical(Entity entity) {
        DamageTintModule m = active();
        if (m == null || !(entity instanceof LivingEntity living)) return;
        int id = entity.getId();
        m.crits.put(id, m.ticks);
        long rec = m.hurts.getOrDefault(id, -1L);
        if (rec >= 0 && living.hurtTime > 0 && (rec & 3) != BLOCKED && m.ticks - (rec >> 2) <= 1) {
            m.hurts.put(id, (rec >> 2) << 2 | CRITICAL);
        }
    }

    /** Implemented by a mixin on OverlayTexture. */
    public interface OverlayTextureAccess {
        DynamicTexture luka$texture();
    }
}
