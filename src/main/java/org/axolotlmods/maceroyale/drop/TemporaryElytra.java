package org.axolotlmods.maceroyale.drop;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public final class TemporaryElytra {
    private static final String BACKUP_KEY = "maceroyale:airdrop_chest_backup";
    private static final CompoundTag MARKER = new CompoundTag();

    static {
        MARKER.putBoolean("maceroyale:temporary_elytra", true);
    }

    private TemporaryElytra() {
    }

    static ItemStack create(ServerPlayer player) {
        ItemStack elytra = new ItemStack(Items.ELYTRA);
        CustomData.set(DataComponents.CUSTOM_DATA, elytra, MARKER);
        elytra.set(DataComponents.CUSTOM_NAME, Component.literal("空投鞘翅"));
        elytra.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
        var enchantments = player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        enchantments.get(Enchantments.BINDING_CURSE).ifPresent(holder -> elytra.enchant(holder, 1));
        enchantments.get(Enchantments.VANISHING_CURSE).ifPresent(holder -> elytra.enchant(holder, 1));
        return elytra;
    }

    static boolean isTemporary(ItemStack stack) {
        if (stack.getItem() != Items.ELYTRA) {
            return false;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.matchedBy(MARKER);
    }

    static void restore(ServerPlayer player, ItemStack originalChest) {
        clearTemporaryGear(player);
        ItemStack replacementChest = player.getItemBySlot(EquipmentSlot.CHEST);
        player.setItemSlot(EquipmentSlot.CHEST, originalChest);
        if (!replacementChest.isEmpty()) {
            // Preserve an intervening external real item as well as the original.
            player.getInventory().placeItemBackInInventory(replacementChest, Prediction.SERVER_ONLY);
        }
        if (player.isFallFlying()) {
            player.stopFallFlying();
        }
    }

    private static void clearTemporaryGear(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (isTemporary(inventory.getItem(slot))) {
                inventory.setItem(slot, ItemStack.EMPTY);
            }
        }
        for (EquipmentSlot slot : EquipmentSlot.VALUES) {
            if (isTemporary(player.getItemBySlot(slot))) {
                player.setItemSlot(slot, ItemStack.EMPTY);
            }
        }
        if (isTemporary(player.containerMenu.getCarried())) {
            player.containerMenu.setCarried(ItemStack.EMPTY);
        }
    }

    public static void saveBackup(ValueOutput output, ItemStack originalChest) {
        if (originalChest != null && !originalChest.isEmpty()) {
            // Autosaves and disconnect saves can precede the round's cleanup callback.
            output.store(BACKUP_KEY, ItemStack.CODEC, originalChest);
        }
    }

    public static void recoverSavedGear(ServerPlayer player, ValueInput input) {
        ItemStack original = input.read(BACKUP_KEY, ItemStack.CODEC).orElse(ItemStack.EMPTY);
        if (!original.isEmpty() || isTemporary(player.getItemBySlot(EquipmentSlot.CHEST))) {
            restore(player, original);
        }
    }
}
