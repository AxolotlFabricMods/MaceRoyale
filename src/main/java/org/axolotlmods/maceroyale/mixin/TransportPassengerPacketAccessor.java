package org.axolotlmods.maceroyale.mixin;

import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientboundSetPassengersPacket.class)
public interface TransportPassengerPacketAccessor {
    @Mutable
    @Accessor("passengers")
    void maceroyale$setPassengers(int[] passengers);
}
