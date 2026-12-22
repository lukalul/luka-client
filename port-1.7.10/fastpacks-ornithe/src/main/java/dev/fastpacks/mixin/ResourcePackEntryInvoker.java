package dev.fastpacks.mixin;

import java.io.File;
import net.minecraft.client.resources.ResourcePackRepository;
import net.minecraft.client.resources.ResourcePackRepository$Entry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ResourcePackRepository$Entry.class)
public interface ResourcePackEntryInvoker {
    @Invoker("<init>")
    static ResourcePackRepository$Entry fastpacks$create(ResourcePackRepository owner, File file) {
        throw new AssertionError();
    }

    /** The pack's zip or folder. */
    @Accessor("resourcePackFile")
    File fastpacks$file();
}
