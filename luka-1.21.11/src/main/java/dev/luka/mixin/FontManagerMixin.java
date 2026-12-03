package dev.luka.mixin;

import com.mojang.blaze3d.font.GlyphProvider;
import dev.luka.gui.Txt;
import dev.luka.gui.UiFont;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.gui.font.FontOption;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * luka's text width cache is dropped when the game's fonts change (resource reload, Force Unicode Font), and luka's own
 * font (luka:ui*, Roboto) is added after each reload (UiFont.install: without Fabric API luka's assets are not game
 * resources). A font that fails to load is left out; luka's text then stays in Minecraft's font.
 */
@Mixin(FontManager.class)
public abstract class FontManagerMixin {
    @Shadow @Final private Map<Identifier, FontSet> fontSets;
    @Shadow @Final private List<GlyphProvider> providersToClose;

    @Shadow
    private FontSet createFontSet(Identifier id, List<GlyphProvider.Conditional> providers, Set<FontOption> options) {
        throw new AssertionError();
    }

    @Shadow
    private static Set<FontOption> getFontOptions(Options options) {
        throw new AssertionError();
    }

    @Inject(method = "apply", at = @At("TAIL"), require = 0)
    private void luka$fontsApplied(CallbackInfo ci) {
        try {
            Set<FontOption> options = getFontOptions(Minecraft.getInstance().options);
            UiFont.install(fontSets, providersToClose, (id, providers) -> createFontSet(id, providers, options),
                    set -> ((FontSetAccessor) set).luka$allProviders());
        } catch (Throwable t) {
            dev.luka.Luka.report("luka font", t);
        }
        Txt.fontsChanged();
    }

    @Inject(method = "updateOptions", at = @At("TAIL"), require = 0)
    private void luka$fontOptions(CallbackInfo ci) {
        Txt.fontsChanged();
    }
}
