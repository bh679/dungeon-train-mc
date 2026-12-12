package games.brennan.dungeontrain.compat;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.OneOffRewardMarkers;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * PlayerMobs stay away from a new player until they first reach Diff-Level 1. From then on they are
 * unlocked for good: every later run (a new world each time) can meet them from the first carriage.
 *
 * <p>The unlock is kept outside any world save, in {@link OneOffRewardMarkers} under
 * {@link #MARKER_KEY}, so it carries into future worlds. It is read once at login into {@link #UNLOCKED},
 * so a spawn roll never touches the disk.</p>
 *
 * <p>Spawns belong to the train, not to one player, so one unlocked player online unlocks them for
 * everyone riding. Gated: train group spawns ({@code PlayerMobGroupSpawner}, which also gates the
 * from-behind spawner) and PlayerMob cells in carriage and room variants ({@code CarriageContentsPlacer}).
 * Not gated: Death Note echoes and dev commands, which a player asks for.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PlayerMobUnlock {

    static final String MARKER_KEY = "playermobs_unlocked";
    /** The Diff-Level a player must reach once before PlayerMobs appear. */
    static final int UNLOCK_LEVEL = 1;

    private static final Set<UUID> UNLOCKED = ConcurrentHashMap.newKeySet();

    private PlayerMobUnlock() {}

    /** The PlayerMob entity id, for gates that see a raw id (template variant cells). */
    public static final String PLAYER_MOB_ENTITY_ID = "playermob:player_mob";

    /** True when PlayerMobs may spawn: an online player has unlocked them, or is at Diff-Level 1+ now. */
    public static boolean isUnlocked(MinecraftServer server) {
        if (server == null) return true;
        boolean anyMarked = false;
        int maxTier = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (UNLOCKED.contains(player.getUUID())) {
                anyMarked = true;
                break;
            }
            maxTier = Math.max(maxTier, currentTier(player));
        }
        return isUnlocked(anyMarked, maxTier);
    }

    /** Pure rule, for tests. */
    static boolean isUnlocked(boolean anyMarked, int maxOnlineTier) {
        return anyMarked || maxOnlineTier >= UNLOCK_LEVEL;
    }

    /** From the boarding-progress tick: record the unlock the first time this player reaches level 1. */
    public static void markIfReached(ServerPlayer player, int tier) {
        if (tier < UNLOCK_LEVEL || !UNLOCKED.add(player.getUUID())) return;
        OneOffRewardMarkers.live().markGiven(player.getUUID(), MARKER_KEY);
    }

    private static int currentTier(ServerPlayer player) {
        int travelled = DifficultyProgression.effectiveTravelled(
            player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).travelledCarriageIndex());
        return DifficultyProgression.tierForTravelled(travelled);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (OneOffRewardMarkers.live().isGiven(player.getUUID(), MARKER_KEY)) {
            UNLOCKED.add(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UNLOCKED.remove(event.getEntity().getUUID());
    }
}
