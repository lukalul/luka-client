package dev.luka.module.combat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.hurtingprojectile.Fireball;
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Hitboxes as on 1.8.9: they take the place of the game's F3+B boxes while the module is on. Every entity falls in one of
 * 13 groups (Default, Other players, You, Creatures, Hostile mobs, Thrown items, Arrows, Fireballs, Wither skulls, Hanging
 * entities, Armour stands, Dropped items, Experience orbs); each group follows Default unless "Use own visibility" / "Use own
 * look" is on. Visibility: Always, When toggled (the game's F3+B switch; the luka key flips it), When aimed at, Never. A look
 * is the line pattern (solid or dashed), fill, edges, eye line and look line with their colours (normal, aimed at, hit
 * cooldown) and widths; those sit behind MORE OPTIONS. Drawn as gizmos (the primitives F3+B uses), emitted once per frame from
 * DebugRenderer.emitGizmos; entities outside the camera's view are skipped before anything is built.
 */
public final class HitboxesModule extends Module {
    static final String ALWAYS = "Always", WHEN_TOGGLED = "When toggled", WHEN_AIMED = "When aimed at", NEVER = "Never";
    static final String SOLID = "Solid", DASHED = "Dashed";
    private static final double RANGE = 64, LOOK_LENGTH = 2.0, MAX_BOX = 16.0, DASH_UNIT = 0.05, FULL_WIDTH_RANGE = 4.0;
    private static final String ALL = "All entities";

    static final int DEFAULT = 0, OTHER_PLAYERS = 1, YOU = 2, CREATURES = 3, HOSTILE = 4, THROWN = 5, ARROWS = 6, FIREBALLS = 7,
            WITHER_SKULLS = 8, HANGING = 9, ARMOUR_STANDS = 10, DROPPED_ITEMS = 11, XP_ORBS = 12;

    private final Setting.Key flipKey = add(Setting.grouped(ALL, new Setting.Key("Flip hitboxes", 0,
            "Turns the game's F3+B hitboxes on or off (what \"When toggled\" follows)")));
    private final Setting.Toggle hideWithHud = add(Setting.grouped(ALL, new Setting.Toggle("Hide when HUD is hidden", true, "No hitboxes while F1 hides the HUD")));
    private final Setting.Toggle shrinkFar = add(Setting.grouped(ALL, new Setting.Toggle("Shrink lines far away", true,
            "Lines beyond about 4 blocks get thinner, down to 1 pixel")));
    private final Setting.Toggle reachMargin = add(Setting.grouped(ALL, new Setting.Toggle("Include reach margin", true, "Grow boxes to the area attacks really hit")));
    private final Setting.Toggle through = add(Setting.grouped(ALL, new Setting.Toggle("Show through blocks", false, "Draw boxes on top of everything")));
    private final Setting.Toggle dynamicColour = add(Setting.grouped(ALL, new Setting.Toggle("Dynamic colour", false,
            "Boxes you can reach take the reach colour; hit ones flash")));
    private final Setting.Color reachColour = add(Setting.grouped(ALL, new Setting.Color("In reach colour", 0xFF55FF55,
            "Box colour of players and mobs within your attack reach")));
    private final Setting.Color hitColour = add(Setting.grouped(ALL, new Setting.Color("Hit colour", 0xFFFF5555,
            "Box colour right after you hit it, fading back over 0.3 s")));

    /** The settings of one group. Default holds the values the others follow unless their own switch is on. */
    static final class Group {
        final String title;
        Setting.Toggle ownVisibility, ownLook, stuckArrows;
        Setting.Choice visibility, pattern;
        Setting.Slider dash, edgeWidth, eyeWidth, lookWidth;
        Setting.Toggle throughModel, aimedColours, hitColours, fill, edges, eye, look;
        Setting.Color fillColour, fillAimed, fillHit, edgeColour, edgeAimed, edgeHit, eyeColour, eyeAimed, eyeHit, lookColour, lookAimed, lookHit;

        Group(String title) { this.title = title; }

        boolean anyPart() { return fill.on() || edges.on() || eye.on() || look.on(); }

        /** Colour for the state: 0 normal, 1 aimed at, 2 hit cooldown. */
        static int pick(Setting.Color normal, Setting.Color aimed, Setting.Color hit, int state) {
            return state == 2 ? hit.get() : state == 1 ? aimed.get() : normal.get();
        }
    }

    final Group[] groups = {
        group("Default", true, false), group("Other players", false, false), group("You", false, false),
        group("Creatures", false, false), group("Hostile mobs", false, false), group("Thrown items", false, false),
        group("Arrows", false, true), group("Fireballs", false, false), group("Wither skulls", false, false),
        group("Hanging entities", false, false), group("Armour stands", false, false), group("Dropped items", false, false),
        group("Experience orbs", false, false),
    };

    private static HitboxesModule instance;
    private Frustum frustum;

    public HitboxesModule() {
        super("Hitboxes", "VISUALS", "Configurable entity hitboxes that replace F3+B", false);
        instance = this;
        // the main colours unfolded: what "change the hitbox colour" means to most players
        groups[DEFAULT].edgeColour.markBasic();
        groups[DEFAULT].lookColour.markBasic();
    }

    // ---------------------------------------------------------------- Dynamic colour: your recent hits

    private static final long HIT_FLASH_NANOS = 300_000_000L;
    private static final int HITS = 8;
    /** Entity ids you hit and when (System.nanoTime), a small ring; looked up per drawn box with no allocation. */
    private static final int[] hitIds = new int[HITS];
    private static final long[] hitAt = new long[HITS];
    private static int hitNext;
    private static long lastHit;

    /** Your melee attack (InfoHooks.attack, render thread). */
    public static void attacked(Entity target) {
        long now = System.nanoTime();
        lastHit = now;
        int id = target.getId();
        for (int i = 0; i < HITS; i++) {
            if (hitAt[i] != 0 && hitIds[i] == id) { hitAt[i] = now; return; }
        }
        hitIds[hitNext] = id;
        hitAt[hitNext] = now;
        hitNext = (hitNext + 1) % HITS;
    }

    /** 1 right after you hit the entity, fading to 0 over 300 ms. */
    private static float hitFlash(int id, long now) {
        if (now - lastHit >= HIT_FLASH_NANOS) return 0f;
        for (int i = 0; i < HITS; i++) {
            if (hitAt[i] == 0 || hitIds[i] != id) continue;
            long age = now - hitAt[i];
            return age < HIT_FLASH_NANOS ? 1f - (float) age / HIT_FLASH_NANOS : 0f;
        }
        return 0f;
    }

    /** a toward b by t (0..1), per ARGB channel. */
    private static int mix(int a, int b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f) return b;
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int ca = (a >>> shift) & 0xFF, cb = (b >>> shift) & 0xFF;
            out |= (Math.round(ca + (cb - ca) * t) & 0xFF) << shift;
        }
        return out;
    }

    // per frame, for the reach test (no allocation per entity)
    private double eyeX, eyeY, eyeZ, reachMin, reachMax;
    private long frameNanos;
    private boolean dynamicFrame;

    /** Rig: boxes drawn in the in-reach colour / flashing in the last frame, and the edge colour of the last flashing box. */
    public static int rigReach, rigFlash, rigColour;
    private int countReach, countFlash;

    /** The box colour with Dynamic colour: base (or the in-reach colour), mixed toward the hit colour while it flashes. */
    private int dynamic(int base, boolean reachable, float flash) {
        int c = reachable ? reachColour.get() : base;
        return flash > 0f ? mix(c, hitColour.get(), flash) : c;
    }

    /** Vanilla's attack range test (AttackRange.isInRange): eye to the nearest point of the entity's box. */
    private boolean inReach(AABB b) {
        double dx = Math.max(Math.max(b.minX - eyeX, eyeX - b.maxX), 0);
        double dy = Math.max(Math.max(b.minY - eyeY, eyeY - b.maxY), 0);
        double dz = Math.max(Math.max(b.minZ - eyeZ, eyeZ - b.maxZ), 0);
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return d >= reachMin && d <= reachMax;
    }

    private Group group(String title, boolean base, boolean arrows) {
        Group g = new Group(title);
        String x = base ? "" : title + " - ";
        if (!base) g.ownVisibility = main(title, new Setting.Toggle(x + "Use own visibility", false, "Ignore Default's visibility for this kind"));
        g.visibility = main(title, new Setting.Choice(x + "Visibility", ALWAYS, "When boxes of this kind are drawn (\"When toggled\" follows F3+B)",
                ALWAYS, WHEN_TOGGLED, WHEN_AIMED, NEVER));
        if (arrows) g.stuckArrows = main(title, new Setting.Toggle(x + "Arrows stuck in blocks", true, "Also draw arrows that have landed"));
        if (!base) g.ownLook = main(title, new Setting.Toggle(x + "Use own look", false, "Ignore Default's colours and lines for this kind"));
        g.pattern = more(title, new Setting.Choice(x + "Line pattern", SOLID, "Solid or dashed lines", SOLID, DASHED));
        g.dash = more(title, new Setting.Slider(x + "Dash length", 10F, 1F, 20F, 1F, "Length of dashes and gaps"));
        g.throughModel = more(title, new Setting.Toggle(x + "Show through own model", false, "Draw in front of the entity's model; blocks still cover it"));
        g.aimedColours = more(title, new Setting.Toggle(x + "Aimed-at colours", false, "Use the aimed-at colours for the entity under the crosshair"));
        g.hitColours = more(title, new Setting.Toggle(x + "Hit-cooldown colours", false, "Use the hit-cooldown colours while it flashes after a hit"));
        g.fill = more(title, new Setting.Toggle(x + "Fill faces", false, "Fill the box sides"));
        g.fillColour = more(title, new Setting.Color(x + "Fill colour", 0x3FFFFFFF, "Colour of the box sides"));
        g.fillAimed = more(title, new Setting.Color(x + "Fill colour, aimed at", 0x3FFFFFFF, "Side colour while it is under the crosshair"));
        g.fillHit = more(title, new Setting.Color(x + "Fill colour, hit cooldown", 0x3FFF5555, "Side colour while it recovers from a hit"));
        g.edges = more(title, new Setting.Toggle(x + "Box edges", true, "Draw the box edges"));
        g.edgeColour = more(title, new Setting.Color(x + "Edge colour", 0xFFFFFFFF, "Colour of the box edges"));
        g.edgeAimed = more(title, new Setting.Color(x + "Edge colour, aimed at", 0xFFFFFFFF, "Edge colour while it is under the crosshair"));
        g.edgeHit = more(title, new Setting.Color(x + "Edge colour, hit cooldown", 0xFFFF5555, "Edge colour while it recovers from a hit"));
        g.edgeWidth = more(title, new Setting.Slider(x + "Edge width", 1F, .5F, 3F, .25F, "1 is about vanilla's line width"));
        g.eye = more(title, new Setting.Toggle(x + "Eye line", true, "Mark the eye height"));
        g.eyeColour = more(title, new Setting.Color(x + "Eye line colour", 0xFFFF0000, "Colour of the eye-height mark"));
        g.eyeAimed = more(title, new Setting.Color(x + "Eye line colour, aimed at", 0xFFFF0000, "Eye line colour while it is under the crosshair"));
        g.eyeHit = more(title, new Setting.Color(x + "Eye line colour, hit cooldown", 0xFFFF5555, "Eye line colour while it recovers from a hit"));
        g.eyeWidth = more(title, new Setting.Slider(x + "Eye line width", 1F, .5F, 3F, .25F, "Thickness of the eye-height mark"));
        g.look = more(title, new Setting.Toggle(x + "Look direction", true, "Line showing where it faces"));
        g.lookColour = more(title, new Setting.Color(x + "Look line colour", 0xFF0000FF, "Colour of the facing line"));
        g.lookAimed = more(title, new Setting.Color(x + "Look line colour, aimed at", 0xFF0000FF, "Facing line colour while it is under the crosshair"));
        g.lookHit = more(title, new Setting.Color(x + "Look line colour, hit cooldown", 0xFFFF5555, "Facing line colour while it recovers from a hit"));
        g.lookWidth = more(title, new Setting.Slider(x + "Look line width", 1F, .5F, 3F, .25F, "Thickness of the facing line"));
        return g;
    }

    private <S extends Setting<?>> S main(String group, S setting) { return add(Setting.grouped(group, setting)); }

    private <S extends Setting<?>> S more(String group, S setting) { return add(Setting.advanced(Setting.grouped(group, setting))); }

    Group visibilityOf(int category) {
        Group g = groups[category];
        return g.ownVisibility != null && g.ownVisibility.on() ? g : groups[DEFAULT];
    }

    Group lookOf(int category) {
        Group g = groups[category];
        return g.ownLook != null && g.ownLook.on() ? g : groups[DEFAULT];
    }

    /** Which group an entity belongs to; the first matching rule wins (1.8.9's order). */
    int categoryOf(Entity e) {
        if (e == mc.player) return YOU;
        if (e instanceof Enemy) return HOSTILE;
        if (e instanceof AbstractArrow) return ARROWS;
        if (e instanceof Fireball) return FIREBALLS;
        if (e instanceof WitherSkull) return WITHER_SKULLS;
        if (e instanceof Player) return OTHER_PLAYERS;
        if (e instanceof Mob || (e instanceof LivingEntity && !(e instanceof ArmorStand))) return CREATURES;
        if (e instanceof Projectile) return THROWN;
        if (e instanceof HangingEntity) return HANGING;
        if (e instanceof ArmorStand) return ARMOUR_STANDS;
        if (e instanceof ItemEntity) return DROPPED_ITEMS;
        if (e instanceof ExperienceOrb) return XP_ORBS;
        return DEFAULT;
    }

    // ---------------------------------------------------------------- the F3+B switch

    /** True while the game's own F3+B boxes must stay hidden. */
    public static boolean hidesGameBoxes() {
        HitboxesModule m = instance;
        return m != null && m.enabled();
    }

    @Override
    public boolean onKey(int code) {
        if (!enabled() || code == 0 || code != flipKey.code() || mc.debugEntries == null) return false;
        mc.debugEntries.toggleStatus(DebugScreenEntries.ENTITY_HITBOXES);
        Combat.actionBar("Hitboxes: " + (f3b() ? "shown" : "hidden"));
        return false;
    }

    private boolean f3b() {
        try {
            return mc.debugEntries != null && mc.debugEntries.isCurrentlyEnabled(DebugScreenEntries.ENTITY_HITBOXES);
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------------------------------------------------------- settings from before the groups (2026-11-28)

    /**
     * The first 26.3 Hitboxes had one look and a switch per kind of entity. Those settings become Default's look, and a
     * kind that was switched off gets its own visibility set to Never.
     */
    @Override
    public void migrate(JsonObject saved) {
        try {
            JsonElement vis = saved.get("Visibility");
            if (vis != null && "With F3+B".equals(vis.getAsString())) groups[DEFAULT].visibility.set(WHEN_TOGGLED);
            copyColour(saved, "Aimed-at colour", groups[DEFAULT].edgeAimed);
            copyColour(saved, "Hit-cooldown colour", groups[DEFAULT].edgeHit);
            JsonElement width = saved.get("Eye and look line width");
            if (width != null && !saved.has("Eye line width")) {
                groups[DEFAULT].eyeWidth.set(width.getAsFloat());
                groups[DEFAULT].lookWidth.set(width.getAsFloat());
            }
            hideIfOff(saved, "Other players", OTHER_PLAYERS);
            hideIfOff(saved, "You", YOU);
            hideIfOff(saved, "Hostile mobs", HOSTILE);
            hideIfOff(saved, "Creatures", CREATURES);
            hideIfOff(saved, "Projectiles", THROWN, ARROWS, FIREBALLS, WITHER_SKULLS);
            hideIfOff(saved, "Dropped items", DROPPED_ITEMS);
            hideIfOff(saved, "Experience orbs", XP_ORBS);
            hideIfOff(saved, "Armour stands", ARMOUR_STANDS);
            hideIfOff(saved, "Other entities", HANGING);
        } catch (Exception e) {
            Luka.report("hitboxes settings from before", e);
        }
    }

    private static void copyColour(JsonObject saved, String oldName, Setting.Color to) {
        JsonElement v = saved.get(oldName);
        if (v != null && !saved.has(to.name())) to.set((int) Long.parseLong(v.getAsString().replace("#", ""), 16));
    }

    private void hideIfOff(JsonObject saved, String oldName, int... categories) {
        JsonElement v = saved.get(oldName);
        if (v == null || !v.isJsonPrimitive() || v.getAsBoolean()) return;
        for (int c : categories) {
            if (saved.has(groups[c].ownVisibility.name())) continue; // already saved the new way
            groups[c].ownVisibility.set(true);
            groups[c].visibility.set(NEVER);
        }
    }

    // ---------------------------------------------------------------- drawing

    /** Called from DebugRenderer.emitGizmos (a gizmo collector is active then) with the camera's view. */
    public static void emit(float partial, Frustum frustum) {
        HitboxesModule m = instance;
        if (m == null || !m.enabled()) return;
        try {
            m.frustum = frustum;
            m.emitAll(partial);
        } catch (Throwable t) {
            Luka.report("hitboxes", t);
        }
    }

    private Vec3 cam;

    private void emitAll(float partial) {
        if (mc.level == null || mc.player == null) return;
        if (hideWithHud.on() && mc.options.hideGui) return;
        boolean toggled = f3b();
        Entity aimed = mc.crosshairPickEntity;
        Entity camera = mc.getCameraEntity();
        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        cam = camera == null ? mc.player.getEyePosition(partial) : camera.getEyePosition(partial);
        dynamicFrame = dynamicColour.on();
        if (dynamicFrame) {
            // the same eye and range the game's attack test uses (tick position, the held item's attack range)
            var p = mc.player;
            eyeX = p.getX();
            eyeY = p.getY() + p.getEyeHeight();
            eyeZ = p.getZ();
            var range = p.entityAttackRange();
            reachMin = range.effectiveMinRange(p) - range.hitboxMargin();
            reachMax = range.effectiveMaxRange(p) + range.hitboxMargin();
            frameNanos = System.nanoTime();
        }
        countReach = 0;
        countFlash = 0;
        Group arrowRules = groups[ARROWS];
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == null || e.isInvisible()) continue;
            if (e == camera && firstPerson) continue;
            int category = categoryOf(e);
            String mode = visibilityOf(category).visibility.get();
            if (NEVER.equals(mode) || (WHEN_TOGGLED.equals(mode) && !toggled) || (WHEN_AIMED.equals(mode) && e != aimed)) continue;
            if (category == ARROWS && !arrowRules.stuckArrows.on() && e instanceof AbstractArrow
                    && ((dev.luka.mixin.combat.ArrowGroundAccessor) e).luka$inGround()) continue;
            Group look = lookOf(category);
            if (!look.anyPart()) continue;
            Vec3 pos = e.getPosition(partial);
            if (pos.distanceToSqr(cam) > RANGE * RANGE) continue;
            draw(e, look, partial, pos, e == aimed);
        }
        rigReach = countReach;
        rigFlash = countFlash;
    }

    /** As in 1.8.9: full width up to 4 blocks away, then shrinking with distance, never under 1 pixel. */
    private float far(float pixels, AABB box) {
        if (!shrinkFar.on() || cam == null) return pixels;
        double d = cam.distanceTo(box.getCenter());
        return d <= FULL_WIDTH_RANGE ? pixels : (float) Math.max(1.0, pixels * FULL_WIDTH_RANGE / d);
    }

    private void draw(Entity e, Group look, float partial, Vec3 pos, boolean isAimed) {
        Vec3 offset = pos.subtract(e.position());
        AABB box = e.getBoundingBox().move(offset);
        if (box.getXsize() > MAX_BOX || box.getYsize() > MAX_BOX || box.getZsize() > MAX_BOX) return;
        if (reachMargin.on()) {
            double r = e.getPickRadius();
            if (r > 0) box = box.inflate(r);
        }
        // off screen: nothing to build (the margin keeps the 2-block look line and thick edges of a box just outside).
        // Rig, 40 mobs around the player, camera turning, 2 runs: avg frame 0.468 -> 0.443 ms, p99 0.97 -> 0.80 ms.
        if (frustum != null && !frustum.isVisible(box.inflate(LOOK_LENGTH + 0.1))) return;
        int state = 0;
        if (look.hitColours.on() && e instanceof LivingEntity le && le.hurtTime > 0) state = 2;
        else if (look.aimedColours.on() && isAimed) state = 1;
        // Dynamic colour (players and mobs, not you): in reach -> reach colour; a hit of yours flashes over it
        boolean dyn = false, reachable = false;
        float flash = 0f;
        if (dynamicFrame && e != mc.player && e instanceof LivingEntity && !(e instanceof ArmorStand)) {
            dyn = true;
            reachable = inReach(e.getBoundingBox());
            flash = hitFlash(e.getId(), frameNanos);
            if (reachable) countReach++;
            if (flash > 0f) countFlash++;
        }
        double eyeY = pos.y + e.getEyeHeight();
        // "Show through own model": the box pulled toward the camera so it sits in front of the model; its outline stays where
        // it was on screen, and blocks between still cover it (1.8.9's HitboxPass.pullFactor)
        double k = look.throughModel.on() ? pullFactor(mc.level, box) : 1.0;
        if (k != 1.0) {
            box = new AABB(pull(box.minX, cam.x, k), pull(box.minY, cam.y, k), pull(box.minZ, cam.z, k),
                    pull(box.maxX, cam.x, k), pull(box.maxY, cam.y, k), pull(box.maxZ, cam.z, k));
            eyeY = pull(eyeY, cam.y, k);
        }
        boolean dashed = DASHED.equals(look.pattern.get());
        double dash = Math.max(0.02, look.dash.get() * DASH_UNIT * (k != 1.0 ? k : 1.0));
        if (look.fill.on()) {
            int c = Group.pick(look.fillColour, look.fillAimed, look.fillHit, state);
            if (dyn) c = (c & 0xFF000000) | (dynamic(c, reachable, flash) & 0xFFFFFF);
            if ((c >>> 24) != 0) top(Gizmos.cuboid(box, GizmoStyle.fill(c)));
        }
        if (look.edges.on()) {
            int c = Group.pick(look.edgeColour, look.edgeAimed, look.edgeHit, state);
            if (dyn) {
                c = dynamic(c, reachable, flash);
                if (flash > 0f) rigColour = c;
            }
            float w = far(2.5F * look.edgeWidth.get(), box);
            if ((c >>> 24) != 0) {
                if (!dashed) top(Gizmos.cuboid(box, GizmoStyle.stroke(c, w)));
                else edges(box, c, w, dash);
            }
        }
        if (!(e instanceof LivingEntity)) return;
        double x0 = box.minX, z0 = box.minZ, x1 = box.maxX, z1 = box.maxZ;
        if (look.eye.on()) {
            int c = Group.pick(look.eyeColour, look.eyeAimed, look.eyeHit, state);
            float w = far(2.5F * look.eyeWidth.get(), box);
            if ((c >>> 24) != 0) {
                line(x0, eyeY, z0, x1, eyeY, z0, c, w, dashed, dash);
                line(x1, eyeY, z0, x1, eyeY, z1, c, w, dashed, dash);
                line(x1, eyeY, z1, x0, eyeY, z1, c, w, dashed, dash);
                line(x0, eyeY, z1, x0, eyeY, z0, c, w, dashed, dash);
            }
        }
        if (look.look.on()) {
            int c = Group.pick(look.lookColour, look.lookAimed, look.lookHit, state);
            float w = far(2.5F * look.lookWidth.get(), box);
            if ((c >>> 24) != 0) {
                Vec3 from = new Vec3((x0 + x1) / 2, eyeY, (z0 + z1) / 2);
                Vec3 to = from.add(e.getViewVector(partial).scale(LOOK_LENGTH * k));
                line(from.x, from.y, from.z, to.x, to.y, to.z, c, w, dashed, dash);
            }
        }
    }

    private void edges(AABB b, int c, float w, double dash) {
        double x0 = b.minX, y0 = b.minY, z0 = b.minZ, x1 = b.maxX, y1 = b.maxY, z1 = b.maxZ;
        line(x0, y0, z0, x1, y0, z0, c, w, true, dash);
        line(x1, y0, z0, x1, y0, z1, c, w, true, dash);
        line(x1, y0, z1, x0, y0, z1, c, w, true, dash);
        line(x0, y0, z1, x0, y0, z0, c, w, true, dash);
        line(x0, y1, z0, x1, y1, z0, c, w, true, dash);
        line(x1, y1, z0, x1, y1, z1, c, w, true, dash);
        line(x1, y1, z1, x0, y1, z1, c, w, true, dash);
        line(x0, y1, z1, x0, y1, z0, c, w, true, dash);
        line(x0, y0, z0, x0, y1, z0, c, w, true, dash);
        line(x1, y0, z0, x1, y1, z0, c, w, true, dash);
        line(x1, y0, z1, x1, y1, z1, c, w, true, dash);
        line(x0, y0, z1, x0, y1, z1, c, w, true, dash);
    }

    /** A line, or dashes of {@code dash} length with equal gaps along it. */
    private void line(double ax, double ay, double az, double bx, double by, double bz, int c, float w, boolean dashed, double dash) {
        if (!dashed) {
            top(Gizmos.line(new Vec3(ax, ay, az), new Vec3(bx, by, bz), c, w));
            return;
        }
        double dx = bx - ax, dy = by - ay, dz = bz - az, len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len <= 0) return;
        int steps = (int) Math.min(200, Math.ceil(len / (dash * 2)));
        for (int i = 0; i < steps; i++) {
            double t0 = i * dash * 2 / len, t1 = Math.min(1, (i * dash * 2 + dash) / len);
            if (t0 >= 1) break;
            top(Gizmos.line(new Vec3(ax + dx * t0, ay + dy * t0, az + dz * t0), new Vec3(ax + dx * t1, ay + dy * t1, az + dz * t1), c, w));
        }
    }

    private void top(GizmoProperties p) {
        if (through.on() && p != null) p.setAlwaysOnTop();
    }

    private static double pull(double value, double camera, double k) {
        return camera + (value - camera) * k;
    }

    /**
     * How far to shrink the box toward the camera so it sits in front of the entity's model; 1 (no pull) when the camera is
     * too close or the space between holds blocks or block entities, so terrain keeps covering it correctly.
     */
    private double pullFactor(Level level, AABB b) {
        double cx = (b.minX + b.maxX) / 2 - cam.x, cy = (b.minY + b.maxY) / 2 - cam.y, cz = (b.minZ + b.maxZ) / 2 - cam.z;
        double distance = Math.sqrt(cx * cx + cy * cy + cz * cz);
        double w = b.getXsize(), h = b.getYsize(), d = b.getZsize();
        double radius = Math.sqrt(w * w + h * h + d * d) / 2.0 + 0.25;
        if (distance - radius < 0.3) return 1.0;
        double k = (distance - radius) / (distance + radius);
        double lx = Math.min(b.minX, pull(b.minX, cam.x, k)), hx = Math.max(b.maxX, pull(b.maxX, cam.x, k));
        double ly = Math.min(b.minY, pull(b.minY, cam.y, k)), hy = Math.max(b.maxY, pull(b.maxY, cam.y, k));
        double lz = Math.min(b.minZ, pull(b.minZ, cam.z, k)), hz = Math.max(b.maxZ, pull(b.maxZ, cam.z, k));
        int bx0 = (int) Math.floor(lx + 0.01), bx1 = (int) Math.floor(hx - 0.01);
        int by0 = (int) Math.floor(ly + 0.01), by1 = (int) Math.floor(hy - 0.01);
        int bz0 = (int) Math.floor(lz + 0.01), bz1 = (int) Math.floor(hz - 0.01);
        long cells = (long) (bx1 - bx0 + 3) * (by1 - by0 + 3) * (bz1 - bz0 + 3);
        if (cells > 1500) return 1.0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = bx0 - 1; x <= bx1 + 1; x++) {
            for (int y = by0 - 1; y <= by1 + 1; y++) {
                for (int z = bz0 - 1; z <= bz1 + 1; z++) {
                    pos.set(x, y, z);
                    boolean inside = x >= bx0 && x <= bx1 && y >= by0 && y <= by1 && z >= bz0 && z <= bz1;
                    if (inside && !level.getBlockState(pos).isAir()) return 1.0;
                    // block entities draw past their own block, so they count one block further out
                    if (level.getBlockEntity(pos) != null) return 1.0;
                }
            }
        }
        return k;
    }
}
