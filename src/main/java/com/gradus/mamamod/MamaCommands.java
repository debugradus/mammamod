package com.gradus.mamamod;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * /mama start | stop | pause | resume | status        — для админа (ведущего съёмки)
 * /mama call <игрок> | phase <0-3> | mood <игрок> <0-100>
 * /mama answer, decline, chore, phone                  — их нажимают кнопки в чате
 */
public final class MamaCommands {
    private MamaCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        GameManager gm = GameManager.get();

        dispatcher.register(Commands.literal("mama")
                // --- кнопки для игроков
                .then(Commands.literal("answer")
                        .then(Commands.argument("call", IntegerArgumentType.integer())
                                .then(Commands.argument("n", IntegerArgumentType.integer(0, 9))
                                        .executes(ctx -> gm.answer(ctx.getSource().getPlayerOrException(),
                                                IntegerArgumentType.getInteger(ctx, "call"),
                                                IntegerArgumentType.getInteger(ctx, "n"))))))
                .then(Commands.literal("decline")
                        .then(Commands.argument("call", IntegerArgumentType.integer())
                                .executes(ctx -> gm.decline(ctx.getSource().getPlayerOrException(),
                                        IntegerArgumentType.getInteger(ctx, "call")))))
                .then(Commands.literal("chore")
                        .executes(ctx -> gm.chore(ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("phone")
                        .then(Commands.argument("action", StringArgumentType.word())
                                .then(Commands.argument("target", EntityArgument.player())
                                        .executes(ctx -> gm.phoneAction(ctx.getSource().getPlayerOrException(),
                                                StringArgumentType.getString(ctx, "action"),
                                                EntityArgument.getPlayer(ctx, "target"))))))

                // --- админ
                .then(Commands.literal("start").requires(src -> src.hasPermission(2))
                        .executes(ctx -> {
                            gm.start(ctx.getSource().getServer());
                            ctx.getSource().sendSuccess(() -> Component.literal("Мод на маму запущен."), true);
                            return 1;
                        }))
                .then(Commands.literal("stop").requires(src -> src.hasPermission(2))
                        .executes(ctx -> {
                            gm.stop(ctx.getSource().getServer(), true);
                            ctx.getSource().sendSuccess(() -> Component.literal("Мод на маму остановлен."), true);
                            return 1;
                        }))
                .then(Commands.literal("pause").requires(src -> src.hasPermission(2))
                        .executes(ctx -> {
                            gm.setPaused(true);
                            ctx.getSource().sendSuccess(() -> Component.literal("Пауза. Мама ждёт."), true);
                            return 1;
                        }))
                .then(Commands.literal("resume").requires(src -> src.hasPermission(2))
                        .executes(ctx -> {
                            gm.setPaused(false);
                            ctx.getSource().sendSuccess(() -> Component.literal("Продолжаем. Мама снова на связи."), true);
                            return 1;
                        }))
                .then(Commands.literal("status").requires(src -> src.hasPermission(2))
                        .executes(ctx -> {
                            String text = gm.statusText();
                            ctx.getSource().sendSuccess(() -> Component.literal(text), false);
                            return 1;
                        }))
                .then(Commands.literal("call").requires(src -> src.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> {
                                    ServerPlayer p = EntityArgument.getPlayer(ctx, "player");
                                    gm.forceCall(p);
                                    return 1;
                                })))
                .then(Commands.literal("phase").requires(src -> src.hasPermission(2))
                        .then(Commands.argument("n", IntegerArgumentType.integer(0, 3))
                                .executes(ctx -> {
                                    int n = IntegerArgumentType.getInteger(ctx, "n");
                                    gm.setPhase(n);
                                    ctx.getSource().sendSuccess(() -> Component.literal(n == 0
                                            ? "Фазы снова идут по времени."
                                            : "Фаза " + n + " включена вручную."), true);
                                    return 1;
                                })))
                .then(Commands.literal("mood").requires(src -> src.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("value", IntegerArgumentType.integer(0, 100))
                                        .executes(ctx -> {
                                            gm.setMood(EntityArgument.getPlayer(ctx, "player"),
                                                    IntegerArgumentType.getInteger(ctx, "value"));
                                            return 1;
                                        }))))
        );
    }
}
