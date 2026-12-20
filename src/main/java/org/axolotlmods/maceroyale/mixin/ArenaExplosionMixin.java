package org.axolotlmods.maceroyale.mixin;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerExplosion;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ServerExplosion.class)
abstract class ArenaExplosionMixin {
    // Keep the vanilla entity knockback and damage pass, but omit protected block interactions.
    @ModifyVariable(method = "interactWithBlocks", at = @At("HEAD"), argsOnly = true)
    private List<BlockPos> maceroyale$filterBlockInteractions(List<BlockPos> affected) {
        var round = MaceRoyale.round();
        if (round == null || round.airdrop() == null) {
            return affected;
        }
        var level = ((ServerExplosion) (Object) this).level();
        var filtered = new ArrayList<>(affected);
        filtered.removeIf(pos -> round.protectedAt(level, pos));
        return filtered;
    }
}
