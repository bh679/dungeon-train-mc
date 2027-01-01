package games.brennan.dungeontrain.nap.party;

import games.brennan.dungeontrain.nap.NapSnapshot;
import net.minecraft.nbt.CompoundTag;

import javax.annotation.Nullable;

/**
 * A guest's run kept on the host's side: a spare until the guest's own game confirms its copy, or the run
 * of someone who was away when the host saved. It wakes when that player next joins.
 *
 * @param nap       the run, signed like the copy a guest is given
 * @param slot      the {@code NapSlot} it belongs to
 * @param deathOwed their body was killed while they were away, so they die on their way back in
 * @param cause     what killed the body (a damage message id), empty when none
 * @param killer    who did, empty when nobody
 */
public record HeldRun(NapSnapshot nap, String slot, boolean deathOwed, String cause, String killer) {

    private static final String TAG_NAP = "nap";
    private static final String TAG_SLOT = "slot";
    private static final String TAG_OWED = "deathOwed";
    private static final String TAG_CAUSE = "cause";
    private static final String TAG_KILLER = "killer";

    public static HeldRun safe(NapSnapshot nap, String slot) {
        return new HeldRun(nap, slot, false, "", "");
    }

    CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.put(TAG_NAP, nap.toTag());
        tag.putString(TAG_SLOT, slot);
        if (deathOwed) {
            tag.putBoolean(TAG_OWED, true);
            tag.putString(TAG_CAUSE, cause);
            tag.putString(TAG_KILLER, killer);
        }
        return tag;
    }

    @Nullable
    static HeldRun fromTag(CompoundTag tag) {
        NapSnapshot nap = NapSnapshot.fromTag(tag.getCompound(TAG_NAP));
        if (nap == null) return null;
        return new HeldRun(nap, tag.getString(TAG_SLOT), tag.getBoolean(TAG_OWED), tag.getString(TAG_CAUSE),
            tag.getString(TAG_KILLER));
    }
}
