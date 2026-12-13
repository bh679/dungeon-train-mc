package games.brennan.dungeontrain.difficulty;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.OneOffRewardMarkers;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Things a new player meets only once they first reach a Diff-Level. After that they are unlocked for
 * good: every later run (a new world each time) has them from the first carriage.
 *
 * <ul>
 *   <li>{@link Unlock#PLAYER_MOBS} at Diff-Level 1: train PlayerMob spawns ({@code PlayerMobGroupSpawner},
 *       which also gates the from-behind spawner) and PlayerMob cells in carriage and room variants
 *       ({@code CarriageContentsPlacer}). Death Note echoes and dev commands are not gated.</li>
 *   <li>{@link Unlock#DRIFTING} at Diff-Level 2: no carriage, Group carriage or dimensional room becomes a
 *       drifting one, leased or fresh, and a Drifting Engine Block does not convert a carriage
 *       ({@code SharedCarriageGate#canDriftNow}). Builds already drifting in a world keep drifting.</li>
 * </ul>
 *
 * <p>Each unlock is kept outside any world save, in {@link OneOffRewardMarkers} under its marker key, so it
 * carries into future worlds. It is read once at login into memory, so a spawn never touches the disk.
 * Spawns belong to the train, not to one player, so one unlocked player online unlocks them for everyone.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ProgressionUnlocks {

    /** What unlocks, the Diff-Level a player must first reach, and its marker key. */
    public enum Unlock {
        PLAYER_MOBS(1, "playermobs_unlocked"),
        DRIFTING(2, "drifting_unlocked");

        final int level;
        final String markerKey;

        Unlock(int level, String markerKey) {
            this.level = level;
            this.markerKey = markerKey;
        }
    }

    private static final Map<Unlock, Set<UUID>> UNLOCKED = new EnumMap<>(Unlock.class);

    static {
        for (Unlock u : Unlock.values()) UNLOCKED.put(u, ConcurrentHashMap.newKeySet());
    }

    private ProgressionUnlocks() {}

    /** As {@link #isUnlocked(MinecraftServer, Unlock)} on the running server. */
    public static boolean isUnlocked(Unlock unlock) {
        return isUnlocked(ServerLifecycleHooks.getCurrentServer(), unlock);
    }

    /** True when an online player has unlocked {@code unlock}, or is at its Diff-Level or above now. */
    public static boolean isUnlocked(MinecraftServer server, Unlock unlock) {
        if (server == null) return true;
        if (server.getPlayerList().getPlayerCount() == 0) return ownerUnlocked(server, unlock);
        Set<UUID> unlocked = UNLOCKED.get(unlock);
        boolean anyMarked = false;
        int maxTier = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (unlocked.contains(player.getUUID())) {
                anyMarked = true;
                break;
            }
            maxTier = Math.max(maxTier, currentTier(player));
        }
        return isUnlocked(anyMarked, maxTier, unlock);
    }

    /**
     * Nobody online yet: the first train of a new singleplayer world is built before its owner logs in,
     * so ask the owner's saved unlock directly. Rare (world creation only), so the disk read is fine. A
     * dedicated server with nobody on stays locked until someone joins.
     */
    private static boolean ownerUnlocked(MinecraftServer server, Unlock unlock) {
        com.mojang.authlib.GameProfile owner = server.getSingleplayerProfile();
        if (owner == null || owner.getId() == null) return false;
        return OneOffRewardMarkers.live().isGiven(owner.getId(), unlock.markerKey);
    }

    /** Pure rule, for tests. */
    static boolean isUnlocked(boolean anyMarked, int maxOnlineTier, Unlock unlock) {
        return anyMarked || maxOnlineTier >= unlock.level;
    }

    /** From the boarding-progress tick: record each unlock the first time this player reaches its level. */
    public static void markIfReached(ServerPlayer player, int tier) {
        for (Unlock u : Unlock.values()) {
            if (tier < u.level || !UNLOCKED.get(u).add(player.getUUID())) continue;
            OneOffRewardMarkers.live().markGiven(player.getUUID(), u.markerKey);
        }
    }

    private static int currentTier(ServerPlayer player) {
        int travelled = DifficultyProgression.effectiveTravelled(
            player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).travelledCarriageIndex());
        return DifficultyProgression.tierForTravelled(travelled);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        OneOffRewardMarkers markers = OneOffRewardMarkers.live();
        for (Unlock u : Unlock.values()) {
            if (markers.isGiven(player.getUUID(), u.markerKey)) UNLOCKED.get(u).add(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        UNLOCKED.values().forEach(set -> set.remove(id));
    }
}
