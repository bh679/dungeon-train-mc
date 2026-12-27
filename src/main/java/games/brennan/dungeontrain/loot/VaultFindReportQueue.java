package games.brennan.dungeontrain.loot;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * What happened to number 1 finds that the relay has not heard about yet, on the overworld save
 * ({@code <world>/data/dungeontrain_vault_find_reports.dat}). Each thing happens only once, so the news
 * waits here, across restarts, until the relay answers ({@link VaultFindReports}).
 */
public final class VaultFindReportQueue extends SavedData {

    public static final String NAME = "dungeontrain_vault_find_reports";
    /** The oldest go past this, so a relay that never answers can't grow the save unbounded. */
    static final int MAX_WAITING = 256;

    private static final String TAG_WAITING = "waiting";
    private static final String TAG_ID = "id";
    private static final String TAG_ITEM = "item";
    private static final String TAG_CLAIM = "claim";
    private static final String TAG_KIND = "kind";
    private static final String TAG_WHO = "who";
    private static final String TAG_NAME = "name";
    private static final String TAG_AT = "at";

    /**
     * One event: {@code id} names the report, {@code claim} the find (null on one without a claim),
     * {@code who} the player it is put down to (null when not known), {@code at} when, in epoch ms.
     */
    public record Report(UUID id, String itemId, @Nullable UUID claim, VaultFindEvent kind, @Nullable UUID who,
                       String name, long at) {}

    private List<Report> waiting;

    private VaultFindReportQueue(List<Report> waiting) {
        this.waiting = List.copyOf(waiting);
    }

    public static VaultFindReportQueue get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(VaultFindReportQueue::empty, (tag, registries) -> load(tag)), NAME);
    }

    static VaultFindReportQueue empty() {
        return new VaultFindReportQueue(List.of());
    }

    public List<Report> waiting() {
        return waiting;
    }

    public void add(Report report) {
        List<Report> next = new ArrayList<>(waiting);
        next.add(report);
        waiting = List.copyOf(next.subList(Math.max(0, next.size() - MAX_WAITING), next.size()));
        setDirty();
    }

    public void remove(UUID id) {
        waiting = waiting.stream().filter(l -> !l.id().equals(id)).toList();
        setDirty();
    }

    /** Package-private so the NBT round-trip can be tested without a live world save. */
    static VaultFindReportQueue load(CompoundTag tag) {
        List<Report> loaded = new ArrayList<>();
        ListTag list = tag.getList(TAG_WAITING, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            if (!e.hasUUID(TAG_ID) || e.getString(TAG_KIND).isEmpty()) continue;   // a corrupt entry is skipped, not fatal
            loaded.add(new Report(e.getUUID(TAG_ID), e.getString(TAG_ITEM), uuid(e, TAG_CLAIM),
                VaultFindEvent.of(e.getString(TAG_KIND)), uuid(e, TAG_WHO), e.getString(TAG_NAME), e.getLong(TAG_AT)));
        }
        return new VaultFindReportQueue(loaded);
    }

    @Nullable
    private static UUID uuid(CompoundTag tag, String key) {
        return tag.hasUUID(key) ? tag.getUUID(key) : null;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Report l : waiting) {
            CompoundTag e = new CompoundTag();
            e.putUUID(TAG_ID, l.id());
            e.putString(TAG_ITEM, l.itemId());
            if (l.claim() != null) e.putUUID(TAG_CLAIM, l.claim());
            e.putString(TAG_KIND, l.kind().wire());
            if (l.who() != null) e.putUUID(TAG_WHO, l.who());
            e.putString(TAG_NAME, l.name());
            e.putLong(TAG_AT, l.at());
            list.add(e);
        }
        tag.put(TAG_WAITING, list);
        return tag;
    }
}
