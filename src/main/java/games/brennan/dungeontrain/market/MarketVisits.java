package games.brennan.dungeontrain.market;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Each seller's open visit: the relay's visit id and the trader it was opened with. A visit outlives the
 * window: it ends only when that trader despawns ({@link MarketService#traderGone}), and then the offers
 * it showed and the seller didn't decide go back. Kept with the player ({@link #TAG} in their persistent
 * data) so a logout or a server restart doesn't lose which trader it belongs to.
 */
final class MarketVisits {

    static final String TAG = "dungeontrain_market_visit";

    record Visit(String visitId, @Nullable UUID trader) {}

    private static final Map<UUID, Visit> OPEN = new ConcurrentHashMap<>();
    /** Traders that despawned this server run, so a seller who was offline then still has theirs closed. */
    private static final Set<UUID> GONE = Collections.newSetFromMap(Collections.synchronizedMap(
        new LinkedHashMap<>(16, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<UUID, Boolean> eldest) {
                return size() > 4096;
            }
        }));

    private MarketVisits() {}

    static Optional<Visit> get(UUID player) {
        return Optional.ofNullable(OPEN.get(player));
    }

    static void put(ServerPlayer player, Visit visit) {
        OPEN.put(player.getUUID(), visit);
        CompoundTag tag = new CompoundTag();
        tag.putString("visitId", visit.visitId());
        if (visit.trader() != null) tag.putUUID("trader", visit.trader());
        player.getPersistentData().put(TAG, tag);
    }

    static Optional<Visit> remove(ServerPlayer player) {
        player.getPersistentData().remove(TAG);
        return Optional.ofNullable(OPEN.remove(player.getUUID()));
    }

    /** Logging in: pick the visit back up from the player's saved data. */
    static Optional<Visit> load(ServerPlayer player) {
        CompoundTag tag = player.getPersistentData().getCompound(TAG);
        if (!tag.contains("visitId")) return Optional.empty();
        Visit v = new Visit(tag.getString("visitId"), tag.hasUUID("trader") ? tag.getUUID("trader") : null);
        OPEN.put(player.getUUID(), v);
        return Optional.of(v);
    }

    /** Logging out: forget it in memory; the saved copy stays with the player. */
    static void unload(UUID player) {
        OPEN.remove(player);
    }

    static void markGone(UUID trader) {
        GONE.add(trader);
    }

    static boolean isGone(@Nullable UUID trader) {
        return trader != null && GONE.contains(trader);
    }

    static void clear() {
        OPEN.clear();
        GONE.clear();
    }
}
