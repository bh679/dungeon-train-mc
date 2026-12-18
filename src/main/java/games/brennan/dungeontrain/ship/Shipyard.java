package games.brennan.dungeontrain.ship;

import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/**
 * Level-scoped façade for ship-physics operations. The single boundary
 * between Dungeon Train logic and the underlying ship-physics mod.
 *
 * <p>Implementations live in {@code ship.<modname>} sub-packages — currently
 * Valkyrien Skies via {@code ship.vs.VsShipyard}; planned swap to Sable.</p>
 *
 * <p>Get an instance via {@link Shipyards#of}.</p>
 */
public interface Shipyard {

    /**
     * Assemble a set of world-space block positions into a single managed
     * ship. The blocks are moved from world space into the ship's model
     * space and detached from world geometry.
     */
    ManagedShip assemble(Set<BlockPos> blocks, double density);

    /** Delete a previously-assembled ship and release its resources. */
    void delete(ManagedShip ship);

    /** Snapshot of every managed ship currently loaded in the level. */
    List<ManagedShip> findAll();

    /**
     * A counter that moves every time this shipyard itself adds or removes a ship ({@link #assemble},
     * {@link #delete}, {@link #reloadFromHolding}). Per-tick snapshots of the fleet (see
     * {@code ResidentCarriageBoxes}) compare it to learn that their tick's view is already stale.
     * Ships Sable loads or culls on its own do not move it; those are picked up next tick.
     */
    default long generation() {
        return 0L;
    }

    /** The managed ship currently owning {@code pos}, or {@code null} if none. */
    @Nullable
    ManagedShip findAt(BlockPos pos);

    /** Convenience: true iff some managed ship currently owns {@code pos}. */
    default boolean isInShip(BlockPos pos) {
        return findAt(pos) != null;
    }

    /**
     * Force-load {@code ship}'s sub-level so the underlying physics mod keeps
     * it resident — and its backing world chunks loaded and ticking — even
     * when no player is close enough to keep it inside the simulation bubble.
     *
     * <p>Used to hold a freshly-generated trailing carriage long enough to
     * settle: a backward-riding player's newest carriages otherwise drift out
     * of the player-centred simulation distance and get culled before the
     * appender's placement settle completes (see
     * {@code TrainCarriageAppender} and the {@code backward-generation-stall}
     * note). Idempotent — calling it again on an already-force-loaded ship is a
     * no-op.</p>
     *
     * <p>Force-loading is <em>preventive</em>: it keeps a currently-loaded
     * sub-level loaded. It does not resurrect one the physics mod has already
     * culled — call this while the ship is still loaded (e.g. at spawn).</p>
     */
    default void forceLoad(ManagedShip ship) {
        forceLoad(ship, Hold.TRAILING_SEGMENT);
    }

    /**
     * Release a force-load previously added via {@link #forceLoad}. Idempotent
     * — a no-op if {@code ship} was not force-loaded. Once released, the ship
     * may be culled normally when it leaves every player's simulation bubble.
     */
    default void releaseForceLoad(ManagedShip ship) {
        releaseForceLoad(ship, Hold.TRAILING_SEGMENT);
    }

    /**
     * Who is holding a sub-level loaded, and therefore whose release can let it go.
     *
     * <p><b>This exists because sharing one was a bug.</b> A force-load is a ticket, and a ticket is
     * identified by its type — so two subsystems using the same type are the same holder: either's
     * release drops the other's hold. That is not hypothetical. The trailing-segment window
     * reconciles every tick and releases the ticket on every sub-level outside it; when the portal
     * rooms began holding a carriage group by the same ticket, the window quietly revoked it, Sable
     * culled the group while a player was standing in its room, and the room lost its train — the
     * failure the room's hold exists to prevent, caused by the hold itself.</p>
     *
     * <p>One constant per reason to hold something, and each releases only its own.</p>
     */
    enum Hold {

        /** The appender's trailing window: newly spawned carriages held until they settle. */
        TRAILING_SEGMENT,

        /** A portal pair's carriage group, held while somebody is inside its room. */
        PORTAL_ROOM,

        /** A carriage group a player can still see, held while it is within their view distance. */
        IN_VIEW
    }

    /** Force-load {@code ship} on behalf of {@code hold}. See {@link #forceLoad(ManagedShip)}. */
    void forceLoad(ManagedShip ship, Hold hold);

    /**
     * Release only {@code hold}'s force-load. A sub-level held for another reason stays loaded.
     */
    void releaseForceLoad(ManagedShip ship, Hold hold);

    /**
     * Release every force-load this shipyard created (Dungeon Train's own
     * trailing-segment tickets), across all sub-levels in the level. Does
     * <em>not</em> touch force-loads from other sources (e.g. a manual
     * {@code /sable forceload} command).
     *
     * <p>Called on train wipe / bootstrap so no force-load ticket leaks across
     * a session boundary: some physics mods persist force-load tickets to disk
     * and resurrect the ticketed sub-levels on the next world load. Sweeping
     * here guarantees a clean slate.</p>
     */
    void releaseAllForceLoads();

    /**
     * True iff the physics mod is currently holding (culled-but-retained) a
     * sub-level with this stable id in its holding storage — i.e. it was
     * unloaded from the active simulation but NOT removed, so it can be
     * reloaded at runtime via {@link #reloadFromHolding}. Distinct from
     * {@link #findAll} membership (a held sub-level is absent from {@code findAll}
     * but still recoverable). Default {@code false} for implementations without
     * a holding store.
     */
    default boolean isHeld(java.util.UUID subLevelId) {
        return false;
    }

    /**
     * Actively bring a culled sub-level back from the physics mod's holding
     * store into the live simulation, keyed by its stable id. Returns
     * {@code true} iff a held sub-level was found and reloaded.
     *
     * <p>This is the runtime complement to {@link #forceLoad}: force-loading
     * only keeps an <em>already-live</em> sub-level resident and cannot revive
     * one already moved to holding (the underlying mod's snatch-from-holding
     * path may run only at world load). When a backward/forward edge carriage
     * has been culled to holding and must be re-extended, the appender calls
     * this to surface it (it then re-enters {@code findAll} and the normal
     * force-load window keeps it resident). Default {@code false} for
     * implementations without a holding store.</p>
     */
    default boolean reloadFromHolding(java.util.UUID subLevelId) {
        return false;
    }

    /**
     * Write every live sub-level of this level to the physics mod's storage now, so each gets a
     * serialization pointer and becomes reloadable after a cull. The same save the world's
     * autosave runs for this level, triggered early. Returns {@code true} iff a save ran; default
     * {@code false} for implementations without a holding store.
     */
    default boolean saveSubLevelsNow() {
        return false;
    }
}
