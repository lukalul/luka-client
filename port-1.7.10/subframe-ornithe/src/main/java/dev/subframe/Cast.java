package dev.subframe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.ImageBufferDownload;
import net.minecraft.client.renderer.ThreadDownloadImageData;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityXPOrb;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ResourceLocation;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

/**
 * What a clip changes about the people in its recording: other names, other skins, who is not drawn. Only the picture
 * changes (the studio's preview and the rendered video); the recording file and every account stay as they are.
 *
 * <p>In a timeline and in a render job the keys are, after {@code clip.N.}:
 * <pre>
 * cast=2
 * cast.0.who=Name in the recording   cast.0.name=&amp;aNew name   cast.0.skin=C:/.../skin.png   cast.0.slim=true|false
 * cast.1.who=Another                 cast.1.hide=true
 * hide=players,mobs,items
 * </pre>
 * A missing key leaves that part as recorded; without {@code slim} the arm width is read from the picture.
 */
public final class Cast {
    static final class Change {
        /** The name shown instead, with &amp; colour codes; "" = as recorded. */
        String name = "";
        /** A skin picture (64x64 or 64x32); null = as recorded. */
        File skin;
        /** Null: read from the picture. */
        Boolean slim;
        boolean hide;

        boolean isEmpty() {
            return name.isEmpty() && skin == null && !hide;
        }

        Change copy() {
            Change c = new Change();
            c.name = name;
            c.skin = skin;
            c.slim = slim;
            c.hide = hide;
            return c;
        }
    }

    final Map<String, Change> people = new LinkedHashMap<String, Change>();
    boolean hidePlayers, hideMobs, hideItems;

    boolean isEmpty() {
        for (Change c : people.values()) {
            if (!c.isEmpty()) {
                return false;
            }
        }
        return !hidePlayers && !hideMobs && !hideItems;
    }

    int changed() {
        int n = 0;
        for (Change c : people.values()) {
            n += c.isEmpty() ? 0 : 1;
        }
        return n;
    }

    Cast copy() {
        Cast c = new Cast();
        for (Map.Entry<String, Change> e : people.entrySet()) {
            c.people.put(e.getKey(), e.getValue().copy());
        }
        c.hidePlayers = hidePlayers;
        c.hideMobs = hideMobs;
        c.hideItems = hideItems;
        return c;
    }

    void write(Properties p, String k) {
        int n = 0;
        for (Map.Entry<String, Change> e : people.entrySet()) {
            Change c = e.getValue();
            if (c.isEmpty()) {
                continue;
            }
            String q = k + "cast." + n++ + ".";
            p.setProperty(q + "who", e.getKey());
            if (!c.name.isEmpty()) {
                p.setProperty(q + "name", c.name);
            }
            if (c.skin != null) {
                p.setProperty(q + "skin", c.skin.getAbsolutePath());
                if (c.slim != null) {
                    p.setProperty(q + "slim", c.slim.toString());
                }
            }
            if (c.hide) {
                p.setProperty(q + "hide", "true");
            }
        }
        if (n > 0) {
            p.setProperty(k + "cast", String.valueOf(n));
        }
        String groups = (hidePlayers ? ",players" : "") + (hideMobs ? ",mobs" : "") + (hideItems ? ",items" : "");
        if (!groups.isEmpty()) {
            p.setProperty(k + "hide", groups.substring(1));
        }
    }

    static Cast read(Properties p, String k) {
        Cast cast = new Cast();
        int n;
        try {
            n = Math.min(1000, Integer.parseInt(p.getProperty(k + "cast", "0").trim()));
        } catch (NumberFormatException e) {
            n = 0;
        }
        for (int i = 0; i < n; i++) {
            String q = k + "cast." + i + ".";
            String who = p.getProperty(q + "who", "").trim();
            if (who.isEmpty()) {
                continue;
            }
            Change c = new Change();
            c.name = p.getProperty(q + "name", "").trim();
            String skin = p.getProperty(q + "skin", "").trim();
            c.skin = skin.isEmpty() ? null : new File(skin);
            String slim = p.getProperty(q + "slim", "").trim();
            c.slim = slim.isEmpty() ? null : Boolean.valueOf(slim);
            c.hide = Boolean.parseBoolean(p.getProperty(q + "hide", "false").trim());
            cast.people.put(who, c);
        }
        for (String g : p.getProperty(k + "hide", "").split(",")) {
            g = g.trim();
            cast.hidePlayers |= g.equals("players");
            cast.hideMobs |= g.equals("mobs");
            cast.hideItems |= g.equals("items");
        }
        return cast;
    }

    // ---- while a clip is shown ----

    /** The changes of the clip on screen, null for none: every hook below starts with this check. */
    private static volatile Cast active;
    /** The studio draws its own texts, which name people as recorded. */
    static boolean plainText;
    /** Texts already looked at. The Vulkan renderer measures sign texts on its builder threads too. */
    private static final Map<String, String> TEXTS = new java.util.concurrent.ConcurrentHashMap<String, String>();
    private static volatile Map<String, String> names = new HashMap<String, String>();

    /** Shows the recording with these changes from the next frame on (null or an empty cast: as recorded). */
    static void use(Cast cast) {
        if (cast != null && cast.isEmpty()) {
            cast = null;
        }
        if (cast == null && active == null) {
            return;
        }
        Map<String, String> now = new HashMap<String, String>();
        if (cast != null) {
            for (Map.Entry<String, Change> e : cast.people.entrySet()) {
                if (!e.getValue().name.isEmpty()) {
                    now.put(e.getKey(), colours(e.getValue().name));
                }
            }
        }
        if (!now.equals(names)) {
            names = now;
            TEXTS.clear();
            // the Vulkan renderer keeps finished texts; setting what is set already makes it forget them
            net.minecraft.client.gui.FontRenderer font = Minecraft.getMinecraft().fontRendererObj;
            if (font != null) {
                font.setUnicodeFlag(font.getUnicodeFlag());
            }
        }
        active = cast;
        LukaHooks.connect();
    }

    private static Change of(Entity e) {
        Cast c = active;
        return c == null || !(e instanceof EntityPlayer) ? null : c.people.get(((EntityPlayer) e).getGameProfile().getName());
    }

    /** Nothing of this entity is drawn (its model, shadow and name). */
    public static boolean hides(Entity e) {
        Cast c = active;
        if (c == null || e == null) {
            return false;
        }
        if (e instanceof EntityPlayer) {
            Change ch = of(e);
            return ch != null && ch.hide || c.hidePlayers && e != Minecraft.getMinecraft().thePlayer;
        }
        return c.hideMobs && e instanceof EntityLiving || c.hideItems && (e instanceof EntityItem || e instanceof EntityXPOrb);
    }

    /** A text the game is about to draw, with the names of this clip. */
    public static String text(String s) {
        if (active == null || plainText || s == null || s.isEmpty() || names.isEmpty()) {
            return s;
        }
        String out = TEXTS.get(s);
        if (out == null) {
            if (TEXTS.size() > 4096) {
                TEXTS.clear();
            }
            TEXTS.put(s, out = swap(s, names));
        }
        return out;
    }

    /** Whole names only, each looked at once, so two players can trade names. */
    static String swap(String s, Map<String, String> names) {
        StringBuilder out = null;
        int from = 0, n = s.length();
        for (int i = 0; i < n; ) {
            char c = s.charAt(i);
            if (c == '\u00a7') {
                i += 2;
                continue;
            }
            if (!nameChar(c)) {
                i++;
                continue;
            }
            int end = i + 1;
            while (end < n && nameChar(s.charAt(end))) {
                end++;
            }
            String to = names.get(s.substring(i, end));
            if (to != null) {
                if (out == null) {
                    out = new StringBuilder(n + 16);
                }
                out.append(s, from, i).append(to);
                if (to.indexOf('\u00a7') >= 0) {
                    // the text after the name goes on as it was
                    out.append("\u00a7r").append(format(s, i));
                }
                from = end;
            }
            i = end;
        }
        return out == null ? s : out.append(s, from, n).toString();
    }

    private static boolean nameChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_';
    }

    /** The colour and style codes in force before a position. */
    private static String format(String s, int end) {
        String f = "";
        for (int i = 0; i + 1 < end; i++) {
            if (s.charAt(i) != '\u00a7') {
                continue;
            }
            char c = Character.toLowerCase(s.charAt(++i));
            if ("0123456789abcdef".indexOf(c) >= 0) {
                f = "\u00a7" + c;
            } else if (c == 'r') {
                f = "";
            } else {
                f += "\u00a7" + c;
            }
        }
        return f;
    }

    static String colours(String raw) {
        StringBuilder b = new StringBuilder(raw);
        for (int i = 0; i + 1 < b.length(); i++) {
            if (b.charAt(i) == '&' && "0123456789abcdefklmnorABCDEFKLMNOR".indexOf(b.charAt(i + 1)) >= 0) {
                b.setCharAt(i, '\u00a7');
            }
        }
        return b.toString();
    }

    // ---- skins ----

    private static final class Skin {
        ResourceLocation at;
        boolean slim;
    }

    private static final Map<String, Skin> SKINS = new HashMap<String, Skin>();

    /** The skin this clip gives a player, null for the recorded one. */
    public static ResourceLocation skin(String player) {
        Skin s = skinOf(player);
        return s == null ? null : s.at;
    }

    /** Slim arms for the skin this clip gives a player; null when the skin is the recorded one. */
    public static Boolean slim(String player) {
        Skin s = skinOf(player);
        if (s == null) {
            return null;
        }
        Boolean chosen = active == null ? null : active.people.get(player).slim;
        return chosen != null ? chosen : s.slim;
    }

    /** The same by UUID, for the players in the world. */
    public static Boolean slim(UUID id) {
        Minecraft mc = Minecraft.getMinecraft();
        if (active == null || id == null || mc.theWorld == null) {
            return null;
        }
        for (Object o : mc.theWorld.playerEntities) {
            if (o instanceof AbstractClientPlayer && id.equals(((AbstractClientPlayer) o).getUniqueID())) {
                return slim(((AbstractClientPlayer) o).getGameProfile().getName());
            }
        }
        return null;
    }

    private static Skin skinOf(String player) {
        Cast c = active;
        Change ch = c == null || player == null ? null : c.people.get(player);
        if (ch == null || ch.skin == null) {
            return null;
        }
        String key = ch.skin.getPath();
        Skin s = SKINS.get(key);
        if (s == null && !SKINS.containsKey(key)) {
            SKINS.put(key, s = load(ch.skin));
        }
        return s;
    }

    private static Skin load(File f) {
        try {
            BufferedImage img = javax.imageio.ImageIO.read(f);
            String wrong = wrong(img);
            if (wrong != null) {
                throw new java.io.IOException(wrong);
            }
            Skin s = new Skin();
            s.slim = looksSlim(img);
            s.at = new ResourceLocation("subframe", "cast/" + Integer.toHexString(f.getPath().hashCode()));
            // the game's own loader for a skin that is already on the disk: it brings old 64x32 pictures to the right shape
            Minecraft.getMinecraft().getTextureManager().loadTexture(s.at,
                    new ThreadDownloadImageData(f, null, new ResourceLocation("textures/entity/steve.png"), new ImageBufferDownload()));
            return s;
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("[cast] skin not used: " + f + ": " + t);
            return null;
        }
    }

    /** Why a picture is no skin, or null. */
    static String wrong(BufferedImage img) {
        return img == null ? "That file is not a picture" : img.getWidth() != 64 || img.getHeight() != 64 && img.getHeight() != 32
                ? "A skin is 64x64, this picture is " + img.getWidth() + "x" + img.getHeight() : null;
    }

    /** Slim skins leave the fourth column of the right arm empty. */
    static boolean looksSlim(BufferedImage img) {
        return img.getHeight() == 64 && img.getColorModel().hasAlpha() && img.getRGB(54, 20) >>> 24 == 0 && img.getRGB(55, 31) >>> 24 == 0;
    }

    /** luka's own nametags and (1.7.10) skin models ask here too; without luka there is nothing to connect. */
    private static final class LukaHooks {
        private static boolean done;

        static void connect() {
            if (done) {
                return;
            }
            done = true;
            for (String[] hook : Arrays.asList(new String[]{"dev.cbui.feature.labels.LabelMesh", "names"},
                    new String[]{"dev.cbui.skins.PlayerSkins", "replaySlim"})) {
                try {
                    java.util.function.Function<Object, Object> f = hook[1].equals("names") ? o -> text((String) o) : o -> slim((UUID) o);
                    java.lang.reflect.Field at = Class.forName(hook[0]).getField(hook[1]);
                    at.setAccessible(true); // the class itself is not public
                    at.set(null, f);
                } catch (ClassNotFoundException | NoSuchFieldException absent) {
                    // not in this version
                } catch (Throwable t) {
                    SubFrameMod.LOG.warn("[cast] " + hook[0] + ": " + t);
                }
            }
        }
    }
}
