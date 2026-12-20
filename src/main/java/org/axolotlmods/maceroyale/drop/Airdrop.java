package org.axolotlmods.maceroyale.drop;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.axolotlmods.maceroyale.mixin.TransportPassengerPacketAccessor;
import org.slf4j.Logger;

/** One server-thread-owned transport and descent lifecycle per match. */
public final class Airdrop implements AutoCloseable {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int BOARDING_TIMEOUT_TICKS = 160;
    private static final int DEPARTURE_DELAY_TICKS = 30;
    private static final int MIN_FLIGHT_TICKS = 100;
    private static final int MAX_FLIGHT_TICKS = 600;
    private static final int ARRIVAL_DELAY_TICKS = 30;
    private static final double BLOCKS_PER_TICK = 0.65;
    private static final int MAX_DESCENT_TICKS = 1800;
    private static final int LANDING_GRACE_TICKS = 5;

    private final Map<UUID, Rider> riders = new LinkedHashMap<>();
    private final List<Flight> flights = new ArrayList<>();
    private boolean closed;

    public void launch(ServerLevel level, List<ServerPlayer> players, Vec3 from, Vec3 to) {
        if (closed) {
            throw new IllegalStateException("Cannot launch from a closed airdrop");
        }
        List<ServerPlayer> eligible = players.stream().filter(Airdrop::isPresent).distinct().toList();
        if (eligible.isEmpty()) {
            return;
        }

        Vec3 heading = to.subtract(from);
        float yaw = (float) Math.toDegrees(Math.atan2(-heading.x, heading.z));
        AirdropGhast ghast = new AirdropGhast(level, from, yaw);
        if (!level.addFreshEntity(ghast)) {
            LOGGER.warn("Could not spawn an airdrop happy ghast in {}; using a direct descent", level.dimension());
            for (ServerPlayer player : eligible) {
                prepare(player);
                if (teleport(player, level, to)) {
                    Rider rider = new Rider(player, null);
                    riders.put(player.getUUID(), rider);
                    beginDescent(rider);
                }
            }
            return;
        }

        Flight flight = new Flight(ghast, from, to);
        flights.add(flight);
        for (ServerPlayer player : eligible) {
            prepare(player);
            if (teleport(player, level, from.add(0, ghast.getBbHeight() + 0.5, 0))) {
                riders.put(player.getUUID(), new Rider(player, flight));
            }
        }
    }

    public void tick() {
        for (Rider rider : List.copyOf(riders.values())) {
            ServerPlayer player = rider.player;
            if (!isPresent(player) || player.level() != rider.level || player.isSpectator()) {
                remove(player);
                continue;
            }
            switch (rider.phase) {
                case BOARDING -> board(rider);
                case MOUNTED -> {
                    if (player.getVehicle() != rider.flight.ghast || rider.flight.ghast.isRemoved()) {
                        beginDescent(rider);
                    }
                }
                case DESCENDING -> {
                    rider.descentTicks++;
                    if (!isTemporaryElytra(player.getItemBySlot(EquipmentSlot.CHEST))
                            || player.isPassenger()
                            || rider.descentTicks >= MAX_DESCENT_TICKS
                            || (rider.descentTicks >= LANDING_GRACE_TICKS && (player.onGround() || player.isInLiquid()))) {
                        remove(player);
                    }
                }
            }
        }

        for (Flight flight : List.copyOf(flights)) {
            List<Rider> aboard = riders.values().stream().filter(rider -> rider.flight == flight).toList();
            if (aboard.isEmpty()) {
                flight.ghast.discard();
                flights.remove(flight);
                continue;
            }
            if (aboard.stream().anyMatch(rider -> rider.phase == Phase.BOARDING)) {
                continue;
            }
            int travelTick = ++flight.departureTicks - DEPARTURE_DELAY_TICKS;
            if (travelTick > 0 && travelTick <= flight.travelTicks) {
                flight.ghast.setPos(flight.from.lerp(flight.to, (double) travelTick / flight.travelTicks));
                for (Rider rider : aboard) {
                    flight.ghast.positionRider(rider.player);
                }
            } else if (travelTick >= flight.travelTicks + ARRIVAL_DELAY_TICKS) {
                for (Rider rider : aboard) {
                    beginDescent(rider);
                }
            }
        }
    }

    public boolean isAirborne(ServerPlayer player) {
        Rider rider = riders.get(player.getUUID());
        return rider != null && rider.player == player;
    }

    public boolean isMounted(ServerPlayer player) {
        Rider rider = riders.get(player.getUUID());
        return rider != null && rider.player == player && rider.phase != Phase.DESCENDING;
    }

    /** Call before inventory dropping or saving a leaving participant. */
    public void remove(ServerPlayer player) {
        Rider rider = riders.get(player.getUUID());
        if (rider == null || rider.player != player) {
            return;
        }
        riders.remove(player.getUUID());
        if (isTransportVehicle(player.getVehicle())) {
            player.stopRiding();
        }
        if (rider.phase == Phase.MOUNTED) {
            refreshTracking(player);
        }
        if (rider.originalChest != null) {
            TemporaryElytra.restore(player, rider.originalChest);
            syncMenus(player);
        }
    }

    @Override
    public void close() {
        closed = true;
        for (Rider rider : List.copyOf(riders.values())) {
            remove(rider.player);
        }
        for (Flight flight : flights) {
            flight.ghast.discard();
        }
        flights.clear();
    }

    public static boolean isTemporaryElytra(ItemStack stack) {
        return TemporaryElytra.isTemporary(stack);
    }

    public ItemStack savedChest(ServerPlayer player) {
        Rider rider = riders.get(player.getUUID());
        return rider != null && rider.player == player ? rider.originalChest : null;
    }

    private void prepare(ServerPlayer player) {
        Rider previous = riders.get(player.getUUID());
        if (previous != null) {
            remove(previous.player);
        }
        if (player.isPassenger()) {
            player.stopRiding();
        }
    }

    private static boolean teleport(ServerPlayer player, ServerLevel level, Vec3 position) {
        if (!player.teleportTo(level, position.x, position.y, position.z, Set.of(), player.getYRot(), player.getXRot(), false)) {
            LOGGER.warn("Could not position {} for an airdrop in {}", player.getGameProfile().name(), level.dimension());
            player.sendSystemMessage(Component.literal("空投定位失败。"));
            return false;
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        player.setOnGround(false);
        return true;
    }

    private void board(Rider rider) {
        ServerPlayer player = rider.player;
        Flight flight = rider.flight;
        AirdropGhast ghast = flight.ghast;
        ChunkPos chunk = ghast.chunkPosition();
        var chunkSource = rider.level.getChunkSource();
        boolean trackingReady = !ghast.isRemoved() && player.connection.hasClientLoaded()
                && chunkSource.hasEntityWithId(ghast.getId()) && chunkSource.chunkMap.isChunkTracked(player, chunk.x(), chunk.z());
        if (trackingReady) {
            // Confirm the vanilla tracker can send the ghast before startRiding sends
            // the local passenger packet. The forced flag bypasses the four-seat cap.
            refreshTracking(player);
            if (player.startRiding(ghast, true, false)) {
                rider.phase = Phase.MOUNTED;
                refreshTracking(player);
                player.sendOverlayMessage(Component.literal("按 Shift 离开乐魂。"));
                return;
            }
        }

        if (ghast.isRemoved() || ++rider.boardingTicks >= BOARDING_TIMEOUT_TICKS) {
            LOGGER.warn("Could not board {} on the airdrop; using a direct descent", player.getGameProfile().name());
            if (teleport(player, rider.level, flight.to)) {
                beginDescent(rider);
            } else {
                remove(player);
            }
        } else {
            // While the destination chunk is being sent, hold near the craft rather
            // than let a distant client's player fall before the entity can be paired.
            Vec3 waitingPosition = flight.from.add(0, ghast.getBbHeight() + 0.5, 0);
            if (rider.boardingTicks % 10 == 0 && player.position().distanceToSqr(waitingPosition) > 1) {
                teleport(player, rider.level, waitingPosition);
            }
            player.resetFallDistance();
        }
    }

    private static void beginDescent(Rider rider) {
        ServerPlayer player = rider.player;
        if (player.getVehicle() instanceof AirdropGhast) {
            player.stopRiding();
        }
        rider.phase = Phase.DESCENDING;
        rider.flight = null;
        rider.originalChest = player.getItemBySlot(EquipmentSlot.CHEST);
        player.setItemSlot(EquipmentSlot.CHEST, TemporaryElytra.create(player));
        player.setOnGround(false);
        player.resetFallDistance();
        syncMenus(player);
        refreshTracking(player);
        player.sendOverlayMessage(Component.literal("下落时按跳跃键展开鞘翅。"));
    }

    private static boolean isPresent(ServerPlayer player) {
        return !player.isRemoved() && player.isAlive() && player.connection != null && player.connection.isAcceptingMessages();
    }

    private static void refreshTracking(ServerPlayer player) {
        if (isPresent(player)) {
            player.level().getChunkSource().move(player);
        }
    }

    private static void syncMenus(ServerPlayer player) {
        if (player.connection != null && player.connection.isAcceptingMessages()) {
            player.inventoryMenu.broadcastChanges();
            if (player.containerMenu != player.inventoryMenu) {
                player.containerMenu.broadcastChanges();
            }
        }
    }

    public static boolean isTransportVehicle(Entity entity) {
        return entity instanceof AirdropGhast;
    }

    public static boolean hidesPassenger(ServerPlayer tracked, ServerPlayer observer) {
        return tracked != observer && observer.getVehicle() instanceof AirdropGhast && tracked.getVehicle() == observer.getVehicle();
    }

    public static Packet<?> filterPassengerPackets(ServerPlayer observer, Packet<?> packet) {
        if (!(observer.getVehicle() instanceof AirdropGhast ghast)) {
            return packet;
        }
        if (packet instanceof ClientboundSetPassengersPacket passengers) {
            return filterPassengers(observer, ghast, passengers);
        }
        if (packet instanceof ClientboundBundlePacket bundle) {
            List<Packet<? super ClientGamePacketListener>> filtered = new ArrayList<>();
            boolean changed = false;
            for (Packet<? super ClientGamePacketListener> child : bundle.subPackets()) {
                if (child instanceof ClientboundSetPassengersPacket passengers) {
                    ClientboundSetPassengersPacket result = filterPassengers(observer, ghast, passengers);
                    changed |= result != child;
                    filtered.add(result);
                } else {
                    filtered.add(child);
                }
            }
            if (changed) {
                return new ClientboundBundlePacket(filtered);
            }
        }
        return packet;
    }

    private static ClientboundSetPassengersPacket filterPassengers(ServerPlayer observer, AirdropGhast ghast,
                                                                  ClientboundSetPassengersPacket packet) {
        if (packet.getVehicle() != ghast.getId()
                || (packet.getPassengers().length == 1 && packet.getPassengers()[0] == observer.getId())) {
            return packet;
        }
        // Never mutate the broadcast packet shared with off-board observers.
        ClientboundSetPassengersPacket filtered = new ClientboundSetPassengersPacket(ghast);
        ((TransportPassengerPacketAccessor) filtered).maceroyale$setPassengers(new int[]{observer.getId()});
        return filtered;
    }

    private enum Phase {
        BOARDING, MOUNTED, DESCENDING
    }

    private static final class Rider {
        private final ServerPlayer player;
        private final ServerLevel level;
        private Flight flight;
        private Phase phase = Phase.BOARDING;
        private ItemStack originalChest;
        private int boardingTicks;
        private int descentTicks;

        private Rider(ServerPlayer player, Flight flight) {
            this.player = player;
            this.level = player.level();
            this.flight = flight;
        }
    }

    private static final class Flight {
        private final AirdropGhast ghast;
        private final Vec3 from;
        private final Vec3 to;
        private final int travelTicks;
        private int departureTicks;

        private Flight(AirdropGhast ghast, Vec3 from, Vec3 to) {
            this.ghast = ghast;
            this.from = from;
            this.to = to;
            this.travelTicks = Math.clamp((int) Math.ceil(from.distanceTo(to) / BLOCKS_PER_TICK), MIN_FLIGHT_TICKS, MAX_FLIGHT_TICKS);
        }
    }
}
