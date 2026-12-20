package org.axolotlmods.maceroyale.loot;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

public final class LootItems {
    enum MaceEnchantment {
        DENSITY(Enchantments.DENSITY), BREACH(Enchantments.BREACH), WIND_BURST(Enchantments.WIND_BURST);

        private final ResourceKey<Enchantment> key;

        MaceEnchantment(ResourceKey<Enchantment> key) {
            this.key = key;
        }

        ResourceKey<Enchantment> key() {
            return key;
        }
    }

    private static final String MATCH_ANVIL = "maceroyale:match_anvil";
    private static final String MACE_BOOK = "maceroyale:mace_book";
    private static final String BOOK_ENCHANTMENT = "enchantment";
    private static final String BOOK_LEVEL = "level";

    private LootItems() {}

    static ItemStack anvil() {
        ItemStack stack = new ItemStack(Items.ANVIL);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean(MATCH_ANVIL, true));
        stack.set(DataComponents.ITEM_NAME, Component.literal("比赛铁砧"));
        stack.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("放置后可免费为盔甲附保护"))));
        return stack;
    }

    static boolean isAnvil(ItemStack stack) {
        return stack.is(Items.ANVIL) && customData(stack).getBooleanOr(MATCH_ANVIL, false);
    }

    static ItemStack maceBook(MaceEnchantment kind, Holder<Enchantment> enchantment, int level) {
        // Store the payload only as custom data: even if moved by an external mechanism, it is not a normal anvil book.
        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        int clampedLevel = Math.min(level, enchantment.value().getMaxLevel());
        CompoundTag payload = new CompoundTag();
        payload.putString(BOOK_ENCHANTMENT, kind.name());
        payload.putInt(BOOK_LEVEL, clampedLevel);
        CustomData.update(DataComponents.CUSTOM_DATA, book, tag -> tag.put(MACE_BOOK, payload));
        book.set(DataComponents.ITEM_NAME, Component.literal("比赛重锤附魔书").withStyle(ChatFormatting.LIGHT_PURPLE));
        book.set(DataComponents.LORE, new ItemLore(List.of(Enchantment.getFullname(enchantment, clampedLevel),
                Component.literal("空手点击，让这本书直接附到重锤上"))));
        book.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return book;
    }

    public static boolean isMaceBook(ItemStack stack) {
        return stack.is(Items.ENCHANTED_BOOK) && customData(stack).contains(MACE_BOOK);
    }

    public static void applyMaceBook(ServerPlayer player, Slot bookSlot) {
        ItemStack book = bookSlot.getItem();
        Inventory inventory = player.getInventory();
        int maceSlot = inventory.getSelectedSlot();
        if (!inventory.getSelectedItem().is(Items.MACE)) {
            maceSlot = Inventory.NOT_FOUND_INDEX;
            for (int slot = 0; slot <= Inventory.SLOT_OFFHAND; slot++) {
                if (inventory.getItem(slot).is(Items.MACE)) {
                    if (maceSlot != Inventory.NOT_FOUND_INDEX) {
                        player.sendSystemMessage(Component.literal("你有多把重锤，请在主手持有需要附魔的那一把。"));
                        return;
                    }
                    maceSlot = slot;
                }
            }
            if (maceSlot == Inventory.NOT_FOUND_INDEX) {
                player.sendSystemMessage(Component.literal("你需要携带一把重锤才能使用这本书。"));
                return;
            }
        }

        CompoundTag payload = customData(book).getCompoundOrEmpty(MACE_BOOK);
        String name = payload.getStringOr(BOOK_ENCHANTMENT, "");
        int level = payload.getIntOr(BOOK_LEVEL, 0);
        for (MaceEnchantment kind : MaceEnchantment.values()) {
            if (kind.name().equals(name)) {
                Holder<Enchantment> enchantment = player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(kind.key());
                ItemStack updated = applyEnchantment(inventory.getItem(maceSlot), enchantment, level);
                if (!updated.isEmpty()) {
                    bookSlot.setByPlayer(book.getCount() == 1 ? ItemStack.EMPTY : book.copyWithCount(book.getCount() - 1), book);
                    inventory.setItem(maceSlot, updated);
                    inventory.setChanged();
                    // The offhand is not a visible slot in a ChestMenu.
                    if (maceSlot == Inventory.SLOT_OFFHAND) {
                        player.connection.send(inventory.createInventoryUpdatePacket(maceSlot));
                    }
                    return;
                }
                break;
            }
        }
        player.sendSystemMessage(Component.literal("这本书与重锤上的附魔冲突，或无法提升等级。"));
    }

    public static ItemStack upgradeArmor(ItemStack base) {
        if (base.getCount() != 1) {
            return ItemStack.EMPTY;
        }
        Item upgrade;
        if (base.is(Items.DIAMOND_HELMET)) {
            upgrade = Items.NETHERITE_HELMET;
        } else if (base.is(Items.DIAMOND_CHESTPLATE)) {
            upgrade = Items.NETHERITE_CHESTPLATE;
        } else if (base.is(Items.DIAMOND_LEGGINGS)) {
            upgrade = Items.NETHERITE_LEGGINGS;
        } else if (base.is(Items.DIAMOND_BOOTS)) {
            upgrade = Items.NETHERITE_BOOTS;
        } else {
            return ItemStack.EMPTY;
        }

        // Transmutation carries the component patch, not diamond's base armor stats or durability defaults.
        ItemStack result = base.transmuteCopy(upgrade);
        if (base.getMaxDamage() > 0 && result.getMaxDamage() > 0) {
            double wear = (double) base.getDamageValue() / base.getMaxDamage();
            int damage = (int) Math.round(wear * result.getMaxDamage());
            result.setDamageValue(Math.min(damage, result.getMaxDamage() - 1));
        }
        return result;
    }

    public static boolean isProtectionRecipe(ItemStack base, ItemStack addition) {
        if (base.getCount() != 1 || !base.is(ItemTags.ARMOR_ENCHANTABLE) || !addition.is(Items.ENCHANTED_BOOK)) {
            return false;
        }
        ItemEnchantments enchantments = EnchantmentHelper.getEnchantmentsForCrafting(addition);
        return enchantments.size() == 1 && enchantments.keySet().iterator().next().is(Enchantments.PROTECTION);
    }

    public static ItemStack protectionResult(ItemStack base, ItemStack addition) {
        ItemEnchantments enchantments = EnchantmentHelper.getEnchantmentsForCrafting(addition);
        Holder<Enchantment> protection = enchantments.keySet().iterator().next();
        ItemStack result = applyEnchantment(base, protection, enchantments.getLevel(protection));
        if (!result.isEmpty()) {
            int priorWork = Math.max(base.getOrDefault(DataComponents.REPAIR_COST, 0),
                    addition.getOrDefault(DataComponents.REPAIR_COST, 0));
            result.set(DataComponents.REPAIR_COST, AnvilMenu.calculateIncreasedRepairCost(priorWork));
        }
        return result;
    }

    private static ItemStack applyEnchantment(ItemStack target, Holder<Enchantment> enchantment, int bookLevel) {
        if (target.getCount() != 1 || bookLevel <= 0 || !EnchantmentHelper.canStoreEnchantments(target)
                || !enchantment.value().canEnchant(target)) {
            return ItemStack.EMPTY;
        }
        ItemEnchantments current = target.getEnchantments();
        if (current.keySet().stream().anyMatch(existing -> !existing.equals(enchantment)
                && !Enchantment.areCompatible(existing, enchantment))) {
            return ItemStack.EMPTY;
        }
        int currentLevel = current.getLevel(enchantment);
        int level = Math.min(enchantment.value().getMaxLevel(),
                currentLevel == bookLevel ? bookLevel + 1 : Math.max(currentLevel, bookLevel));
        if (level <= currentLevel) {
            return ItemStack.EMPTY;
        }
        ItemStack updated = target.copy();
        EnchantmentHelper.updateEnchantments(updated, enchantments -> enchantments.set(enchantment, level));
        return updated;
    }

    private static CompoundTag customData(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }
}
