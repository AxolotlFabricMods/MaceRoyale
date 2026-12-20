package org.axolotlmods.maceroyale.match;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionProviderCheck;
import net.minecraft.server.permissions.Permissions;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.axolotlmods.maceroyale.arena.ArenaSetup;

public final class MatchCommands {
    private static final PermissionProviderCheck<CommandSourceStack> ADMIN =
            new PermissionProviderCheck<>(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER));

    private MatchCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(literal("maceroyale")
                .executes(context -> run(context, (ctx, round) -> round.status()))
                .then(literal("join").executes(context -> run(context, (ctx, round) -> {
                    round.join(ctx.getSource().getPlayerOrException());
                    return null;
                })))
                .then(literal("leave").executes(context -> run(context, (ctx, round) -> {
                    round.leave(ctx.getSource().getPlayerOrException());
                    return null;
                })))
                .then(literal("start").requires(ADMIN).executes(context -> run(context, (ctx, round) -> {
                    round.start();
                    return "比赛已启动。";
                })))
                .then(literal("stop").requires(ADMIN).executes(context -> run(context, (ctx, round) -> {
                    round.stop();
                    return "比赛已停止。";
                })))
                .then(literal("map").requires(ADMIN)
                        .then(literal("center").then(argument("pos", BlockPosArgument.blockPos())
                                .executes(context -> run(context, (ctx, round) -> {
                                    round.setSetup(round.setup().withCenter(ctx.getSource().getLevel(), BlockPosArgument.getBlockPos(ctx, "pos")));
                                    return "已设置竞技场中心。";
                                }))))
                        .then(literal("bounds").then(argument("first", BlockPosArgument.blockPos())
                                .then(argument("second", BlockPosArgument.blockPos())
                                        .executes(context -> run(context, (ctx, round) -> {
                                            round.setSetup(round.setup().withCorners(ctx.getSource().getLevel(),
                                                    BlockPosArgument.getBlockPos(ctx, "first"), BlockPosArgument.getBlockPos(ctx, "second")));
                                            return "已设置竞技场边界。";
                                        })))))
                        .then(literal("chest")
                                .then(literal("add").then(argument("pos", BlockPosArgument.blockPos())
                                        .executes(context -> setChest(context, true))))
                                .then(literal("remove").then(argument("pos", BlockPosArgument.blockPos())
                                        .executes(context -> setChest(context, false)))))
                        .then(literal("check").executes(context -> run(context, (ctx, round) -> {
                            var checked = round.check();
                            var counts = new int[3];
                            checked.chestTiers().values().forEach(tier -> counts[tier]++);
                            return "地图有效：外围 " + counts[0] + "、中层 " + counts[1] + "、核心 " + counts[2] + " 个箱子。";
                        })))
                        .then(literal("reset").executes(context -> run(context, (ctx, round) -> {
                            round.setSetup(ArenaSetup.empty());
                            return "已清空竞技场设置（不修改地图方块）。";
                        })))));
    }

    private static int setChest(CommandContext<CommandSourceStack> context, boolean add) throws CommandSyntaxException {
        return run(context, (ctx, round) -> {
            round.setSetup(round.setup().withChest(ctx.getSource().getLevel(), BlockPosArgument.getBlockPos(ctx, "pos"), add));
            return add ? "已登记战利品箱子。" : "已取消登记箱子。";
        });
    }

    private static int run(CommandContext<CommandSourceStack> context, Command command) throws CommandSyntaxException {
        try {
            var round = MaceRoyale.round();
            if (round == null) {
                throw new IllegalStateException("The match service is not ready.");
            }
            String message = command.run(context, round);
            if (message != null) {
                context.getSource().sendSuccess(() -> Component.literal(message), false);
            }
            return 1;
        } catch (IllegalArgumentException | IllegalStateException error) {
            if (error.getCause() != null) {
                MaceRoyale.LOGGER.error("MaceRoyale command failed", error);
            }
            context.getSource().sendFailure(Component.literal(String.valueOf(error.getMessage())));
            return 0;
        }
    }

    @FunctionalInterface
    private interface Command {
        String run(CommandContext<CommandSourceStack> ctx, RoundManager round) throws CommandSyntaxException;
    }
}
