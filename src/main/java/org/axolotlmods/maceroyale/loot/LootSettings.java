package org.axolotlmods.maceroyale.loot;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

record LootSettings(Tier outer, Tier middle, Tier core) {
    private static final Gson GSON = new Gson();
    private static final LootSettings DEFAULTS = new LootSettings(
            new Tier(4, 8, 1, 1, 45, 60, 35, 20, 20, 0, 1, 1),
            new Tier(7, 12, 1, 2, 80, 100, 60, 70, 45, 5, 2, 3),
            new Tier(10, 16, 2, 3, 100, 100, 100, 100, 75, 18, 3, 4));
    private static final Set<String> TIERS = Set.of("outer", "middle", "core");
    private static final Set<String> TIER_KEYS = Set.of("minWindCharges", "maxWindCharges", "minSupplies", "maxSupplies",
            "breezeRodChance", "goldenAppleChance", "anvilChance", "diamondArmorChance", "maceBookChance",
            "netheriteChance", "minProtection", "maxProtection");

    record Tier(int minWindCharges, int maxWindCharges, int minSupplies, int maxSupplies, int breezeRodChance,
                int goldenAppleChance, int anvilChance, int diamondArmorChance, int maceBookChance,
                int netheriteChance, int minProtection, int maxProtection) {
        Tier {
            validateRange(minWindCharges, maxWindCharges, 64, "wind charges");
            validateRange(minSupplies, maxSupplies, 64, "breeze rods / golden apples");
            validateRange(minProtection, maxProtection, 4, "Protection level");
            if (!validChance(breezeRodChance) || !validChance(goldenAppleChance) || !validChance(anvilChance)
                    || !validChance(diamondArmorChance) || !validChance(maceBookChance) || !validChance(netheriteChance)) {
                throw new IllegalArgumentException("Loot chances must be between 0 and 100");
            }
        }

        private static void validateRange(int min, int max, int limit, String description) {
            if (min < 1 || max < min || max > limit) {
                throw new IllegalArgumentException("Expected 1 <= minimum <= maximum <= " + limit + " for " + description);
            }
        }

        private static boolean validChance(int chance) {
            return chance >= 0 && chance <= 100;
        }
    }

    static LootSettings load(MinecraftServer server) {
        Path path = server.getWorldPath(LevelResource.ROOT).resolve("maceroyale-loot.json");
        if (Files.notExists(path)) {
            return DEFAULTS;
        }
        try (var reader = Files.newBufferedReader(path)) {
            return parse(GSON.fromJson(reader, JsonObject.class));
        } catch (IOException | JsonParseException | IllegalArgumentException failure) {
            throw new IllegalStateException("Invalid MaceRoyale loot configuration: " + path + ": " + failure.getMessage(),
                    failure);
        }
    }

    static LootSettings parse(JsonObject config) {
        if (config == null) {
            throw new IllegalArgumentException("Expected a JSON object");
        }
        rejectUnknownKeys(config, TIERS);
        return new LootSettings(readTier(config, "outer", DEFAULTS.outer), readTier(config, "middle", DEFAULTS.middle),
                readTier(config, "core", DEFAULTS.core));
    }

    Tier tier(int index) {
        return switch (index) {
            case 0 -> outer;
            case 1 -> middle;
            case 2 -> core;
            default -> throw new IllegalArgumentException("Unknown match chest tier: " + index);
        };
    }

    private static Tier readTier(JsonObject config, String name, Tier fallback) {
        JsonElement value = config.get(name);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof JsonObject tier)) {
            throw new IllegalArgumentException(name + " must be a JSON object");
        }
        try {
            rejectUnknownKeys(tier, TIER_KEYS);
            return new Tier(readInteger(tier, "minWindCharges", fallback.minWindCharges),
                    readInteger(tier, "maxWindCharges", fallback.maxWindCharges),
                    readInteger(tier, "minSupplies", fallback.minSupplies), readInteger(tier, "maxSupplies", fallback.maxSupplies),
                    readInteger(tier, "breezeRodChance", fallback.breezeRodChance),
                    readInteger(tier, "goldenAppleChance", fallback.goldenAppleChance), readInteger(tier, "anvilChance", fallback.anvilChance),
                    readInteger(tier, "diamondArmorChance", fallback.diamondArmorChance),
                    readInteger(tier, "maceBookChance", fallback.maceBookChance), readInteger(tier, "netheriteChance", fallback.netheriteChance),
                    readInteger(tier, "minProtection", fallback.minProtection), readInteger(tier, "maxProtection", fallback.maxProtection));
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException(name + ": " + failure.getMessage(), failure);
        }
    }

    private static void rejectUnknownKeys(JsonObject object, Set<String> known) {
        for (String key : object.keySet()) {
            if (!known.contains(key)) {
                throw new IllegalArgumentException("Unknown loot key: " + key);
            }
        }
    }

    private static int readInteger(JsonObject object, String key, int fallback) {
        JsonElement value = object.get(key);
        if (value == null) {
            return fallback;
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
            try {
                return value.getAsBigDecimal().intValueExact();
            } catch (ArithmeticException invalidInteger) {
                throw new IllegalArgumentException(key + " must be an integer", invalidInteger);
            }
        }
        throw new IllegalArgumentException(key + " must be an integer");
    }
}
