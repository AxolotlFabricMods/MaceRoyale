package org.axolotlmods.maceroyale.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.axolotlmods.maceroyale.loot.LootItems;
import org.axolotlmods.maceroyale.loot.MatchAnvilResult;
import org.axolotlmods.maceroyale.loot.MatchLoot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
public abstract class LootMenuMixin {
    @Shadow
    protected abstract void resetQuickCraft();

    // Use the server's real cursor and slots before any vanilla click or item override can take effect.
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void maceroyale$handleMatchLoot(int slotId, int button, ContainerInput input, Player player, CallbackInfo ci) {
        var round = MaceRoyale.round();
        if (!(player instanceof ServerPlayer serverPlayer) || round == null) {
            return;
        }
        AbstractContainerMenu menu = (AbstractContainerMenu) (Object) this;
        Slot slot = slotId >= 0 && slotId < menu.slots.size() ? menu.getSlot(slotId) : null;
        ItemStack cursor = menu.getCarried();
        ItemStack clicked = slot == null ? ItemStack.EMPTY : slot.getItem();
        boolean pickup = input == ContainerInput.PICKUP && (button == 0 || button == 1);

        // PICKUP_ALL searches other slots using the carried stack. Prevent that indirect path as well.
        if (input == ContainerInput.PICKUP_ALL && LootItems.isMaceBook(cursor)) {
            resetQuickCraft();
            ci.cancel();
            return;
        }
        if (slot != null && LootItems.isMaceBook(clicked)) {
            if (pickup && cursor.isEmpty() && slot.isActive() && slot.mayPickup(player)
                    && menu instanceof ChestMenu chestMenu && chestMenu.getContainer() instanceof ChestBlockEntity chest
                    && slot.container == chest && chest.getLevel() == serverPlayer.level()
                    && round.isFighting(serverPlayer)
                    && round.isMatchChest(serverPlayer.level(), chest.getBlockPos())
                    && menu.stillValid(player)) {
                LootItems.applyMaceBook(serverPlayer, slot);
            }
            // Do not allow tagged books to be removed by alternate clicks, even if moved by automation.
            resetQuickCraft();
            ci.cancel();
            return;
        }

        if (input == ContainerInput.CLONE && (MatchLoot.isAnvil(clicked)
                || slotId == AnvilMenu.RESULT_SLOT && menu instanceof MatchAnvilResult result
                        && result.maceroyale$hasFreeProtectionResult())) {
            resetQuickCraft();
            ci.cancel();
            return;
        }
        if (pickup && slot != null && slot.container == player.getInventory() && cursor.is(Items.NETHERITE_INGOT)
                && round.isFighting(serverPlayer)
                && slot.isActive() && !slot.isFake() && menu.stillValid(player)) {
            ItemStack upgrade = LootItems.upgradeArmor(clicked);
            if (!upgrade.isEmpty()) {
                if (slot.mayPickup(player) && slot.mayPlace(upgrade)) {
                    slot.setByPlayer(upgrade, clicked);
                    menu.setCarried(cursor.getCount() == 1 ? ItemStack.EMPTY : cursor.copyWithCount(cursor.getCount() - 1));
                }
                resetQuickCraft();
                ci.cancel();
            }
        }
        // ServerGamePacketListenerImpl reconciles slot and cursor predictions after clicked returns.
    }
}
