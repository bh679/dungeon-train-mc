package games.brennan.dungeontrain.nap.party;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What ties a saved run to a world shared over LAN. A run keeps one id from its first world on, whatever
 * world it is woken in, so "Sam's world" is still Sam's world after a bed save has replaced the folder.
 *
 * <ul>
 *   <li>{@link Host}: carried by the host's save, so the next world goes on being the same one.</li>
 *   <li>{@link Guest}: carried by a guest's own save. It wakes only in a world with the same id.</li>
 * </ul>
 */
public sealed interface NapParty permits NapParty.Host, NapParty.Guest {

    String TAG_KIND = "kind";
    String KIND_HOST = "host";
    String KIND_GUEST = "guest";
    String TAG_RUN = "run";

    /** The run every player of this world shares. */
    UUID runId();

    CompoundTag toTag();

    /** Null when {@code tag} holds neither kind (a solo save, or a damaged one). */
    @Nullable
    static NapParty fromTag(CompoundTag tag) {
        if (!tag.hasUUID(TAG_RUN)) return null;
        return switch (tag.getString(TAG_KIND)) {
            case KIND_HOST -> Host.read(tag);
            case KIND_GUEST -> Guest.read(tag);
            default -> null;
        };
    }

    /**
     * The host's half.
     *
     * @param key  signs the runs handed to guests ({@link RunSignature}); only the host ever has it
     * @param used saves that already woke in this run, so a kept copy can't wake twice
     * @param held runs kept here for players who are away and whose own game has no confirmed copy
     * @param away players whose own game holds their run
     * @param port the LAN port the world was open on, 0 when it was not
     */
    record Host(UUID runId, byte[] key, Set<UUID> used, Map<UUID, HeldRun> held, Set<UUID> away, int port)
            implements NapParty {

        private static final String TAG_KEY = "key";
        private static final String TAG_USED = "used";
        private static final String TAG_HELD = "held";
        private static final String TAG_AWAY = "away";
        private static final String TAG_PORT = "port";

        public Host {
            used = Set.copyOf(used);
            held = Map.copyOf(held);
            away = Set.copyOf(away);
        }

        /** A run nobody has joined yet. */
        public static Host begin() {
            return begin(UUID.randomUUID());
        }

        /** As above, under an id already promised to the guests who will follow. */
        public static Host begin(UUID runId) {
            return new Host(runId, RunSignature.newKey(), Set.of(), Map.of(), Set.of(), 0);
        }

        /** {@code run} is kept here for {@code player} until their own game has it, or they come back. */
        public Host holding(UUID player, HeldRun run) {
            Map<UUID, HeldRun> next = new HashMap<>(held);
            next.put(player, run);
            return new Host(runId, key, used, next, without(away, player), port);
        }

        /** {@code player}'s own game has their run now. */
        public Host handedTo(UUID player) {
            return new Host(runId, key, used, withoutKey(player), with(away, player), port);
        }

        /** {@code player} is back in this world, in the run saved as {@code napId}. */
        public Host woken(UUID player, UUID napId) {
            return new Host(runId, key, with(used, napId), withoutKey(player), without(away, player), port);
        }

        public Host withPort(int newPort) {
            return new Host(runId, key, used, held, away, newPort);
        }

        private Map<UUID, HeldRun> withoutKey(UUID player) {
            Map<UUID, HeldRun> next = new HashMap<>(held);
            next.remove(player);
            return next;
        }

        private static Set<UUID> with(Set<UUID> ids, UUID id) {
            Set<UUID> next = new HashSet<>(ids);
            next.add(id);
            return next;
        }

        private static Set<UUID> without(Set<UUID> ids, UUID id) {
            Set<UUID> next = new HashSet<>(ids);
            next.remove(id);
            return next;
        }

        /** Whether the world this wakes in opens to LAN by itself: it was open, or someone has a run to come back to. */
        public boolean opensToLan() {
            return port > 0 || !held.isEmpty() || !away.isEmpty();
        }

        @Override
        public CompoundTag toTag() {
            CompoundTag tag = new CompoundTag();
            tag.putString(TAG_KIND, KIND_HOST);
            tag.putUUID(TAG_RUN, runId);
            tag.putByteArray(TAG_KEY, key);
            tag.put(TAG_USED, ids(used));
            tag.put(TAG_AWAY, ids(away));
            tag.putInt(TAG_PORT, port);
            CompoundTag runs = new CompoundTag();
            held.forEach((player, run) -> runs.put(player.toString(), run.toTag()));
            tag.put(TAG_HELD, runs);
            return tag;
        }

        @Nullable
        static Host read(CompoundTag tag) {
            byte[] key = tag.getByteArray(TAG_KEY);
            if (key.length == 0) return null;
            Map<UUID, HeldRun> held = new HashMap<>();
            CompoundTag runs = tag.getCompound(TAG_HELD);
            for (String id : runs.getAllKeys()) {
                HeldRun run = HeldRun.fromTag(runs.getCompound(id));
                UUID player = uuid(id);
                if (run != null && player != null) held.put(player, run);
            }
            return new Host(tag.getUUID(TAG_RUN), key, readIds(tag, TAG_USED), held, readIds(tag, TAG_AWAY),
                Math.max(0, tag.getInt(TAG_PORT)));
        }
    }

    /**
     * A guest's half.
     *
     * @param hostName  whose world it is, for the screens
     * @param worldId   the folder of the world it was saved in, on the host's computer
     * @param address   where the guest reached that world, filled in by their own game; empty when unknown
     * @param signature the host's, over everything but the address and {@code confirmed}
     * @param confirmed the host has let go of its spare copy, so this is the only one and may be moved
     *                  to singleplayer
     */
    record Guest(UUID runId, String hostName, String worldId, String address, byte[] signature, boolean confirmed)
            implements NapParty {

        private static final String TAG_HOST_NAME = "hostName";
        private static final String TAG_WORLD = "worldId";
        private static final String TAG_ADDRESS = "address";
        private static final String TAG_SIGNATURE = "sig";
        private static final String TAG_CONFIRMED = "confirmed";

        public Guest(UUID runId, String hostName, String worldId) {
            this(runId, hostName, worldId, "", new byte[0], false);
        }

        public Guest withAddress(String newAddress) {
            return new Guest(runId, hostName, worldId, newAddress == null ? "" : newAddress, signature, confirmed);
        }

        public Guest signed(byte[] by) {
            return new Guest(runId, hostName, worldId, address, by, confirmed);
        }

        public Guest asConfirmed() {
            return new Guest(runId, hostName, worldId, address, signature, true);
        }

        @Override
        public CompoundTag toTag() {
            CompoundTag tag = new CompoundTag();
            tag.putString(TAG_KIND, KIND_GUEST);
            tag.putUUID(TAG_RUN, runId);
            tag.putString(TAG_HOST_NAME, hostName);
            tag.putString(TAG_WORLD, worldId);
            tag.putString(TAG_ADDRESS, address);
            tag.putByteArray(TAG_SIGNATURE, signature);
            tag.putBoolean(TAG_CONFIRMED, confirmed);
            return tag;
        }

        static Guest read(CompoundTag tag) {
            return new Guest(tag.getUUID(TAG_RUN), tag.getString(TAG_HOST_NAME), tag.getString(TAG_WORLD),
                tag.getString(TAG_ADDRESS), tag.getByteArray(TAG_SIGNATURE),
                tag.getBoolean(TAG_CONFIRMED));
        }
    }

    private static ListTag ids(Set<UUID> ids) {
        ListTag list = new ListTag();
        for (UUID id : ids) list.add(NbtUtils.createUUID(id));
        return list;
    }

    private static Set<UUID> readIds(CompoundTag tag, String key) {
        Set<UUID> out = new HashSet<>();
        for (Tag id : tag.getList(key, Tag.TAG_INT_ARRAY)) out.add(NbtUtils.loadUUID(id));
        return out;
    }

    @Nullable
    private static UUID uuid(String text) {
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
