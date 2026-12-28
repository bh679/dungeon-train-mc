package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.net.relay.SharedCarriageClient.Credits;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.Deaths;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.PoolLease;
import games.brennan.dungeontrain.train.LeaseSnapshots;
import games.brennan.dungeontrain.train.engine.EngineLease;
import games.brennan.dungeontrain.train.visits.VisitRecord;
import net.minecraft.nbt.CompoundTag;

import java.io.IOException;
import java.util.Objects;

/**
 * A room's blocks as one captured snapshot, standing in for its template on the next stamp.
 *
 * <p>Two things put one on a {@link PortalStructure}. A <b>lease</b> from the shared-carriage relay:
 * another world's edited copy of the same room, which is stamped verbatim instead of the template and
 * carries the relay identity the world then writes its own edits back through. And a <b>live
 * capture</b> of this world's own room, taken just before a relocation erases it — a room somebody
 * has built in must be re-laid as they left it, not re-rolled from the template. The two stamp
 * identically; only {@link #relayId} tells them apart, and only the registry cares.</p>
 *
 * @param snapshot the folded {@code CarriageBlockSnapshot} tag: the base blob with every pending
 *                 delta applied, so {@code l/h/w} are the room's box
 * @param relayId  the relay row, or null for a live capture of a room this world stamped itself
 * @param token    the lease token that authorises writing back, or null with {@code relayId}
 * @param owner    dashless uuid of the relay-recorded author, "" when unknown
 * @param seqSeed  the delta floor the room's own edits must clear
 * @param fuel     coal in the room's Drifting Engine Block after this world's burn; -1 for a live capture
 * @param visits   who has been in the room, oldest first (see {@code SharedBuild#visits})
 * @param nameId   the room's name id as the relay gave it, "" when it has none (see {@code SharedBuild#nameId})
 */
public record PortalRoomBlob(CompoundTag snapshot, Integer relayId, String token, String owner,
                             Credits credits, Deaths deaths, int seqSeed, boolean authoredHere, int fuel,
                             String nameId, java.util.List<VisitRecord> visits) {

    /** A blob that says nothing about visits. */
    public PortalRoomBlob(CompoundTag snapshot, Integer relayId, String token, String owner,
                          Credits credits, Deaths deaths, int seqSeed, boolean authoredHere, int fuel, String nameId) {
        this(snapshot, relayId, token, owner, credits, deaths, seqSeed, authoredHere, fuel, nameId, java.util.List.of());
    }

    /** A blob that says nothing about a name id. */
    public PortalRoomBlob(CompoundTag snapshot, Integer relayId, String token, String owner,
                          Credits credits, Deaths deaths, int seqSeed, boolean authoredHere, int fuel) {
        this(snapshot, relayId, token, owner, credits, deaths, seqSeed, authoredHere, fuel, "");
    }

    /** A blob that says nothing about fuel. */
    public PortalRoomBlob(CompoundTag snapshot, Integer relayId, String token, String owner,
                          Credits credits, Deaths deaths, int seqSeed, boolean authoredHere) {
        this(snapshot, relayId, token, owner, credits, deaths, seqSeed, authoredHere, -1);
    }

    public PortalRoomBlob {
        Objects.requireNonNull(snapshot, "snapshot");
        if (owner == null) owner = "";
        if (credits == null) credits = Credits.EMPTY;
        if (deaths == null) deaths = Deaths.EMPTY;
        if (nameId == null) nameId = "";
        visits = visits == null ? java.util.List.of() : java.util.List.copyOf(visits);
    }

    /**
     * The blob a relay lease becomes, with its delta log folded on.
     *
     * @throws IOException when the base blob cannot be decoded — the lease is unusable and the
     *                     caller hands it back
     */
    public static PortalRoomBlob fromLease(PoolLease lease, boolean authoredHere) throws IOException {
        // Joining this world costs the room one coal, burnt in the snapshot so its engine lands holding it.
        EngineLease.Fuelled fuelled = EngineLease.burnOnArrival(lease, LeaseSnapshots.fold(lease));
        return new PortalRoomBlob(fuelled.snap(), lease.id(), lease.token(), lease.owner(),
            lease.credits(), lease.deaths(), LeaseSnapshots.seqSeed(lease), authoredHere, fuelled.coal(),
            lease.nameId(), lease.visits());
    }

    /** A live capture of this world's own room, carried across a relocation. */
    public static PortalRoomBlob live(CompoundTag snapshot) {
        return live(snapshot, "");
    }

    /** {@link #live(CompoundTag)} still credited to {@code owner}: a player's tribute room moving on with the train. */
    public static PortalRoomBlob live(CompoundTag snapshot, String owner) {
        return new PortalRoomBlob(snapshot, null, null, owner, Credits.EMPTY, Deaths.EMPTY, 0, false);
    }

    /** True when this blob came from the relay and carries a lease to write back through. */
    public boolean isLeased() {
        return relayId != null && token != null;
    }

    /** True when another player's world made this room: drifted in, or somebody's tribute. */
    public boolean fromElsewhere() {
        return isLeased() || !owner.isEmpty();
    }

    /** Whether the snapshot's box is exactly {@code l × h × w}. */
    public boolean matches(int l, int h, int w) {
        return LeaseSnapshots.matchesDims(snapshot, l, h, w);
    }
}
