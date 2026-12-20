package org.axolotlmods.maceroyale.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class MatchPlayerMixin {
    @Inject(method = "die", at = @At("HEAD"))
    private void maceroyale$beforeDeath(DamageSource source, CallbackInfo ci) {
        var round = MaceRoyale.round();
        if (round != null) {
            round.beforeDeath((ServerPlayer) (Object) this);
        }
    }

    @Inject(method = "drop(Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/util/Prediction;)Lnet/minecraft/world/entity/item/ItemEntity;",
            at = @At("RETURN"))
    private void maceroyale$tagThrown(ItemStack stack, boolean thrown, Prediction prediction, CallbackInfoReturnable<ItemEntity> ci) {
        var round = MaceRoyale.round();
        if (round != null) {
            round.tagThrown((ServerPlayer) (Object) this, ci.getReturnValue());
        }
    }
}
