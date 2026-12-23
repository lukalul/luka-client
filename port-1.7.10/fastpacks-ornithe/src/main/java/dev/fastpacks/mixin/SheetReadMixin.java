package dev.fastpacks.mixin;

import dev.fastpacks.Prepared;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import javax.imageio.ImageIO;
import net.minecraft.client.renderer.texture.TextureMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Pictures on a sheet that were unpacked beforehand are taken as they are. */
@Mixin(TextureMap.class)
public abstract class SheetReadMixin {
    @Redirect(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Ljavax/imageio/ImageIO;read(Ljava/io/InputStream;)Ljava/awt/image/BufferedImage;", remap = false), require = 0, expect = 0)
    private BufferedImage fastpacks$ready(InputStream in) throws IOException {
        return in instanceof Prepared.Stream ? ((Prepared.Stream) in).image : ImageIO.read(in);
    }
}
