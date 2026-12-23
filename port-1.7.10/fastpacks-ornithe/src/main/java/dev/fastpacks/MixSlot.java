package dev.fastpacks;

import java.awt.image.BufferedImage;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.data.IMetadataSection;
import net.minecraft.client.resources.data.IMetadataSerializer;
import net.minecraft.util.ResourceLocation;

/**
 * The place of the mix in the packs the game reads from: above the chosen ones, below a server's. It is always there, also
 * without a mix, so another mix can be put into it while the game runs.
 */
public final class MixSlot implements IResourcePack {
    private static final MixSlot SLOT = new MixSlot();
    private static boolean used;
    /** How often everything was loaded; a change in small steps that sees this move has nothing left to do. */
    static int loads;

    private volatile IResourcePack now;

    private MixSlot() { }

    /** The game is about to read from {@code packs}, weakest first: puts the slot in, with the mix when it is among them. */
    public static List<IResourcePack> into(List<IResourcePack> packs, IResourcePack server) {
        IResourcePack mix = LiveMix.pack();
        int at = mix == null ? -1 : packs.indexOf(mix);
        SLOT.now = at < 0 ? null : mix;
        if (at >= 0) packs.set(at, SLOT);
        else {
            at = server == null ? -1 : packs.lastIndexOf(server);
            packs.add(at < 0 ? packs.size() : at, SLOT);
        }
        used = true;
        loads++;
        return packs;
    }

    /** Puts another mix (null: none) in; false when the game does not read from the slot. Client thread only. */
    static boolean put(IResourcePack mix) {
        SLOT.now = mix;
        return used;
    }

    /** The game catches this one, but its methods do not say here that they throw it. */
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T missing(String name) throws T {
        throw (T) new FileNotFoundException(name);
    }

    @Override public InputStream getInputStream(ResourceLocation name) {
        IResourcePack mix = now;
        if (mix == null) throw MixSlot.<RuntimeException>missing(name.toString());
        return mix.getInputStream(name);
    }

    @Override public boolean resourceExists(ResourceLocation name) {
        IResourcePack mix = now;
        return mix != null && mix.resourceExists(name);
    }

    @Override public Set<String> getResourceDomains() {
        return Collections.singleton("minecraft");
    }

    @Override public IMetadataSection getPackMetadata(IMetadataSerializer serializer, String section) {
        IResourcePack mix = now;
        return mix == null ? null : mix.getPackMetadata(serializer, section);
    }

    @Override public BufferedImage getPackImage() {
        IResourcePack mix = now;
        if (mix == null) throw MixSlot.<RuntimeException>missing("pack.png");
        return mix.getPackImage();
    }

    @Override public String getPackName() {
        return "My mix";
    }
}
