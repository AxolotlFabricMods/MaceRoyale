package org.axolotlmods.maceroyale.test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.happyghast.HappyGhast;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.phys.AABB;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.axolotlmods.maceroyale.arena.ArenaSetup;
import org.axolotlmods.maceroyale.drop.Airdrop;
import org.axolotlmods.maceroyale.loot.MatchLoot;
import org.axolotlmods.maceroyale.match.RoundManager;

public final class MatchGameTests {
    private static final long ONE_APPLE_SEED = 0;
    private static final long TWO_APPLE_SEED = 1;

    @GameTest
    public void seededLootRestoresOriginalChestData(GameTestHelper helper) {
        var outer = placeChest(helper, 1, 1);
        var middle = placeChest(helper, 5, 1);
        var firstCore = placeChest(helper, 1, 5);
        var secondCore = placeChest(helper, 5, 5);
        outer.setItem(12, namedStack(Items.PAPER, 5, "Original arena contents"));
        var originalOuter = contents(outer);
        long originalTableSeed = 918273L;
        middle.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON, originalTableSeed);

        var tiers = new LinkedHashMap<BlockPos, Integer>();
        tiers.put(outer.getBlockPos(), 0);
        tiers.put(middle.getBlockPos(), 1);
        tiers.put(firstCore.getBlockPos(), 2);
        tiers.put(secondCore.getBlockPos(), 2);
        var chests = List.of(outer, middle, firstCore, secondCore);
        var loot = new MatchLoot();
        try {
            loot.populate(helper.getLevel(), tiers, new Random(TWO_APPLE_SEED));
            helper.assertTrue(middle.getLootTable() == null, "Match loot must replace the unopened loot table");
            helper.assertValueEqual(countItem(outer, Items.ENCHANTED_GOLDEN_APPLE), 0, "Outer enchanted apples");
            helper.assertValueEqual(countItem(middle, Items.ENCHANTED_GOLDEN_APPLE), 0, "Middle enchanted apples");
            helper.assertValueEqual(countItem(firstCore, Items.ENCHANTED_GOLDEN_APPLE), 1, "First core enchanted apples");
            helper.assertValueEqual(countItem(secondCore, Items.ENCHANTED_GOLDEN_APPLE), 1, "Second core enchanted apples");
            var firstRoll = chests.stream().map(MatchGameTests::contents).toList();

            loot.restore();
            assertRestoredChestData(helper, outer, originalOuter, middle, originalTableSeed);
            loot.populate(helper.getLevel(), tiers.reversed(), new Random(TWO_APPLE_SEED));
            for (int index = 0; index < chests.size(); index++) {
                var chest = chests.get(index);
                assertContents(helper, chest, firstRoll.get(index),
                        "Same seed and chests must reproduce every slot at " + chest.getBlockPos().toShortString());
            }
        } finally {
            loot.restore();
        }
        assertRestoredChestData(helper, outer, originalOuter, middle, originalTableSeed);
        helper.assertTrue(firstCore.isEmpty() && secondCore.isEmpty(), "Originally empty chests must be empty again");
        helper.succeed();
    }

    @GameTest
    public void singleCoreChestGetsAllEnchantedApples(GameTestHelper helper) {
        var core = placeChest(helper, 3, 3);
        var tiers = Map.of(core.getBlockPos(), 2);
        var loot = new MatchLoot();
        try {
            loot.populate(helper.getLevel(), tiers, new Random(ONE_APPLE_SEED));
            helper.assertValueEqual(countItem(core, Items.ENCHANTED_GOLDEN_APPLE), 1, "Single-core one-apple roll");

            loot.restore();
            loot.populate(helper.getLevel(), tiers, new Random(TWO_APPLE_SEED));
            helper.assertValueEqual(countItem(core, Items.ENCHANTED_GOLDEN_APPLE), 2, "Single-core two-apple roll");
        } finally {
            loot.restore();
        }
        helper.assertTrue(core.isEmpty(), "Restoring a single core chest must remove all generated stacks");
        helper.succeed();
    }

    @GameTest
    public void invalidChestLeavesValidChestUntouched(GameTestHelper helper) {
        var core = placeChest(helper, 1, 1);
        core.setItem(9, new ItemStack(Items.EMERALD, 3));
        var before = contents(core);
        var notAChest = new BlockPos(5, 1, 5);
        helper.setBlock(notAChest, Blocks.BARREL);
        var loot = new MatchLoot();
        try {
            boolean rejected = false;
            try {
                loot.populate(helper.getLevel(), Map.of(core.getBlockPos(), 2, helper.absolutePos(notAChest), 0),
                        new Random(TWO_APPLE_SEED));
            } catch (IllegalStateException expected) {
                rejected = true;
            }
            helper.assertTrue(rejected, "A registered barrel must prevent loot population");
            assertContents(helper, core, before,
                    "Valid chests must keep their original slots if any chest fails validation");

            loot.populate(helper.getLevel(), Map.of(core.getBlockPos(), 2), new Random(TWO_APPLE_SEED));
            helper.assertValueEqual(countItem(core, Items.ENCHANTED_GOLDEN_APPLE), 2, "Loot after correcting registration");
        } finally {
            loot.restore();
        }
        helper.succeed();
    }

    // Arena validation needs 16x16 even though the default test structure is only 8x8.
    @GameTest(padding = 8, skyAccess = true)
    @SuppressWarnings("removal") // Unlike an interaction-only fake player, this vanilla mock joins PlayerList.
    public void roundLifecycleRestoresState(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        helper.assertTrue(server instanceof GameTestServer, "This test changes the arena in a disposable GameTest world");
        var round = MaceRoyale.round();
        helper.assertTrue(round != null && round.airdrop() == null, "The server must begin with an idle match manager");
        var previousSetup = round.setup();

        var chest = placeChest(helper, 4, 4);
        var center = chest.getBlockPos();
        chest.setItem(7, new ItemStack(Items.EMERALD, 3));
        var originalChest = contents(chest);
        var grass = new BlockPos(2, 2, 2);
        helper.setBlock(grass.below(), Blocks.DIRT);
        helper.setBlock(grass, Blocks.SHORT_GRASS);
        var grassInWorld = helper.absolutePos(grass);
        var setup = ArenaSetup.empty().withCenter(level, center)
                .withCorners(level, center.offset(-7, 0, -7), center.offset(8, 0, 8))
                .withChest(level, center, true);
        List<ServerPlayer> players = new ArrayList<>();
        try {
            round.setSetup(setup);
            var first = helper.makeMockServerPlayerInLevel();
            players.add(first);
            var second = helper.makeMockServerPlayerInLevel();
            players.add(second);
            var originalGear = namedStack(Items.IRON_CHESTPLATE, 1, "Original player armor");
            var originalSupplies = new ItemStack(Items.BREAD, 6);
            first.setItemSlot(EquipmentSlot.CHEST, originalGear.copy());
            first.getInventory().setItem(8, originalSupplies.copy());
            first.getInventory().setSelectedSlot(8);
            second.getInventory().setItem(2, new ItemStack(Items.CARROT, 4));

            round.join(first);
            round.join(second);
            round.start();
            var airdrop = round.airdrop();
            helper.assertTrue(airdrop != null && airdrop.isMounted(first) && airdrop.isMounted(second),
                    "Both players must enter happy ghast boarding");
            var ghasts = level.getEntitiesOfClass(HappyGhast.class, new AABB(first.blockPosition()).inflate(8));
            helper.assertValueEqual(ghasts.size(), 1, "Transport happy ghast count");
            var ghast = ghasts.getFirst();
            helper.assertFalse(round.isFighting(first), Component.literal("Players cannot fight while boarding"));
            helper.assertTrue(first.getInventory().getItem(0).getItem() == Items.MACE, "Round start must equip a mace");
            int apples = countItem(chest, Items.ENCHANTED_GOLDEN_APPLE);
            helper.assertTrue(apples == 1 || apples == 2, "Round chest must contain one or two enchanted apples");
            helper.assertTrue(!level.destroyBlock(center, false), "World changes must not destroy registered arena chests");
            helper.assertTrue(level.destroyBlock(grassInWorld, false), "Grass may be removed during a match");
            helper.assertBlockPresent(Blocks.AIR, grass);
            verifyTransportVisibility(helper, first, second, ghast);

            // The embedded connection never acknowledges real chunk packets. Advance transport only,
            // without simulating damage or player gravity while waiting for the fallback descent.
            for (int tick = 0; tick < 200 && airdrop.isMounted(first); tick++) {
                airdrop.tick();
            }
            helper.assertFalse(airdrop.isMounted(first), Component.literal("Unacknowledged boarding must time out"));
            helper.assertTrue(Airdrop.isTemporaryElytra(first.getItemBySlot(EquipmentSlot.CHEST)),
                    "Descent must equip the temporary elytra");
            first.setOnGround(true);
            for (int tick = 0; tick < 5; tick++) {
                airdrop.tick();
            }
            helper.assertTrue(!airdrop.isAirborne(first) && first.getItemBySlot(EquipmentSlot.CHEST).getItem() == Items.LEATHER_CHESTPLATE,
                    "Landing must remove the temporary elytra and restore the round chestplate");
            helper.assertTrue(round.isFighting(first), "A landed player must be able to fight");
            LootInteractionChecks.verify(helper, first, chest);

            first.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
            first.hurtServer(level, level.damageSources().genericKill(), 100);
            helper.assertTrue(!first.isAlive() && !round.isFighting(first), "First death must take the player out of combat");
            var deathDrops = level.getEntitiesOfClass(ItemEntity.class, new AABB(first.blockPosition()).inflate(2),
                    RoundManager::isMatchDrop);
            helper.assertTrue(deathDrops.stream().anyMatch(drop -> drop.getItem().getItem() == Items.MACE),
                    "First death must leave a tagged round mace drop");

            var reborn = respawn(players, first);
            round.tick();
            helper.assertTrue(reborn.isAlive() && reborn.gameMode() == GameType.SURVIVAL,
                    "First respawn must return the player to survival");
            helper.assertTrue(reborn.getInventory().getItem(0).getItem() == Items.MACE,
                    "The second life must start with a fresh mace");
            helper.assertValueEqual(countItem(reborn.getInventory(), Items.GOLDEN_APPLE), 1, "Second life bonus apple");
            helper.assertTrue(airdrop.isMounted(reborn) && !round.isFighting(reborn),
                    "First respawn must enter redeployment before rejoining combat");

            for (int tick = 0; tick < 200 && airdrop.isMounted(reborn); tick++) {
                airdrop.tick();
                if (reborn.isPassenger()) {
                    reborn.stopRiding();
                }
            }
            helper.assertTrue(round.isFighting(reborn) && Airdrop.isTemporaryElytra(reborn.getItemBySlot(EquipmentSlot.CHEST)),
                    "A redeployed player must receive a temporary elytra");
            // The first death exercised damage. Invoke the second death directly because the embedded
            // connection has no real respawn handshake and the whole scenario runs in one server tick.
            reborn.setHealth(0);
            reborn.die(level.damageSources().genericKill());
            helper.assertTrue(!reborn.isAlive(), "Second death eliminates the player");
            var secondDeathDrops = level.getEntitiesOfClass(ItemEntity.class, new AABB(reborn.blockPosition()).inflate(2),
                    RoundManager::isMatchDrop);
            helper.assertTrue(secondDeathDrops.stream().anyMatch(drop -> drop.getItem().is(Items.LEATHER_CHESTPLATE))
                            && secondDeathDrops.stream().noneMatch(drop -> drop.getItem().is(Items.ELYTRA)),
                    "The original round armor drops, but never the temporary elytra");

            var eliminated = respawn(players, reborn);
            round.tick();
            helper.assertTrue(round.airdrop() == null && ghast.isRemoved(), "The last survivor ends the match and clears transport");
            helper.assertTrue(deathDrops.stream().allMatch(Entity::isRemoved) && secondDeathDrops.stream().allMatch(Entity::isRemoved),
                    "Ending the match clears items dropped on both deaths");
            helper.assertTrue(ItemStack.matches(eliminated.getItemBySlot(EquipmentSlot.CHEST), originalGear),
                    "Ending the match restores the pre-round armor and its components");
            helper.assertTrue(ItemStack.matches(eliminated.getInventory().getItem(8), originalSupplies),
                    "Ending the match restores the pre-round inventory");
            helper.assertValueEqual(eliminated.getInventory().getSelectedSlot(), 8, "Restored selected slot");
            helper.assertValueEqual(countItem(second.getInventory(), Items.CARROT), 4, "Restored second player inventory");
            assertContents(helper, chest, originalChest, "Stopping must restore arena chest slots");
            helper.assertBlockPresent(Blocks.SHORT_GRASS, grass);
            round.join(eliminated);
            round.join(second);
            round.start();
            round.stop();
            assertContents(helper, chest, originalChest, "A second round can start and stop cleanly");
        } finally {
            if (round.airdrop() != null) {
                round.stop();
            }
            for (var player : players) {
                round.onDisconnect(player);
                server.getPlayerList().remove(player);
            }
            round.setSetup(previousSetup);
        }
        helper.succeed();
    }

    private static ServerPlayer respawn(List<ServerPlayer> players, ServerPlayer previous) {
        var replacement = previous.level().getServer().getPlayerList().respawn(previous, false, Entity.RemovalReason.KILLED);
        players.set(0, replacement);
        // The real packet listener does this after PlayerList fires Fabric's AFTER_RESPAWN event.
        replacement.connection.player = replacement;
        replacement.connection.resetPosition();
        return replacement;
    }

    private static void verifyTransportVisibility(GameTestHelper helper, ServerPlayer first, ServerPlayer second, HappyGhast ghast) {
        helper.assertTrue(first.startRiding(ghast, true, false) && second.startRiding(ghast, true, false), "Players can share the ghast");
        var full = new ClientboundSetPassengersPacket(ghast);
        var filtered = (ClientboundSetPassengersPacket) Airdrop.filterPassengerPackets(first, full);
        helper.assertTrue(!first.broadcastToPlayer(second) && !second.broadcastToPlayer(first), "Passengers do not track other riders");
        helper.assertTrue(filtered.getPassengers().length == 1 && filtered.getPassengers()[0] == first.getId()
                && full.getPassengers().length == 2, "Each passenger packet preserves only its own rider without mutating the broadcast");
        first.stopRiding();
        helper.assertTrue(first.broadcastToPlayer(second) && Airdrop.filterPassengerPackets(first, full) == full,
                "An off-board player is tracked normally and receives the full list");
        second.stopRiding();
    }

    private static ChestBlockEntity placeChest(GameTestHelper helper, int x, int z) {
        var pos = new BlockPos(x, 1, z);
        helper.setBlock(pos, Blocks.CHEST);
        return helper.getBlockEntity(pos, ChestBlockEntity.class);
    }

    private static ItemStack namedStack(Item item, int count, String name) {
        var stack = new ItemStack(item, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static List<ItemStack> contents(Container container) {
        List<ItemStack> contents = new ArrayList<>(container.getContainerSize());
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            contents.add(container.getItem(slot).copy());
        }
        return contents;
    }

    private static int countItem(Container container, Item item) {
        return contents(container).stream().filter(stack -> stack.getItem() == item).mapToInt(ItemStack::getCount).sum();
    }

    private static void assertContents(GameTestHelper helper, Container container, List<ItemStack> expected, String message) {
        helper.assertValueEqual(container.getContainerSize(), expected.size(), "Container size");
        for (int slot = 0; slot < expected.size(); slot++) {
            helper.assertTrue(ItemStack.matches(container.getItem(slot), expected.get(slot)), message + " (slot " + slot + ")");
        }
    }

    private static void assertRestoredChestData(GameTestHelper helper, ChestBlockEntity outer, List<ItemStack> originalOuter,
                                                ChestBlockEntity middle, long originalTableSeed) {
        assertContents(helper, outer, originalOuter, "Restore must preserve original slots, counts, and item components");
        // Do not read the slots of an unopened loot table chest: that would unpack it.
        helper.assertValueEqual(middle.getLootTable(), BuiltInLootTables.SIMPLE_DUNGEON, "Restored unopened loot table");
        helper.assertValueEqual(middle.getLootTableSeed(), originalTableSeed, "Restored unopened loot table seed");
    }
}
