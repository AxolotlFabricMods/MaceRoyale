package org.axolotlmods.maceroyale.test;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.axolotlmods.maceroyale.loot.MatchLoot;

final class LootInteractionChecks {
    private LootInteractionChecks() {
    }

    static void verify(GameTestHelper helper, ServerPlayer player, ChestBlockEntity chest) {
        verifyUpgrade(helper, player);
        var position = Vec3.upFromBottomCenterOf(chest.getBlockPos(), 1);
        player.teleportTo(position.x, position.y, position.z);
        verifyMaceBook(helper, player, chest);
        verifyAnvil(helper, player, chest);
    }

    private static void verifyUpgrade(GameTestHelper helper, ServerPlayer player) {
        var enchants = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var protection = enchants.getOrThrow(Enchantments.PROTECTION);
        var diamond = new ItemStack(Items.DIAMOND_HELMET);
        diamond.set(DataComponents.CUSTOM_NAME, Component.literal("Keep this name"));
        diamond.setDamageValue(diamond.getMaxDamage() / 2);
        diamond.enchant(protection, 2);
        player.setItemSlot(EquipmentSlot.HEAD, diamond);
        var menu = player.inventoryMenu;
        menu.setCarried(new ItemStack(Items.NETHERITE_INGOT, 2));
        menu.clicked(InventoryMenu.ARMOR_SLOT_START, 0, ContainerInput.PICKUP, player);
        var upgraded = player.getItemBySlot(EquipmentSlot.HEAD);
        helper.assertTrue(upgraded.is(Items.NETHERITE_HELMET), "A cursor ingot must upgrade the equipped helmet");
        helper.assertTrue(upgraded.getHoverName().getString().equals("Keep this name"), "Upgrade must preserve the name");
        helper.assertValueEqual(upgraded.getEnchantments().getLevel(protection), 2, "Upgrade protection level");
        helper.assertValueEqual(upgraded.getDamageValue(),
                (int) Math.round((double) diamond.getDamageValue() * upgraded.getMaxDamage() / diamond.getMaxDamage()),
                "Upgrade proportional wear");
        helper.assertValueEqual(menu.getCarried().getCount(), 1, "An armor upgrade uses one ingot");
        menu.setCarried(ItemStack.EMPTY);
    }

    private static void verifyMaceBook(GameTestHelper helper, ServerPlayer player, ChestBlockEntity chest) {
        var enchants = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var density = enchants.getOrThrow(Enchantments.DENSITY);
        var matchBook = new ItemStack(Items.ENCHANTED_BOOK);
        CustomData.update(DataComponents.CUSTOM_DATA, matchBook, data -> {
            var payload = new net.minecraft.nbt.CompoundTag();
            payload.putString("enchantment", "DENSITY");
            payload.putInt("level", 2);
            data.put("maceroyale:mace_book", payload);
        });
        chest.setItem(0, matchBook);
        var menu = ChestMenu.threeRows(11, player.getInventory(), chest);
        try {
            menu.clicked(0, 0, ContainerInput.QUICK_MOVE, player);
            helper.assertTrue(ItemStack.matches(chest.getItem(0), matchBook), "Quick move must not remove a match mace book");
            menu.clicked(0, 0, ContainerInput.PICKUP, player);
            helper.assertTrue(chest.getItem(0).isEmpty() && menu.getCarried().isEmpty(), "Successful mace book click consumes the book");
            helper.assertValueEqual(player.getMainHandItem().getEnchantments().getLevel(density), 2, "Mace book level");
        } finally {
            menu.removed(player);
        }
    }

    private static void verifyAnvil(GameTestHelper helper, ServerPlayer player, ChestBlockEntity chest) {
        ItemStack markedAnvil = ItemStack.EMPTY;
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            if (MatchLoot.isAnvil(chest.getItem(slot))) {
                markedAnvil = chest.removeItemNoUpdate(slot);
                break;
            }
        }
        helper.assertTrue(!markedAnvil.isEmpty(), "With default settings, a core chest always contains a match anvil");
        var support = helper.absolutePos(new BlockPos(2, 1, 2));
        var anvilPos = support.above();
        player.setItemSlot(EquipmentSlot.OFFHAND, markedAnvil);
        var hit = new BlockHitResult(Vec3.upFromBottomCenterOf(support, 1), Direction.UP, support, false);
        var round = MaceRoyale.round();
        helper.assertTrue(round.onUseBlock(player, InteractionHand.OFF_HAND, hit).consumesAction(), "A marked anvil can be placed on arena support");
        helper.assertTrue(round.isMatchAnvil(player.level(), anvilPos), "Placed anvil must be tracked by the match");
        helper.assertTrue(player.level().getBlockState(anvilPos).is(Blocks.ANVIL), "A real vanilla anvil must be placed");
        helper.assertTrue(player.getOffhandItem().isEmpty(), "Anvil placement consumes the item");

        var enchants = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var protection = enchants.getOrThrow(Enchantments.PROTECTION);
        var access = ContainerLevelAccess.create(player.level(), anvilPos);
        var menu = new AnvilMenu(12, player.getInventory(), access);
        try {
            player.setExperienceLevels(0);
            menu.getSlot(AnvilMenu.INPUT_SLOT).set(new ItemStack(Items.LEATHER_BOOTS));
            menu.getSlot(AnvilMenu.ADDITIONAL_SLOT).set(EnchantmentHelper.createBook(new EnchantmentInstance(protection, 3)));
            menu.createResult();
            helper.assertTrue(menu.getSlot(AnvilMenu.RESULT_SLOT).hasItem(), "Anvil offers the protection enchantment at zero XP");
            helper.assertValueEqual(menu.getCost(), 0, "Free protection cost");
            menu.clicked(AnvilMenu.RESULT_SLOT, 0, ContainerInput.PICKUP, player);
            helper.assertTrue(menu.getCarried().is(Items.LEATHER_BOOTS), "A zero-level player can take the real anvil result");
            helper.assertValueEqual(menu.getCarried().getEnchantments().getLevel(protection), 3, "Anvil protection level");
            helper.assertValueEqual(player.experienceLevel, 0, "No experience charged");
            helper.assertTrue(!menu.getSlot(AnvilMenu.INPUT_SLOT).hasItem() && !menu.getSlot(AnvilMenu.ADDITIONAL_SLOT).hasItem(),
                    "Protection consumes armor input and book exactly once");
        } finally {
            menu.removed(player);
        }
    }
}
