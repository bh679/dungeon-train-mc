package games.brennan.dungeontrain.duel;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Duels signed this life whose echo has not arrived yet: the relay already opened them and handed
 * over the echo (snapshot included), and it waits at its carriage until the author gets there.
 *
 * <p>Per-world on purpose — unlike a Death Note, a duel is signed and fought in one life. A world
 * left behind by death simply takes its unfought duels with it; the relay row then never settles and
 * nothing happens to the echo, which is the "anything else changes nothing" rule.</p>
 */
public final class PendingDuels extends SavedData {

    public static final String NAME = "dungeontrain_pending_duels";
    private static final int MAX_PENDING = 64;

    private static final String TAG_DUELS = "duels";

    /** One armed duel. {@code snapshot} is the pool's wire form (base64 gzip NBT), decoded at spawn. */
    public record PendingDuel(UUID authorUuid, int duelId, String echoOwner, String echoName,
                              int carriage, String skinUrl, String snapshot) {}

    private final List<PendingDuel> duels;

    private PendingDuels(List<PendingDuel> duels) {
        this.duels = new ArrayList<>(duels);
    }

    public static PendingDuels get(ServerLevel anyLevel) {
        ServerLevel overworld = anyLevel.getServer().overworld();
        return overworld.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(() -> new PendingDuels(List.of()), (tag, registries) -> load(tag)),
            NAME);
    }

    public void add(PendingDuel duel) {
        duels.add(duel);
        while (duels.size() > MAX_PENDING) duels.remove(0);
        setDirty();
    }

    public boolean hasAnyFor(UUID authorUuid) {
        for (PendingDuel d : duels) if (d.authorUuid().equals(authorUuid)) return true;
        return false;
    }

    /** Whether {@code authorUuid} already has a duel armed against this exact echo (owner + death carriage). */
    public boolean hasEcho(UUID authorUuid, String echoOwner, int carriage) {
        for (PendingDuel d : duels) {
            if (d.authorUuid().equals(authorUuid) && d.carriage() == carriage
                    && d.echoOwner().equalsIgnoreCase(echoOwner)) return true;
        }
        return false;
    }

    /** {@code authorUuid}'s duels whose echo's carriage is within {@code lead} of {@code cur}, or behind it. */
    public List<PendingDuel> reached(UUID authorUuid, int cur, int lead) {
        List<PendingDuel> out = new ArrayList<>();
        for (PendingDuel d : duels) {
            if (d.authorUuid().equals(authorUuid) && cur >= d.carriage() - lead) out.add(d);
        }
        return out;
    }

    public void remove(int duelId) {
        if (duels.removeIf(d -> d.duelId() == duelId)) setDirty();
    }

    // ---- persistence ------------------------------------------------------------

    static PendingDuels load(CompoundTag tag) {
        List<PendingDuel> out = new ArrayList<>();
        ListTag list = tag.getList(TAG_DUELS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            try {
                out.add(new PendingDuel(UUID.fromString(c.getString("author")), c.getInt("id"),
                    c.getString("owner"), c.getString("name"), c.getInt("carriage"),
                    c.getString("skin"), c.getString("snapshot")));
            } catch (IllegalArgumentException ignored) {
                // a corrupt entry is dropped, not the whole list
            }
        }
        return new PendingDuels(out);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (PendingDuel d : duels) {
            CompoundTag c = new CompoundTag();
            c.putString("author", d.authorUuid().toString());
            c.putInt("id", d.duelId());
            c.putString("owner", d.echoOwner());
            c.putString("name", d.echoName());
            c.putInt("carriage", d.carriage());
            c.putString("skin", d.skinUrl());
            c.putString("snapshot", d.snapshot());
            list.add(c);
        }
        tag.put(TAG_DUELS, list);
        return tag;
    }
}
