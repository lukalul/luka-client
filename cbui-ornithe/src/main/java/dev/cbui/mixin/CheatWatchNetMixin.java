package dev.cbui.mixin;

import dev.cbui.feature.cheatwatch.CheatWatchModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.Entity;
import net.minecraft.network.play.server.S03PacketTimeUpdate;
import net.minecraft.network.play.server.S0BPacketAnimation;
import net.minecraft.network.play.server.S0CPacketSpawnPlayer;
import net.minecraft.network.play.server.S0EPacketSpawnObject;
import net.minecraft.network.play.server.S14PacketEntity;
import net.minecraft.network.play.server.S18PacketEntityTeleport;
import net.minecraft.network.play.server.S19PacketEntityStatus;
import net.minecraft.network.play.server.S22PacketMultiBlockChange;
import net.minecraft.network.play.server.S23PacketBlockChange;
import net.minecraft.network.play.server.S25PacketBlockBreakAnim;
import net.minecraft.network.play.server.S27PacketExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Cheater Alerts: what the server says about other players, read after the game has used it. Changes and sends nothing. */
@Mixin(NetHandlerPlayClient.class)
public abstract class CheatWatchNetMixin {
  @Inject(method = "handleEntityMovement", at = @At("TAIL"), require = 0)
  private void cbui$watchMove(S14PacketEntity packet, CallbackInfo ci) {
    CheatWatchModule card = CheatWatchModule.active();
    if (card == null || Minecraft.getMinecraft().theWorld == null) return;
    card.other();
    Entity who = packet.getEntity(Minecraft.getMinecraft().theWorld);
    if (who == null) return;
    if (packet.m_73917324()) card.look(who.getEntityId(), packet.m_00355134() * 360 / 256f, packet.m_41040894() * 360 / 256f, packet.getOnGround());
    else card.ground(who.getEntityId(), packet.getOnGround());
  }

  @Inject(method = "handleEntityTeleport", at = @At("TAIL"), require = 0)
  private void cbui$watchTeleport(S18PacketEntityTeleport packet, CallbackInfo ci) {
    CheatWatchModule card = CheatWatchModule.active();
    if (card == null) return;
    card.other();
    card.look(packet.getEntityId(), packet.getYaw() * 360 / 256f, packet.getPitch() * 360 / 256f, packet.getOnGround());
  }

  @Inject(method = "handleSpawnPlayer", at = @At("TAIL"), require = 0)
  private void cbui$watchSpawn(S0CPacketSpawnPlayer packet, CallbackInfo ci) {
    CheatWatchModule card = CheatWatchModule.active();
    if (card != null) card.look(packet.getEntityID(), packet.getYaw() * 360 / 256f, packet.getPitch() * 360 / 256f, true);
  }

  @Inject(method = "handleAnimation", at = @At("TAIL"), require = 0)
  private void cbui$watchSwing(S0BPacketAnimation packet, CallbackInfo ci) {
    CheatWatchModule card = CheatWatchModule.active();
    if (card != null && packet.getAnimationType() == 0) card.swing(packet.getEntityID());
  }

  @Inject(method = "handleEntityStatus", at = @At("TAIL"), require = 0)
  private void cbui$watchHurt(S19PacketEntityStatus packet, CallbackInfo ci) {
    CheatWatchModule card = CheatWatchModule.active();
    if (card == null || packet.getOpCode() != 2 || Minecraft.getMinecraft().theWorld == null) return;
    Entity who = packet.getEntity(Minecraft.getMinecraft().theWorld);
    if (who != null) card.hurt(who.getEntityId());
  }

  @Inject(method = "handleBlockBreakAnim", at = @At("TAIL"), require = 0)
  private void cbui$watchMining(S25PacketBlockBreakAnim packet, CallbackInfo ci) {
    CheatWatchModule card = CheatWatchModule.active();
    if (card != null) card.mining(packet.getBreakerId(), packet.getPosition(), packet.getProgress());
  }

  @Inject(method = "handleBlockChange", at = @At("TAIL"), require = 0)
  private void cbui$watchBlock(S23PacketBlockChange packet, CallbackInfo ci) {
    CheatWatchModule card = CheatWatchModule.active();
    if (card != null) card.changed(packet.getBlockPosition(), packet.getBlockState());
  }

  @Inject(method = "handleMultiBlockChange", at = @At("TAIL"), require = 0)
  private void cbui$watchBlocks(S22PacketMultiBlockChange packet, CallbackInfo ci) {
    CheatWatchModule card = CheatWatchModule.active();
    if (card == null || packet.getChangedBlocks().length > 64) return; // whole builds, not players
    for (S22PacketMultiBlockChange.BlockUpdateData block : packet.getChangedBlocks()) card.changed(block.getPos(), block.getBlockState());
  }

  @Inject(method = "handleSpawnObject", at = @At("TAIL"), require = 0)
  private void cbui$watchPotion(S0EPacketSpawnObject packet, CallbackInfo ci) {
    CheatWatchModule card = CheatWatchModule.active();
    if (card != null && packet.getType() == 73) card.potion(packet.getX() / 32.0, packet.getY() / 32.0, packet.getZ() / 32.0);
  }

  @Inject(method = "handleTimeUpdate", at = @At("TAIL"), require = 0)
  private void cbui$watchTime(S03PacketTimeUpdate packet, CallbackInfo ci) {
    CheatWatchModule card = CheatWatchModule.active();
    if (card != null) card.time();
  }

  @Inject(method = "handleExplosion", at = @At("TAIL"), require = 0)
  private void cbui$watchExplosion(S27PacketExplosion packet, CallbackInfo ci) {
    CheatWatchModule card = CheatWatchModule.active();
    if (card != null) card.explosion();
  }
}
