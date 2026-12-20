package org.axolotlmods.maceroyale.mixin;

import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.EquipmentSlot;
import org.axolotlmods.maceroyale.drop.Airdrop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class TransportGearPacketMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleContainerClick", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"),
            cancellable = true)
    private void maceroyale$lockTemporaryGear(ServerboundContainerClickPacket packet, CallbackInfo callback) {
        if (Airdrop.isTemporaryElytra(player.getItemBySlot(EquipmentSlot.CHEST))) {
            player.containerMenu.sendAllDataToRemote();
            callback.cancel();
        }
    }

    @Inject(method = "handleSetCreativeModeSlot", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"),
            cancellable = true)
    private void maceroyale$denyCreativeTemporaryGear(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo callback) {
        if (Airdrop.isTemporaryElytra(packet.itemStack())
                || Airdrop.isTemporaryElytra(player.getItemBySlot(EquipmentSlot.CHEST))) {
            player.inventoryMenu.sendAllDataToRemote();
            callback.cancel();
        }
    }
}
