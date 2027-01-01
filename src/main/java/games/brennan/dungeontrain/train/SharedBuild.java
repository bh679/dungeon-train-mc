package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.train.visits.VisitArea;
import games.brennan.dungeontrain.train.visits.VisitLog;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Collection;
import java.util.Set;

/**
 * The relay-side bookkeeping every shared build carries, whatever it is made of.
 *
 * <p>A drifting carriage lives in a Sable sub-level and a drifting dimensional carriage is a box of
 * world blocks under the floor, so how each is <i>captured</i> differs — but what the relay wants to
 * know about either is the same: which row it is, which lease authorises writing to it, how far its
 * delta sequence has got, which cells changed since the last upload, and whether a call is already
 * in flight. This is that state, as the upload flow ({@code SharedUploadFlow}) reads it. Both
 * registries' instances implement it; the capture stays theirs.</p>
 *
 * <p>Positions in the outbox are in whatever space the implementor captures in — shipyard space for
 * a carriage, room-local offsets for a room. The flow never interprets them; it hands them straight
 * back to the implementor's own delta capture.</p>
 */
public interface SharedBuild {

    /** Relay row id once this build exists on the relay (via submit or lease); null until then. */
    Integer relayId();

    /** Active lease token for save/heartbeat/return; null until submitted or leased. */
    String leaseToken();

    /** True once both a row id and a lease token are held — the build streams deltas from here on. */
    boolean isOnRelay();

    /** Record that this build now lives on the relay under {@code id} with lease {@code token}. */
    void onRelayLease(int id, String token);

    /**
     * Forget the relay row and lease — the build stays standing and playable, it just stops uploading,
     * for good: see {@link #isDetached}.
     */
    void clearRelayLease();

    /**
     * True once the build has been on the relay and lost its lease. It must never be submitted again: the
     * relay still holds the row it came from, so a second submit would put two copies in the pool.
     */
    boolean isDetached();

    /** Allocate the next strictly-increasing delta sequence (tied to the relay row). */
    int nextSeq();

    /** The max seq allocated so far — the {@code baseSeq} to stamp on a compacting save or return. */
    int currentSeq();

    /** Whether any changed cells await upload. */
    boolean hasPending();

    /** Snapshot the pending positions and remove exactly those; the caller captures each afresh. */
    Set<BlockPos> drainPending();

    /** Re-queue positions whose upload failed so the next flush captures them again. */
    void reenqueue(Collection<BlockPos> positions);

    /** When this build's waiting changes may go up. */
    UploadTiming timing();

    /** True once the build is being torn down — no further enqueues or POSTs. */
    boolean isCulled();

    /** Stop further enqueues and flusher POSTs. */
    void markCulled();

    /** Whether the relay asked for a full re-baseline (its delta log is near or at full). */
    boolean needsRebaseline();

    void markRebaseline();

    void clearRebaseline();

    /** Guards against overlapping submit / save / delta calls for one build. */
    boolean isCallInFlight();

    void setCallInFlight(boolean inFlight);

    /** Last successful save / heartbeat / delta wall-clock ms, for throttling. */
    long lastContactMs();

    void stampContact(long ms);

    /** Fingerprint of the decor entities as of the last successful upload. */
    long entitySig();

    /** Whether {@link #entitySig} holds a real baseline yet — see the carriage registry for why. */
    boolean hasEntitySigBaseline();

    void setEntitySig(long sig);

    /** An upload carrying these pets has landed (or is this build's last). Only carriages keep track. */
    default void petsUploaded(PetRoster pets) {}

    /** Whether this build's last answered relay call failed. A last upload sent now may well be lost. */
    default boolean isRelayFailing() { return false; }

    default void setRelayFailing(boolean failing) {}

    /** True at most once per {@code intervalMs}; stamps as it answers. */
    boolean dueForEntityScan(long nowMs, long intervalMs);

    /** Whether this build's lease has been reported to the relay with a real host uuid. */
    boolean isAttributed();

    void markAttributed();

    /** The worldgen stage the build was placed in, or null when none covers it. */
    String stageId();

    /**
     * Coal in the build's Drifting Engine Block, as last seen, or -1 when unknown (a build placed before this
     * session had anything to say about it). Sent with every relay call that holds the lease; the relay
     * retires a build that leaves a world at zero.
     */
    int fuel();

    void setFuel(int fuel);

    /**
     * The build's name id: its carriage id from the world it was first built in, which the relay keeps
     * and hands back on every lease, so it reads the same in every world. Empty until it is set at
     * registration. Shown on the Drifting Engine Block.
     */
    String nameId();

    void setNameId(String nameId);

    /** Who has been aboard and what they did, for the Logbook on its Drifting Engine Block. */
    VisitLog visits();

    /** Who changed it since its last upload, for the credit that upload carries. */
    BuildEditors editors();

    /** The level it stands in. */
    ServerLevel level();

    /** Which part of the build the block at level position {@code pos} is in ({@link VisitArea}). */
    String areaAt(BlockPos pos);

    /** A short label for log lines, e.g. {@code pIdx=12} or {@code pair=30}. */
    String describe();
}
