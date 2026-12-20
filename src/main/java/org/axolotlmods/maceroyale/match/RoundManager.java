package org.axolotlmods.maceroyale.match;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.axolotlmods.maceroyale.arena.ArenaRules;
import org.axolotlmods.maceroyale.arena.ArenaSetup;
import org.axolotlmods.maceroyale.arena.ArenaStore;
import org.axolotlmods.maceroyale.drop.Airdrop;
import org.axolotlmods.maceroyale.loot.MatchLoot;
import org.axolotlmods.maceroyale.mixin.MatchPlayerListAccess;

public final class RoundManager {
    private static final String DROP_TAG_PREFIX = "maceroyale.drop.";
    private static final int MAX_PLAYERS = 64;

    private final MinecraftServer server;
    private final Set<UUID> waiting = new LinkedHashSet<>();
    private final Map<UUID, ServerPlayer> pendingRespawns = new LinkedHashMap<>();
    private ArenaSetup setup = ArenaSetup.empty();
    private Round current;
    private boolean readable = true;

    public RoundManager(MinecraftServer server) {
        this.server = server;
        try {
            setup = ArenaStore.load(server);
            ArenaRecovery.restore(server);
        } catch (IOException | RuntimeException e) {
            readable = false;
            MaceRoyale.LOGGER.error("Could not load or recover the arena. Starting a match is disabled.", e);
        }
    }

    public ArenaSetup setup() {
        return setup;
    }

    public void setSetup(ArenaSetup next) {
        requireIdle();
        try {
            ArenaStore.save(server, next);
        } catch (IOException e) {
            throw new IllegalStateException("Unable to save the map configuration.", e);
        }
        setup = next;
    }

    public ArenaSetup.Validated check() {
        requireIdle();
        return setup.validate(server);
    }

    public void join(ServerPlayer player) {
        requireIdle();
        if (!player.isAlive() || player.isPassenger() || player.isSleeping() || player.isFallFlying()
                || PlayerSnapshot.exists(player)) {
            throw new IllegalStateException("Join while alive, awake, and off any vehicle or elytra.");
        }
        if (waiting.size() >= MAX_PLAYERS) {
            throw new IllegalStateException("The match queue is full.");
        }
        if (!waiting.add(player.getUUID())) {
            throw new IllegalStateException("You already joined the queue.");
        }
        player.sendSystemMessage(Component.literal("已加入重锤大逃杀队列。当前人数：" + waiting.size()));
    }

    public void leave(ServerPlayer player) {
        if (waiting.remove(player.getUUID())) {
            player.sendSystemMessage(Component.literal("已离开重锤大逃杀队列。"));
            return;
        }
        Member member = member(player);
        if (member == null) {
            throw new IllegalStateException("You are not in the queue or the match.");
        }
        forfeit(player, member, true);
        player.sendSystemMessage(Component.literal("已退出本局。"));
    }

    public String status() {
        if (current == null) {
            return "等待开局；已排队 " + waiting.size() + " 人。";
        }
        return "比赛进行中；剩余 " + current.members.values().stream().filter(member -> member.lives > 0).count() + " 人。";
    }

    public void start() {
        requireIdle();
        var arena = setup.validate(server);
        var players = waiting.stream().map(server.getPlayerList()::getPlayer)
                .filter(player -> player != null && player.isAlive() && !player.isPassenger()
                        && !player.isSleeping() && !player.isFallFlying()).toList();
        if (players.size() < 2) {
            throw new IllegalStateException("At least two ready online players are required.");
        }
        Flight flight = firstFlight(arena);
        Round next = new Round(arena, flight.from.y);
        try {
            next.recovery = ArenaRecovery.begin(arena);
            for (ServerPlayer player : players) {
                player.closeContainer();
                PlayerSnapshot.save(player);
                next.members.put(player.getUUID(), new Member());
            }
            // Close anyone viewing an arena container before replacing its contents.
            closeArenaViewers(next);
            current = next;
            next.loot.populate(arena.level(), arena.chestTiers(), new Random());
            for (ServerPlayer player : players) {
                equip(player, false);
            }
            next.airdrop.launch(arena.level(), players, flight.from, flight.to);
            announce("比赛开始！按 Shift 离开乐魂，再按跳跃键展开鞘翅。");
            waiting.clear();
        } catch (IOException | RuntimeException e) {
            current = next;
            finish("比赛未能启动，正在还原。");
            throw new IllegalStateException("Could not start the match; check the server log.", e);
        }
    }

    public void stop() {
        if (current == null) {
            throw new IllegalStateException("No match is running.");
        }
        finish("管理员已中止本局。");
    }

    public void shutdown() {
        if (current != null) {
            finish("服务器正在关闭，本局已中止。");
        }
    }

    public void tick() {
        try {
            applyRespawns();
            if (current != null) {
                tick(current);
            }
        } catch (RuntimeException e) {
            MaceRoyale.LOGGER.error("Match tick failed; aborting and restoring the arena.", e);
            if (current != null) {
                finish("比赛发生异常，已中止。");
            }
        }
    }

    private void tick(Round round) {
        round.airdrop.tick();
        var settings = round.arena.settings();
        ArenaRules.Zone zone = settings.zoneAt(round.elapsed++);
        var safe = round.arena.bounds().scaleToward(round.arena.centerX(), round.arena.centerZ(), zone.scale());
        if (zone.phase() != round.announcedPhase && zone.mode() == ArenaRules.Mode.SHRINKING) {
            round.announcedPhase = zone.phase();
            announce("第 " + zone.phase() + " 阶段开始缩圈！");
        }
        List<ServerPlayer> redeploy = new ArrayList<>();
        for (var entry : round.members.entrySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            Member member = entry.getValue();
            if (player == null || member.withdrawn || !player.isAlive() || !member.ready || member.lives == 0) {
                continue;
            }
            if (member.awaitingDrop) {
                member.awaitingDrop = false;
                redeploy.add(player);
                continue;
            }
            if (player.level() != round.arena.level()) {
                forfeit(player, member, true);
                continue;
            }
            boolean outside = !safe.contains(player.getX(), player.getZ());
            if (outside && !round.airdrop.isMounted(player) && round.elapsed % (20L * settings.damageIntervalSeconds()) == 0) {
                player.hurtServer(round.arena.level(), round.arena.level().damageSources().outOfBorder(), settings.damage());
            }
            if (round.elapsed % 20 == 1) {
                String loc = outside ? "圈外！" : "安全区内";
                String stage = switch (zone.mode()) {
                    case HOLDING -> "距离缩圈 " + zone.secondsRemaining() + " 秒";
                    case SHRINKING -> "第 " + zone.phase() + " 轮缩圈 " + zone.secondsRemaining() + " 秒";
                    case FINAL -> "决赛圈";
                };
                player.sendOverlayMessage(Component.literal(loc + " · " + stage + " · " + member.lives + " 条命 · "
                        + "X " + (int) Math.floor(safe.minX()) + "→" + ((int) Math.ceil(safe.maxX()) - 1)
                        + " / Z " + (int) Math.floor(safe.minZ()) + "→" + ((int) Math.ceil(safe.maxZ()) - 1)));
            }
        }
        var alive = round.members.entrySet().stream().filter(entry -> entry.getValue().lives > 0).toList();
        if (alive.size() <= 1) {
            var winner = alive.isEmpty() ? null : server.getPlayerList().getPlayer(alive.getFirst().getKey());
            // A last survivor might still be on the death screen. Restore them after vanilla respawn.
            finish(winner == null ? "本局平局。" : "获胜者：" + winner.getScoreboardName() + "！");
        } else if (!redeploy.isEmpty()) {
            Flight flight = flightOver(round.arena, safe, round.flightHeight);
            round.airdrop.launch(round.arena.level(), redeploy, flight.from, flight.to);
        }
    }

    public void beforeDeath(ServerPlayer player) {
        Member member = member(player);
        if (member == null || !member.ready || member.lives == 0 || member.withdrawn) {
            return;
        }
        member.ready = false;
        member.lives--;
        player.closeContainer();
        current.airdrop.remove(player);
        var inventory = player.getInventory();
        // Empty the inventory before vanilla applies keepInventory or Curse of Vanishing.
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.removeItemNoUpdate(slot);
            if (stack.isEmpty() || Airdrop.isTemporaryElytra(stack)) {
                continue;
            }
            var item = new ItemEntity(player.level(), player.getX(), player.getY() + 0.5, player.getZ(), stack);
            item.setDefaultPickUpDelay();
            item.addTag(current.dropTag);
            player.level().addFreshEntity(item);
            trackDrop(item);
        }
        player.sendSystemMessage(Component.literal(member.lives == 0 ? "你已被淘汰。" : "还剩一条命，复活后重新空投。"));
    }

    public void respawn(ServerPlayer player, boolean alive) {
        if (!alive && (member(player) != null || PlayerSnapshot.exists(player))) {
            // Fabric fires this before the vanilla packet listener swaps to the replacement entity.
            pendingRespawns.put(player.getUUID(), player);
        }
    }

    private void applyRespawns() {
        var pending = pendingRespawns.entrySet().iterator();
        while (pending.hasNext()) {
            var entry = pending.next();
            var player = entry.getValue();
            if (server.getPlayerList().getPlayer(entry.getKey()) != player || !player.connection.isAcceptingMessages()) {
                pending.remove();
            } else if (player.connection.player == player) {
                pending.remove();
                Member member = member(player);
                if (member == null || member.withdrawn) {
                    recover(player);
                } else if (member.lives > 0) {
                    equip(player, true);
                    member.ready = true;
                    member.awaitingDrop = true;
                } else {
                    player.setGameMode(GameType.SPECTATOR);
                    var arena = current.arena;
                    player.teleportTo(arena.level(), arena.centerX(), arena.center().getY() + 3,
                            arena.centerZ(), Set.of(), 0, 0, true);
                }
            }
        }
    }

    public void onJoin(ServerPlayer player) {
        Member member = member(player);
        if (member == null || member.withdrawn) {
            recover(player);
        }
    }

    public void onDisconnect(ServerPlayer player) {
        waiting.remove(player.getUUID());
        pendingRespawns.remove(player.getUUID());
        Member member = member(player);
        if (member != null && !member.withdrawn) {
            forfeit(player, member, false);
        }
    }

    private void forfeit(ServerPlayer player, Member member, boolean restoreNow) {
        // Close while still a member so any cursor item dropped by vanilla remains a match drop.
        player.closeContainer();
        member.lives = 0;
        member.withdrawn = true;
        current.airdrop.remove(player);
        if (restoreNow) {
            recover(player);
        }
    }

    private void recover(ServerPlayer player) {
        if (!player.isAlive()) {
            return;
        }
        try {
            if (PlayerSnapshot.restore(player)) {
                // Persist the restored inventory before releasing the crash recovery snapshot.
                ((MatchPlayerListAccess) server.getPlayerList()).maceroyale$savePlayer(player);
                PlayerSnapshot.clear(player);
            }
        } catch (IOException | RuntimeException e) {
            MaceRoyale.LOGGER.error("Could not restore {} from the match recovery snapshot.", player.getUUID(), e);
            player.connection.disconnect(Component.literal("比赛物品栏无法还原；请联系管理员查看服务端日志。"));
        }
    }

    private void finish(String message) {
        Round round = current;
        try {
            announce(message);
            closeArenaViewers(round);
            round.airdrop.close();
        } catch (RuntimeException e) {
            MaceRoyale.LOGGER.error("Could not close all active match entities and menus.", e);
        }
        current = null;
        round.drops.forEach(ItemEntity::discard);
        for (UUID id : round.members.keySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) {
                recover(player);
            }
        }
        try {
            round.loot.restore();
        } catch (RuntimeException e) {
            MaceRoyale.LOGGER.warn("In-memory chest restore failed. Trying persistent recovery.", e);
        }
        if (round.recovery != null) {
            try {
                ArenaRecovery.restore(server);
            } catch (IOException | RuntimeException e) {
                readable = false;
                MaceRoyale.LOGGER.error("Arena recovery failed; the journal was kept and matches are disabled.", e);
            }
        }
    }

    private void closeArenaViewers(Round round) {
        server.getPlayerList().getPlayers().stream()
                .filter(player -> round.members.containsKey(player.getUUID()) || (player.containerMenu instanceof ChestMenu menu
                        && menu.getContainer() instanceof ChestBlockEntity chest && chest.getLevel() == round.arena.level()
                        && round.arena.chestTiers().containsKey(chest.getBlockPos())))
                .forEach(ServerPlayer::closeContainer);
    }

    private void announce(String message) {
        for (UUID id : current.members.keySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null && !current.members.get(id).withdrawn) {
                player.sendSystemMessage(Component.literal(message));
            }
        }
    }

    private void requireIdle() {
        if (current != null) {
            throw new IllegalStateException("Stop the active match first.");
        }
        if (!readable) {
            throw new IllegalStateException("The map or recovery data could not be read; check the server log.");
        }
    }

    private static void equip(ServerPlayer player, boolean secondLife) {
        player.closeContainer();
        player.setGameMode(GameType.SURVIVAL);
        player.removeAllEffects();
        player.setHealth(player.getMaxHealth());
        player.setAbsorptionAmount(0);
        player.setRemainingFireTicks(0);
        player.resetFallDistance();
        player.setExperienceLevels(0);
        player.setExperiencePoints(0);
        player.totalExperience = 0;
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5);
        var inventory = player.getInventory();
        inventory.clearContent();
        inventory.setSelectedSlot(0);
        inventory.setItem(0, new ItemStack(Items.MACE));
        if (secondLife) {
            inventory.setItem(1, new ItemStack(Items.GOLDEN_APPLE));
        }
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.LEATHER_CHESTPLATE));
        player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.LEATHER_LEGGINGS));
        player.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.LEATHER_BOOTS));
        player.connection.send(new ClientboundSetHeldSlotPacket(0));
        player.inventoryMenu.broadcastFullState();
    }

    private static Flight flightOver(ArenaSetup.Validated arena, ArenaRules.Bounds area, double height) {
        double edgeX = area.minX() + Math.min(3, (arena.centerX() - area.minX()) / 2);
        double endX = arena.centerX() + (area.maxX() - arena.centerX()) * 0.45;
        double z = arena.centerZ();
        return new Flight(new Vec3(edgeX, height, z), new Vec3(endX, height, z));
    }

    private static Flight firstFlight(ArenaSetup.Validated arena) {
        var probe = flightOver(arena, arena.bounds(), 0);
        var level = arena.level();
        int terrain = arena.center().getY();
        int z = arena.center().getZ();
        // Check the full loaded corridor once. A pre-generated arena should keep its flight lane clear.
        for (int x = (int) Math.floor(probe.from.x) - 3; x <= (int) Math.floor(probe.to.x) + 3; x++) {
            for (int offset = -3; offset <= 3; offset++) {
                terrain = Math.max(terrain, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z + offset));
            }
        }
        double height = Math.min(level.getMaxY() - 8, terrain + arena.settings().airdropHeight());
        if (height < terrain + 8) {
            throw new IllegalStateException("Not enough airspace over this arena for airdrops.");
        }
        return flightOver(arena, arena.bounds(), height);
    }

    private Member member(ServerPlayer player) {
        return current == null ? null : current.members.get(player.getUUID());
    }

    public Airdrop airdrop() {
        return current == null ? null : current.airdrop;
    }

    public boolean isFighting(ServerPlayer player) {
        Member member = member(player);
        return member != null && member.lives > 0 && member.ready && !member.awaitingDrop && player.isAlive()
                && player.level() == current.arena.level() && !current.airdrop.isMounted(player);
    }

    public boolean isMatchChest(ServerLevel level, BlockPos pos) {
        return current != null && current.arena.level() == level && current.arena.chestTiers().containsKey(pos);
    }

    public boolean isMatchAnvil(ServerLevel level, BlockPos pos) {
        return current != null && current.arena.level() == level && current.anvils.contains(pos);
    }

    public boolean allowDamage(ServerPlayer target, DamageSource source) {
        Member targetMember = member(target);
        if (targetMember != null && targetMember.withdrawn) {
            targetMember = null;
        }
        if (targetMember != null && targetMember.lives > 0 && !isFighting(target)) {
            return false;
        }
        if (!(source.getEntity() instanceof ServerPlayer attacker)) {
            return true;
        }
        Member attackerMember = member(attacker);
        if (attackerMember != null && attackerMember.withdrawn) {
            attackerMember = null;
        }
        if (targetMember == null && attackerMember == null) {
            return true;
        }
        return isFighting(target) && isFighting(attacker);
    }

    public boolean protectedAt(Level level, BlockPos pos) {
        return current != null && current.arena.level() == level
                && current.arena.bounds().contains(pos.getX() + 0.5, pos.getZ() + 0.5);
    }

    public static boolean isGrass(BlockState state) {
        return state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS);
    }

    public boolean canBreak(ServerPlayer player, BlockPos pos, BlockState state) {
        if (protectedAt(player.level(), pos)) {
            return isFighting(player) && isGrass(state);
        }
        Member member = member(player);
        return member == null || member.withdrawn;
    }

    public InteractionResult onUseBlock(ServerPlayer player, InteractionHand hand, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        Member member = member(player);
        boolean participant = member != null && !member.withdrawn;
        if (!protectedAt(player.level(), pos)) {
            return participant ? InteractionResult.FAIL : InteractionResult.PASS;
        }
        if (!isFighting(player)) {
            return InteractionResult.FAIL;
        }
        if (!player.isSecondaryUseActive() && (isMatchChest(player.level(), pos) || isMatchAnvil(player.level(), pos))) {
            return InteractionResult.PASS;
        }
        ItemStack held = player.getItemInHand(hand);
        if (MatchLoot.isAnvil(held) && held.getItem() instanceof BlockItem item) {
            var context = new BlockPlaceContext(player, hand, held, hit);
            if (protectedAt(player.level(), context.getClickedPos()) && player.level().mayInteract(player, context.getClickedPos())) {
                var placed = item.place(context);
                if (placed.consumesAction()) {
                    return placed;
                }
            }
        }
        return InteractionResult.FAIL;
    }

    public boolean canUseItem(ServerPlayer player) {
        Member member = member(player);
        return member == null || member.withdrawn || isFighting(player);
    }

    public boolean canUseEntity(ServerPlayer player) {
        Member member = member(player);
        return member == null || member.withdrawn;
    }

    public boolean allowItemPickup(ServerPlayer player, ItemEntity item) {
        if (isMatchDrop(item)) {
            return isFighting(player) && item.level() == current.arena.level() && item.entityTags().contains(current.dropTag);
        }
        return !protectedAt(item.level(), item.blockPosition()) && !isFighting(player);
    }

    public static boolean isMatchDrop(ItemEntity item) {
        return item.entityTags().stream().anyMatch(tag -> tag.startsWith(DROP_TAG_PREFIX));
    }

    public boolean updateDrop(ItemEntity item) {
        if (current == null || item.level() != current.arena.level() || !item.entityTags().contains(current.dropTag)) {
            item.discard();
            return false;
        }
        trackDrop(item);
        return true;
    }

    public void tagThrown(ServerPlayer player, ItemEntity item) {
        if (item != null && current != null && member(player) != null && !member(player).withdrawn) {
            item.addTag(current.dropTag);
            trackDrop(item);
        }
    }

    public void trackDrop(ItemEntity item) {
        if (current != null && item.level() == current.arena.level()) {
            current.drops.add(item);
        }
    }

    public boolean allowWorldChange(ServerLevel level, BlockPos pos, BlockState next) {
        if (!protectedAt(level, pos)) {
            return true;
        }
        BlockState previous = level.getBlockState(pos);
        if (previous == next || pos.equals(current.permittedAnvil) && next.is(Blocks.ANVIL)) {
            return true;
        }
        return isGrass(previous) && next.isAir() && rememberBlock(pos, previous);
    }

    public boolean placeAnvil(ServerPlayer player, BlockPos pos, BlockState next, ItemStack stack) {
        var level = player.level();
        var previous = level.getBlockState(pos);
        if (!isFighting(player) || !protectedAt(level, pos) || !MatchLoot.isAnvil(stack) || !next.is(Blocks.ANVIL)
                || !(previous.isAir() || isGrass(previous)) || !level.getBlockState(pos.below()).isFaceSturdy(level,
                        pos.below(), net.minecraft.core.Direction.UP) || !rememberBlock(pos, previous)) {
            return false;
        }
        current.permittedAnvil = pos.immutable();
        try {
            boolean placed = level.setBlock(pos, next, Block.UPDATE_ALL);
            if (placed) {
                current.anvils.add(pos.immutable());
            }
            return placed;
        } finally {
            current.permittedAnvil = null;
        }
    }

    private boolean rememberBlock(BlockPos pos, BlockState previous) {
        try {
            current.recovery.record(pos, previous);
            return true;
        } catch (IOException | RuntimeException e) {
            MaceRoyale.LOGGER.error("Could not record the original arena block at {}.", pos, e);
            return false;
        }
    }

    private static final class Member {
        int lives = 2;
        boolean ready = true;
        boolean awaitingDrop;
        boolean withdrawn;
    }

    private static final class Round {
        final ArenaSetup.Validated arena;
        final MatchLoot loot = new MatchLoot();
        final Airdrop airdrop = new Airdrop();
        final double flightHeight;
        final String dropTag = DROP_TAG_PREFIX + UUID.randomUUID();
        final Map<UUID, Member> members = new LinkedHashMap<>();
        final Set<BlockPos> anvils = new LinkedHashSet<>();
        final Set<ItemEntity> drops = new LinkedHashSet<>();
        ArenaRecovery recovery;
        BlockPos permittedAnvil;
        long elapsed;
        int announcedPhase;

        Round(ArenaSetup.Validated arena, double flightHeight) {
            this.arena = arena;
            this.flightHeight = flightHeight;
        }
    }

    private record Flight(Vec3 from, Vec3 to) {
    }
}
