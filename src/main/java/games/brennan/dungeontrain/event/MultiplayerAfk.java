package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.backup.PlayerBackupEvents;
import games.brennan.dungeontrain.builder.BuilderWorldLayout;
import games.brennan.dungeontrain.editor.EditorWorldLayout;
import games.brennan.dungeontrain.nap.NapService;
import games.brennan.dungeontrain.net.AfkLeavePacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.player.SafeLeave;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.registry.ModMobEffects;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Nobody rides a multiplayer train while away from the keyboard. A world other players are on (or
 * can join) never pauses, so an idle player would keep gaining distance without playing. They are
 * warned after {@link #WARN_TICKS} of no input and taken out of the run at {@link #ACT_TICKS}.
 *
 * <p><b>What "taken out" means</b> depends on who they are ({@link #rule}):</p>
 * <ul>
 *   <li>A guest, or anyone on a dedicated server: disconnected through {@link SafeLeave}. Their
 *       player is saved by the server on the way out and they rejoin on the train.</li>
 *   <li>The host alone on a world shared to LAN (or Essential, e4mc): a bed save without the bed
 *       ({@link NapService#afkSave}), or the world saved and closed when a bed would have refused.</li>
 *   <li>The host with guests online: the world is held for everyone until they are back
 *       ({@link HostAwayPause}). Disconnecting them would close the world for the guests.</li>
 *   <li>A singleplayer world that is not shared: nothing here. It pauses for real, and
 *       {@code AfkAutoPause} with {@code AfkRewind} own that.</li>
 * </ul>
 *
 * <p><b>Measured on the server.</b> Idle time is {@link PlayerActivityTracker#lastPresenceTick}: look
 * changes, clicks, keys, and what the client reports from an open screen. A client that says nothing
 * is simply idle, so a modified one cannot opt out. It cannot be set off on demand either: it takes
 * five minutes of no input, which is never quicker than pressing Disconnect.</p>
 *
 * <p>Never in Free Play, for a spectator or a dead player, during a tribute room visit, or in an
 * editor or Train Builder world: the same people the singleplayer pause leaves alone.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MultiplayerAfk {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Idle this long (4 min) and the player is warned. */
    public static final long WARN_TICKS = 20L * 240L;

    /** Idle this long (5 min) and the player is taken out of the run. */
    public static final long ACT_TICKS = 20L * 300L;

    /** Scan cadence, on the server's own tick count (game time can stand still). */
    private static final int SCAN_PERIOD_TICKS = 10;

    /** What relay backups taken at the warning are labelled with. */
    private static final String BACKUP_TRIGGER = "afk_warning";

    /** What happens to an idle player. */
    public enum Rule {
        /** Singleplayer, not shared: the pause and rollback own it. */
        NONE,
        /** A guest or a dedicated-server player: disconnected. */
        DISCONNECT,
        /** The host alone on a shared world: bed save, or save and close. */
        BED_SAVE,
        /** The host with guests online: the world is held for everyone. */
        WORLD_PAUSE
    }

    /** What this scan does for one player. */
    public enum Step { NONE, WARN, ACT }

    /** The least time between the warning and being taken out (1 min). */
    public static final long WARNING_LEAD_TICKS = ACT_TICKS - WARN_TICKS;

    /** Players warned in their current idle spell, and the server tick it went out. Server thread only. */
    private static final Map<UUID, Warned> WARNED_AT = new HashMap<>();

    /** A warning sent: under which rule, and on which server tick. */
    record Warned(Rule rule, int tick) {}

    /** Hosts already told to leave, until they have. Server thread only. */
    private static final Set<UUID> LEAVING = new HashSet<>();

    private MultiplayerAfk() {}

    // ------------------------------------------------------------ pure rules

    /**
     * Which rule covers this player. {@code owner} is the integrated server's own player, always
     * false on a dedicated server; {@code published} is a world opened to LAN or a hosting mod.
     */
    public static Rule rule(boolean dedicated, boolean owner, boolean published, int playersOnline) {
        if (dedicated || !owner) return Rule.DISCONNECT;
        if (!published) return Rule.NONE;
        return playersOnline <= 1 ? Rule.BED_SAVE : Rule.WORLD_PAUSE;
    }

    /**
     * Warn once at {@link #WARN_TICKS}; act at {@link #ACT_TICKS}, but never sooner than
     * {@link #WARNING_LEAD_TICKS} after the warning. A host whose last guest leaves while they are
     * already long idle comes under a new rule on the spot, and still gets the whole minute.
     *
     * @param ticksSinceWarned server ticks since this spell's warning, or -1 with none sent yet
     */
    public static Step step(long idleTicks, long ticksSinceWarned) {
        if (idleTicks < WARN_TICKS) return Step.NONE;
        if (ticksSinceWarned < 0L) return Step.WARN;
        return idleTicks >= ACT_TICKS && ticksSinceWarned >= WARNING_LEAD_TICKS ? Step.ACT : Step.NONE;
    }

    /** The warning line for {@code rule}: what happens a minute from now differs for each. */
    static String warningKey(Rule rule) {
        return switch (rule) {
            case BED_SAVE -> "chat.dungeontrain.afk.warning.host";
            case WORLD_PAUSE -> "chat.dungeontrain.afk.warning.host_guests";
            default -> "chat.dungeontrain.afk.warning";
        };
    }

    /**
     * Server ticks since this idle spell's warning, or -1 with none that counts. A warning given
     * under another rule does not count: a guest joining or the last one leaving changes what is
     * about to happen, so the player is told again and the minute starts over.
     */
    static long ticksSinceWarned(@Nullable Warned warned, Rule rule, int serverTick) {
        return warned == null || warned.rule() != rule ? -1L : serverTick - warned.tick();
    }

    /** Is this player left alone whatever their idle time? */
    public static boolean exempt(boolean alive, boolean spectator, boolean freePlay, boolean runWorld,
                                 boolean visitingTributeRoom) {
        return !alive || spectator || freePlay || !runWorld || visitingTributeRoom;
    }

    /** Ticks since the last sign of presence, or -1 when the tracker has not seen the player. */
    static long idleTicks(long now, long lastPresenceTick) {
        return lastPresenceTick < 0L ? -1L : Math.max(0L, now - lastPresenceTick);
    }

    // ------------------------------------------------------------------ tick

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % SCAN_PERIOD_TICKS != 0) return;
        // Game time stands still while the world is held for an away host, and so do these clocks.
        if (HostAwayPause.active()) return;
        boolean runWorld = isRunWorld(server);
        // A copy: acting on a player takes them off the list.
        List<ServerPlayer> players = new ArrayList<>(server.getPlayerList().getPlayers());
        for (ServerPlayer player : players) scan(server, player, runWorld);
    }

    private static void scan(MinecraftServer server, ServerPlayer player, boolean runWorld) {
        UUID uuid = player.getUUID();
        if (LEAVING.contains(uuid)) return;
        Rule rule = rule(server.isDedicatedServer(), server.isSingleplayerOwner(player.getGameProfile()),
            server.isPublished(), server.getPlayerCount());
        if (rule == Rule.NONE
                || exempt(player.isAlive(), player.isSpectator(), player.hasEffect(ModMobEffects.FREE_PLAY),
                    runWorld, TributeRoomVisitSessions.isVisiting(uuid))) {
            WARNED_AT.remove(uuid);
            return;
        }
        long idle = idleTicks(player.level().getGameTime(), PlayerActivityTracker.lastPresenceTick(uuid));
        if (idle < WARN_TICKS) {
            WARNED_AT.remove(uuid);
            return;
        }
        switch (step(idle, ticksSinceWarned(WARNED_AT.get(uuid), rule, server.getTickCount()))) {
            case WARN -> warn(server, player, rule);
            case ACT -> act(player, rule, idle);
            default -> { }
        }
    }

    private static void warn(MinecraftServer server, ServerPlayer player, Rule rule) {
        WARNED_AT.put(player.getUUID(), new Warned(rule, server.getTickCount()));
        Component line = Component.translatable(warningKey(rule)).withStyle(ChatFormatting.YELLOW);
        player.sendSystemMessage(line);
        player.displayClientMessage(line, true);
        LOGGER.info("[DungeonTrain] AFK: warned {} ({})", player.getGameProfile().getName(), rule);
        // The lone host's world may be deleted a minute from now, so their copy goes to the relay first.
        if (rule == Rule.BED_SAVE) {
            PlayerBackupEvents.backUpNow(player, BACKUP_TRIGGER, stored ->
                LOGGER.info("[DungeonTrain] AFK: backup at the warning {}", stored ? "stored" : "not stored"));
        }
    }

    private static void act(ServerPlayer player, Rule rule, long idleTicks) {
        WARNED_AT.remove(player.getUUID());
        LOGGER.info("[DungeonTrain] AFK: {} idle {} s, {}", player.getGameProfile().getName(), idleTicks / 20L, rule);
        if (rule == Rule.DISCONNECT) {
            SafeLeave.afk(player);
            return;
        }
        if (rule == Rule.WORLD_PAUSE) {
            HostAwayPause.begin(player);
            return;
        }
        String nappedLevel = NapService.afkSave(player);
        DungeonTrainNet.sendTo(player, new AfkLeavePacket(nappedLevel != null, nappedLevel == null ? "" : nappedLevel));
        // The client is on its way out: one packet, however many scans pass before it has gone.
        LEAVING.add(player.getUUID());
    }

    /** A world with a train that is neither the editor nor the Train Builder. */
    private static boolean isRunWorld(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        if (EditorWorldLayout.isEditorWorld(overworld) || isBuilderWorld(overworld)) return false;
        return DungeonTrainWorldData.get(overworld).startsWithTrain();
    }

    private static boolean isBuilderWorld(ServerLevel level) {
        try {
            return level.dimensionTypeRegistration().is(BuilderWorldLayout.BUILDER_DIMENSION_TYPE);
        } catch (RuntimeException e) {
            return false;
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        WARNED_AT.remove(event.getEntity().getUUID());
        LEAVING.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        WARNED_AT.clear();
        LEAVING.clear();
    }
}
