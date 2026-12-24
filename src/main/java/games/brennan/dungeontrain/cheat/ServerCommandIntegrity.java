package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.rcon.RconConsoleSource;
import net.minecraft.world.level.BaseCommandBlock;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

/**
 * A cheat command run from the <b>server side</b> — the server console, RCON, or a command block —
 * puts every run alive on the world at that moment into <b>Free Play</b> (see {@link RunIntegrity} and
 * {@link SharedWorldFairPlay}); runs that start later are level again.
 *
 * <p><b>Why.</b> The player path ({@code CheatDetectionEvents#onCommand}) only sees commands a player
 * typed. On a multiplayer server the admin has a second keyboard: {@code give}, {@code effect},
 * {@code xp}, {@code tp} or {@code gamerule} typed at the console reached players' runs with nothing
 * noticing. There is nobody to ask at the console, so the command is not held: it runs, and the world
 * is marked, the same write-once shape as {@link KeepInventoryIntegrity}.</p>
 *
 * <p><b>What counts.</b> Only real server-side entry points: RCON ({@link RconConsoleSource}), a
 * command block or command-block minecart ({@link BaseCommandBlock}), and the dedicated server's own
 * console — recognised by the server source <em>while</em> the server is reading console input
 * ({@link #enterConsoleInput}, set by {@code DedicatedServerConsoleInputMixin}). Another mod
 * dispatching a command internally with the plain server source is not the console and is left
 * alone. Datapack functions never reach {@code CommandEvent}. Routine admin commands
 * ({@code save-all}, {@code kick}, {@code whitelist}…) stay clean:
 * {@link CommandAllowlist#taintsFromServer}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ServerCommandIntegrity {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Mirror of the loaded world's first tainting server-side command; empty when clean. */
    private static volatile String label = "";

    /** True while the dedicated server dispatches lines typed at its console. Server thread only. */
    private static final ThreadLocal<Boolean> CONSOLE_INPUT = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private ServerCommandIntegrity() {}

    /** True once a cheat command has been run on this world from the server side. */
    public static boolean isWorldFreePlay() {
        // Dedicated servers are the only place this class acts, and there a server-side cheat
        // command costs the runs alive at the time, not the world for good (SharedWorldFairPlay).
        // The saved label is still mirrored, so a world moved to singleplayer keeps its answer.
        return !label.isEmpty() && !SharedWorldFairPlay.isActive();
    }

    /** The first such command, e.g. {@code "/give"}; empty when clean. */
    public static String label() {
        return label;
    }

    /** The Free Play cause line naming that command. */
    public static Component cause() {
        return Component.translatable("chat.dungeontrain.free_play.cause.server_command", label);
    }

    /** Called by the console-input mixin around {@code DedicatedServer#handleConsoleInputs}. */
    public static void enterConsoleInput() {
        CONSOLE_INPUT.set(Boolean.TRUE);
    }

    /** Pair of {@link #enterConsoleInput}. */
    public static void exitConsoleInput() {
        CONSOLE_INPUT.set(Boolean.FALSE);
    }

    /**
     * Did this command come from a server-side entry point — RCON, a command block, or the console —
     * rather than a player or another mod's internal dispatch?
     */
    public static boolean isServerSide(CommandSourceStack stack) {
        // Dedicated servers only. RCON and the console exist nowhere else, and in singleplayer or LAN
        // a command block can only be placed from creative (already Free Play). It also keeps an
        // empty legacy command block a template carries out of this entirely.
        if (!stack.getServer().isDedicatedServer()) return false;
        CommandSource source = stack.source;
        if (source instanceof RconConsoleSource) return true;
        if (source instanceof BaseCommandBlock) return true;
        return source instanceof MinecraftServer && CONSOLE_INPUT.get();
    }

    /**
     * A server-side command is about to run. If it is a cheat command, mark the world Free Play for
     * good and tell everyone online. The command itself always runs.
     */
    public static void onServerSideCommand(MinecraftServer server, String rawCommand, String commandLabel) {
        if (SharedWorldFairPlay.isActive()) {
            if (!CommandAllowlist.taintsFromServer(rawCommand)) return;
            SharedWorldFairPlay.onCheatCommand(server, Component.translatable(
                "chat.dungeontrain.free_play.cause.server_command_run", commandLabel), null);
            return;
        }
        if (isWorldFreePlay()) return;
        if (!CommandAllowlist.taintsFromServer(rawCommand)) return;
        ServerLevel overworld = server.overworld();
        if (overworld == null) return;
        boolean wasVisible = RunIntegrity.isVisiblySessionFreePlay();
        DungeonTrainWorldData.get(overworld).markServerCommandFreePlay(commandLabel);
        label = commandLabel;
        LOGGER.info("[DungeonTrain] {} was run from the server side — this world is now Free Play.",
            commandLabel);
        RunIntegrity.announceWorldFreePlay(server, cause(), wasVisible);
    }

    /** Mirror the saved label at overworld load, before anything can ask. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onOverworldLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel overworld)) return;
        if (!overworld.dimension().equals(Level.OVERWORLD)) return;
        label = DungeonTrainWorldData.get(overworld).serverCommandFreePlay();
        if (!label.isEmpty()) {
            LOGGER.info("[DungeonTrain] This world has had {} run from the server side — Free Play.", label);
        }
    }

    /** A second world in the same game session must not inherit the first world's answer. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        label = "";
    }
}
