/**
 * @Author: oneachina
 * @link: github.com/oneachina
 */
package org.axolotlmods.maceroyale;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import org.axolotlmods.maceroyale.match.MatchCommands;
import org.axolotlmods.maceroyale.match.RoundManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class MaceRoyale implements ModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("maceroyale");
    private static RoundManager round;

    public static RoundManager round() {
        return round;
    }

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) -> MatchCommands.register(dispatcher));
        ServerLifecycleEvents.SERVER_STARTED.register(server -> round = new RoundManager(server));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (round != null) {
                round.shutdown();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> round = null);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (round != null) {
                round.tick();
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (round != null) {
                round.onJoin(handler.player);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (round != null) {
                round.onDisconnect(handler.player);
            }
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((previous, player, alive) -> {
            if (round != null) {
                round.respawn(player, alive);
            }
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> round == null
                || !(entity instanceof ServerPlayer player) || round.allowDamage(player, source));
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> round == null
                || !(player instanceof ServerPlayer serverPlayer) || round.canBreak(serverPlayer, pos, state));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> round != null && player instanceof ServerPlayer serverPlayer
                ? round.onUseBlock(serverPlayer, hand, hit) : InteractionResult.PASS);
        UseItemCallback.EVENT.register((player, level, hand) -> round != null && player instanceof ServerPlayer serverPlayer
                && !round.canUseItem(serverPlayer) ? InteractionResult.FAIL : InteractionResult.PASS);
        UseEntityCallback.EVENT.register((player, level, hand, target, hit) -> round != null && player instanceof ServerPlayer serverPlayer
                && !round.canUseEntity(serverPlayer) ? InteractionResult.FAIL : InteractionResult.PASS);
    }
}
