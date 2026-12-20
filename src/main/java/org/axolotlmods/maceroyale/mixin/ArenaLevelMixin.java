package org.axolotlmods.maceroyale.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.axolotlmods.maceroyale.match.RoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
abstract class ArenaLevelMixin {
    @Inject(method = "setBlock", at = @At("HEAD"), cancellable = true)
    private void maceroyale$protectChanges(BlockPos pos, BlockState state, int flags, int recursion, CallbackInfoReturnable<Boolean> ci) {
        var round = MaceRoyale.round();
        if (round != null && (Object) this instanceof ServerLevel level && !round.allowWorldChange(level, pos, state)) {
            ci.setReturnValue(false);
        }
    }

    // Vanilla can spawn drops before attempting setBlock. Reject protected destruction earlier.
    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void maceroyale$protectBreak(BlockPos pos, boolean drops, Entity cause, int recursion, CallbackInfoReturnable<Boolean> ci) {
        var round = MaceRoyale.round();
        if (round != null && (Object) this instanceof ServerLevel level && round.protectedAt(level, pos)
                && !RoundManager.isGrass(level.getBlockState(pos))) {
            ci.setReturnValue(false);
        }
    }
}
