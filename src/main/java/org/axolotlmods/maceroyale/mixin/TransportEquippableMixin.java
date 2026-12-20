package org.axolotlmods.maceroyale.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;
import org.axolotlmods.maceroyale.drop.Airdrop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Equippable.class)
abstract class TransportEquippableMixin {
    @Inject(method = "swapWithEquipmentSlot", at = @At("HEAD"), cancellable = true)
    private void maceroyale$denyChestSwap(ItemStack stack, Player player, CallbackInfoReturnable<InteractionResult> callback) {
        Equippable equipment = (Equippable) (Object) this;
        if (player instanceof ServerPlayer && equipment.slot() == EquipmentSlot.CHEST
                && Airdrop.isTemporaryElytra(player.getItemBySlot(EquipmentSlot.CHEST))) {
            callback.setReturnValue(InteractionResult.FAIL);
        }
    }
}
