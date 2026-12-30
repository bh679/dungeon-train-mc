package games.brennan.dungeontrain.difficulty;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Tracks the global "travelled carriage index" — the signed net number of
 * carriages players have moved through while boarded on the train. Frozen
 * when no player is on the train. Drives {@link DifficultyApplier} tier
 * computation in place of the per-mob stamped carriage pIdx, so progression
 * scales with player travel rather than absolute train length.
 *
 * <p>Stored at {@code <world>/data/dungeontrain_boarding_progress.dat} on
 * the overworld {@link ServerLevel}.</p>
 *
 * <p>Each player's own count lives on their {@code PlayerRunState}; this is the world's copy,
 * following the deepest rider (see {@code BoardingProgressEvents}). Naps and run restore read it.</p>
 */
public final class BoardingProgressData extends SavedData {

    public static final String NAME = "dungeontrain_boarding_progress";

    private static final String TAG_TRAVELLED = "travelledCarriageIndex";

    private int travelledCarriageIndex;

    private BoardingProgressData(int travelledCarriageIndex) {
        this.travelledCarriageIndex = travelledCarriageIndex;
    }

    public static BoardingProgressData get(ServerLevel anyLevel) {
        ServerLevel overworld = anyLevel.getServer().overworld();
        return overworld.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(
                BoardingProgressData::createDefault,
                (tag, registries) -> load(tag)
            ),
            NAME
        );
    }

    private static BoardingProgressData createDefault() {
        return new BoardingProgressData(0);
    }

    private static BoardingProgressData load(CompoundTag tag) {
        int t = tag.contains(TAG_TRAVELLED) ? tag.getInt(TAG_TRAVELLED) : 0;
        return new BoardingProgressData(t);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt(TAG_TRAVELLED, travelledCarriageIndex);
        return tag;
    }

    public int travelledCarriageIndex() {
        return travelledCarriageIndex;
    }

    /** Add the deepest rider's signed carriages for one scan. Marks dirty only when it moved. */
    public void advance(int delta) {
        if (delta == 0) return;
        this.travelledCarriageIndex += delta;
        setDirty();
    }
}
