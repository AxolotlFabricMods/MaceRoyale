package org.axolotlmods.maceroyale.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.axolotlmods.maceroyale.match.RoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
abstract class MatchItemPickupMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void maceroyale$expireOldMatchDrop(CallbackInfo ci) {
        var round = MaceRoyale.round();
        ItemEntity item = (ItemEntity) (Object) this;
        if (round != null && RoundManager.isMatchDrop(item) && !round.updateDrop(item)) {
            ci.cancel();
        }
    }

    @Inject(method = "tryToMerge", at = @At("HEAD"), cancellable = true)
    private void maceroyale$keepMatchDropsSeparate(ItemEntity other, CallbackInfo ci) {
        ItemEntity item = (ItemEntity) (Object) this;
        if ((RoundManager.isMatchDrop(item) || RoundManager.isMatchDrop(other)) && !item.entityTags().equals(other.entityTags())) {
            ci.cancel();
        }
    }

    @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
    private void maceroyale$authorizePickup(Player player, CallbackInfo ci) {
        var round = MaceRoyale.round();
        if (round != null && player instanceof ServerPlayer serverPlayer
                && !round.allowItemPickup(serverPlayer, (ItemEntity) (Object) this)) {
            ci.cancel();
        }
    }
}
