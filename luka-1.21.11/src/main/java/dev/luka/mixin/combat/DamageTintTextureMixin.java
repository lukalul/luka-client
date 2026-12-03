package dev.luka.mixin.combat;

import dev.luka.module.combat.DamageTintModule;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** DamageTint: reach the overlay texture's pixels to repaint the hurt rows. */
@Mixin(OverlayTexture.class)
public abstract class DamageTintTextureMixin implements DamageTintModule.OverlayTextureAccess {
    @Shadow @Final private DynamicTexture texture;

    @Override
    public DynamicTexture luka$texture() {
        return texture;
    }
}
