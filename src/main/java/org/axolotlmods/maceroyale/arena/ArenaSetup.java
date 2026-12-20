package org.axolotlmods.maceroyale.arena;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;

public record ArenaSetup(String dimension, Point center, Point firstCorner, Point secondCorner,
                         List<Point> chests, ArenaRules.Settings settings) {
    public ArenaSetup {
        chests = chests == null ? List.of() : List.copyOf(new LinkedHashSet<>(chests));
        settings = settings == null ? ArenaRules.Settings.defaults() : settings;
    }

    public static ArenaSetup empty() {
        return new ArenaSetup(null, null, null, null, List.of(), ArenaRules.Settings.defaults());
    }

    public ArenaSetup withCenter(ServerLevel level, BlockPos pos) {
        String newDimension = dimensionName(level);
        if (dimension != null && !dimension.equals(newDimension)) {
            throw new IllegalArgumentException("Reset the map before changing its dimension.");
        }
        return new ArenaSetup(newDimension, Point.of(pos), firstCorner, secondCorner, chests, settings);
    }

    public ArenaSetup withCorners(ServerLevel level, BlockPos first, BlockPos second) {
        requireDimension(level);
        return new ArenaSetup(dimension, center, Point.of(first), Point.of(second), chests, settings);
    }

    public ArenaSetup withChest(ServerLevel level, BlockPos pos, boolean add) {
        requireDimension(level);
        if (add && !validChest(level, pos)) {
            throw new IllegalArgumentException("Select a single normal chest.");
        }
        var updated = new LinkedHashSet<>(chests);
        boolean changed = add ? updated.add(Point.of(pos)) : updated.remove(Point.of(pos));
        if (!changed) {
            throw new IllegalArgumentException(add ? "That chest is already registered." : "That chest is not registered.");
        }
        if (updated.size() > 512) {
            throw new IllegalArgumentException("A map can have at most 512 registered chests.");
        }
        return new ArenaSetup(dimension, center, firstCorner, secondCorner, List.copyOf(updated), settings);
    }

    public Validated validate(MinecraftServer server) {
        if (dimension == null || center == null || firstCorner == null || secondCorner == null) {
            throw new IllegalArgumentException("Set the arena center and both corners first.");
        }
        Identifier dimensionId = Identifier.tryParse(dimension);
        ServerLevel level = dimensionId == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dimensionId));
        if (level == null) {
            throw new IllegalArgumentException("The arena dimension is not available: " + dimension);
        }
        if (!level.isInWorldBounds(center.blockPos()) || !validHorizontal(firstCorner) || !validHorizontal(secondCorner)) {
            throw new IllegalArgumentException("The arena exceeds world coordinates or the center has an invalid Y.");
        }
        int minX = Math.min(firstCorner.x, secondCorner.x);
        int maxX = Math.max(firstCorner.x, secondCorner.x);
        int minZ = Math.min(firstCorner.z, secondCorner.z);
        int maxZ = Math.max(firstCorner.z, secondCorner.z);
        if (maxX - minX < 15 || maxZ - minZ < 15 || maxX - minX >= 4096 || maxZ - minZ >= 4096) {
            throw new IllegalArgumentException("Each side of the arena must be between 16 and 4096 blocks.");
        }
        if (center.x <= minX || center.x >= maxX || center.z <= minZ || center.z >= maxZ) {
            throw new IllegalArgumentException("The center must be strictly inside the rectangle.");
        }
        if (chests.isEmpty() || chests.size() > 512) {
            throw new IllegalArgumentException("Register between 1 and 512 arena chests.");
        }
        var bounds = new ArenaRules.Bounds(minX, minZ, maxX + 1.0, maxZ + 1.0);
        var tiers = new LinkedHashMap<BlockPos, Integer>();
        for (Point point : chests) {
            BlockPos pos = point.blockPos();
            if (!bounds.contains(point.x + 0.5, point.z + 0.5) || !level.isInWorldBounds(pos) || !validChest(level, pos)) {
                throw new IllegalArgumentException("Invalid arena chest at " + pos.toShortString() + ".");
            }
            tiers.put(pos, settings.chestTier(bounds.distance(center.x + 0.5, center.z + 0.5,
                    point.x + 0.5, point.z + 0.5)));
        }
        if (!tiers.containsValue(2)) {
            throw new IllegalArgumentException("Register at least one chest in the core for enchanted golden apples.");
        }
        return new Validated(level, center.blockPos(), bounds, Collections.unmodifiableMap(tiers), settings);
    }

    private void requireDimension(ServerLevel level) {
        if (!Objects.equals(dimension, dimensionName(level))) {
            throw new IllegalArgumentException("Run this in the arena dimension after setting its center.");
        }
    }

    private static String dimensionName(ServerLevel level) {
        return level.dimension().identifier().toString();
    }

    private static boolean validHorizontal(Point point) {
        return Level.isInSpawnableBounds(new BlockPos(point.x, 0, point.z));
    }

    public static boolean validChest(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return state.is(Blocks.CHEST) && state.getValue(ChestBlock.TYPE) == ChestType.SINGLE
                && level.getBlockEntity(pos) instanceof ChestBlockEntity;
    }

    public record Point(int x, int y, int z) {
        public static Point of(BlockPos pos) {
            return new Point(pos.getX(), pos.getY(), pos.getZ());
        }

        public BlockPos blockPos() {
            return new BlockPos(x, y, z);
        }
    }

    public record Validated(ServerLevel level, BlockPos center, ArenaRules.Bounds bounds,
                            Map<BlockPos, Integer> chestTiers, ArenaRules.Settings settings) {
        public double centerX() {
            return center.getX() + 0.5;
        }

        public double centerZ() {
            return center.getZ() + 0.5;
        }
    }
}
