package games.brennan.dungeontrain.compat.photo.album;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.nap.NapStore;
import games.brennan.dungeontrain.player.LoadoutStore;
import games.brennan.dungeontrain.player.PendingInventory;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Removes carried pictures ({@link StashPhotoStore#carried}) nothing waits for any more.
 *
 * <p>A picture is kept when a photo leaves its world ({@link CarriedPhotos}); once the next world has
 * it, that world holds it and a later carry keeps it again from there. So at each server start a
 * picture goes when it is older than {@link #MAX_AGE_MS} and no carry still waiting names it: a nap
 * not yet woken, a difficulty's locker, or the keep-inventory carry in memory. The age covers a woken
 * world that stops before it saves the pictures it was lent. If any of those can't be read, nothing
 * goes that time.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class CarriedPhotoSweep {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** A carried picture younger than this always stays. */
    static final long MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000;

    private CarriedPhotoSweep() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        // The keep-inventory carry lives in memory and changes on the server thread: read it here.
        List<CompoundTag> pending = PendingInventory.heldTags();
        CompletableFuture.runAsync(() -> sweep(pending), Util.ioPool());
    }

    private static void sweep(List<CompoundTag> pending) {
        StashPhotoStore store = StashPhotoStore.carried();
        try {
            Map<String, Long> files = store.files();
            if (files.isEmpty()) return;
            Set<String> held = new HashSet<>();
            List<CompoundTag> waiting = new ArrayList<>(pending);
            waiting.addAll(NapStore.local().waitingTags());
            waiting.addAll(LoadoutStore.allLockers());
            for (CompoundTag tag : waiting) KeptPicture.collect(tag, held);
            long now = System.currentTimeMillis();
            int removed = 0;
            for (String hash : toDelete(files, held, now)) {
                if (store.deleteIfOlderThan(hash, now - MAX_AGE_MS)) removed++;
            }
            if (removed > 0) LOGGER.info("[DungeonTrain] Removed {} carried photo picture(s) nothing waits for", removed);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Carried photo pictures not swept: {}", e.toString());
        }
    }

    /** The pictures to remove: older than {@link #MAX_AGE_MS} at {@code nowMs} and not in {@code held}. */
    static List<String> toDelete(Map<String, Long> files, Set<String> held, long nowMs) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Long> e : files.entrySet()) {
            if (!held.contains(e.getKey()) && nowMs - e.getValue() > MAX_AGE_MS) out.add(e.getKey());
        }
        out.sort(null);
        return List.copyOf(out);
    }
}
