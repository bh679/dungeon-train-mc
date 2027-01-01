package games.brennan.dungeontrain.player.leave;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The bodies players left on the train when they went offline, on the overworld save
 * ({@code <world>/data/dungeontrain_left_bodies.dat}), by player id.
 *
 * <p>One entry per player: their body is {@link State#STANDING} for {@link #STAND_TICKS} of loaded
 * time, or was {@link State#KILLED} and the player has still to come back and die. An entry leaves
 * when the body times out, the player steps back into it, or the player has died for it.</p>
 */
public final class LeftBodies extends SavedData {

    public static final String NAME = "dungeontrain_left_bodies";

    /** How long a body stands (4 minutes), counted only while it is loaded with a player near it. */
    public static final int STAND_TICKS = 20 * 240;

    public enum State { STANDING, KILLED }

    /**
     * One left body. {@code spot} is the carriage it stands (or died) on, {@code ticksLeft} what
     * remains of its time and {@code health} its last known health, for a return to a body that is
     * not loaded. A killed one also keeps what killed it: {@code cause} is that damage's message id
     * and {@code killer} the attacker's name, both empty while it stands.
     */
    public record Entry(State state, UUID bodyId, LastTrainSpot spot, int ticksLeft, float health,
                        String cause, String killer) {

        public Entry(State state, UUID bodyId, LastTrainSpot spot, int ticksLeft, float health) {
            this(state, bodyId, spot, ticksLeft, health, "", "");
        }

        public Entry withTicksLeft(int ticks) {
            return new Entry(state, bodyId, spot, ticks, health, cause, killer);
        }

        public Entry withHealth(float newHealth) {
            return new Entry(state, bodyId, spot, ticksLeft, newHealth, cause, killer);
        }

        public Entry withSpot(LastTrainSpot newSpot) {
            return new Entry(state, bodyId, newSpot, ticksLeft, health, cause, killer);
        }

        public Entry killed() {
            return killed("", "");
        }

        public Entry killed(String byCause, String byKiller) {
            return new Entry(State.KILLED, bodyId, spot, 0, 0.0f,
                byCause == null ? "" : byCause, byKiller == null ? "" : byKiller);
        }
    }

    private static final String TAG_ENTRIES = "bodies";
    private static final String TAG_PLAYER = "player";
    private static final String TAG_STATE = "state";
    private static final String TAG_BODY = "body";
    private static final String TAG_TRAIN = "train";
    private static final String TAG_CARRIAGE = "carriage";
    private static final String TAG_DIMENSION = "dimension";
    private static final String TAG_TICKS = "ticksLeft";
    private static final String TAG_HEALTH = "health";
    private static final String TAG_CAUSE = "cause";
    private static final String TAG_KILLER = "killer";

    private final Map<UUID, Entry> byPlayer;

    private LeftBodies(Map<UUID, Entry> byPlayer) {
        this.byPlayer = byPlayer;
    }

    public static LeftBodies get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(() -> new LeftBodies(new HashMap<>()), (tag, registries) -> load(tag)),
            NAME);
    }

    @Nullable
    public Entry get(UUID player) {
        return byPlayer.get(player);
    }

    public void put(UUID player, Entry entry) {
        byPlayer.put(player, entry);
        setDirty();
    }

    @Nullable
    public Entry remove(UUID player) {
        Entry removed = byPlayer.remove(player);
        if (removed != null) setDirty();
        return removed;
    }

    /** The player whose body {@code bodyId} is, standing or killed, or {@code null}. */
    @Nullable
    public UUID ownerOf(UUID bodyId) {
        for (Map.Entry<UUID, Entry> e : byPlayer.entrySet()) {
            if (e.getValue().bodyId().equals(bodyId)) return e.getKey();
        }
        return null;
    }

    public boolean isEmpty() {
        return byPlayer.isEmpty();
    }

    /** A copy of every entry, safe to walk while entries change. */
    public Map<UUID, Entry> snapshot() {
        return new HashMap<>(byPlayer);
    }

    /**
     * A server start rebuilt every train, so no standing body has a carriage any more: they count as
     * having lasted their time. Killed entries stay, since that player has still to die. Returns how
     * many were dropped.
     */
    public int dropStanding() {
        List<UUID> standing = new ArrayList<>();
        byPlayer.forEach((player, entry) -> {
            if (entry.state() == State.STANDING) standing.add(player);
        });
        standing.forEach(byPlayer::remove);
        if (!standing.isEmpty()) setDirty();
        return standing.size();
    }

    /** The entries of a world that is not open, or that was just saved. */
    public static Map<UUID, Entry> read(java.nio.file.Path levelDir) {
        return load(games.brennan.dungeontrain.data.SavedDataFile.read(levelDir, NAME).data()).snapshot();
    }

    /** Package-private so the NBT round-trip can be tested without a live world save. */
    static LeftBodies load(CompoundTag tag) {
        Map<UUID, Entry> loaded = new HashMap<>();
        ListTag entries = tag.getList(TAG_ENTRIES, Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag e = entries.getCompound(i);
            // A corrupt entry is skipped, not fatal.
            if (!e.hasUUID(TAG_PLAYER) || !e.hasUUID(TAG_BODY) || !e.hasUUID(TAG_TRAIN)) continue;
            State state = "KILLED".equals(e.getString(TAG_STATE)) ? State.KILLED : State.STANDING;
            LastTrainSpot spot = new LastTrainSpot(e.getUUID(TAG_TRAIN), e.getInt(TAG_CARRIAGE), e.getString(TAG_DIMENSION));
            loaded.put(e.getUUID(TAG_PLAYER),
                new Entry(state, e.getUUID(TAG_BODY), spot, Math.max(0, e.getInt(TAG_TICKS)), e.getFloat(TAG_HEALTH),
                    e.getString(TAG_CAUSE), e.getString(TAG_KILLER)));
        }
        return new LeftBodies(loaded);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag entries = new ListTag();
        byPlayer.forEach((player, entry) -> {
            CompoundTag e = new CompoundTag();
            e.putUUID(TAG_PLAYER, player);
            e.putString(TAG_STATE, entry.state().name());
            e.putUUID(TAG_BODY, entry.bodyId());
            e.putUUID(TAG_TRAIN, entry.spot().trainId());
            e.putInt(TAG_CARRIAGE, entry.spot().carriage());
            e.putString(TAG_DIMENSION, entry.spot().dimension());
            e.putInt(TAG_TICKS, entry.ticksLeft());
            e.putFloat(TAG_HEALTH, entry.health());
            if (!entry.cause().isEmpty()) e.putString(TAG_CAUSE, entry.cause());
            if (!entry.killer().isEmpty()) e.putString(TAG_KILLER, entry.killer());
            entries.add(e);
        });
        tag.put(TAG_ENTRIES, entries);
        return tag;
    }
}
