package org.axolotlmods.maceroyale.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.axolotlmods.maceroyale.match.RoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HopperBlockEntity.class)
abstract class ArenaHopperMixin {
    @Inject(method = "getBlockContainer", at = @At("HEAD"), cancellable = true)
    private static void maceroyale$isolateMatchChest(Level level, BlockPos pos, BlockState state, CallbackInfoReturnable<Container> ci) {
        var round = MaceRoyale.round();
        if (round != null && level instanceof ServerLevel serverLevel && round.isMatchChest(serverLevel, pos)) {
            ci.setReturnValue(null);
        }
    }

    @Inject(method = "addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z",
            at = @At("HEAD"), cancellable = true)
    private static void maceroyale$isolateMatchDrop(Container container, ItemEntity item, CallbackInfoReturnable<Boolean> ci) {
        if (RoundManager.isMatchDrop(item)) {
            ci.setReturnValue(false);
        }
    }
}
