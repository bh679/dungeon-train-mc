package games.brennan.dungeontrain.portal.tribute;

import org.jetbrains.annotations.Nullable;

/**
 * What became of the save a visit ended with.
 *
 * @param outcome whether there was a room to save, and whether it reached disk
 * @param base    the room the visit was stood from; null when there was nothing to save
 * @param room    the room as the visit left it; null when there was nothing to save
 */
record TributeVisitSave(Outcome outcome, @Nullable TributeRoomBlob base, @Nullable TributeRoomBlob room) {

    /** {@code NOTHING}: the room could not be captured (its TV is gone), so the last save stands. */
    enum Outcome { NOTHING, LANDED, FAILED }

    static final TributeVisitSave NOTHING = new TributeVisitSave(Outcome.NOTHING, null, null);

    static TributeVisitSave of(boolean landed, TributeRoomBlob base, TributeRoomBlob room) {
        return new TributeVisitSave(landed ? Outcome.LANDED : Outcome.FAILED, base, room);
    }

    /** Whether there was a room to save and it is not on disk. */
    boolean failed() {
        return outcome == Outcome.FAILED;
    }
}
