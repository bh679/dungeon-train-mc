package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/**
 * Keeps the vanilla "can't be hurt" flags off a live run.
 *
 * <p>{@code Entity.invulnerable} (saved in the player's NBT as {@code Invulnerable}) and
 * {@code Abilities.invulnerable} block every damage but the void and stop every mob from targeting
 * the player. DT never sets either on a player ({@link ProtectionHolds} replaced that), and vanilla
 * only sets the abilities one for creative and spectator. So on a survival or adventure player who
 * has not gone Free Play ({@link RunIntegrity#isCheated}), either flag is a leftover, from an older
 * DT build's save, another mod, a datapack or a command block, and is switched off. A player who
 * consented to Free Play keeps whatever they gave themselves.</p>
 *
 * <p>Checked at login (which also heals characters saved with it), at logout (before the save),
 * on respawn and dimension change, and once a second.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ProtectionFlagWatch {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int CHECK_INTERVAL_TICKS = 20;

    private ProtectionFlagWatch() {}

    /** Pure: should a player in {@code mode} with these flags have them cleared? */
    static boolean shouldClear(GameType mode, boolean entityFlag, boolean abilitiesFlag, boolean freePlay) {
        if (freePlay) return false;
        if (mode != GameType.SURVIVAL && mode != GameType.ADVENTURE) return false;
        return entityFlag || abilitiesFlag;
    }

    /** Clear the flags on {@code player} if a live run must not have them. */
    public static void check(ServerPlayer player, String when) {
        boolean entityFlag = player.isInvulnerable();
        boolean abilitiesFlag = player.getAbilities().invulnerable;
        if (!entityFlag && !abilitiesFlag) return;
        if (!shouldClear(player.gameMode.getGameModeForPlayer(), entityFlag, abilitiesFlag,
                RunIntegrity.isCheated(player))) {
            return;
        }
        if (entityFlag) player.setInvulnerable(false);
        if (abilitiesFlag) {
            player.getAbilities().invulnerable = false;
            player.onUpdateAbilities();
        }
        LOGGER.warn("[DungeonTrain] Cleared a stray protection flag on {} ({}): entity={} abilities={}",
            player.getName().getString(), when, entityFlag, abilitiesFlag);
    }

    /** After the other login handlers, so Free Play state for this session is already settled. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) check(player, "login");
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) check(player, "logout");
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) check(player, "respawn");
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) check(player, "dimension change");
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % CHECK_INTERVAL_TICKS != 0) return;
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            check(player, "tick");
        }
    }
}
