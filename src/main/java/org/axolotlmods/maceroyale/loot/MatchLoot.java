package org.axolotlmods.maceroyale.loot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.loot.LootTable;

public final class MatchLoot {
    private static final int OUTER_TIER = 0;
    private static final int MIDDLE_TIER = 1;
    private static final int CORE_TIER = 2;

    private record ChestSnapshot(ServerLevel level, BlockPos position, List<ItemStack> contents,
                                 ResourceKey<LootTable> lootTable, long lootTableSeed) {
        static ChestSnapshot capture(ServerLevel level, ChestBlockEntity chest) {
            ResourceKey<LootTable> lootTable = chest.getLootTable();
            List<ItemStack> contents = NonNullList.withSize(chest.getContainerSize(), ItemStack.EMPTY);
            // Reading an unopened loot-table chest would generate its contents. Preserve the table instead.
            if (lootTable == null) {
                for (int slot = 0; slot < contents.size(); slot++) {
                    contents.set(slot, chest.getItem(slot).copy());
                }
            }
            return new ChestSnapshot(level, chest.getBlockPos(), contents, lootTable, chest.getLootTableSeed());
        }

        void restore() {
            // The chunk may have unloaded, so look up the live block entity instead of reusing a stale one.
            ChestBlockEntity chest = requireSingleChest(level, position);
            replaceContents(chest, contents);
            chest.setLootTable(lootTable, lootTableSeed);
            chest.setChanged();
        }
    }

    private record PreparedChest(ChestBlockEntity chest, ChestSnapshot snapshot, List<ItemStack> contents) {}

    private final List<ChestSnapshot> snapshots = new ArrayList<>();

    public static boolean isAnvil(ItemStack stack) {
        return LootItems.isAnvil(stack);
    }

    public void populate(ServerLevel level, Map<BlockPos, Integer> chestTiers, RandomGenerator random) {
        if (!snapshots.isEmpty()) {
            throw new IllegalStateException("Previous match loot has not been restored");
        }

        LootSettings settings = LootSettings.load(level.getServer());
        Map<BlockPos, Integer> tiers = new LinkedHashMap<>();
        chestTiers.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(entry -> tiers.put(entry.getKey().immutable(), entry.getValue()));
        List<BlockPos> core = tiers.entrySet().stream()
                .filter(entry -> entry.getValue() == CORE_TIER).map(Map.Entry::getKey).toList();
        Map<BlockPos, Integer> enchantedApples = enchantedAppleAllocation(core, random);
        HolderGetter<Enchantment> enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);

        // Validate, snapshot, and roll every chest before doing any writes.
        List<PreparedChest> prepared = new ArrayList<>(tiers.size());
        for (Map.Entry<BlockPos, Integer> entry : tiers.entrySet()) {
            BlockPos pos = entry.getKey();
            ChestBlockEntity chest = requireSingleChest(level, pos);
            int tier = entry.getValue();
            List<ItemStack> items = rollLoot(tier, settings.tier(tier), enchantments, random);
            int applesHere = enchantedApples.getOrDefault(pos, 0);
            if (applesHere != 0) {
                items.add(new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, applesHere));
            }
            List<ItemStack> contents = randomSlots(chest.getContainerSize(), items, random);
            prepared.add(new PreparedChest(chest, ChestSnapshot.capture(level, chest), contents));
        }

        try {
            for (PreparedChest chest : prepared) {
                // Include this chest in rollback even if replacing its contents fails halfway through.
                snapshots.add(chest.snapshot());
                replaceContents(chest.chest(), chest.contents());
            }
        } catch (RuntimeException failure) {
            try {
                restore();
            } catch (RuntimeException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
    }

    static Map<BlockPos, Integer> enchantedAppleAllocation(List<BlockPos> core, RandomGenerator random) {
        if (core.isEmpty()) {
            throw new IllegalArgumentException("The arena needs at least one registered core chest");
        }
        int count = random.nextInt(1, 3);
        int first = random.nextInt(core.size());
        if (count == 1 || core.size() == 1) {
            return Map.of(core.get(first), count);
        }
        int second = random.nextInt(core.size() - 1);
        return Map.of(core.get(first), 1, core.get(second >= first ? second + 1 : second), 1);
    }

    public void restore() {
        RuntimeException failure = null;
        Iterator<ChestSnapshot> iterator = snapshots.iterator();
        while (iterator.hasNext()) {
            ChestSnapshot snapshot = iterator.next();
            try {
                snapshot.restore();
                iterator.remove();
            } catch (RuntimeException exception) {
                if (failure == null) {
                    failure = new IllegalStateException("Could not restore one or more MaceRoyale chests");
                }
                failure.addSuppressed(exception);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private static ChestBlockEntity requireSingleChest(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.is(Blocks.CHEST) || state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                || !(level.getBlockEntity(pos) instanceof ChestBlockEntity chest)) {
            throw new IllegalStateException("Expected a single match chest at " + pos.toShortString());
        }
        return chest;
    }

    private static void replaceContents(ChestBlockEntity chest, List<ItemStack> contents) {
        chest.setLootTable(null, 0L);
        for (int slot = 0; slot < contents.size(); slot++) {
            chest.setItem(slot, contents.get(slot).copy());
        }
        chest.setChanged();
    }

    private static List<ItemStack> rollLoot(int tier, LootSettings.Tier settings, HolderGetter<Enchantment> enchantments,
                                            RandomGenerator random) {
        List<ItemStack> items = new ArrayList<>();
        items.add(new ItemStack(Items.WIND_CHARGE, random.nextInt(settings.minWindCharges(), settings.maxWindCharges() + 1)));
        addSupplies(items, Items.BREEZE_ROD, settings.breezeRodChance(), settings, random);
        addSupplies(items, Items.GOLDEN_APPLE, settings.goldenAppleChance(), settings, random);
        int protectionLevel = random.nextInt(settings.minProtection(), settings.maxProtection() + 1);
        Holder<Enchantment> protection = enchantments.getOrThrow(Enchantments.PROTECTION);
        items.add(EnchantmentHelper.createBook(new EnchantmentInstance(protection,
                Math.min(protectionLevel, protection.value().getMaxLevel()))));
        if (roll(random, settings.anvilChance())) {
            items.add(LootItems.anvil());
        }
        if (roll(random, settings.diamondArmorChance())) {
            items.add(new ItemStack(switch (random.nextInt(4)) {
                case 0 -> Items.DIAMOND_HELMET;
                case 1 -> Items.DIAMOND_CHESTPLATE;
                case 2 -> Items.DIAMOND_LEGGINGS;
                default -> Items.DIAMOND_BOOTS;
            }));
        }
        if (roll(random, settings.maceBookChance())) {
            items.add(rollMaceBook(tier, enchantments, random));
        }
        if (roll(random, settings.netheriteChance())) {
            items.add(new ItemStack(Items.NETHERITE_INGOT));
        }
        return items;
    }

    private static ItemStack rollMaceBook(int tier, HolderGetter<Enchantment> enchantments, RandomGenerator random) {
        int choice = random.nextInt(100);
        LootItems.MaceEnchantment kind = choice < 58 ? LootItems.MaceEnchantment.DENSITY
                : choice < (tier == CORE_TIER ? 89 : tier == MIDDLE_TIER ? 97 : 100)
                        ? LootItems.MaceEnchantment.BREACH : LootItems.MaceEnchantment.WIND_BURST;
        int level = switch (tier) {
            case OUTER_TIER -> 1;
            case MIDDLE_TIER -> kind == LootItems.MaceEnchantment.WIND_BURST ? 1 : random.nextInt(1, 4);
            case CORE_TIER -> kind == LootItems.MaceEnchantment.WIND_BURST ? random.nextInt(1, 3) : random.nextInt(2, 6);
            default -> throw new IllegalArgumentException("Unknown match chest tier: " + tier);
        };
        return LootItems.maceBook(kind, enchantments.getOrThrow(kind.key()), level);
    }

    private static void addSupplies(List<ItemStack> items, Item item, int chance, LootSettings.Tier settings,
                                    RandomGenerator random) {
        if (roll(random, chance)) {
            items.add(new ItemStack(item, random.nextInt(settings.minSupplies(), settings.maxSupplies() + 1)));
        }
    }

    private static boolean roll(RandomGenerator random, int chance) {
        return random.nextInt(100) < chance;
    }

    private static List<ItemStack> randomSlots(int size, List<ItemStack> items, RandomGenerator random) {
        List<ItemStack> slots = NonNullList.withSize(size, ItemStack.EMPTY);
        for (int index = 0; index < items.size(); index++) {
            slots.set(index, items.get(index));
        }
        Collections.shuffle(slots, random);
        return slots;
    }
}
