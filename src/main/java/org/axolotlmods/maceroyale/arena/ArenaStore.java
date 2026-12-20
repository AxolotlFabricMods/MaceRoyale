package org.axolotlmods.maceroyale.arena;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

public final class ArenaStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private ArenaStore() {
    }

    public static ArenaSetup load(MinecraftServer server) throws IOException {
        Path path = path(server);
        if (Files.notExists(path)) {
            return ArenaSetup.empty();
        }
        try (var reader = Files.newBufferedReader(path)) {
            ArenaSetup setup = GSON.fromJson(reader, ArenaSetup.class);
            if (setup == null) {
                throw new IOException("Empty arena configuration: " + path);
            }
            return setup;
        }
    }

    public static void save(MinecraftServer server, ArenaSetup setup) throws IOException {
        Path path = path(server);
        Path temporary = path.resolveSibling("maceroyale-arena.json.tmp");
        Files.writeString(temporary, GSON.toJson(setup) + "\n");
        try {
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Path path(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("maceroyale-arena.json");
    }
}
