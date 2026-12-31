package games.brennan.dungeontrain.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.liveroom.LiveRoomListener;
import games.brennan.dungeontrain.liveroom.LiveRoomLookup;
import games.brennan.dungeontrain.liveroom.LiveRoomSession;
import games.brennan.dungeontrain.liveroom.LiveRoomStrength;
import games.brennan.dungeontrain.liveroom.LiveRooms;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.List;

/**
 * {@code /dungeontrain debug liveroom look <room> | cancel | say <text> | status} (dev builds only):
 * drive the live room link by hand. {@code look} asks the relay for another world stamping that
 * room, for everyone online; {@code say} sends a line across once matched, and the other world
 * prints it. Replies are developer text, and each is also logged for RCON-driven runs.
 */
final class LiveRoomDebug {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Server thread only. */
    private static LiveRoomLookup lookup;

    private LiveRoomDebug() {}

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("liveroom")
            .requires(src -> DungeonTrain.isDevBuild())
            .then(Commands.literal("look")
                .then(Commands.argument("room", StringArgumentType.word())
                    .executes(ctx -> look(ctx.getSource(), StringArgumentType.getString(ctx, "room")))))
            .then(Commands.literal("cancel").executes(ctx -> cancel(ctx.getSource())))
            .then(Commands.literal("say")
                .then(Commands.argument("text", StringArgumentType.greedyString())
                    .executes(ctx -> say(ctx.getSource(), StringArgumentType.getString(ctx, "text")))))
            .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())));
    }

    private static int look(CommandSourceStack src, String room) {
        if (lookup != null) lookup.cancel();
        MinecraftServer server = src.getServer();
        lookup = LiveRooms.lookup(room, () -> List.copyOf(server.getPlayerList().getPlayers()),
            LiveRoomStrength.carriage(0), new Echo(server));
        return reply(src, "live room '" + room + "': " + describe(lookup));
    }

    private static int cancel(CommandSourceStack src) {
        if (lookup == null) return reply(src, "live room: nothing to cancel");
        lookup.cancel();
        lookup = null;
        return reply(src, "live room: cancelled");
    }

    private static int say(CommandSourceStack src, String text) {
        LiveRoomSession session = lookup == null ? null : lookup.session();
        if (session == null) return reply(src, "live room: not matched");
        boolean sent = session.sendEvent(new LiveRoomEvent.Chat(0, text));
        return reply(src, sent ? "live room: sent" : "live room: not sent (closed, or the text is too long)");
    }

    private static int status(CommandSourceStack src) {
        return reply(src, "live room: " + (lookup == null ? "no lookup" : describe(lookup)) + "; link: " + LiveRooms.status());
    }

    private static String describe(LiveRoomLookup lookup) {
        String state = lookup.state().name().toLowerCase(java.util.Locale.ROOT);
        return lookup.reason().isEmpty() ? state : state + " (" + lookup.reason() + ")";
    }

    private static int reply(CommandSourceStack src, String line) {
        LOGGER.info("[DungeonTrain] {}", line);
        src.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    /** Prints what the link reports to everyone online and to the log. */
    private record Echo(MinecraftServer server) implements LiveRoomListener {

        @Override public void onLookup(LiveRoomLookup lookup) {
            print("live room: " + describe(lookup));
        }

        @Override public void onPeerEvent(LiveRoomSession session, LiveRoomEvent event, int number) {
            print("live room: event " + number + " from the other world: " + event);
        }

        private void print(String line) {
            LOGGER.info("[DungeonTrain] {}", line);
            server.getPlayerList().broadcastSystemMessage(Component.literal(line), false);
        }
    }
}
