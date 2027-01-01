package games.brennan.dungeontrain.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import games.brennan.dungeontrain.cheat.LiveKickStore;
import games.brennan.dungeontrain.cheat.LiveServer;
import games.brennan.dungeontrain.config.MultiplayerServerConfig;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * {@code /dungeontrain server status | kicks | kicks reset <player>}: a dedicated server's owner looks at
 * the server's mode and its kick counts, and takes a player's kicks back. Nobody is unbanned here:
 * that is vanilla's {@code /pardon}. Gives nobody anything, so it keeps Ranked
 * ({@code CommandAllowlist}).
 */
public final class LiveServerCommand {

    private static final String KEY = "commands.dungeontrain.server.";
    /** The level vanilla asks for {@code /kick} and {@code /ban}. */
    private static final int OWNER_LEVEL = 3;

    private LiveServerCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("server")
            .requires(source -> source.hasPermission(OWNER_LEVEL))
            .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
            .then(Commands.literal("kicks")
                .executes(ctx -> list(ctx.getSource()))
                .then(Commands.literal("reset")
                    .then(Commands.argument("player", StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            LiveKickStore store = LiveServer.store();
                            return store == null ? builder.buildFuture() : SharedSuggestionProvider.suggest(
                                store.entries().values().stream().map(LiveKickStore.Entry::name), builder);
                        })
                        .executes(ctx -> reset(ctx.getSource(), StringArgumentType.getString(ctx, "player"))))));
    }

    private static int status(CommandSourceStack source) {
        if (LiveServer.mode() == null) return notDedicated(source);
        source.sendSuccess(() -> Component.translatable(KEY + "mode",
            LiveServer.mode().name(), MultiplayerServerConfig.kicksBeforeBan()), false);
        String causes = LiveServer.serverCauses();
        if (!LiveServer.isFreePlayMode() && !causes.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(KEY + "free_play_anyway", causes), false);
        }
        return 1;
    }

    private static int list(CommandSourceStack source) {
        LiveKickStore store = LiveServer.store();
        if (store == null) return notDedicated(source);
        if (store.entries().isEmpty()) {
            source.sendSuccess(() -> Component.translatable(KEY + "no_kicks"), false);
            return 0;
        }
        store.entries().values().stream()
            .sorted((a, b) -> Integer.compare(b.kicks(), a.kicks()))
            .forEach(e -> source.sendSuccess(() -> Component.literal(e.name() + ": " + e.kicks()), false));
        return store.entries().size();
    }

    private static int reset(CommandSourceStack source, String who) {
        LiveKickStore store = LiveServer.store();
        if (store == null) return notDedicated(source);
        Optional<UUID> player = store.find(who);
        if (player.isEmpty()) {
            source.sendFailure(Component.translatable(KEY + "reset.none", who));
            return 0;
        }
        store.clear(player.get());
        source.sendSuccess(() -> Component.translatable(KEY + "reset.done", who), true);
        return 1;
    }

    private static int notDedicated(CommandSourceStack source) {
        source.sendFailure(Component.translatable(KEY + "not_dedicated"));
        return 0;
    }
}
