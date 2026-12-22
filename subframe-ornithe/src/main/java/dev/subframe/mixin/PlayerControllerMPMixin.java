package dev.subframe.mixin;

import dev.subframe.SubFrameMod;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The player's own block placing and breaking, which the client shows at once and the server confirms one ping later (or,
 * for the break effect, never sends to the breaker at all): recorded as the player saw it, so replays show own blocks on
 * time with their break particles and sound. The crack stages are recorded in WorldMixin.
 */
@Mixin(PlayerControllerMP.class)
abstract class PlayerControllerMPMixin {
    @Unique private IBlockState subframe$breaking;

    /** A right click on a block: the block may change there (snow, tall grass) or on the clicked face's side. */
    @Inject(method = "onPlayerRightClick", at = @At("RETURN"), require = 0)
    private void subframe$placed(EntityPlayerSP player, WorldClient world, ItemStack stack, BlockPos pos, EnumFacing side, Vec3 hit,
                                 CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() || pos == null) return;
        SubFrameMod.onOwnBlock(world, pos);
        if (side != null) SubFrameMod.onOwnBlock(world, pos.offset(side));
    }

    /** The hit sound every few ticks while mining: client only, so it is recorded as a sound packet too. */
    @org.spongepowered.asm.mixin.injection.Redirect(method = "onPlayerDamageBlock", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/audio/SoundHandler;playSound(Lnet/minecraft/client/audio/ISound;)V"))
    private void subframe$digSound(net.minecraft.client.audio.SoundHandler handler, net.minecraft.client.audio.ISound sound) {
        handler.playSound(sound);
        if (sound != null) {
            SubFrameMod.onOwnSound(sound.getSoundLocation().toString(), sound.getXPosF(), sound.getYPosF(), sound.getZPosF(),
                sound.getVolume(), sound.getPitch());
        }
    }

    @Inject(method = "onPlayerDestroyBlock", at = @At("HEAD"), require = 0)
    private void subframe$breakStart(BlockPos pos, EnumFacing side, CallbackInfoReturnable<Boolean> cir) {
        WorldClient world = Minecraft.getMinecraft().theWorld;
        subframe$breaking = world == null || pos == null ? null : world.getBlockState(pos);
    }

    @Inject(method = "onPlayerDestroyBlock", at = @At("RETURN"), require = 0)
    private void subframe$broken(BlockPos pos, EnumFacing side, CallbackInfoReturnable<Boolean> cir) {
        IBlockState was = subframe$breaking;
        subframe$breaking = null;
        if (!cir.getReturnValueZ()) return;
        WorldClient world = Minecraft.getMinecraft().theWorld;
        SubFrameMod.onOwnBlockBroken(world, pos, was);
        SubFrameMod.onOwnBlock(world, pos);
    }
}
