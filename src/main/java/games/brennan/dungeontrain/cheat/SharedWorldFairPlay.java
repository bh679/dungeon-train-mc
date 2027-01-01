package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Free Play on a <b>dedicated server</b> follows the player's run, not the world.
 *
 * <p>A singleplayer world is one run: when it goes Free Play it stays Free Play, and the next run is
 * a new world. A dedicated server's world never ends, so the same rules left it Free Play for good
 * after one operator login or one cheat command. Here a run is one player's life, so:</p>
 * <ul>
 *   <li>a player's own stamp ({@code RUN_CHEATED}) ends when that life does ({@link #onClone});</li>
 *   <li>a cheat command (an operator's, or the console's, RCON's or a command block's) puts every
 *       run alive at that moment into Free Play ({@link #onCheatCommand}), online or not, and runs
 *       that start later are level again;</li>
 *   <li>an operator being online costs only the operator ({@link OperatorIntegrity}).</li>
 * </ul>
 *
 * <p><b>How "alive at that moment" is known.</b> The world counts those commands
 * ({@link DungeonTrainWorldData#fairPlayEvents}); each player carries the count as of their run
 * ({@link ModDataAttachments#FAIR_PLAY_SEEN}). A lower count at login means one ran while this run
 * was alive and the player was away.</p>
 *
 * <p>Integrated servers (singleplayer, Open to LAN, Essential) never turn this on, so every rule
 * they had is unchanged. What it cannot stop is listed in {@link OperatorIntegrity}: an operator
 * can still hand a level player what they cheated in.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class SharedWorldFairPlay {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** True while a dedicated server is running. Written at server start and stop only. */
    private static volatile boolean active = false;

    private SharedWorldFairPlay() {}

    /** Is the running server one where Free Play follows the player's run rather than the world? */
    public static boolean isActive() {
        return active;
    }

    /** Before any level loads and before the other integrity classes read their world flags. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        active = event.getServer().isDedicatedServer();
        if (active) LOGGER.info("[DungeonTrain] Dedicated server: Free Play follows each player's run.");
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStopped(ServerStoppedEvent event) {
        active = false;
    }

    /**
     * A cheat command is running here: every run alive now becomes Free Play. Counts the event for
     * players who are away, and stamps and tells everyone online who is not stamped already.
     *
     * @param cause  the line shown to everyone it reaches, e.g. "The server ran /give in this world."
     * @param source the player who ran it, who is told by their own path and so is skipped; or null
     */
    public static void onCheatCommand(MinecraftServer server, Component cause, @Nullable ServerPlayer source) {
        if (!active || server == null) return;
        ServerLevel overworld = server.overworld();
        if (overworld == null) return;
        int count = DungeonTrainWorldData.get(overworld)
            .addFairPlayEvent(toJson(cause, server.registryAccess()));
        LOGGER.info("[DungeonTrain] A cheat command ran ({}) — every run alive now is Free Play (event {}).",
            cause.getString(), count);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            try {
                player.setData(ModDataAttachments.FAIR_PLAY_SEEN.get(), count);
                if (player == source) continue;
                stamp(player, cause);
            } catch (Exception e) {
                // One player's failed swap must not skip everyone after them.
                LOGGER.warn("[DungeonTrain] Free Play could not be applied to {}",
                    player.getName().getString(), e);
            }
        }
        games.brennan.dungeontrain.command.PerksCommandVisibility.refreshAll(server);
    }

    /**
     * Bring a joining player up to date: if a cheat command ran while their run was alive and they
     * were away, that run is Free Play now. A player with no count yet starts level.
     */
    public static void onLogin(ServerPlayer player) {
        if (!active) return;
        MinecraftServer server = player.getServer();
        if (server == null || server.overworld() == null) return;
        DungeonTrainWorldData data = DungeonTrainWorldData.get(server.overworld());
        int count = data.fairPlayEvents();
        boolean known = player.hasData(ModDataAttachments.FAIR_PLAY_SEEN.get());
        int seen = known ? player.getData(ModDataAttachments.FAIR_PLAY_SEEN.get()) : count;
        if (!known || seen != count) player.setData(ModDataAttachments.FAIR_PLAY_SEEN.get(), count);
        if (LiveServer.isFreePlayMode()) {
            // The mode already covers them; the stamp is for when the owner sets the server to Live.
            stamp(player, RunIntegrity.serverModeRunCause());
            return;
        }
        if (!missed(known, seen, count)) return;
        Component cause = fromJson(data.fairPlayEventCauseJson(), server.registryAccess());
        stamp(player, cause != null ? cause
            : Component.translatable("effect.dungeontrain.free_play.trigger.unknown"));
    }

    /** Pure: did an event happen during this run that the player has not been stamped for? */
    static boolean missed(boolean known, int seen, int worldCount) {
        return known && seen < worldCount;
    }

    /**
     * A death starts a new run: it does not inherit the old one's stamp, and it starts level with
     * the world's count. Runs after NeoForge has copied the {@code copyOnDeath} attachments across.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClone(PlayerEvent.Clone event) {
        if (!active || !event.isWasDeath()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        player.removeData(ModDataAttachments.RUN_CHEATED.get());
        player.removeData(ModDataAttachments.RUN_CHEATED_ALONE.get());
        player.removeData(ModDataAttachments.FREE_PLAY_CAUSE.get());
        if (LiveServer.isFreePlayMode()) {
            // This life begins on a server set to Free Play, so it stays Free Play to its end.
            player.setData(ModDataAttachments.RUN_CHEATED.get(), Boolean.TRUE);
            player.setData(ModDataAttachments.FREE_PLAY_CAUSE.get(), RunIntegrity.serverModeRunCause());
        }
        MinecraftServer server = player.getServer();
        if (server == null || server.overworld() == null) return;
        player.setData(ModDataAttachments.FAIR_PLAY_SEEN.get(),
            DungeonTrainWorldData.get(server.overworld()).fairPlayEvents());
    }

    /** Stamp one player's run for something they did not do themselves, and tell them once. */
    private static void stamp(ServerPlayer player, Component cause) {
        if (RunIntegrity.isPermanentlyCheated(player)) return;
        boolean wasFreePlay = RunIntegrity.isCheated(player);
        player.setData(ModDataAttachments.RUN_CHEATED.get(), Boolean.TRUE);
        player.setData(ModDataAttachments.FREE_PLAY_CAUSE.get(), cause);
        RunIntegrity.applyFreePlayEffect(player);
        EnderChestLockBridge.engage(player);
        if (!wasFreePlay) RunIntegrity.sendFreePlayNotice(player, cause);
    }

    private static String toJson(Component cause, HolderLookup.Provider registries) {
        try {
            return Component.Serializer.toJson(cause, registries);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't save the Free Play cause: {}", e.toString());
            return "";
        }
    }

    @Nullable
    private static Component fromJson(String json, HolderLookup.Provider registries) {
        if (json == null || json.isEmpty()) return null;
        try {
            return Component.Serializer.fromJson(json, registries);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't read the Free Play cause: {}", e.toString());
            return null;
        }
    }

    /**
     * {@code /dungeontrain debug fair-play}: one line per online player, saying whether their run
     * counts and every reason it does not. For a server admin asking "why is this player in Free
     * Play?", and read-only, so asking never costs anyone anything.
     */
    public static int report(net.minecraft.commands.CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        int events = server.overworld() == null ? 0 : DungeonTrainWorldData.get(server.overworld()).fairPlayEvents();
        String head = "Fair play: " + (active ? "dedicated server, per player" : "world-wide rules")
            + ", cheat commands so far " + events;
        LOGGER.info("[DungeonTrain] {}", head);
        source.sendSuccess(() -> Component.literal(head), false);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            StringBuilder why = new StringBuilder();
            for (RunIntegrity.FreePlayCause cause : RunIntegrity.freePlayCauses(player)) {
                if (why.length() > 0) why.append(" | ");
                why.append(cause.cause().getString());
                if (cause.detail() != null) why.append(' ').append(cause.detail().getString());
            }
            String line = player.getGameProfile().getName()
                + (RunIntegrity.isCheated(player) ? ": FREE PLAY" : ": RANKED")
                + " stamped=" + RunIntegrity.isPermanentlyCheated(player)
                + " operator=" + player.hasPermissions(OperatorIntegrity.OPERATOR_PERMISSION_LEVEL)
                + " badge=" + player.hasEffect(games.brennan.dungeontrain.registry.ModMobEffects.FREE_PLAY)
                + (why.length() > 0 ? " why=" + why : "");
            LOGGER.info("[DungeonTrain] {}", line);
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    /** Test seam. */
    static void setActiveForTest(boolean value) {
        active = value;
    }
}
