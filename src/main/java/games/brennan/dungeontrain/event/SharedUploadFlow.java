package games.brennan.dungeontrain.event;

import com.google.gson.JsonArray;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.CallStatus;
import games.brennan.dungeontrain.train.PetRoster;
import games.brennan.dungeontrain.train.SharedBuild;
import games.brennan.dungeontrain.train.SharedCarriagePool;
import games.brennan.dungeontrain.train.visits.VisitLog;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;

/**
 * The relay round-trips a shared build makes, and what each answer does to the build's state —
 * shared by drifting carriages ({@link SharedCarriageEvents}) and drifting dimensional carriages
 * ({@link SharedRoomEvents}).
 *
 * <p>The two differ only in how they read their own blocks: a carriage from its Sable plot, a room
 * from the level under the floor. Everything after the capture — which endpoint, what a 403 means,
 * when to re-queue, when to detach — is the same protocol, and having it once is what keeps the two
 * from drifting apart in how they treat the relay. Each caller hands in a {@link Capture} bound to
 * its own reading and gets the same lifecycle back.</p>
 *
 * <p>All state changes happen on the async callback thread, exactly as they did before this was
 * split out; the build's fields are volatile or concurrent for that reason.</p>
 */
public final class SharedUploadFlow {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Max base64 blob we'll upload (must stay under the relay's CARRIAGES_MAX_CHARS). */
    public static final int MAX_BLOB_CHARS = 700_000;

    private SharedUploadFlow() {}

    /**
     * A captured build ready for the relay: the base64 blob, its scraped moderation text, and the
     * decor fingerprint of the entities it carries — recorded on the build once the upload lands, so
     * the sweep can tell a later entity-only edit from the state the relay already holds.
     *
     * <p>{@code photos} is every community photo the WHOLE build holds ({@code CarriagePhotos.toJson}),
     * even on a delta — the relay keeps their pictures until a later upload stops listing them. Null
     * says nothing, and the relay keeps the list it has.</p>
     *
     * <p>{@code pets} is the owned pets in the blob, or null when the caller does not track them.</p>
     */
    public record CapturedBlob(String base64, String text, long entitySig, JsonArray photos, PetRoster pets) {
        /** A capture that says nothing about pets. */
        public CapturedBlob(String base64, String text, long entitySig, JsonArray photos) {
            this(base64, text, entitySig, photos, null);
        }

        /** A capture that says nothing about photos. */
        public CapturedBlob(String base64, String text, long entitySig) {
            this(base64, text, entitySig, null);
        }
    }

    /** How a caller reads its own blocks. Either answer may be null when the build is not readable right now. */
    public interface Capture {
        /** The whole footprint. */
        CapturedBlob full();

        /** Only {@code drained}, in the caller's own position space, as a delta blob. */
        CapturedBlob delta(Set<BlockPos> drained);
    }

    /** What a fresh build is submitted as: its shape on the relay and its box. */
    public record SubmitSpec(String kind, String subKind, int l, int h, int w) {}

    /**
     * Upload a fresh, changed build for the first time — one full submit. {@code drained} is the set
     * of pending positions the caller already took off the outbox (the full capture folds them in);
     * it is re-queued on a transport failure so nothing is lost. Deduped-without-a-token means the
     * relay already holds an identical build leased elsewhere, and this one stays local. {@code onUploaded}
     * is told the relay id, on the async callback thread.
     */
    public static void submitFresh(SharedBuild build, Capture capture, SubmitSpec spec,
                                   Set<BlockPos> drained, VisitLog.Visitor owner,
                                   String stage, String mode, IntConsumer onUploaded) {
        if (!SharedCarriageGate.sendsBack()) return;
        CapturedBlob blob = capture.full();
        if (blob == null) { build.reenqueue(drained); return; }
        if (blob.base64().length() > MAX_BLOB_CHARS) {
            LOGGER.warn("[DungeonTrain] shared build {} too large to upload ({} chars) — skipping.",
                    build.describe(), blob.base64().length());
            return; // drop drained — nothing we can do; a smaller later edit re-queues
        }
        List<VisitLog.Visitor> editors = takeEditors(build, blob);
        build.setCallInFlight(true);
        long now = System.currentTimeMillis();
        SharedCarriageClient.submit(owner.id().toString().replace("-", ""), owner.name(), blob.base64(), spec.l(), spec.h(), spec.w(),
                        blob.text(), stage, mode, spec.kind(), spec.subKind(), build.nameId(), blob.photos(),
                        SharedCarriageClient.editorsJson(editors))
                .whenComplete((result, err) -> {
                    try {
                        if (err != null || result == null || result.isEmpty()) build.editors().putBack(editors);
                        applySubmitAnswer(build, result, err, drained, blob.entitySig(), now, onUploaded);
                        if (build.isOnRelay()) build.petsUploaded(blob.pets());
                    } finally {
                        build.setCallInFlight(false);
                    }
                });
    }

    /**
     * What the relay's answer to a first upload does to the build. {@code onUploaded} is told the row's id
     * whenever there is one, leased or not: the relay now holds this build, so this world must not be
     * handed it back.
     */
    static void applySubmitAnswer(SharedBuild build, Optional<SharedCarriageClient.LeaseResult> result,
                                  Throwable err, Set<BlockPos> drained, long entitySig, long now,
                                  IntConsumer onUploaded) {
        if (err != null || result == null || result.isEmpty()) {
            build.reenqueue(drained); // transport failure → retry the submit next flush
            return;
        }
        SharedCarriageClient.LeaseResult r = result.get();
        if (r.token() != null) {
            build.onRelayLease(r.id(), r.token()); // baseSeq=0 on the fresh row; first delta seq 1
            build.stampContact(now);
            build.setEntitySig(entitySig);
            LOGGER.info("[DungeonTrain] Uploaded fresh shared build {} → relay id={} (leased).",
                    build.describe(), r.id());
        } else {
            LOGGER.debug("[DungeonTrain] fresh shared build {} deduped to a held relay build — local only.",
                    build.describe());
        }
        onUploaded.accept(r.id());
    }

    /**
     * Upload only the changed cells of a build already on the relay as one delta. {@code drained} is
     * what the caller took off the outbox; {@code entitiesOnly} sends even an empty cell set, because
     * every delta carries the whole current entity list and so is a fine carrier for one.
     */
    public static void flushDelta(SharedBuild build, Capture capture, Set<BlockPos> drained,
                                  boolean entitiesOnly) {
        if (!SharedCarriageGate.sendsBack() || (drained.isEmpty() && !entitiesOnly)) return;
        int seq = build.nextSeq();
        CapturedBlob blob = capture.delta(drained);
        if (blob == null) {
            build.reenqueue(drained); // capture failed → retry
            return;
        }
        if (blob.base64().length() > MAX_BLOB_CHARS) {
            // A single coalesced delta over the cap is implausible; fall back to a full re-baseline.
            build.markRebaseline();
            return;
        }
        List<VisitLog.Visitor> editors = takeEditors(build, blob);
        build.setCallInFlight(true);
        long now = System.currentTimeMillis();
        SharedCarriageClient.delta(build.relayId(), build.leaseToken(), seq, blob.base64(), blob.text(), build.fuel(),
                        blob.photos(), SharedCarriageMode.uploadMode(), SharedCarriageClient.editorsJson(editors))
                .whenComplete((res, err) -> {
                    try {
                        if (!isSettled(res == null || err != null ? null : res.status())) build.editors().putBack(editors);
                        if (err != null || res == null) {
                            build.reenqueue(drained);                 // transport error → retry these cells
                            build.setRelayFailing(true);
                        } else if (res.status() == CallStatus.OK) {
                            recordLanded(build, blob, now);
                            if (res.compactNeeded()) build.markRebaseline(); // proactive re-baseline
                            // drained stays dropped — successfully uploaded
                        } else if (res.status() == CallStatus.ERROR && res.mustCompact()) {
                            build.markRebaseline();                   // log full → full save captures these cells
                        } else if (res.status() == CallStatus.FORBIDDEN || res.status() == CallStatus.UNKNOWN) {
                            build.clearRelayLease();                  // lost/gone lease → stop; edits stay local
                        } else {
                            build.reenqueue(drained);                 // other error → retry
                            build.setRelayFailing(true);
                        }
                    } finally {
                        build.setCallInFlight(false);
                    }
                });
    }

    /** Full save of a leased build — re-baselines the relay (clears its delta log, advances baseSeq). */
    public static void saveFull(SharedBuild build, Capture capture) {
        if (!SharedCarriageGate.sendsBack()) return;
        long now = System.currentTimeMillis();
        build.timing().startOver(now); // whatever waits is in this save too; a failed one is tried after the hold
        CapturedBlob blob = capture.full();
        if (blob == null) return;
        if (blob.base64().length() > MAX_BLOB_CHARS) {
            LOGGER.warn("[DungeonTrain] leased shared build id={} too large to re-baseline ({} chars).",
                    build.relayId(), blob.base64().length());
            build.clearRebaseline();
            return;
        }
        int baseSeq = build.currentSeq();
        List<VisitLog.Visitor> editors = takeEditors(build, blob);
        build.setCallInFlight(true);
        SharedCarriageClient.saveWithFuel(build.relayId(), build.leaseToken(), blob.base64(), blob.text(), baseSeq,
                        build.fuel(), blob.photos(), SharedCarriageMode.uploadMode(),
                        SharedCarriageClient.editorsJson(editors))
                .whenComplete((status, err) -> {
                    try {
                        if (!isSettled(status)) build.editors().putBack(editors);
                        if (status == CallStatus.OK) {
                            recordLanded(build, blob, now);
                            build.clearRebaseline();
                        } else if (status == CallStatus.FORBIDDEN || status == CallStatus.UNKNOWN) {
                            build.clearRelayLease();
                            build.clearRebaseline();
                        }
                        else build.setRelayFailing(true); // keep rebaseline set, retry next flush
                    } finally {
                        build.setCallInFlight(false);
                    }
                });
    }

    /** Whether an answer ends the matter: landed, or the lease is gone. Anything else is sent again later. */
    static boolean isSettled(CallStatus status) {
        return status == CallStatus.OK || status == CallStatus.FORBIDDEN || status == CallStatus.UNKNOWN;
    }

    /**
     * Who made the changes in {@code blob}, taken off the build. When nobody is known for them (an explosion,
     * a piston) and one player is online they are that player's; with more online nobody can be credited.
     */
    private static List<VisitLog.Visitor> takeEditors(SharedBuild build, CapturedBlob blob) {
        boolean decorChanged = !build.hasEntitySigBaseline() || blob.entitySig() != build.entitySig();
        List<VisitLog.Visitor> known = build.editors().take(decorChanged);
        if (known.isEmpty() && build.level() != null) {
            List<ServerPlayer> online = build.level().getServer().getPlayerList().getPlayers();
            if (online.size() == 1) known = List.of(VisitEvents.visitor(online.get(0)));
        }
        return known.stream().map(SharedUploadFlow::asAllowedNow).toList();
    }

    /** {@code who} without their name if they have taken their consent back since. */
    private static VisitLog.Visitor asAllowedNow(VisitLog.Visitor who) {
        boolean withdrawn = NetworkConsentMirror.isKnown(who.id()) && !NetworkConsentMirror.isGranted(who.id());
        return withdrawn ? new VisitLog.Visitor(who.id(), "") : who;
    }

    /**
     * Who a fresh build is credited to: the first player who changed it and may be named, else
     * {@code consenting}, somebody here who has agreed to uploads.
     */
    static VisitLog.Visitor creatorOf(SharedBuild build, ServerPlayer consenting) {
        return namedEditor(build).orElseGet(() -> VisitEvents.visitor(consenting));
    }

    static Optional<VisitLog.Visitor> namedEditor(SharedBuild build) {
        return build.editors().peek().stream().map(SharedUploadFlow::asAllowedNow)
                .filter(who -> !who.name().isEmpty()).findFirst();
    }

    /** The relay took {@code blob}: what it holds is now this build's uploaded state. */
    static void recordLanded(SharedBuild build, CapturedBlob blob, long now) {
        build.stampContact(now);
        build.setEntitySig(blob.entitySig());
        build.petsUploaded(blob.pets());
        build.setRelayFailing(false);
    }

    /** Keep an idle lease alive, attributed to the world's host. */
    public static void heartbeat(SharedBuild build) {
        if (!SharedCarriageGate.sendsBack()) return;
        build.setCallInFlight(true);
        long now = System.currentTimeMillis();
        JsonArray visits = build.visits().takeUnsent();
        SharedCarriagePool.Host host = SharedCarriagePool.host();
        SharedCarriageClient.heartbeat(build.relayId(), build.leaseToken(),
                        host.uuid(), host.name(), build.fuel(), build.nameId(),
                        SharedCarriageMode.uploadMode(), visits)
                .whenComplete((status, err) -> {
                    try {
                        if (status != CallStatus.OK) build.visits().putBack(visits);
                        build.setRelayFailing(status != CallStatus.OK);
                        if (status == CallStatus.OK) build.stampContact(now);
                        else if (status == CallStatus.FORBIDDEN || status == CallStatus.UNKNOWN) build.clearRelayLease();
                    } finally {
                        build.setCallInFlight(false);
                    }
                });
    }

    /**
     * Cut {@code build} loose from the relay, in a world that sends nothing back
     * ({@link SharedCarriageGate#sendsBack}). A borrowed one goes back as it was lent, so other worlds can have
     * it; its copy stays standing here. One made here is never uploaded.
     */
    static void keepHere(SharedBuild build) {
        keepHere(build, (id, token) -> {
            SharedCarriageClient.returnLease(id, token, null, null, 0);
            LOGGER.info("[DungeonTrain] Shared build id={} handed back unchanged: this world sends nothing back.", id);
        });
    }

    static void keepHere(SharedBuild build, BiConsumer<Integer, String> giveBack) {
        if (build.isDetached() && !build.isOnRelay()) return;
        Integer id = build.relayId();
        String token = build.leaseToken();
        build.clearRelayLease();
        if (id != null && token != null) giveBack.accept(id, token);
    }

    /**
     * Final flush + lease return for a build about to go away. Marks it culled first, so nothing new
     * is queued or POSTed; then, when {@code allowCapture} and edits are still un-flushed, captures the
     * whole build SYNCHRONOUSLY (the blocks may be about to be destroyed) and hands the lease back
     * with those final blocks. A build that was never uploaded has nothing to return. Returns
     * whether a full capture was taken, for per-pass capping.
     */
    public static boolean finalFlushAndReturn(SharedBuild build, Capture capture, boolean allowCapture) {
        build.markCulled();
        if (!SharedCarriageGate.sendsBack()) {
            keepHere(build);
            return false;
        }
        Integer id = build.relayId();
        String token = build.leaseToken();
        if (id == null || token == null) return false;
        String blocks = null, text = null;
        JsonArray photos = null;
        JsonArray editors = null;
        int baseSeq = build.currentSeq();
        boolean captured = false;
        if (allowCapture && build.hasPending()) { // else the streamed deltas already reflect every edit
            CapturedBlob blob = capture.full();
            if (blob != null && blob.base64().length() <= MAX_BLOB_CHARS) {
                blocks = blob.base64();
                text = blob.text();
                photos = blob.photos();
                editors = SharedCarriageClient.editorsJson(takeEditors(build, blob));
                // No answer is waited for, this being the build's last call. So the pets in it count as sent
                // only while the relay has been answering; otherwise they stay here with their owner.
                if (!build.isRelayFailing()) build.petsUploaded(blob.pets());
                captured = true;
            }
        }
        SharedCarriageClient.returnLease(id, token, blocks, text, baseSeq, build.fuel(), photos,
                SharedCarriageMode.uploadMode(), build.visits().takeUnsent(), editors);
        return captured;
    }
}
