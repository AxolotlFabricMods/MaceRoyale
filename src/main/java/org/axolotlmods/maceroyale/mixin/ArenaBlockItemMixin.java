package org.axolotlmods.maceroyale.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockItem.class)
abstract class ArenaBlockItemMixin {
    @Inject(method = "placeBlock", at = @At("HEAD"), cancellable = true)
    private void maceroyale$placeMatchAnvil(BlockPlaceContext context, BlockState state, CallbackInfoReturnable<Boolean> ci) {
        var round = MaceRoyale.round();
        if (round != null && context.getLevel() instanceof ServerLevel level && round.protectedAt(level, context.getClickedPos())) {
            ci.setReturnValue(context.getPlayer() instanceof ServerPlayer player
                    && round.placeAnvil(player, context.getClickedPos(), state, context.getItemInHand()));
        }
    }
}
