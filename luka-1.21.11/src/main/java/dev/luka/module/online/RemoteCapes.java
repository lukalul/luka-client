package dev.luka.module.online;

import com.mojang.blaze3d.platform.NativeImage;
import dev.luka.Luka;
import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerSkin;
import org.lwjgl.system.MemoryUtil;

/**
 * Luka capes (port of 1.8.9's RemoteCapes). Each picture is downloaded once per hash on a background thread (a failed
 * download is tried again at most twice, 2 minutes apart); the render thread turns it into a texture and steps through
 * the frames of an animated cape. 1.21.11 draws capes from Minecraft's 64 x 32 cape layout (the elytra uses the same
 * picture), so the picture keeps that layout at any multiple; a picture of only the 22 x 17 cape area is placed into it.
 *
 * The cape reaches the game through the player's skin in the render state ({@link #apply}): a player without a Minecraft
 * cape gets the luka cape as their cape texture, so the game's own CapeLayer and WingsLayer (elytra) draw it.
 */
public final class RemoteCapes {
    private static final class Sheet {
        /** All frames, top to bottom, in NativeImage's memory order (ABGR ints). */
        volatile int[] pixels;
        volatile int width, frameHeight, frames, frameMs;
        /** False for a picture of the cape area alone: elytra keep the game's own texture then. */
        volatile boolean elytra;
        volatile boolean failed, loading;
        volatile long failedAt;
        volatile int tries;
        DynamicTexture texture;
        Identifier location;
        ClientAsset.Texture asset;
        int shown = -1;
    }

    private static final long RETRY_MS = 120_000L;
    private static final int MAX_TRIES = 3, MAX_SHEETS = 40;
    /** Pixels kept per cape (all frames); a bigger picture is scaled down by halves. */
    private static final int MAX_PIXELS = 4_200_000;
    private static final ClientAsset.Texture GAME_ELYTRA = new ClientAsset.ResourceTexture(
            Identifier.withDefaultNamespace("textures/entity/equipment/wings/elytra.png"), Identifier.withDefaultNamespace("textures/entity/equipment/wings/elytra.png"));
    private static final Map<String, Sheet> sheets = new ConcurrentHashMap<>();
    private static final ExecutorService loader = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "luka-cape-download");
        t.setDaemon(true);
        return t;
    });

    /** The cape screen's preview: while on, the local player shows this cape (null: no luka cape). */
    private static LukaNet.CapeRef preview;
    private static boolean previewing;

    private RemoteCapes() { }

    static void preview(boolean on, LukaNet.CapeRef cape) {
        previewing = on;
        preview = on ? cape : null;
    }

    /**
     * Called at the end of AvatarRenderer.extractRenderState: gives a player without a Minecraft cape their luka cape.
     * Nothing for mannequins, invisible players or with the cape skin part off. Render thread.
     */
    public static void apply(Avatar entity, AvatarRenderState state) {
        try {
            if (!(entity instanceof Player player) || state.isInvisible || !state.showCape) return;
            PlayerSkin skin = state.skin;
            if (skin == null || skin.cape() != null) return; // a Minecraft cape always wins
            Sheet sheet;
            if (previewing && player == Minecraft.getInstance().player) {
                sheet = preview == null ? null : sheet(preview);
            } else {
                LukaOnlineModule module = LukaOnlineModule.get();
                if (module == null || !module.enabled() || !module.showCapes() || !LukaNet.connected()) return;
                LukaNet.Info info = LukaNet.info(player.getUUID());
                sheet = info == null || info.capeRef == null ? null : sheet(info.capeRef);
            }
            if (sheet == null || sheet.asset == null) return;
            // elytra without their own texture use the cape picture (its elytra area), as the game does with Minecraft capes
            ClientAsset.Texture elytra = skin.elytra() != null || sheet.elytra ? skin.elytra() : GAME_ELYTRA;
            state.skin = new PlayerSkin(skin.body(), sheet.asset, elytra, skin.model(), skin.secure());
        } catch (Throwable t) {
            Luka.report("luka cape", t);
        }
    }

    /** True for a luka cape texture (drawn cut-out, not solid). */
    public static boolean isLukaCape(Identifier id) {
        return id != null && "luka".equals(id.getNamespace()) && id.getPath().startsWith("cape/");
    }

    /** The texture of this cape (64 x 32 layout at any scale), or null while it downloads or when it cannot be used. */
    static Identifier texture(LukaNet.CapeRef cape) {
        try {
            Sheet sheet = cape == null ? null : sheet(cape);
            return sheet == null ? null : sheet.location;
        } catch (Throwable t) {
            Luka.report("luka cape", t);
            return null;
        }
    }

    /** The picture's width in pixels (its 64 x 32 layout scale is width / 64), or 0. */
    static int width(LukaNet.CapeRef cape) {
        Sheet sheet = cape == null ? null : sheets.get(cape.art);
        return sheet == null || sheet.pixels == null ? 0 : sheet.width;
    }

    /** The ready sheet with its current frame uploaded, or null (starts or retries the download). Render thread. */
    private static Sheet sheet(LukaNet.CapeRef cape) {
        Sheet sheet = sheets.get(cape.art);
        if (sheet == null) {
            if (sheets.size() >= MAX_SHEETS) return null;
            sheet = new Sheet();
            sheets.put(cape.art, sheet);
        }
        if (sheet.pixels == null) {
            // a failed download is tried again a little later, a few times at most (no request storm when the service is down)
            if (!sheet.loading && (sheet.tries == 0 || sheet.failed && sheet.tries < MAX_TRIES && System.currentTimeMillis() - sheet.failedAt > RETRY_MS)) {
                sheet.loading = true;
                sheet.tries++;
                Sheet s = sheet;
                loader.execute(() -> load(cape, s));
            }
            return null;
        }
        if (sheet.texture == null) {
            String tag = cape.art.substring(0, 16);
            sheet.texture = new DynamicTexture(() -> "luka cape " + tag, sheet.width, sheet.frameHeight, true);
            sheet.location = Identifier.fromNamespaceAndPath("luka", "cape/" + tag);
            Minecraft.getInstance().getTextureManager().register(sheet.location, sheet.texture);
            sheet.asset = new ClientAsset.ResourceTexture(sheet.location, sheet.location);
        }
        int frame = sheet.frames <= 1 ? 0 : (int) ((System.currentTimeMillis() / sheet.frameMs) % sheet.frames);
        if (frame != sheet.shown) {
            NativeImage image = sheet.texture.getPixels();
            if (image == null) return null;
            int size = sheet.width * sheet.frameHeight;
            MemoryUtil.memIntBuffer(image.getPointer(), size).put(sheet.pixels, frame * size, size);
            sheet.texture.upload();
            sheet.shown = frame;
        }
        return sheet;
    }

    private static void load(LukaNet.CapeRef cape, Sheet sheet) {
        try {
            byte[] png = LukaNet.fetch(cape.path());
            int[] abgr;
            int w, h;
            try (NativeImage image = NativeImage.read(NativeImage.Format.RGBA, new ByteArrayInputStream(png))) {
                w = image.getWidth();
                h = image.getHeight();
                abgr = image.getPixelsABGR();
            }
            sheet.frameMs = Math.max(20, cape.frameMs); // before cut: the sheet is used once its pixels are set
            if (!cut(abgr, w, h, cape.frames, sheet)) throw new IllegalStateException("bad cape picture");
            sheet.failed = false;
        } catch (Throwable error) {
            sheet.failed = true;
            sheet.failedAt = System.currentTimeMillis();
        } finally {
            sheet.loading = false;
        }
    }

    /**
     * Fills the sheet with the frames in the 64 x 32 layout. A frame twice as wide as tall is that layout already; a frame
     * of 22 x 17 (any multiple) is the cape area alone and goes into the top-left corner of an empty layout. False when the
     * picture fits neither.
     */
    private static boolean cut(int[] src, int w, int h, int frames, Sheet sheet) {
        if (src == null || frames < 1 || w < 22 || w > 2048) return false;
        int fh = h / frames;
        if (fh < 11 || fh * frames > h) return false;
        int outW, outH, copyW, copyH;
        boolean elytra = true;
        if (w == fh * 2 && w % 64 == 0) {
            outW = w;
            outH = fh;
        } else if (w % 22 == 0 && fh == w / 22 * 17) {
            int s = w / 22;
            outW = 64 * s;
            outH = 32 * s;
            elytra = false;
        } else {
            return false;
        }
        copyW = Math.min(w, outW);
        copyH = Math.min(fh, outH);
        int step = 1; // scaled down by halves while it is too big (whole layout multiples only)
        while ((long) (outW / step) * (outH / step) * frames > MAX_PIXELS && outW / step % 128 == 0) step *= 2;
        int dw = outW / step, dh = outH / step;
        if ((long) dw * dh * frames > MAX_PIXELS) return false;
        int[] out = new int[dw * dh * frames];
        for (int f = 0; f < frames; f++) {
            int base = f * dw * dh;
            for (int y = 0; y < dh; y++) {
                int sy = y * step;
                if (sy >= copyH) break;
                int row = (f * fh + sy) * w;
                for (int x = 0; x < dw; x++) {
                    int sx = x * step;
                    if (sx >= copyW) break;
                    out[base + y * dw + x] = src[row + sx];
                }
            }
        }
        sheet.width = dw;
        sheet.frameHeight = dh;
        sheet.frames = frames;
        sheet.elytra = elytra;
        sheet.pixels = out; // last: the render thread starts using the sheet once this is set
        return true;
    }

    /** Test rig: each picture's state. */
    public static String debug() {
        StringBuilder b = new StringBuilder("sheets:");
        for (Map.Entry<String, Sheet> e : sheets.entrySet()) {
            Sheet s = e.getValue();
            b.append(' ').append(e.getKey(), 0, 8).append(s.pixels != null ? "=ok" : s.failed ? "=failed" : s.loading ? "=loading" : "=new")
                    .append('(').append(s.width).append('x').append(s.frameHeight).append(",t").append(s.tries).append(')');
        }
        return b.toString();
    }
}
