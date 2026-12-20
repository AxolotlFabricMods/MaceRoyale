package org.axolotlmods.maceroyale.mixin;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.axolotlmods.maceroyale.drop.Airdrop;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ServerCommonPacketListenerImpl.class)
abstract class TransportConnectionMixin {
    @Shadow @Final protected MinecraftServer server;

    @ModifyVariable(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private Packet<?> maceroyale$filterAirdropPassengers(Packet<?> packet) {
        if ((packet instanceof ClientboundSetPassengersPacket || packet instanceof ClientboundBundlePacket)
                && server.isSameThread() && (Object) this instanceof ServerGamePacketListenerImpl listener) {
            return Airdrop.filterPassengerPackets(listener.player, packet);
        }
        return packet;
    }
}
