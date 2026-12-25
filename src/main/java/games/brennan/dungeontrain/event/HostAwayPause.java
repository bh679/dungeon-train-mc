package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.WorldPausedPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * The world pause for a host who went away with guests online ({@link MultiplayerAfk.Rule#WORLD_PAUSE}).
 *
 * <p>A shared world cannot pause the way singleplayer does: pausing the integrated server stops
 * serving the guests, who then time out. So the game's own tick freeze is used. Time, the train
 * (its position is a function of game time), mobs and blocks all stop; the server still runs, so
 * chat works and players stay connected. Players themselves are not frozen by it, so while the
 * pause lasts the server also refuses attacks, block changes, item use and damage, and each
 * client holds a screen over the game ({@code client/WorldPauseClient}).</p>
 *
 * <p>It ends when the host is back (a key or click on their pause screen), when the last guest has
 * gone (the lone-host rule then takes over), or when an operator unfreezes the world by hand.</p>
 *
 * <p>The freeze waits a few ticks for a game time no periodic job is keyed on: handlers that run
 * "every N ticks" compare game time, which no longer moves, and would otherwise run every tick
 * for as long as the pause lasts.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class HostAwayPause {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Every period in the mod is built from these, so a time none divides is nobody's turn. */
    private static final int[] PERIOD_FACTORS = {2, 3, 5, 7};

    /** The away host, or null with no pause. Server thread only. */
    @Nullable
    private static UUID host = null;
    private static String hostName = "";
    /** True from {@link #begin} until the freeze lands on a quiet tick. */
    private static boolean pending = false;
    /** False when the world was already frozen by a command, which is then left frozen. */
    private static boolean weFroze = false;

    private HostAwayPause() {}

    /** True while a pause is asked for or in force; the away clocks stand still meanwhile. */
    public static boolean active() {
        return host != null;
    }

    /** True once the world is actually held. */
    static boolean holding() {
        return host != null && !pending;
    }

    /** Is {@code gameTime} a tick no periodic job runs on? */
    static boolean quietTick(long gameTime) {
        for (int factor : PERIOD_FACTORS) {
            if (gameTime % factor == 0L) return false;
        }
        return true;
    }

    /** Why a pause ends this tick, or null to carry on. Checked in this order. */
    @Nullable
    static String endReason(boolean hostOnline, int playersOnline, boolean holding, boolean worldFrozen) {
        if (!hostOnline) return "the host left";
        if (playersOnline <= 1) return "the last guest left";
        if (holding && !worldFrozen) return "the world was unfrozen by hand";
        return null;
    }

    /** Pause the world for everyone because {@code hostPlayer} is away. */
    public static void begin(ServerPlayer hostPlayer) {
        if (host != null) return;
        host = hostPlayer.getUUID();
        hostName = hostPlayer.getGameProfile().getName();
        pending = true;
        LOGGER.info("[DungeonTrain] World pause: asked for, host {} is away", hostName);
    }

    /**
     * The host pressed a key or clicked on their pause screen ({@code net/WorldPauseBackPacket}).
     * Only that counts: the game's routine activity reports also fire when a screen is opened or
     * closed for the player, which says nothing about anyone being at the keyboard.
     */
    public static void onHostBack(ServerPlayer player) {
        if (host == null || !player.getUUID().equals(host)) return;
        end(player.server, "the host is back", true);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (host == null) return;
        MinecraftServer server = event.getServer();
        ServerTickRateManager ticks = server.tickRateManager();
        String reason = endReason(server.getPlayerList().getPlayer(host) != null, server.getPlayerCount(),
            !pending, ticks.isFrozen());
        if (reason != null) {
            end(server, reason, false);
            return;
        }
        if (pending && quietTick(server.overworld().getGameTime())) hold(server, ticks);
    }

    private static void hold(MinecraftServer server, ServerTickRateManager ticks) {
        pending = false;
        weFroze = !ticks.isFrozen();
        if (weFroze) ticks.setFrozen(true);
        Component line = Component.translatable("chat.dungeontrain.world_paused.begin", hostName)
            .withStyle(ChatFormatting.YELLOW);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            player.sendSystemMessage(line);
            tell(player, true);
        }
        LOGGER.info("[DungeonTrain] World pause: holding at game time {} for {} player(s)",
            server.overworld().getGameTime(), server.getPlayerCount());
    }

    private static void end(MinecraftServer server, String reason, boolean hostBack) {
        boolean wasHolding = !pending;
        UUID endedHost = host;
        String endedName = hostName;
        host = null;
        hostName = "";
        pending = false;
        LOGGER.info("[DungeonTrain] World pause: over, {}", reason);
        if (!wasHolding) return;
        ServerTickRateManager ticks = server.tickRateManager();
        if (weFroze && ticks.isFrozen()) ticks.setFrozen(false);
        weFroze = false;
        Component line = Component.translatable("chat.dungeontrain.world_paused.end", endedName)
            .withStyle(ChatFormatting.YELLOW);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (hostBack) player.sendSystemMessage(line);
            DungeonTrainNet.sendTo(player, WorldPausedPacket.over());
        }
        // Back at the keyboard: their away clock starts again from here.
        if (hostBack) {
            long now = server.overworld().getGameTime();
            PlayerActivityTracker.markLook(endedHost, now);
            PlayerActivityTracker.markInput(endedHost, now, "world pause over");
        }
    }

    private static void tell(ServerPlayer player, boolean paused) {
        DungeonTrainNet.sendTo(player, paused
            ? WorldPausedPacket.paused(player.getUUID().equals(host), hostName) : WorldPausedPacket.over());
    }

    /** Someone joining a held world gets the screen too. */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (holding() && event.getEntity() instanceof ServerPlayer player) tell(player, true);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        host = null;
        hostName = "";
        pending = false;
        weFroze = false;
    }

    // ---------------------------------------------------------------- guards
    // The tick freeze stops the world, not the players in it. Nothing a player does counts
    // while it is held. HIGHEST, so nothing else sees (or credits) the refused action.

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(AttackEntityEvent event) {
        if (holding() && event.getEntity() instanceof ServerPlayer) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (holding() && event.getEntity() instanceof ServerPlayer) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (holding() && event.getEntity() instanceof ServerPlayer) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (holding() && event.getEntity() instanceof ServerPlayer) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (holding() && event.getEntity() instanceof ServerPlayer) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (holding() && event.getEntity() instanceof ServerPlayer) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (holding() && event.getPlayer() instanceof ServerPlayer) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingIncomingDamageEvent event) {
        if (holding() && event.getEntity() instanceof ServerPlayer) event.setCanceled(true);
    }
}
