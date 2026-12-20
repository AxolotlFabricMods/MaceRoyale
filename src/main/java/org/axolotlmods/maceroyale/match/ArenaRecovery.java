package org.axolotlmods.maceroyale.match;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.TagValueInput;
import org.axolotlmods.maceroyale.arena.ArenaSetup;

final class ArenaRecovery {
    private final Path root;
    private final ServerLevel level;
    private final Set<BlockPos> recorded = new HashSet<>();

    private ArenaRecovery(Path root, ServerLevel level) {
        this.root = root;
        this.level = level;
    }

    static ArenaRecovery begin(ArenaSetup.Validated arena) throws IOException {
        Path root = directory(arena.level().getServer());
        if (Files.exists(root.resolve("arena.dat"))) {
            throw new IOException("A previous arena recovery journal still exists.");
        }
        var data = new CompoundTag();
        data.store("dimension", Level.RESOURCE_KEY_CODEC, arena.level().dimension());
        ListTag chests = new ListTag();
        for (BlockPos pos : arena.chestTiers().keySet()) {
            var chest = arena.level().getBlockEntity(pos);
            if (chest == null) {
                throw new IOException("Arena chest is missing at " + pos.toShortString());
            }
            var snapshot = new CompoundTag();
            snapshot.store("pos", BlockPos.CODEC, pos);
            snapshot.put("contents", chest.saveWithFullMetadata(arena.level().registryAccess()));
            chests.add(snapshot);
        }
        data.put("chests", chests);
        MatchFile.write(root.resolve("arena.dat"), data);
        return new ArenaRecovery(root, arena.level());
    }

    void record(BlockPos pos, BlockState state) throws IOException {
        if (recorded.contains(pos)) {
            return;
        }
        var data = new CompoundTag();
        data.store("pos", BlockPos.CODEC, pos);
        data.store("state", BlockState.CODEC, level.registryAccess().createSerializationContext(NbtOps.INSTANCE), state);
        MatchFile.write(root.resolve("blocks").resolve(pos.asLong() + ".dat"), data);
        recorded.add(pos.immutable());
    }

    static void restore(MinecraftServer server) throws IOException {
        Path root = directory(server);
        Path journal = root.resolve("arena.dat");
        if (Files.notExists(journal)) {
            return;
        }
        var data = read(journal);
        var dimension = data.read("dimension", Level.RESOURCE_KEY_CODEC).orElseThrow(() -> invalid(journal));
        ServerLevel level = server.getLevel(dimension);
        if (level == null) {
            throw new IOException("Missing arena dimension: " + dimension.identifier());
        }
        var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        Path blockDir = root.resolve("blocks");
        if (Files.isDirectory(blockDir)) {
            try (var files = Files.newDirectoryStream(blockDir, "*.dat")) {
                for (Path file : files) {
                    var block = read(file);
                    var pos = block.read("pos", BlockPos.CODEC).orElseThrow(() -> invalid(file));
                    var original = block.read("state", BlockState.CODEC, ops).orElseThrow(() -> invalid(file));
                    // Restoring both halves of tall grass must not trigger intermediate neighbor physics.
                    level.setBlock(pos, original, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
                }
            }
        }
        for (var entry : data.getList("chests").orElseThrow(() -> invalid(journal))) {
            var chest = entry.asCompound().orElseThrow(() -> invalid(journal));
            var pos = chest.read("pos", BlockPos.CODEC).orElseThrow(() -> invalid(journal));
            if (!ArenaSetup.validChest(level, pos)) {
                throw new IOException("Cannot restore the arena chest at " + pos.toShortString());
            }
            var blockEntity = level.getBlockEntity(pos);
            blockEntity.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(),
                    chest.getCompound("contents").orElseThrow(() -> invalid(journal))));
            blockEntity.setChanged();
        }
        level.save(null, true, false);
        if (Files.isDirectory(blockDir)) {
            try (var files = Files.newDirectoryStream(blockDir)) {
                for (Path file : files) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(blockDir);
        }
        Files.deleteIfExists(journal);
    }

    private static CompoundTag read(Path path) throws IOException {
        return NbtIo.readCompressed(path, NbtAccounter.defaultQuota());
    }

    private static IOException invalid(Path path) {
        return new IOException("Invalid arena recovery journal: " + path);
    }

    private static Path directory(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("maceroyale-recovery");
    }
}
