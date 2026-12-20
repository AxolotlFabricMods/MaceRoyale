package org.axolotlmods.maceroyale.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.axolotlmods.maceroyale.drop.Airdrop;
import org.axolotlmods.maceroyale.drop.TemporaryElytra;
import org.axolotlmods.maceroyale.match.RoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class TransportServerPlayerMixin {
    @Inject(method = "broadcastToPlayer", at = @At("HEAD"), cancellable = true)
    private void maceroyale$hideFellowPassenger(ServerPlayer observer, CallbackInfoReturnable<Boolean> callback) {
        if (Airdrop.hidesPassenger((ServerPlayer) (Object) this, observer)) {
            callback.setReturnValue(false);
        }
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void maceroyale$saveAirdropChest(ValueOutput output, CallbackInfo callback) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        if (Airdrop.isTransportVehicle(player.getVehicle())) {
            output.discard("RootVehicle");
        }
        RoundManager round = MaceRoyale.round();
        Airdrop airdrop = round == null ? null : round.airdrop();
        if (airdrop != null) {
            TemporaryElytra.saveBackup(output, airdrop.savedChest(player));
        }
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void maceroyale$recoverAirdropChest(ValueInput input, CallbackInfo callback) {
        TemporaryElytra.recoverSavedGear((ServerPlayer) (Object) this, input);
    }
}
