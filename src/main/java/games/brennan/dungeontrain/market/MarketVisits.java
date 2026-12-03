package games.brennan.dungeontrain.market;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.train.ContentsEntitySnapshot;
import games.brennan.dungeontrain.train.ContentsSnapshotStore;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiPredicate;

/**
 * Each seller's open visit: the relay's visit id and the trader it was opened with. A visit outlives the
 * window: it ends only when that trader is gone for good ({@link MarketService#traderGone}), and then the
 * offers it showed and the seller didn't decide go back.
 *
 * <p>Kept with the player, under {@link Player#PERSISTED_NBT_TAG} so it survives death as well as a logout
 * or a server restart. What became of traders ({@link Fates}) is kept with the world: one that despawned, and
 * one swept off a carriage nobody was near (it comes back when someone is, with the same id). A swept trader
 * counts as gone once it cannot come back: its carriage's snapshot no longer holds it, or the server has
 * restarted since (every start clears those snapshots).</p>
 */
final class MarketVisits {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String TAG = "dungeontrain_market_visit";
    static final String DATA_NAME = "dungeontrain_market_traders";
    /** Traders remembered of each kind; the oldest is forgotten past this. */
    static final int MAX_TRADERS = 4096;

    record Visit(String visitId, @Nullable UUID trader) {}

    private static final Map<UUID, Visit> OPEN = new ConcurrentHashMap<>();
    /** This server run, so a trader swept in an earlier run counts as gone. */
    private static volatile long run = ThreadLocalRandom.current().nextLong();
    /** The world's record of traders, while a server runs; an in-memory one otherwise. */
    private static volatile Fates fates = new Fates();
    @Nullable private static volatile FatesData data;

    private MarketVisits() {}

    // ---- visits ----------------------------------------------------------------------------------

    static Optional<Visit> get(UUID player) {
        return Optional.ofNullable(OPEN.get(player));
    }

    static void put(ServerPlayer player, Visit visit) {
        OPEN.put(player.getUUID(), visit);
        CompoundTag tag = new CompoundTag();
        tag.putString("visitId", visit.visitId());
        if (visit.trader() != null) tag.putUUID("trader", visit.trader());
        writeTag(player.getPersistentData(), tag);
    }

    static Optional<Visit> remove(ServerPlayer player) {
        removeTag(player.getPersistentData());
        return Optional.ofNullable(OPEN.remove(player.getUUID()));
    }

    /** Logging in: pick the visit back up from the player's saved data. */
    static Optional<Visit> load(ServerPlayer player) {
        CompoundTag tag = readTag(player.getPersistentData());
        if (tag == null || !tag.contains("visitId")) return Optional.empty();
        Visit v = new Visit(tag.getString("visitId"), tag.hasUUID("trader") ? tag.getUUID("trader") : null);
        OPEN.put(player.getUUID(), v);
        return Optional.of(v);
    }

    /** Logging out: forget it in memory; the saved copy stays with the player. */
    static void unload(UUID player) {
        OPEN.remove(player);
    }

    /** Puts the visit tag in the part of {@code root} that survives death, and drops an old copy at the root. */
    static void writeTag(CompoundTag root, CompoundTag visit) {
        CompoundTag persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        persisted.put(TAG, visit);
        root.put(Player.PERSISTED_NBT_TAG, persisted);
        root.remove(TAG);
    }

    /** The visit tag in {@code root}, or null. One saved at the root (before it moved) is moved over first. */
    @Nullable
    static CompoundTag readTag(CompoundTag root) {
        if (root.contains(TAG, Tag.TAG_COMPOUND)) {
            CompoundTag old = root.getCompound(TAG);
            CompoundTag persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
            // A visit already saved where it belongs is the newer one.
            if (!persisted.contains(TAG, Tag.TAG_COMPOUND)) writeTag(root, old);
            else root.remove(TAG);
        }
        CompoundTag persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        return persisted.contains(TAG, Tag.TAG_COMPOUND) ? persisted.getCompound(TAG) : null;
    }

    static void removeTag(CompoundTag root) {
        root.remove(TAG);
        if (!root.contains(Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) return;
        CompoundTag persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        persisted.remove(TAG);
        root.put(Player.PERSISTED_NBT_TAG, persisted);
    }

    // ---- traders ---------------------------------------------------------------------------------

    /** Server started: a new run, and the world's record of traders. */
    static void attach(MinecraftServer server) {
        run = ThreadLocalRandom.current().nextLong();
        FatesData d = server.overworld().getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(FatesData::new, FatesData::load, null), DATA_NAME);
        data = d;
        fates = d.fates;
    }

    /** A trader despawned for good. */
    static void markGone(UUID trader) {
        fates.markGone(trader);
        setDirty();
    }

    /** A trader was swept off its carriage ({@code subLevel} null when the carriage wasn't known). */
    static void markSwept(UUID trader, String dimension, @Nullable UUID subLevel) {
        fates.markSwept(trader, new Fates.Swept(dimension, subLevel, run));
        setDirty();
    }

    /** A trader is in the world again (restored after a sweep, or loaded): not gone. */
    static void joined(UUID trader) {
        if (fates.joined(trader)) setDirty();
    }

    static boolean isGone(@Nullable UUID trader) {
        if (trader == null) return false;
        return fates.isGone(trader, run, MarketVisits::snapshotHolds);
    }

    /** Whether the carriage snapshot the trader was swept into still holds them. */
    private static boolean snapshotHolds(Fates.Swept swept, UUID trader) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        ResourceLocation dim = ResourceLocation.tryParse(swept.dimension());
        if (server == null || dim == null || swept.subLevel() == null) return true;
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        if (level == null) return false;
        ContentsEntitySnapshot snapshot = ContentsSnapshotStore.read(level, swept.subLevel());
        if (snapshot == null) return false;
        for (CompoundTag e : snapshot.entities()) {
            if (e.hasUUID("UUID") && trader.equals(e.getUUID("UUID"))) return true;
        }
        return false;
    }

    private static void setDirty() {
        FatesData d = data;
        if (d != null) d.setDirty();
    }

    /** Server stopping: forget visits in memory and let go of the world's record (it is saved already). */
    static void clear() {
        OPEN.clear();
        data = null;
        fates = new Fates();
    }

    /**
     * What became of traders: the ones gone for good, and the ones swept with where to (dimension, carriage
     * sub-level, server run). Pure apart from the snapshot check it is handed, for tests.
     */
    static final class Fates {

        record Swept(String dimension, @Nullable UUID subLevel, long run) {}

        private final Set<UUID> gone = new LinkedHashSet<>();
        private final Map<UUID, Swept> swept = new LinkedHashMap<>();

        synchronized void markGone(UUID trader) {
            swept.remove(trader);
            gone.remove(trader);
            gone.add(trader);
            trim(gone.iterator(), gone.size());
        }

        synchronized void markSwept(UUID trader, Swept where) {
            gone.remove(trader);
            swept.remove(trader);
            swept.put(trader, where);
            trim(swept.keySet().iterator(), swept.size());
        }

        /** @return whether anything was forgotten */
        synchronized boolean joined(UUID trader) {
            return gone.remove(trader) | swept.remove(trader) != null;
        }

        /**
         * Gone for good: despawned, or swept and unable to come back (swept in another server run, or its
         * snapshot no longer holds it). A sweep whose carriage wasn't known waits for a restart to decide.
         */
        synchronized boolean isGone(UUID trader, long currentRun, BiPredicate<Swept, UUID> snapshotHolds) {
            if (gone.contains(trader)) return true;
            Swept s = swept.get(trader);
            if (s == null) return false;
            if (s.run() != currentRun) return true;
            return s.subLevel() != null && !snapshotHolds.test(s, trader);
        }

        synchronized int goneCount() {
            return gone.size();
        }

        synchronized int sweptCount() {
            return swept.size();
        }

        private static void trim(Iterator<UUID> oldestFirst, int size) {
            for (int extra = size - MAX_TRADERS; extra > 0 && oldestFirst.hasNext(); extra--) {
                oldestFirst.next();
                oldestFirst.remove();
            }
        }

        synchronized CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            ListTag g = new ListTag();
            for (UUID id : gone) {
                CompoundTag e = new CompoundTag();
                e.putUUID("id", id);
                g.add(e);
            }
            tag.put("gone", g);
            ListTag s = new ListTag();
            for (Map.Entry<UUID, Swept> en : swept.entrySet()) {
                CompoundTag e = new CompoundTag();
                e.putUUID("id", en.getKey());
                e.putString("dim", en.getValue().dimension());
                if (en.getValue().subLevel() != null) e.putUUID("subLevel", en.getValue().subLevel());
                e.putLong("run", en.getValue().run());
                s.add(e);
            }
            tag.put("swept", s);
            return tag;
        }

        static Fates load(CompoundTag tag) {
            Fates f = new Fates();
            ListTag g = tag.getList("gone", Tag.TAG_COMPOUND);
            for (int i = 0; i < g.size(); i++) {
                CompoundTag e = g.getCompound(i);
                if (e.hasUUID("id")) f.gone.add(e.getUUID("id"));
            }
            ListTag s = tag.getList("swept", Tag.TAG_COMPOUND);
            for (int i = 0; i < s.size(); i++) {
                CompoundTag e = s.getCompound(i);
                if (!e.hasUUID("id")) continue;
                f.swept.put(e.getUUID("id"), new Swept(e.getString("dim"),
                    e.hasUUID("subLevel") ? e.getUUID("subLevel") : null, e.getLong("run")));
            }
            return f;
        }
    }

    /** {@link Fates} saved with the world. */
    static final class FatesData extends SavedData {
        final Fates fates;

        FatesData() {
            this(new Fates());
        }

        private FatesData(Fates fates) {
            this.fates = fates;
        }

        static FatesData load(CompoundTag tag, HolderLookup.Provider registries) {
            try {
                return new FatesData(Fates.load(tag));
            } catch (RuntimeException e) {
                LOGGER.error("[DungeonTrain] Market: couldn't read {}; starting an empty one", DATA_NAME, e);
                return new FatesData();
            }
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            return fates.save();
        }
    }
}
