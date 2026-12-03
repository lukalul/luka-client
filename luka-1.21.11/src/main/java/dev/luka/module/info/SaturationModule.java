package dev.luka.module.info;

import com.mojang.blaze3d.platform.NativeImage;
import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.module.Modules;
import dev.luka.setting.Setting;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

/**
 * Saturation: more information on the hunger bar, in the spirit of AppleSkin (written for luka; AppleSkin itself is public
 * domain). A gold outline over the hunger icons shows saturation, an optional light bar behind them (off by default)
 * shows exhaustion, and holding food flashes what eating it would add. Drawn around Hud.renderFood by the info mixin.
 *
 * Exhaustion is not sent by servers, so it is estimated from what the client sees (sprinting, swimming, jumps, attacks,
 * damage, natural healing) and corrected whenever the server's saturation or hunger drops (each drop used 4 exhaustion).
 */
public final class SaturationModule extends Module {
    final Setting.Toggle saturation = add(new Setting.Toggle("Saturation overlay", true,
            "A gold outline on the hunger icons: the saturation left"));
    final Setting.Toggle exhaustion = add(new Setting.Toggle("Exhaustion bar", false,
            "How close the next hunger point is to being used (estimated)"));
    final Setting.Toggle foodValues = add(new Setting.Toggle("Hunger and saturation restored", true,
            "Holding food: what eating it would add flashes on the bar"));
    final Setting.Toggle healthRestored = add(new Setting.Toggle("Potential health restored", false,
            "Holding food: the health it could heal flashes on the hearts"));

    private static final Identifier FOOD_FULL = Identifier.withDefaultNamespace("hud/food_full");
    private static final Identifier FOOD_HALF = Identifier.withDefaultNamespace("hud/food_half");
    private static final Identifier FOOD_FULL_HUNGER = Identifier.withDefaultNamespace("hud/food_full_hunger");
    private static final Identifier FOOD_HALF_HUNGER = Identifier.withDefaultNamespace("hud/food_half_hunger");
    private static final Identifier HEART_FULL = Identifier.withDefaultNamespace("hud/heart/full");
    private static final Identifier HEART_HALF = Identifier.withDefaultNamespace("hud/heart/half");
    private static final Identifier FOOD_TEXTURE = Identifier.withDefaultNamespace("textures/gui/sprites/hud/food_full.png");
    private static final int GOLD = 0xF2B634;

    public SaturationModule() { super("Saturation", "HUD", "Saturation and food values on the hunger bar", true); }

    // ---- exhaustion estimate ----

    private float exhausted;
    private double lastX, lastY, lastZ;
    private boolean lastOnGround, have;
    private int lastFood, lastHurt;
    private float lastSaturation, lastHealth;

    @Override
    public void tick() {
        Player p = mc.player;
        if (!enabled() || p == null) {
            have = false;
            return;
        }
        FoodData food = p.getFoodData();
        int f = food.getFoodLevel();
        float sat = food.getSaturationLevel(), health = p.getHealth();
        if (have && !p.getAbilities().invulnerable) {
            double dx = p.getX() - lastX, dy = p.getY() - lastY, dz = p.getZ() - lastZ;
            double flat = Math.sqrt(dx * dx + dz * dz);
            if (flat < 10) { // a teleport is not movement
                if (p.isInWater()) exhausted += FoodConstants.EXHAUSTION_SWIM * (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                else if (p.onGround() && p.isSprinting()) exhausted += FoodConstants.EXHAUSTION_SPRINT * (float) flat;
            }
            if (lastOnGround && !p.onGround() && p.getDeltaMovement().y > 0 && !p.isInWater())
                exhausted += p.isSprinting() ? FoodConstants.EXHAUSTION_SPRINT_JUMP : FoodConstants.EXHAUSTION_JUMP;
            if (p.hurtTime > lastHurt) exhausted += 0.1f; // most damage costs 0.1
            if (health > lastHealth && lastFood >= 18 && !p.hasEffect(MobEffects.REGENERATION))
                exhausted += FoodConstants.EXHAUSTION_HEAL * (health - lastHealth);
            // the server spent 4 exhaustion for every point of saturation, or of hunger once saturation is gone
            if (f <= lastFood) {
                if (sat < lastSaturation - 0.01f) exhausted -= FoodConstants.EXHAUSTION_DROP * (lastSaturation - sat);
                else if (f < lastFood && lastSaturation <= 0.01f) exhausted -= FoodConstants.EXHAUSTION_DROP * (lastFood - f);
            }
            exhausted = Math.max(0f, Math.min(exhausted, 3.999f));
        }
        lastX = p.getX();
        lastY = p.getY();
        lastZ = p.getZ();
        lastOnGround = p.onGround();
        lastHurt = p.hurtTime;
        lastFood = f;
        lastSaturation = sat;
        lastHealth = health;
        have = true;
    }

    // ---- drawing, called around Hud.renderFood (top = the bar's top, right = its right edge) ----

    private static SaturationModule active() {
        SaturationModule m = Modules.get(SaturationModule.class);
        return m != null && m.enabled() ? m : null;
    }

    public static void beforeFood(GuiGraphics g, Player p, int top, int right) {
        SaturationModule m = active();
        if (m == null || !m.exhaustion.on() || m.exhausted <= 0.01f) return;
        try {
            int w = Math.round(81f * Math.min(1f, m.exhausted / 4f));
            g.fill(right - w, top, right, top + 9, 0x55FFFFFF);
        } catch (Throwable t) {
            Luka.report("saturation exhaustion", t);
        }
    }

    public static void afterFood(GuiGraphics g, Player p, int top, int right) {
        SaturationModule m = active();
        if (m == null || p == null) return;
        try {
            m.drawOverlay(g, p, top, right);
        } catch (Throwable t) {
            Luka.report("saturation overlay", t);
        }
    }

    private void drawOverlay(GuiGraphics g, Player p, int top, int right) {
        FoodData stats = p.getFoodData();
        int food = stats.getFoodLevel();
        float sat = stats.getSaturationLevel();
        ItemStack held = p.getMainHandItem();
        FoodProperties props = held.get(DataComponents.FOOD);
        if (props == null) props = p.getOffhandItem().get(DataComponents.FOOD);
        int gainFood = props == null ? 0 : props.nutrition();
        float gainSat = props == null ? 0 : props.saturation();
        int newFood = Math.min(20, food + gainFood);
        float newSat = Math.min(newFood, sat + gainSat);
        float flash = 0.45f + 0.35f * (float) Math.sin(System.currentTimeMillis() / 160.0);
        if (saturation.on() && sat >= 0.5f) outline(g, 0f, sat, right, top, 1f);
        if (gainFood > 0 && foodValues.on()) {
            hunger(g, p, food, newFood, right, top, flash);
            if (saturation.on() && newSat > sat) outline(g, sat, newSat, right, top, flash);
        }
        if (gainFood > 0 && healthRestored.on()) health(g, p, newFood, newSat, top, flash);
    }

    private static int alpha(float a) { return Math.max(0, Math.min(255, Math.round(a * 255))) << 24; }

    /** Vanilla hunger icons (full or half) for the points from {@code from} to {@code to}, see-through. */
    private static void hunger(GuiGraphics g, Player p, int from, int to, int right, int top, float a) {
        boolean hungry = p.hasEffect(MobEffects.HUNGER);
        int tint = alpha(a) | 0xFFFFFF;
        for (int i = from / 2; i < (to + 1) / 2; i++) {
            int points = Math.min(2, to - i * 2);
            if (points <= 0) continue;
            Identifier sprite = points >= 2 ? (hungry ? FOOD_FULL_HUNGER : FOOD_FULL) : (hungry ? FOOD_HALF_HUNGER : FOOD_HALF);
            g.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, right - i * 8 - 9, top, 9, 9, tint);
        }
    }

    /** The gold outline for saturation from {@code from} to {@code to}, in quarter steps of an icon. */
    private void outline(GuiGraphics g, float from, float to, int right, int top, float a) {
        boolean[][] mask = outlineMask();
        if (mask == null) return;
        int color = alpha(a) | GOLD;
        for (int i = 0; i < 10; i++) {
            float lo = i * 2f, hi = lo + 2f;
            float covered = Math.min(hi, to) - Math.max(lo, from);
            // a quarter icon is 0.5 saturation: less than that draws nothing, so the bar is only gold where there is saturation
            int q = Math.min(4, (int) Math.floor(covered * 2f + 0.001f));
            if (q <= 0) continue;
            int x = right - i * 8 - 9;
            int keepFrom = 9 - (int) Math.ceil(9 * q / 4.0); // like vanilla's half icons, the right part stays
            for (int y = 0; y < 9; y++) {
                int run = -1;
                for (int col = keepFrom; col <= 9; col++) {
                    boolean on = col < 9 && mask[y][col];
                    if (on && run < 0) run = col;
                    else if (!on && run >= 0) {
                        g.fill(x + run, top + y, x + col, top + y + 1, color);
                        run = -1;
                    }
                }
            }
        }
    }

    /** Hearts the held food could heal over time (natural healing needs hunger 18+, each health point costs 6 exhaustion). */
    private static void health(GuiGraphics g, Player p, int newFood, float newSat, int top, float a) {
        if (p.getAbsorptionAmount() > 0 || p.getMaxHealth() > 20) return; // one plain row of hearts only
        float budget = newSat + Math.max(0, newFood - 17);
        int gain = (int) Math.floor(budget * FoodConstants.EXHAUSTION_DROP / FoodConstants.EXHAUSTION_HEAL);
        int hp = (int) Math.ceil(p.getHealth()), max = (int) p.getMaxHealth();
        int to = Math.min(max, hp + gain);
        if (to <= hp) return;
        int left = g.guiWidth() / 2 - 91;
        int tint = alpha(a) | 0xFFFFFF;
        for (int i = hp / 2; i < (to + 1) / 2; i++) {
            int points = Math.min(2, to - i * 2);
            if (points <= 0) continue;
            g.blitSprite(RenderPipelines.GUI_TEXTURED, points >= 2 ? HEART_FULL : HEART_HALF, left + i * 8, top, 9, 9, tint);
        }
    }

    // ---- the outline, traced from the food icon of the resource packs in use ----

    private boolean[][] mask;
    private int maskPacks = Integer.MIN_VALUE;
    private boolean maskFailed;

    private boolean[][] outlineMask() {
        Minecraft mc = Minecraft.getInstance();
        List<String> packs = mc.options.resourcePacks == null ? List.of() : new ArrayList<>(mc.options.resourcePacks);
        int key = packs.hashCode();
        if (key == maskPacks && (mask != null || maskFailed)) return mask;
        maskPacks = key;
        try (InputStream in = mc.getResourceManager().open(FOOD_TEXTURE); NativeImage img = NativeImage.read(in)) {
            int s = Math.max(1, img.getWidth() / 9);
            boolean[][] opaque = new boolean[9][9];
            for (int y = 0; y < 9; y++)
                for (int x = 0; x < 9; x++) {
                    int px = Math.min(img.getWidth() - 1, x * s + s / 2), py = Math.min(img.getHeight() - 1, y * s + s / 2);
                    opaque[y][x] = (img.getPixel(px, py) >>> 24) > 32;
                }
            boolean[][] out = new boolean[9][9];
            for (int y = 0; y < 9; y++)
                for (int x = 0; x < 9; x++)
                    out[y][x] = opaque[y][x] && (!at(opaque, x - 1, y) || !at(opaque, x + 1, y) || !at(opaque, x, y - 1) || !at(opaque, x, y + 1));
            mask = out;
            maskFailed = false;
        } catch (Throwable t) {
            mask = null;
            maskFailed = true;
            Luka.report("saturation outline texture", t);
        }
        return mask;
    }

    private static boolean at(boolean[][] m, int x, int y) { return x >= 0 && y >= 0 && x < 9 && y < 9 && m[y][x]; }
}
