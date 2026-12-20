package games.brennan.dungeontrain.advancement;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.backup.PlayerProgressSnapshot;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The advancement half of a player backup: reads every profile for the upload
 * ({@link games.brennan.dungeontrain.backup.PlayerBackupEvents}) and puts a restored one back.
 *
 * <p>A restore only ever adds. What it adds is <em>absorbed</em>, not earned: the copy came from the
 * player's own computer, so it replays but makes no record until the relay vouches for it
 * ({@link AdvancementVouch}).</p>
 */
public final class ProgressBackup {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Shorter than the server stop's wait for backups, so a slow disk never costs the items too. */
    private static final long READ_TIMEOUT_SECONDS = 3;

    private ProgressBackup() {}

    /**
     * Every profile {@code uuid} has, read on the stores' own writer threads so it can't collide with a
     * save. Null when the disk is too slow to answer. Any thread but the server's.
     */
    public static Map<String, PlayerProgressSnapshot.Advancements> read(UUID uuid) {
        CompletableFuture<Map<String, GlobalAchievementStore.Profile>> profiles = GlobalAchievementStore.snapshot(uuid);
        CompletableFuture<Map<String, GlobalCriteriaProgress.Snapshot>> criteria = GlobalCriteriaProgress.snapshot(uuid);
        try {
            return profiles.thenCombine(criteria, ProgressBackup::combine).get(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            LOGGER.warn("[DungeonTrain] Player backup for {}: advancements left out: {}", uuid, e.toString());
        }
        return null;
    }

    /** As {@link #read}, but null too when any profile is there and doesn't read: all of it, or nothing. */
    public static Map<String, PlayerProgressSnapshot.Advancements> readWhole(UUID uuid) {
        try {
            boolean unreadable = GlobalAchievementStore.anyUnreadable(uuid)
                .thenCombine(GlobalCriteriaProgress.anyUnreadable(uuid), Boolean::logicalOr)
                .get(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return unreadable ? null : read(uuid);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            LOGGER.warn("[DungeonTrain] Player backup for {}: advancements couldn't be checked: {}", uuid, e.toString());
        }
        return null;
    }

    static Map<String, PlayerProgressSnapshot.Advancements> combine(
            Map<String, GlobalAchievementStore.Profile> profiles, Map<String, GlobalCriteriaProgress.Snapshot> criteria) {
        Set<String> partitions = new LinkedHashSet<>(profiles.keySet());
        partitions.addAll(criteria.keySet());
        Map<String, PlayerProgressSnapshot.Advancements> out = new LinkedHashMap<>();
        for (String partition : partitions) {
            GlobalAchievementStore.Profile p = profiles.getOrDefault(partition, GlobalAchievementStore.Profile.EMPTY);
            GlobalCriteriaProgress.Snapshot c = criteria.getOrDefault(partition, GlobalCriteriaProgress.Snapshot.EMPTY);
            PlayerProgressSnapshot.Advancements a = new PlayerProgressSnapshot.Advancements(
                p.granted(), p.absorbed(), c.progress(), p.tainted() || c.tainted());
            if (!a.isEmpty()) out.put(partition, a);
        }
        return out;
    }

    /**
     * Add what {@code restored} holds and the player's profiles don't, then put it on their live tree at
     * once. Without that replay the logout check ({@link AdvancementProfiles#reconcileRevokes}) would
     * take every restored advancement for a revoked one and delete it again. Server thread.
     *
     * @return how many finished advancements were added, over every profile
     */
    public static int restore(ServerPlayer player, Map<String, PlayerProgressSnapshot.Advancements> restored) {
        MinecraftServer server = player.getServer();
        if (server == null || restored.isEmpty()) return 0;
        int added = merge(player.getUUID(), restored, (id, held) -> {
            AdvancementHolder holder = server.getAdvancements().get(id);
            return holder != null && holder.value().requirements().test(held::contains);
        });
        AdvancementProfiles.replayOntoLiveTree(player);
        return added;
    }

    /** Whether the criteria held finish an advancement. */
    interface Finishes {
        boolean test(ResourceLocation advancement, Set<String> held);
    }

    /** The store half of {@link #restore}: never removes anything, and never adds a vouched-for earn. */
    static int merge(UUID uuid, Map<String, PlayerProgressSnapshot.Advancements> restored, Finishes finishes) {
        int added = 0;
        for (Map.Entry<String, PlayerProgressSnapshot.Advancements> e : restored.entrySet()) {
            String partition = e.getKey();
            if (!GlobalAchievementStore.isPartition(partition)) {
                LOGGER.warn("[DungeonTrain] Progress restore for {}: no advancement profile '{}', skipped", uuid, partition);
                continue;
            }
            added += GlobalAchievementStore.appendAllAbsorbed(uuid, partition, e.getValue().finished());
            Set<ResourceLocation> done = GlobalAchievementStore.read(uuid, partition);
            for (Map.Entry<ResourceLocation, Set<String>> c : e.getValue().criteria().entrySet()) {
                ResourceLocation id = c.getKey();
                if (done.contains(id)) continue;
                GlobalCriteriaProgress.addAll(uuid, partition, id, c.getValue());
                // Restored criteria that finish the collection here would be banked as earned by the next
                // replay; they came on trust, so they finish on trust.
                if (finishes.test(id, GlobalCriteriaProgress.criteria(uuid, partition, id))) {
                    added += GlobalAchievementStore.appendAllAbsorbed(uuid, partition, List.of(id));
                    GlobalCriteriaProgress.removeAdvancement(uuid, partition, id);
                }
            }
            // A finished advancement has no half-finished entry.
            for (ResourceLocation id : e.getValue().finished()) GlobalCriteriaProgress.removeAdvancement(uuid, partition, id);
        }
        return added;
    }
}
