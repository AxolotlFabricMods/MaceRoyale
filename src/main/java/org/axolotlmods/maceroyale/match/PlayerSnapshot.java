package org.axolotlmods.maceroyale.match;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

final class PlayerSnapshot {
    private PlayerSnapshot() {
    }

    static void save(ServerPlayer player) throws IOException {
        var server = player.level().getServer();
        Path path = path(server, player.getUUID());
        if (!Files.notExists(path)) {
            throw new IOException("An earlier recovery snapshot still exists for " + player.getScoreboardName());
        }
        var data = new CompoundTag();
        var inventory = player.getInventory();
        var contents = new ArrayList<ItemStackWithSlot>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (!inventory.getItem(slot).isEmpty()) {
                contents.add(new ItemStackWithSlot(slot, inventory.getItem(slot).copy()));
            }
        }
        var ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        data.store("gear", ItemStackWithSlot.CODEC.listOf(), ops, contents);
        data.store("effects", MobEffectInstance.CODEC.listOf(), ops, List.copyOf(player.getActiveEffects()));
        data.store("world", Level.RESOURCE_KEY_CODEC, player.level().dimension());
        data.store("position", Vec3.CODEC, player.position());
        data.store("mode", GameType.CODEC, player.gameMode());
        data.putFloat("yaw", player.getYRot());
        data.putFloat("pitch", player.getXRot());
        data.putInt("slot", inventory.getSelectedSlot());
        data.putFloat("health", player.getHealth());
        data.putFloat("absorption", player.getAbsorptionAmount());
        data.putInt("food", player.getFoodData().getFoodLevel());
        data.putFloat("saturation", player.getFoodData().getSaturationLevel());
        data.putInt("level", player.experienceLevel);
        data.putInt("xp", player.totalExperience);
        data.putFloat("xpProgress", player.experienceProgress);
        data.putBoolean("flying", player.getAbilities().flying);
        data.putInt("fire", player.getRemainingFireTicks());
        MatchFile.write(path, data);
    }

    static boolean exists(ServerPlayer player) {
        return Files.exists(path(player.level().getServer(), player.getUUID()));
    }

    static boolean restore(ServerPlayer player) throws IOException {
        MinecraftServer server = player.level().getServer();
        Path path = path(server, player.getUUID());
        if (Files.notExists(path)) {
            return false;
        }
        CompoundTag data = NbtIo.readCompressed(path, NbtAccounter.defaultQuota());
        var ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var gear = data.read("gear", ItemStackWithSlot.CODEC.listOf(), ops).orElseThrow(() -> invalid(path));
        var effects = data.read("effects", MobEffectInstance.CODEC.listOf(), ops).orElseThrow(() -> invalid(path));
        ResourceKey<Level> dimension = data.read("world", Level.RESOURCE_KEY_CODEC).orElseThrow(() -> invalid(path));
        Vec3 position = data.read("position", Vec3.CODEC).filter(Vec3::isFinite).orElseThrow(() -> invalid(path));
        GameType mode = data.read("mode", GameType.CODEC).orElseThrow(() -> invalid(path));
        ServerLevel level = server.getLevel(dimension);
        if (level == null) {
            throw new IOException("Original dimension " + dimension.identifier() + " is not loaded for " + path);
        }
        Inventory inventory = player.getInventory();
        if (gear.stream().anyMatch(item -> !item.isValidInContainer(inventory.getContainerSize()))) {
            throw invalid(path);
        }

        player.closeContainer();
        player.stopRiding();
        player.setGameMode(mode);
        inventory.clearContent();
        for (ItemStackWithSlot item : gear) {
            inventory.setItem(item.slot(), item.stack());
        }
        int selected = data.getIntOr("slot", 0);
        inventory.setSelectedSlot(Inventory.isHotbarSlot(selected) ? selected : 0);
        player.removeAllEffects();
        effects.forEach(player::addEffect);
        player.setHealth(Math.clamp(data.getFloatOr("health", 20), 1, player.getMaxHealth()));
        player.setAbsorptionAmount(data.getFloatOr("absorption", 0));
        player.getFoodData().setFoodLevel(data.getIntOr("food", 20));
        player.getFoodData().setSaturation(data.getFloatOr("saturation", 5));
        player.setExperienceLevels(data.getIntOr("level", 0));
        player.totalExperience = data.getIntOr("xp", 0);
        player.experienceProgress = data.getFloatOr("xpProgress", 0);
        player.getAbilities().flying = player.getAbilities().mayfly && data.getBooleanOr("flying", false);
        player.onUpdateAbilities();
        player.setRemainingFireTicks(data.getIntOr("fire", 0));
        player.resetFallDistance();
        if (!player.teleportTo(level, position.x, position.y, position.z, Set.of(),
                data.getFloatOr("yaw", 0), data.getFloatOr("pitch", 0), true)) {
            throw new IOException("Could not return the player to the original position: " + path);
        }
        player.connection.send(new ClientboundSetHeldSlotPacket(inventory.getSelectedSlot()));
        player.inventoryMenu.broadcastFullState();
        return true;
    }

    static void clear(ServerPlayer player) throws IOException {
        Files.deleteIfExists(path(player.level().getServer(), player.getUUID()));
    }

    private static IOException invalid(Path path) {
        return new IOException("Invalid player recovery snapshot: " + path);
    }

    private static Path path(MinecraftServer server, UUID id) {
        return server.getWorldPath(LevelResource.ROOT).resolve("maceroyale-recovery").resolve("players").resolve(id + ".dat");
    }
}
