package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.MultiplayerServerConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A <b>dedicated server</b> set to Live or to Free Play by its owner ({@link ServerPlayMode}).
 *
 * <p><b>Live</b> ({@link #isEnforcing}): what would put a player into Free Play is not done. A player who
 * acts is warned first ({@code CheatDetectionEvents#askLive}); going ahead kicks them, and after
 * {@code kicksBeforeBan} kicks they are banned. What their own game brings (an unapproved mod) kicks them
 * too, and only a known cheat mod counts towards the ban. The console, RCON and command blocks are
 * refused, having nobody to kick. Nothing is stamped on the player's run, so once the cause is gone they
 * can come back and carry on.</p>
 *
 * <p><b>Free Play</b> ({@link #isFreePlayMode}): everyone on the server is in Free Play. Each life is
 * stamped as well ({@link SharedWorldFairPlay}), so switching to Live reaches each player at their next
 * life.</p>
 *
 * <p>A cause that is the server's own (an easier game rule, a changed setting, an unapproved mod on the
 * server) has nobody to kick: the whole server is in Free Play as it always was, and while it is, a Live
 * server kicks nobody, there being no Ranked run left to protect.</p>
 *
 * <p>An integrated server (singleplayer, Open to LAN, Essential) has no mode, so nothing here applies.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LiveServer {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String DISCONNECT = "disconnect.dungeontrain.live_server.";
    private static final String COUNT = "gui.dungeontrain.live_server.count.";

    /** Why a player is kicked, and whether it brings a ban closer. */
    public enum Offence {
        /** They went ahead after the warning. */
        CHEAT("cheat", true, false),
        CHEAT_MOD("cheat_mod", true, true),
        UNAPPROVED_MOD("unapproved_mod", false, true),
        NO_MOD_LIST("no_mod_list", false, true),
        SCALED_BODY("scaled_body", false, true);

        final String key;
        final boolean counts;
        /** Kicked for what their game brought, not for leaving a fight: no body is left behind. */
        final boolean leavesNoBody;

        Offence(String key, boolean counts, boolean leavesNoBody) {
            this.key = key;
            this.counts = counts;
            this.leavesNoBody = leavesNoBody;
        }

        public boolean counts() {
            return counts;
        }
    }

    private record Leaving(Component message, boolean leavesNoBody) {}

    /** The running dedicated server's mode; null on an integrated server or with none running. */
    @Nullable
    private static volatile ServerPlayMode mode;
    @Nullable
    private static LiveKickStore store;

    /**
     * Players on their way out. They are disconnected at the end of the tick: doing it at once would
     * take them off the player list under whoever is walking it. Server thread only.
     */
    private static final Map<UUID, Leaving> LEAVING = new HashMap<>();

    private LiveServer() {}

    /** The server's mode, or null on anything but a dedicated server. */
    @Nullable
    public static ServerPlayMode mode() {
        return mode;
    }

    public static boolean isFreePlayMode() {
        return mode == ServerPlayMode.FREE_PLAY;
    }

    /** Is this a Live server whose runs still count, so that a cheat kicks instead of taking effect? */
    public static boolean isEnforcing() {
        return mode == ServerPlayMode.LIVE && !isServerFreePlay();
    }

    /** Is the whole server in Free Play for a reason of its own? */
    private static boolean isServerFreePlay() {
        return RunIntegrity.isVisiblySessionFreePlay()
            || CheatModIntegrity.isSessionFreePlay()
            || UnapprovedModIntegrity.isSessionFreePlay();
    }

    /** Must the console, RCON or a command block not run this command here? */
    public static boolean refusesFromServer(String rawCommand) {
        return isEnforcing() && CommandAllowlist.taintsFromServer(rawCommand);
    }

    /**
     * Pure: is this a hardcore server's own spectator mode, where a dead player stays for good? Blocking it
     * would give them their life back, so there it goes on as it does anywhere else.
     */
    public static boolean isHardcoreDeath(boolean hardcore, GameType mode) {
        return hardcore && mode == GameType.SPECTATOR;
    }

    public static int kicks(ServerPlayer player) {
        return store == null ? 0 : store.kicks(player.getUUID());
    }

    /** The saved counts; null when no dedicated server is running. */
    @Nullable
    public static LiveKickStore store() {
        return store;
    }

    /**
     * Kick {@code player}, or ban them when their kicks have run out. Says so once however many causes
     * arrive before they are gone.
     *
     * @param what what did it, for the message: a command, or the mods' names; unused by some offences
     */
    public static void kick(ServerPlayer player, Offence offence, String what) {
        MinecraftServer server = player.getServer();
        UUID id = player.getUUID();
        if (server == null || store == null || LEAVING.containsKey(id)) return;
        String name = player.getGameProfile().getName();
        int limit = MultiplayerServerConfig.kicksBeforeBan();
        if (offence.counts && LiveKickRule.nextIsBan(store.kicks(id), limit)) {
            ban(server, player);
            // A ban starts the count over, so a pardoned player has their kicks back.
            store.clear(id);
            LOGGER.warn("[DungeonTrain] Live server: {} is banned ({}: {})", name, offence, what);
            LEAVING.put(id, new Leaving(Component.translatable(DISCONNECT + "banned"), offence.leavesNoBody));
            return;
        }
        int kicks = offence.counts ? store.add(id, name) : store.kicks(id);
        LOGGER.warn("[DungeonTrain] Live server: {} is kicked ({}: {}); counted kicks {}", name, offence, what, kicks);
        Component after = offence.counts ? countLine(kicks, limit) : Component.translatable(DISCONNECT + "not_counted");
        MutableComponent message = Component.translatable(DISCONNECT + offence.key, what)
            .append("\n\n").append(after);
        LEAVING.put(id, new Leaving(message, offence.leavesNoBody));
    }

    /** "Kicks so far: 1. After 3, the next one is a ban." Shared by the kick message and the warning screen. */
    public static Component countLine(int kicks, int kicksBeforeBan) {
        return switch (LiveKickRule.line(kicks, kicksBeforeBan)) {
            case NO_BANS -> Component.translatable(COUNT + "no_bans", kicks);
            case KICKS_LEFT -> Component.translatable(COUNT + "kicks_left", kicks, kicksBeforeBan);
            case NEXT_IS_BAN -> Component.translatable(COUNT + "next_is_ban", kicks);
        };
    }

    private static void ban(MinecraftServer server, ServerPlayer player) {
        // Vanilla keeps the reason as plain text, in the server's own language.
        String reason = Component.translatable(DISCONNECT + "ban_reason").getString();
        server.getPlayerList().getBans().add(
            new UserBanListEntry(player.getGameProfile(), null, "Dungeon Train", null, reason));
    }

    /** Is this player being sent away for what their game brought, so that no body should stay behind? */
    public static boolean leavesNoBody(UUID player) {
        Leaving leaving = LEAVING.get(player);
        return leaving != null && leaving.leavesNoBody();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (LEAVING.isEmpty()) return;
        for (Map.Entry<UUID, Leaving> entry : List.copyOf(LEAVING.entrySet())) {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(entry.getKey());
            if (player != null) player.connection.disconnect(entry.getValue().message());
            LEAVING.remove(entry.getKey());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LEAVING.remove(event.getEntity().getUUID());
    }

    /** Ahead of every level load and login: the mode holds until the server stops. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        LEAVING.clear();
        mode = modeFor(server.isDedicatedServer(), MultiplayerServerConfig.playMode());
        store = mode == null ? null : LiveKickStore.load(server.getServerDirectory());
    }

    /** Pure: only a dedicated server has a mode. */
    @Nullable
    static ServerPlayMode modeFor(boolean dedicated, ServerPlayMode configured) {
        return dedicated ? configured : null;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStarted(ServerStartedEvent event) {
        if (mode == null) return;
        LOGGER.info("[DungeonTrain] Server mode: {} (playMode in config/dungeontrain-multiplayer-server.toml).", mode);
        if (mode == ServerPlayMode.LIVE && !isEnforcing()) {
            LOGGER.warn("[DungeonTrain] This Live server is in Free Play anyway, and kicks nobody: {}", serverCauses());
        }
    }

    /** Why the whole server is in Free Play, in one line; empty when it isn't. */
    public static String serverCauses() {
        return RunIntegrity.serverCauses().stream()
            .map(c -> c.detail() == null ? c.cause().getString() : c.cause().getString() + " " + c.detail().getString())
            .collect(Collectors.joining(" | "));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStopped(ServerStoppedEvent event) {
        mode = null;
        store = null;
        LEAVING.clear();
    }

    /** Unit tests only. */
    static void setModeForTest(@Nullable ServerPlayMode value) {
        mode = value;
    }
}
