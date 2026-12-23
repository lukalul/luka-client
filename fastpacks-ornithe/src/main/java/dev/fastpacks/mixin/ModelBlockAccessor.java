package dev.fastpacks.mixin;

import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.block.model.BlockPart;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.block.model.ModelBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ModelBlock.class)
public interface ModelBlockAccessor {
    @Invoker("<init>")
    static ModelBlock fastpacks$create(List<BlockPart> parts, Map<String, String> textures, boolean occlusion, boolean gui3d, ItemCameraTransforms transforms) {
        throw new AssertionError();
    }

    @Accessor("textures")
    Map<String, String> fastpacks$textures();
}
