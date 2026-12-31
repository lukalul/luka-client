package dev.fastpacks;

import dev.fastpacks.mixin.ResourcePackEntryInvoker;
import java.awt.image.BufferedImage;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import net.minecraft.client.resources.IResourcePack;
import net.minecraft.client.resources.ResourcePackRepository;
import net.minecraft.client.resources.ResourcePackRepository$Entry;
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
    private static volatile int loads;

    private volatile IResourcePack now;

    private MixSlot() { }

    /** What the game reads from, weakest first, and which of it are chosen packs. */
    private static List<IResourcePack> last;
    private static final List<IResourcePack> chosen = new ArrayList<IResourcePack>();
    private static final List<PackStack.Pack> files = new ArrayList<PackStack.Pack>();
    private static PackStack.Pack file;

    /** The game is about to read from {@code packs}, weakest first: puts the slot in, with the mix when it is among them. */
    public static List<IResourcePack> into(List<IResourcePack> packs, ResourcePackRepository from) {
        IResourcePack mix = LiveMix.pack(), server = from.getResourcePackInstance();
        chosen.clear();
        files.clear();
        for (Object o : from.getRepositoryEntries()) {
            ResourcePackRepository$Entry entry = (ResourcePackRepository$Entry) o;
            if (entry.getResourcePack() == mix) continue;
            chosen.add(entry.getResourcePack());
            files.add(new PackStack.Pack(((ResourcePackEntryInvoker) entry).fastpacks$file()));
        }
        file = mix == null ? null : new PackStack.Pack(LiveMix.file());
        int at = mix == null ? -1 : packs.indexOf(mix);
        SLOT.now = at < 0 ? null : mix;
        if (at >= 0) packs.set(at, SLOT);
        else {
            at = server == null ? -1 : packs.lastIndexOf(server);
            packs.add(at < 0 ? packs.size() : at, SLOT);
        }
        used = true;
        loads++;
        last = new ArrayList<IResourcePack>(packs);
        return packs;
    }

    /** The list the game really reads from, with what others have put into it after {@link #into}. */
    public static void reads(List<IResourcePack> packs) {
        last = new ArrayList<IResourcePack>(packs);
    }

    /** A number that changes whenever the game reads from its packs anew. */
    static int loads() {
        return loads;
    }

    /** The files of the chosen packs the game shows now, weakest first, with the mix. Client thread only. */
    static List<PackStack.Pack> packs() {
        List<PackStack.Pack> out = new ArrayList<PackStack.Pack>(files);
        if (file != null) out.add(file);
        return out;
    }

    /** What the game would read from with these packs (without the mix) chosen instead, null when that is not known. */
    static List<IResourcePack> with(List<IResourcePack> others) {
        if (last == null || last.indexOf(SLOT) < 0) return null;
        List<IResourcePack> out = new ArrayList<IResourcePack>(last);
        int at = -1;
        for (IResourcePack old : chosen) {
            int i = out.indexOf(old);
            if (at < 0) at = i;
            if (i >= 0) out.remove(i);
        }
        out.addAll(at < 0 ? out.indexOf(SLOT) : at, others);
        return out;
    }

    static boolean has(ResourceLocation name) {
        return SLOT.resourceExists(name);
    }

    /** Puts another mix (null: none) in; false when the game does not read from the slot. Client thread only. */
    static boolean put(IResourcePack mix) {
        SLOT.now = mix;
        file = mix == null ? null : new PackStack.Pack(LiveMix.file());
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
