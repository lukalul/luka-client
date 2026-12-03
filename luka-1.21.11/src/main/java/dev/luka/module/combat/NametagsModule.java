package dev.luka.module.combat;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.LivingEntity;

/**
 * Card "Nametags": restyles the labels the game draws over entities (EntityRenderer.submitNameDisplay and
 * SubmitNodeCollection.submitNameTag): hide all, draw range, size, vertical shift, text shadow, box colour, blocked by walls,
 * and your own name in third person. While off nothing here runs and labels stay vanilla.
 */
public final class NametagsModule extends Module {
    private final Setting.Toggle hideAll = add(new Setting.Toggle("Hide all nametags", false, ""));
    private final Setting.Slider range = add(new Setting.Slider("Draw range", 64, 1, 64, 1, "Labels further away than this many blocks are skipped"));
    private final Setting.Slider size = add(new Setting.Slider("Size", 1, 0.25f, 3, 0.05f, "1 is the vanilla size"));
    private final Setting.Slider shift = add(new Setting.Slider("Vertical shift", 0, -10, 10, 0.25f,
            "Moves the label up (positive) or down, in label pixels"));
    private final Setting.Toggle shadow = add(new Setting.Toggle("Shadow under letters", false, ""));
    private final Setting.Toggle ownName = add(new Setting.Toggle("Show my own name", true, "Your name over your head in third person"));
    private final Setting.Toggle walls = add(new Setting.Toggle("Blocked by walls", true, "Blocks in front of a label hide it"));
    private final Setting.Toggle box = add(new Setting.Toggle("Box behind name", true, ""));
    private final Setting.Color boxColour = add(new Setting.Color("Box colour", 0x3F000000, ""));
    private final Setting.Color nameColour = add(new Setting.Color("Name colour", 0xFFFFFFFF, ""));
    private final Setting.Toggle forceColour = add(new Setting.Toggle("Force this colour", false, "Use Name colour even where the name has its own colours (ranks, teams)"));
    private final Setting.Toggle f1Players = add(Setting.grouped("With HUD hidden (F1)", new Setting.Toggle("Hide players' names", true, "While F1 hides the HUD (vanilla keeps team members' names)")));
    private final Setting.Toggle f1Stands = add(Setting.grouped("With HUD hidden (F1)", new Setting.Toggle("Hide armor stand names", true, "While F1 hides the HUD: holograms too")));
    private final Setting.Toggle f1Others = add(Setting.grouped("With HUD hidden (F1)", new Setting.Toggle("Hide mob and other names", true, "While F1 hides the HUD, named mobs and other labels are hidden too")));

    private static NametagsModule instance;

    public NametagsModule() {
        super("Nametags", "VISUALS", "Restyle the names over players and mobs", true);
        instance = this;
    }

    private static NametagsModule active() {
        NametagsModule m = instance;
        return m != null && m.enabled() ? m : null;
    }

    /** EntityRenderer.submitNameDisplay HEAD: true skips the label. */
    public static boolean skip(EntityRenderState state) {
        NametagsModule m = active();
        if (m == null || state == null) return false;
        if (m.hideAll.on()) return true;
        if (m.mc.options.hideGui && m.hideWithF1(state)) return true;
        double r = m.range.get();
        return state.distanceToCameraSq > r * r;
    }

    /** LivingEntityRenderer.shouldShowName RETURN: may turn on the label of the local player in third person. */
    public static boolean ownLabel(LivingEntity entity, boolean vanilla) {
        if (vanilla) return true;
        NametagsModule m = active();
        if (m == null || !m.ownName.on() || entity == null) return false;
        var mc = m.mc;
        if (entity != mc.player || entity != mc.getCameraEntity()) return false;
        if (mc.options.getCameraType().isFirstPerson() || mc.options.hideGui) return false;
        return !entity.isInvisible() && !entity.isVehicle();
    }

    /** The F1 switches were named "F1: hide ..." before 2026-11-28 (now 1.8.9's names). */
    @Override
    public void migrate(com.google.gson.JsonObject saved) {
        String[][] renamed = {{"F1: hide players' names", "Hide players' names"}, {"F1: hide armour stand names", "Hide armor stand names"},
            {"F1: hide mob and other names", "Hide mob and other names"}};
        for (String[] r : renamed) {
            com.google.gson.JsonElement v = saved.get(r[0]);
            Setting<?> now = setting(r[1]);
            if (v != null && !saved.has(r[1]) && now instanceof Setting.Toggle t) t.set(v.getAsBoolean());
        }
    }

    public static float scale() {
        NametagsModule m = active();
        return m == null ? 1f : m.size.get();
    }

    /** Label pixels to move the label up. */
    public static float shift() {
        NametagsModule m = active();
        return m == null ? 0f : m.shift.get();
    }

    public static boolean shadow(boolean vanilla) {
        NametagsModule m = active();
        return m == null ? vanilla : m.shadow.on();
    }

    /** The label's box colour; vanilla passes 0 for the text-only parts, which stay 0. */
    public static int box(int vanilla) {
        NametagsModule m = active();
        if (m == null || vanilla == 0) return vanilla;
        return m.box.on() ? m.boxColour.get() : 0;
    }

    /** True when the see-through part of a label must be depth-tested like the rest. */
    public static boolean blockedByWalls() {
        NametagsModule m = active();
        return m != null && m.walls.on();
    }

    /** F1 is on: true when labels of this kind are hidden (every label, whatever vanilla would do). */
    private boolean hideWithF1(EntityRenderState state) {
        if (state instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState) return f1Players.on();
        if (state instanceof net.minecraft.client.renderer.entity.state.ArmorStandRenderState) return f1Stands.on();
        return f1Others.on();
    }

    /** LivingEntityRenderer.shouldShowName, with F1 on: true keeps vanilla's hiding for this kind of entity. */
    public static boolean hideWithF1(net.minecraft.world.entity.LivingEntity entity) {
        NametagsModule m = active();
        if (m == null) return true;
        if (entity instanceof net.minecraft.world.entity.player.Player) return m.f1Players.on();
        if (entity instanceof net.minecraft.world.entity.decoration.ArmorStand) return m.f1Stands.on();
        return m.f1Others.on();
    }

    /** The label's base text colour: Name colour's red, green and blue with vanilla's opacity (the see-through part is faint). */
    public static int textColour(int vanilla) {
        NametagsModule m = active();
        if (m == null) return vanilla;
        int c = m.nameColour.get();
        int alpha = ((vanilla >>> 24) * (c >>> 24)) / 255;
        return alpha << 24 | (c & 0xFFFFFF);
    }

    /** With "Force this colour", the text's own colours are taken out so Name colour applies everywhere. */
    public static net.minecraft.util.FormattedCharSequence text(net.minecraft.util.FormattedCharSequence vanilla) {
        NametagsModule m = active();
        if (m == null || !m.forceColour.on() || vanilla == null) return vanilla;
        return sink -> vanilla.accept((i, style, cp) -> sink.accept(i, style.withColor((net.minecraft.network.chat.TextColor) null), cp));
    }
}
