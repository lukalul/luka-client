package dev.luka.module.info;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;

/**
 * A live list of your teammates: face, name, health bar, armour left, distance and an arrow that points at them. A
 * teammate is someone on your scoreboard team (when the server uses small teams) or a name you typed. The server can also
 * report members itself ({@link #serverTeam}, for the Apollo team view); those are listed beyond render distance, without
 * health.
 */
public final class TeamHudModule extends HudModule {
    private static final int FACE = 9, ROW = 12, BAR_W = 34, BAR_H = 5, ARROW = 9, MAX_TEAM_SIZE = 30;
    private static final EquipmentSlot[] ARMOUR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private final Setting.Toggle useTeam = add(new Setting.Toggle("Scoreboard team", true, "Your scoreboard team (ignored when the server puts everyone in one)"));
    private final Setting.Toggle useFriends = add(new Setting.Toggle("luka friends", true, "Your luka friends while they are near you in the world"));
    private final Setting.Text names = add(new Setting.Text("Extra names", "", 200, "Names to always treat as teammates, separated by commas"));
    private final Setting.Slider maxRows = add(new Setting.Slider("Max rows", 6, 1, 12, 1, ""));
    private final Setting.Choice sort = add(new Setting.Choice("Sort by", "Distance", "", "Distance", "Health", "Name"));
    private final Setting.Toggle showArmour = add(new Setting.Toggle("Show armour", true, "The average durability left on their worn armour"));
    private final Setting.Toggle showDistance = add(new Setting.Toggle("Show distance", true, ""));
    private final Setting.Toggle showArrow = add(new Setting.Toggle("Show arrow", true, "An arrow that points toward them from where you are looking"));
    private final Setting.Color lowColor = add(new Setting.Color("Low health colour", 0xFFFF5555, "Colour of the health bar when someone is nearly dead"));
    private final Setting.Color fullColor = add(new Setting.Color("Full health colour", 0xFF55FF55, "Colour of the health bar when someone is healthy"));

    private static final class Row {
        String name;
        PlayerSkin skin;
        float health = -1, max = 20, armour = -1, bearing;
        int distance;
        boolean far;
    }

    private String lastRaw;
    private Set<String> extra = new HashSet<>();
    private List<Row> rows = new ArrayList<>();
    private Map<UUID, Vec3> serverMembers = new HashMap<>();
    private int tickCounter, nameWidth = 40;

    // default spot: clear of the boss bars, the left and right HUD columns and the crosshair at a 427x240 GUI
    public TeamHudModule() { super("Team HUD", "Your teammates' health, armour and direction", false, 0.20f, 0.20f); }

    /** Team members the server reports with their positions (Apollo team view); an empty map clears them. */
    public void serverTeam(Map<UUID, Vec3> members) {
        serverMembers = members == null ? new HashMap<>() : new HashMap<>(members);
    }

    @Override
    public void tick() {
        if (!enabled() || mc.player == null || mc.level == null) {
            if (!rows.isEmpty()) rows = new ArrayList<>();
            return;
        }
        // a few times a second: people do not change team every tick
        if (tickCounter++ % 4 != 0) return;
        rebuild();
    }

    private void rebuild() {
        List<Row> out = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        String raw = names.get();
        if (!raw.equals(lastRaw)) {
            lastRaw = raw;
            extra = splitNames(raw);
        }
        Set<String> friendIds = useFriends.on() ? lukaFriends() : Set.of();
        PlayerTeam myTeam = mc.player.getTeam();
        boolean teamOk = useTeam.on() && myTeam != null && myTeam.getPlayers().size() <= MAX_TEAM_SIZE;
        for (AbstractClientPlayer p : mc.level.players()) {
            if (p == mc.player || p.isInvisible() && p.getTeam() == null) continue;
            String name = p.getGameProfile().name();
            boolean mate = extra.contains(name.toLowerCase(Locale.ROOT)) || teamOk && p.getTeam() == myTeam
                    || friendIds.contains(p.getUUID().toString().replace("-", ""));
            if (!mate) continue;
            Row r = new Row();
            r.name = name;
            r.skin = p.getSkin();
            r.health = p.getHealth() + p.getAbsorptionAmount();
            r.max = Math.max(1, p.getMaxHealth());
            r.armour = armour(p);
            r.distance = (int) p.distanceTo(mc.player);
            r.bearing = bearing(p.getX() - mc.player.getX(), p.getZ() - mc.player.getZ());
            out.add(r);
            seen.add(p.getUUID());
        }
        for (Map.Entry<UUID, Vec3> m : serverMembers.entrySet()) {
            UUID id = m.getKey();
            if (id == null || m.getValue() == null || id.equals(mc.player.getUUID()) || seen.contains(id)) continue;
            double dx = m.getValue().x - mc.player.getX(), dy = m.getValue().y - mc.player.getY(), dz = m.getValue().z - mc.player.getZ();
            PlayerInfo info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(id);
            Row r = new Row();
            r.name = info != null ? info.getProfile().name() : id.toString().substring(0, 8);
            r.skin = info != null ? info.getSkin() : null;
            r.distance = (int) Math.sqrt(dx * dx + dy * dy + dz * dz);
            r.bearing = bearing(dx, dz);
            r.far = true;
            out.add(r);
        }
        String mode = sort.get();
        out.sort((a, b) -> {
            if (a.far != b.far) return a.far ? 1 : -1;
            if ("Health".equals(mode)) return Float.compare(a.health < 0 ? 99 : a.health, b.health < 0 ? 99 : b.health);
            if ("Name".equals(mode)) return a.name.compareToIgnoreCase(b.name);
            return Integer.compare(a.distance, b.distance);
        });
        int cap = Math.round(maxRows.get());
        while (out.size() > cap) out.remove(out.size() - 1);
        rows = out;
    }

    private static Set<String> splitNames(String raw) {
        Set<String> set = new HashSet<>();
        if (raw == null) return set;
        for (String part : raw.split("[,;\\s]+")) if (!part.isEmpty()) set.add(part.toLowerCase(Locale.ROOT));
        return set;
    }

    /** Average durability left over the worn armour pieces, 0..1, or -1 when nothing is worn. */
    private static float armour(Player p) {
        float sum = 0;
        int n = 0;
        for (EquipmentSlot slot : ARMOUR) {
            ItemStack s = p.getItemBySlot(slot);
            if (s.isEmpty()) continue;
            int max = s.getMaxDamage();
            sum += max <= 0 || !s.isDamageableItem() ? 1f : (max - s.getDamageValue()) / (float) max;
            n++;
        }
        return n == 0 ? -1 : sum / n;
    }

    /** Degrees to turn from straight ahead to face the offset (positive: to the right). */
    private float bearing(double dx, double dz) {
        double target = Math.toDegrees(Math.atan2(-dx, dz));
        double rel = target - mc.player.getYRot();
        rel = ((rel % 360) + 540) % 360 - 180;
        return (float) rel;
    }

    @Override
    protected boolean visible(boolean editor) { return editor || !rows.isEmpty(); }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        List<Row> list = rows.isEmpty() && editor ? samples() : rows;
        int widest = 24;
        for (Row r : list) widest = Math.max(widest, textWidth(r.name));
        nameWidth = Math.min(80, widest);
        int w = FACE + 3 + nameWidth + 4 + BAR_W;
        if (showArmour.on()) w += 4 + textWidth("100%");
        if (showDistance.on()) w += 4 + textWidth("999m");
        if (showArrow.on()) w += 4 + ARROW;
        size(w, Math.max(1, list.size()) * ROW - 2);
        for (int i = 0; i < list.size(); i++) drawRow(g, list.get(i), i * ROW);
    }

    private List<Row> samples() {
        List<Row> out = new ArrayList<>();
        String[] n = {"Kira", "Mochi", "Vex"};
        float[] hp = {20, 12, 5};
        float[] ar = {.95f, .6f, .2f};
        for (int i = 0; i < n.length; i++) {
            Row r = new Row();
            r.name = n[i];
            r.health = hp[i];
            r.armour = ar[i];
            r.distance = 6 + i * 11;
            r.bearing = -70 + i * 80;
            out.add(r);
        }
        return out;
    }

    private void drawRow(GuiGraphics g, Row r, int y) {
        int cx = 0;
        int textY = y + (ROW - 2 - 8) / 2;
        if (r.skin != null) PlayerFaceRenderer.draw(g, r.skin, cx, y, FACE, r.far ? 0x99FFFFFF : 0xFFFFFFFF);
        else g.fill(cx, y, cx + FACE, y + FACE, 0xFF55486B);
        cx += FACE + 3;
        text(g, r.name, cx, textY, r.far ? 0xFFA0A8B5 : color());
        cx += nameWidth + 4;
        int barY = y + (ROW - 2 - BAR_H) / 2;
        g.fill(cx, barY, cx + BAR_W, barY + BAR_H, 0x90000000);
        if (r.health >= 0) {
            float frac = Math.max(0f, Math.min(1f, r.health / r.max));
            g.fill(cx, barY, cx + Math.round(BAR_W * frac), barY + BAR_H, lerp(lowColor.get(), fullColor.get(), frac));
        } else {
            g.fill(cx, barY, cx + BAR_W, barY + BAR_H, 0x40FFFFFF);
        }
        cx += BAR_W + 4;
        if (showArmour.on()) {
            String a = r.armour < 0 ? "--" : Math.round(r.armour * 100) + "%";
            text(g, a, cx, textY, r.armour < 0 ? 0xFF7A8290 : lerp(lowColor.get(), fullColor.get(), r.armour));
            cx += textWidth("100%") + 4;
        }
        if (showDistance.on()) {
            text(g, r.distance + "m", cx, textY, 0xFFC9B8F0);
            cx += textWidth("999m") + 4;
        }
        if (showArrow.on()) arrow(g, cx + ARROW / 2f, y + (ROW - 2) / 2f, r.bearing, r.far ? 0xFFA0A8B5 : 0xFF6BE675);
    }

    /** A small arrow centred on (x, y), turned by {@code degrees} clockwise from pointing up, built from 1-pixel rows. */
    private static void arrow(GuiGraphics g, float x, float y, float degrees, int argb) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().rotate((float) Math.toRadians(degrees));
        // tip at -4, widest at +2, a notch in the tail
        for (int row = -4; row <= 3; row++) {
            int half = row < 3 ? (row + 4) / 2 : 3;
            if (row == 3) {
                g.fill(-3, row, -1, row + 1, argb);
                g.fill(1, row, 3, row + 1, argb);
            } else {
                g.fill(-half, row, half + 1, row + 1, argb);
            }
        }
        g.pose().popMatrix();
    }

    private static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int gr = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return 0xFF000000 | (r << 16) | (gr << 8) | bl;
    }

    /** UUIDs (no dashes, lower case) of your luka friends, read from Luka Online (by name, so a build without it still works). */
    private static Set<String> lukaFriends() {
        Set<String> out = new HashSet<>();
        try {
            Object data = Class.forName("dev.luka.module.online.LukaNet").getMethod("friends").invoke(null);
            if (data == null) return out;
            Object list = data.getClass().getField("friends").get(data);
            if (!(list instanceof List<?> people)) return out;
            for (Object person : people) {
                Object id = person.getClass().getField("uuid").get(person);
                if (id instanceof String s && !s.isEmpty()) out.add(s.replace("-", "").toLowerCase(Locale.ROOT));
            }
        } catch (Throwable ignored) {
            // Luka Online not in this build, or not signed in
        }
        return out;
    }
}
