package games.brennan.dungeontrain.net.relay;

import games.brennan.dungeontrain.builder.relay.BuilderProfileCap;
import com.google.gson.JsonArray;
import games.brennan.dungeontrain.train.CarriageBlockSnapshot;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.builder.relay.ReviewTally;
import games.brennan.dungeontrain.builder.relay.SubmitNote;
import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.editor.review.ReviewVote;
import games.brennan.dungeontrain.editor.TemplateLootPrefabs;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * HTTP client for the relay's shared-carriage endpoints ({@code /carriages/*}). Unlike the durable
 * {@link RelayOutbox} (which discards the response body), a submit/lease must READ back the
 * relay-assigned {@code id} + lease {@code token}, so this uses its own async HTTP/1.1 client like
 * {@link games.brennan.dungeontrain.narrative.SharedBookPool}. All calls are best-effort and no-throw;
 * failures resolve to an empty/ERROR result so the caller (the events tick) can retry next cycle.
 */
public final class SharedCarriageClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1) // relay is HTTP/1.1 (bare Node); avoid h2c
            .connectTimeout(Duration.ofSeconds(8))
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    /** Cap on a relay-supplied contributor name before it reaches chat (the relay's own cap is 64). */
    private static final int MAX_NAME_CHARS = 32;

    /**
     * Stable per-process token identifying THIS world/server as a lease holder to the relay (the
     * {@code world} field). One per JVM lifetime — a restart is a new holder, and the relay's TTL frees
     * any leases the old process didn't return.
     */
    public static final String WORLD = UUID.randomUUID().toString();

    private SharedCarriageClient() {}

    /**
     * Outcome of a save/heartbeat/return call.
     *
     * <p>{@link #TIMEOUT} is only ever produced by {@link #fetchBuild}: it is the one call where the
     * clock running out means something different to the caller than a refused connection or a
     * 5xx — "the relay is slow, press Load again" rather than "the relay is down". Everything else
     * folds a timeout into {@link #ERROR} as it always has.</p>
     */
    public enum CallStatus { OK, FORBIDDEN, UNKNOWN, ERROR, TIMEOUT }

    /**
     * How hard {@link #fetchBuild} tries before giving up.
     *
     * <p>{@link #QUICK} is one attempt within {@link #REQUEST_TIMEOUT} — the budget every other relay
     * call has, sized for the in-play heartbeat cadence. Right for a preview tile, which has its own
     * ask-again-later loop and of which seven may be in flight at once.</p>
     *
     * <p>{@link #PATIENT} is for a deliberate press of Load: a bigger first budget, and one more try
     * after a transport failure. A fetch pulls a whole blocks blob (50–90 KB for a portal room) from
     * a relay whose quiet-moment round trip is already a couple of seconds, so a flat 10 s dies under
     * modest load — which is exactly when a player has just pressed a button and will wait. Safe to
     * retry because {@code /carriages/fetch} is a read: no lease taken, nothing written, so a
     * duplicate is harmless. Do not lend this to {@code claim} or {@code submit}, which are not.</p>
     */
    public enum FetchPatience {
        QUICK(List.of(REQUEST_TIMEOUT), Duration.ZERO),
        PATIENT(List.of(Duration.ofSeconds(20), Duration.ofSeconds(30)), Duration.ofSeconds(1));

        final List<Duration> budgets;
        final Duration pause;

        FetchPatience(List<Duration> budgets, Duration pause) {
            this.budgets = budgets;
            this.pause = pause;
        }
    }

    /** A relay lease handle: the row id + lease token (token may be null on a dedupe we couldn't claim). */
    public record LeaseResult(int id, String token, boolean deduped) {}

    /** One opaque delta from a lease: its {@code seq} + the base64 {@code cells} blob to fold. */
    public record DeltaRec(int seq, String cells) {}

    /**
     * Who made a leased carriage: its original builder plus the most recent distinct editors, newest
     * first. Display names only — the relay resolves these, because a contributor's uuid was authored in
     * a world this server has never seen and could never be looked up locally.
     *
     * <p>{@code editors} names at most 5 people, but {@code editorCount} counts every distinct editor
     * (including any whose name predates name capture), so "and N more" never overstates the list.
     * Everything may be blank/empty: a carriage stored before contributor names existed has nothing to
     * credit, and {@link #EMPTY} is what an older relay's lease response yields.
     */
    public record Credits(String creator, List<String> editors, int editorCount) {
        public static final Credits EMPTY = new Credits("", List.of(), 0);

        /** True when there is at least one name worth showing the player. */
        public boolean hasAny() {
            return !creator.isEmpty() || !editors.isEmpty();
        }
    }

    /**
     * Who died aboard a leased carriage: the most recent distinct travellers, newest first, plus the
     * lifetime total. Display names only, resolved relay-side for the same reason {@link Credits} are —
     * these deaths happened in worlds this server has never seen.
     *
     * <p>{@code names} holds at most 5, while {@code total} counts every death, including those by a
     * player who never granted network consent and so has no name to show. A carriage nobody has died
     * in yields {@link #EMPTY}, and so does an older relay's lease response — in both cases the game
     * shows no death line at all.</p>
     */
    public record Deaths(List<String> names, int total) {
        public static final Deaths EMPTY = new Deaths(List.of(), 0);

        /** True when at least one death is worth telling the player about. */
        public boolean hasAny() {
            return total > 0;
        }
    }

    /**
     * One community photo a leased build holds, as the relay lists it: its id, the upload key it was
     * held by (a photographer's own print, matched on the key its print carries), who took it, and its
     * view counts. A count the relay did not send is -1.
     */
    public record LeasePhoto(int id, String key, String author, int viewsLeft, int views, int maxViews,
                             int tributes, String image) {
        /** A lease photo with no CDN URL (an older relay, or a picture not mirrored yet). */
        public LeasePhoto(int id, String key, String author, int viewsLeft, int views, int maxViews, int tributes) {
            this(id, key, author, viewsLeft, views, maxViews, tributes, "");
        }

        public LeasePhoto {
            if (image == null) image = "";
            if (key == null) key = "";
            if (author == null) author = "";
        }
    }

    /**
     * A leased pooled carriage: id + token + its base blocks blob + dims, plus the delta log to fold on
     * top ({@code baseSeq} is the relay drop-watermark; the mod applies deltas with {@code seq > baseSeq}
     * in seq order). See {@code CarriageBlockSnapshot.applyDeltaCells}.
     *
     * <p>{@code owner} is the build's author uuid as the relay recorded it at submit (empty when the
     * relay didn't report one). It lets the spawn path tell a player "you built this" even when the
     * lease came from the ordinary unfiltered pool. {@code credits} is who built and changed it, by
     * display name, for the on-enter credit line, and {@code deaths} is who died aboard it, for the
     * line after that.</p>
     *
     * <p>{@code nameId} is the build's name id: its carriage id from the world it was first built in,
     * the same in every world. Empty when the relay has none yet (a build stored before name ids, or a
     * relay too old to keep one); the leasing world then sends its own.</p>
     *
     * <p>{@code photos} is the community photos the build holds, as the relay knows them — how a
     * leasing world finds the picture for a photo it was never handed ({@code CarriagePhotos.adopt}).
     * Empty from a relay too old to keep them.</p>
     */
    public record PoolLease(int id, String token, String blocks, int l, int h, int w,
                            int baseSeq, List<DeltaRec> deltas, String owner, Credits credits,
                            Deaths deaths, String kind, String subKind, int fuel, String originBlocks,
                            String nameId, List<LeasePhoto> photos) {

        /** The relay's name for a whole carriage — what every lease was before rooms could drift. */
        public static final String KIND_CARRIAGE = "carriage";
        /** The relay's name for a dimensional carriage's room. */
        public static final String KIND_PORTAL_ROOM = "portal_room";
        /** The relay's name for a drifting Group carriage — one build spanning a whole group. */
        public static final String KIND_CARRIAGE_GROUP = "carriage_group";

        public PoolLease {
            // A relay older than the kind field says nothing, and the only thing it can have served is
            // a carriage — the SQL literal saw to that.
            if (kind == null || kind.isEmpty()) kind = KIND_CARRIAGE;
            if (subKind == null) subKind = "";
            // -1: the relay has no count (built before engines, or a relay too old to keep one).
            if (fuel < 0) fuel = -1;
            if (originBlocks == null) originBlocks = "";
            if (nameId == null) nameId = "";
            photos = photos == null ? List.of() : List.copyOf(photos);
        }

        /** The shape this record had before a lease listed the build's photos. */
        public PoolLease(int id, String token, String blocks, int l, int h, int w,
                         int baseSeq, List<DeltaRec> deltas, String owner, Credits credits,
                         Deaths deaths, String kind, String subKind, int fuel, String originBlocks,
                         String nameId) {
            this(id, token, blocks, l, h, w, baseSeq, deltas, owner, credits, deaths, kind, subKind, fuel,
                    originBlocks, nameId, List.of());
        }

        /** The shape this record had before the relay kept a name id. */
        public PoolLease(int id, String token, String blocks, int l, int h, int w,
                         int baseSeq, List<DeltaRec> deltas, String owner, Credits credits,
                         Deaths deaths, String kind, String subKind, int fuel, String originBlocks) {
            this(id, token, blocks, l, h, w, baseSeq, deltas, owner, credits, deaths, kind, subKind, fuel,
                    originBlocks, "");
        }

        /** The shape this record had before the relay kept an engine's fuel. */
        public PoolLease(int id, String token, String blocks, int l, int h, int w,
                         int baseSeq, List<DeltaRec> deltas, String owner, Credits credits,
                         Deaths deaths, String kind, String subKind) {
            this(id, token, blocks, l, h, w, baseSeq, deltas, owner, credits, deaths, kind, subKind, -1, "");
        }

        /** The shape this record had before a lease could name its kind. */
        public PoolLease(int id, String token, String blocks, int l, int h, int w,
                         int baseSeq, List<DeltaRec> deltas, String owner, Credits credits,
                         Deaths deaths) {
            this(id, token, blocks, l, h, w, baseSeq, deltas, owner, credits, deaths, KIND_CARRIAGE, "");
        }

        /** True when the relay served a dimensional carriage's room rather than a carriage. */
        public boolean isRoom() {
            return KIND_PORTAL_ROOM.equals(kind);
        }

        /** True when the relay served a drifting Group carriage rather than a one-carriage build. */
        public boolean isGroup() {
            return KIND_CARRIAGE_GROUP.equals(kind);
        }
    }

    /** Outcome of a delta POST: transport status + whether the holder should re-baseline (soft/hard). */
    public record DeltaResult(CallStatus status, boolean compactNeeded, boolean mustCompact) {}

    // ---- submit (upload a fresh build; auto-leased back to us) ----

    public static CompletableFuture<Optional<LeaseResult>> submit(String ownerUuid, String ownerName,
                                                                  String blocksBase64,
                                                                  int l, int h, int w, String text, String stage,
                                                                  String mode) {
        return submit(ownerUuid, ownerName, blocksBase64, l, h, w, text, stage, mode, null, null);
    }

    /**
     * {@link #submit} naming what shape the build is. {@code kind} is {@link PoolLease#KIND_CARRIAGE}
     * or {@link PoolLease#KIND_PORTAL_ROOM}; {@code subKind} is a room's template name, which is what
     * a room lease later matches on — a room is only ever served back into the same room. Null for
     * either sends nothing, which the relay reads as a carriage.
     */
    public static CompletableFuture<Optional<LeaseResult>> submit(String ownerUuid, String ownerName,
                                                                  String blocksBase64,
                                                                  int l, int h, int w, String text, String stage,
                                                                  String mode, String kind, String subKind) {
        return submit(ownerUuid, ownerName, blocksBase64, l, h, w, text, stage, mode, kind, subKind, null);
    }

    /** As above, carrying the build's {@code nameId} (see {@link PoolLease#nameId}); null or empty sends nothing. */
    public static CompletableFuture<Optional<LeaseResult>> submit(String ownerUuid, String ownerName,
                                                                  String blocksBase64,
                                                                  int l, int h, int w, String text, String stage,
                                                                  String mode, String kind, String subKind,
                                                                  String nameId) {
        return submit(ownerUuid, ownerName, blocksBase64, l, h, w, text, stage, mode, kind, subKind, nameId, null);
    }

    /** As above, carrying the community {@code photos} the build holds (null says nothing). */
    public static CompletableFuture<Optional<LeaseResult>> submit(String ownerUuid, String ownerName,
                                                                  String blocksBase64,
                                                                  int l, int h, int w, String text, String stage,
                                                                  String mode, String kind, String subKind,
                                                                  String nameId, JsonArray photos) {
        JsonObject body = new JsonObject();
        if (kind != null && !kind.isEmpty()) body.addProperty("kind", kind);
        if (subKind != null && !subKind.isEmpty()) body.addProperty("subKind", subKind);
        body.addProperty("uuid", ownerUuid == null ? "" : ownerUuid);
        // The builder's name, so other worlds can credit them by name rather than an unresolvable uuid.
        // Only ever sent for a player who has granted network consent (see SharedCarriageGate).
        if (ownerName != null && !ownerName.isEmpty()) body.addProperty("name", ownerName);
        body.addProperty("world", WORLD);
        body.addProperty("blocks", blocksBase64);
        body.add("dims", dims(l, h, w));
        if (text != null && !text.isEmpty()) body.addProperty("text", text);
        // The stage this build was authored in — the relay pools it there, and refuses to lease a
        // carriage that has no stage at all.
        if (stage != null && !stage.isEmpty()) body.addProperty("stage", stage);
        // Which pool it joins. Free Play builds and normal builds never mix; the relay defaults an
        // absent mode to normal, so this is sent whenever we know it.
        if (mode != null && !mode.isEmpty()) body.addProperty("mode", mode);
        addNameId(body, nameId);
        addPhotos(body, photos);
        return postBlocks("/carriages/submit", body, blocksBase64).thenApply(resp -> {
            JsonObject o = okJson(resp);
            if (o == null || !o.has("id")) return Optional.empty();
            String token = o.has("token") && !o.get("token").isJsonNull() ? o.get("token").getAsString() : null;
            boolean deduped = o.has("deduped") && o.get("deduped").getAsBoolean();
            return Optional.of(new LeaseResult(o.get("id").getAsInt(), token, deduped));
        });
    }

    // ---- Train Builder profiles (upload / list / publish / claim) ----

    /**
     * One of this player's builds as the relay lists it — metadata only, no blocks. The mirror of the
     * relay's {@code listByOwner} row, minus the fields nothing in game reads.
     *
     * @param visibility {@code published} once it has been submitted to the train, else {@code profile}
     * @param flag       the moderation verdict; a flagged build is withheld from the pool however
     *                   published it is, which is the only way the player can be told why theirs
     *                   isn't turning up
     * @param review     where it stands in the operator's submission queue — a SECOND axis, see
     *                   {@link games.brennan.dungeontrain.builder.relay.BuilderReviewState}. Empty
     *                   from a relay that predates the queue, which reads as never-submitted.
     * @param templateCopy whether the relay recognises it as an unmodified copy of a template the
     *                   mod ships — a stock part opened and saved, not something the player made.
     *                   The relay only ever lists these to their owner (and leaves them out of every
     *                   count), so the flag exists for the owner's own screen to say why the tile
     *                   is not a build. False from a relay that predates the fingerprint table.
     * @param reviews    what other players voted and said while it waits for approval. Only
     *                   {@code /carriages/mine} answers it; empty everywhere else.
     */
    public record ProfileBuild(int id, String kind, String subKind, String buildName, String visibility,
                               String source, String stage, String flag, String review, int l, int h, int w,
                               int changeCount, long updatedTs,
                               boolean favourite, String ownerUuid, String ownerName,
                               boolean templateCopy, SubmitNote note, String reviewComment,
                               String reviewVersion, String reviewVersionOp, long blocksChars,
                               ReviewTally reviews) {
        public ProfileBuild {
            reviews = reviews == null ? ReviewTally.EMPTY : reviews;
            note = note == null ? SubmitNote.EMPTY : note;
            reviewComment = reviewComment == null ? "" : reviewComment;
            reviewVersion = reviewVersion == null ? "" : reviewVersion;
            reviewVersionOp = reviewVersionOp == null ? "" : reviewVersionOp;
            blocksChars = Math.max(0L, blocksChars);
        }

        /** A row nobody has reviewed: every listing before Review Builds, and every one but a profile's. */
        public ProfileBuild(int id, String kind, String subKind, String buildName, String visibility,
                            String source, String stage, String flag, String review, int l, int h, int w,
                            int changeCount, long updatedTs, boolean favourite, String ownerUuid,
                            String ownerName, boolean templateCopy, SubmitNote note, String reviewComment,
                            String reviewVersion, String reviewVersionOp, long blocksChars) {
            this(id, kind, subKind, buildName, visibility, source, stage, flag, review, l, h, w, changeCount,
                    updatedTs, favourite, ownerUuid, ownerName, templateCopy, note, reviewComment,
                    reviewVersion, reviewVersionOp, blocksChars, ReviewTally.EMPTY);
        }

        /** A row without its stored size — what every listing carried before {@code blocksChars} was read. */
        public ProfileBuild(int id, String kind, String subKind, String buildName, String visibility,
                            String source, String stage, String flag, String review, int l, int h, int w,
                            int changeCount, long updatedTs, boolean favourite, String ownerUuid,
                            String ownerName, boolean templateCopy, SubmitNote note, String reviewComment,
                            String reviewVersion, String reviewVersionOp) {
            this(id, kind, subKind, buildName, visibility, source, stage, flag, review, l, h, w, changeCount,
                    updatedTs, favourite, ownerUuid, ownerName, templateCopy, note, reviewComment,
                    reviewVersion, reviewVersionOp, 0L);
        }

        /** A row with a comment but no resubmit rule. */
        public ProfileBuild(int id, String kind, String subKind, String buildName, String visibility,
                            String source, String stage, String flag, String review, int l, int h, int w,
                            int changeCount, long updatedTs, boolean favourite, String ownerUuid,
                            String ownerName, boolean templateCopy, SubmitNote note, String reviewComment) {
            this(id, kind, subKind, buildName, visibility, source, stage, flag, review, l, h, w, changeCount,
                    updatedTs, favourite, ownerUuid, ownerName, templateCopy, note, reviewComment, "", "");
        }

        /** A row with answers but no reviewer's comment — what every listing carried before the comment. */
        public ProfileBuild(int id, String kind, String subKind, String buildName, String visibility,
                            String source, String stage, String flag, String review, int l, int h, int w,
                            int changeCount, long updatedTs, boolean favourite, String ownerUuid,
                            String ownerName, boolean templateCopy, SubmitNote note) {
            this(id, kind, subKind, buildName, visibility, source, stage, flag, review, l, h, w, changeCount,
                    updatedTs, favourite, ownerUuid, ownerName, templateCopy, note, "");
        }

        /** A row with no submission answers — every listing but {@code /carriages/mine}. */
        public ProfileBuild(int id, String kind, String subKind, String buildName, String visibility,
                            String source, String stage, String flag, String review, int l, int h, int w,
                            int changeCount, long updatedTs, boolean favourite, String ownerUuid,
                            String ownerName, boolean templateCopy) {
            this(id, kind, subKind, buildName, visibility, source, stage, flag, review, l, h, w, changeCount,
                    updatedTs, favourite, ownerUuid, ownerName, templateCopy, SubmitNote.EMPTY);
        }
    }

    /**
     * Upload a Train Builder save. {@code visibility} is {@code profile} for a build that is only in
     * its author's profile so far; {@code kind}/{@code subKind}/{@code buildName} say which template it
     * is, so a later save of the same template updates this row instead of making a second one.
     *
     * <p>Resolves to the relay's {@code (id, token, secret)}. The <b>secret</b> is the durable owner
     * capability and is issued exactly once, here — {@link games.brennan.dungeontrain.builder.relay.BuilderRelayBuilds}
     * persists it, because nothing can re-derive it and without it the build can never be published or
     * claimed back.</p>
     */
    public static CompletableFuture<Optional<BuildUpload>> submitBuild(String ownerUuid, String ownerName,
                                                                       String blocksBase64, int l, int h, int w,
                                                                       String text, String stage, String mode,
                                                                       String kind, String subKind, String buildName,
                                                                       String visibility, String sidecars) {
        return submitBuild(ownerUuid, ownerName, blocksBase64, l, h, w, text, stage, mode, kind, subKind,
                buildName, visibility, sidecars, null);
    }

    /**
     * As above, carrying the loot prefabs the build's chests link to as well.
     *
     * @param lootPrefabs the document from {@code TemplateLootPrefabs.collect}; null or empty says
     *                    nothing, and the relay leaves the build's prefab links as they were
     */
    public static CompletableFuture<Optional<BuildUpload>> submitBuild(String ownerUuid, String ownerName,
                                                                       String blocksBase64, int l, int h, int w,
                                                                       String text, String stage, String mode,
                                                                       String kind, String subKind, String buildName,
                                                                       String visibility, String sidecars,
                                                                       String lootPrefabs) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", ownerUuid == null ? "" : ownerUuid);
        if (ownerName != null && !ownerName.isEmpty()) body.addProperty("name", ownerName);
        body.addProperty("world", WORLD);
        body.addProperty("blocks", blocksBase64);
        body.add("dims", dims(l, h, w));
        if (text != null && !text.isEmpty()) body.addProperty("text", text);
        if (stage != null && !stage.isEmpty()) body.addProperty("stage", stage);
        if (mode != null && !mode.isEmpty()) body.addProperty("mode", mode);
        // Everything about the template that is not its blocks — variant lists, part assignments,
        // contents allow-lists, weights (a portal room's door position among them). Opaque to the
        // relay, which stores and returns it verbatim.
        if (sidecars != null && !sidecars.isEmpty()) body.addProperty("sidecars", sidecars);
        addLootPrefabs(body, lootPrefabs);
        body.addProperty("kind", kind == null ? "" : kind);
        if (subKind != null && !subKind.isEmpty()) body.addProperty("subKind", subKind);
        if (buildName != null && !buildName.isEmpty()) body.addProperty("buildName", buildName);
        body.addProperty("visibility", visibility == null ? "" : visibility);
        // What made it. The relay keeps builder uploads and in-play captures in separate dedupe scopes,
        // so an identical blob never collapses one into the other.
        body.addProperty("source", "builder");
        return postBlocks("/carriages/submit", body, blocksBase64).thenApply(resp -> {
            JsonObject o = okJson(resp);
            if (o == null || !o.has("id")) {
                logFailure("/carriages/submit", resp);
                return Optional.empty();
            }
            return Optional.of(new BuildUpload(o.get("id").getAsInt(), str(o, "token"), str(o, "secret"),
                    o.has("deduped") && o.get("deduped").getAsBoolean()));
        });
    }

    /** What a build upload got back: the relay's id, the lease token, and the durable owner secret. */
    public record BuildUpload(int id, String token, String secret, boolean deduped) {}

    /**
     * Every build the relay holds for {@code ownerUuid} — what the builder's My Builds screen lists.
     *
     * <p>Resolves to {@code null} when the relay could not be reached or its answer was unusable, and to
     * an empty list when this player simply has no builds. The screen says different things about those
     * two, so they must not collapse into one another.</p>
     */
    public static CompletableFuture<List<ProfileBuild>> listMine(String ownerUuid) {
        return listMine(ownerUuid, RelayTarget.dev());
    }

    /** As above against a named relay — the live toggle's path. */
    public static CompletableFuture<List<ProfileBuild>> listMine(String ownerUuid, String baseUrl) {
        return listMine(ownerUuid, ownerUuid, baseUrl);
    }

    /**
     * As above, saying separately WHOSE builds to list and WHOSE stars to stamp on them.
     *
     * <p>The two are the same player almost always, and differ on the one path that matters: a dev
     * build looking at somebody else's profile, where the builds are theirs and the stars on them are
     * still the viewer's own. Passing the owner for both — which the two-argument overload does — is
     * what reading your own profile means.</p>
     */
    public static CompletableFuture<List<ProfileBuild>> listMine(String ownerUuid, String viewerUuid,
                                                                 String baseUrl) {
        return listMineWithCap(ownerUuid, viewerUuid, baseUrl).thenApply(mine -> mine == null ? null : mine.builds());
    }

    /**
     * A profile listing together with how many unpublished builds its owner may keep.
     *
     * @param cap the relay's {@code cap} for this owner — the shared default for most players, a
     *            per-player exception for a few (the dev client's {@code Dev}). A relay that predates
     *            the field answers without it, and {@link BuilderProfileCap#DEFAULT_PROFILE_BUILDS}
     *            stands in, which is exactly what the mod assumed before the relay reported one.
     */
    public record Mine(List<ProfileBuild> builds, int cap) {}

    /** {@link #listMine(String, String, String)}, keeping the owner's cap the relay reports beside it. */
    public static CompletableFuture<Mine> listMineWithCap(String ownerUuid, String viewerUuid, String baseUrl) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", ownerUuid == null ? "" : ownerUuid);
        body.addProperty("viewer", viewerUuid == null ? "" : viewerUuid);
        return post(baseUrl, "/carriages/mine", body).thenApply(resp -> parseMine(okJson(resp)));
    }

    /** The {@code /carriages/mine} reply, or {@code null} when it is unusable. Package-private for tests. */
    static Mine parseMine(JsonObject o) {
        if (o == null || !o.has("carriages") || !o.get("carriages").isJsonArray()) return null;
        List<ProfileBuild> out = new java.util.ArrayList<>();
        for (JsonElement el : o.getAsJsonArray("carriages")) {
            if (!el.isJsonObject()) continue;
            JsonObject r = el.getAsJsonObject();
            if (!r.has("id")) continue;
            out.add(parseBuild(r));
        }
        int cap = o.has("cap") && o.get("cap").isJsonPrimitive() && o.get("cap").getAsJsonPrimitive().isNumber()
                ? o.get("cap").getAsInt() : 0;
        return new Mine(List.copyOf(out), cap > 0 ? cap : BuilderProfileCap.DEFAULT_PROFILE_BUILDS);
    }

    /**
     * One build row as every listing spells it — {@code /carriages/mine} and {@code /carriages/favourites}
     * answer in the same shape, so they are parsed by the same code and cannot drift apart.
     *
     * <p>{@code ownerUuid}/{@code ownerName} are redundant on a profile listing, where every build has
     * the same author, and load-bearing on a favourites listing, which spans owners and has to caption
     * each tile with whose work it is.</p>
     */
    private static ProfileBuild parseBuild(JsonObject r) {
        JsonObject d = r.has("dims") && r.get("dims").isJsonObject() ? r.getAsJsonObject("dims") : null;
        return new ProfileBuild(r.get("id").getAsInt(), str(r, "kind"), str(r, "subKind"),
                str(r, "buildName"), str(r, "visibility"), str(r, "source"), str(r, "stage"),
                str(r, "flag"), str(r, "review"), intOf(d, "l"), intOf(d, "h"), intOf(d, "w"),
                intOf(r, "changeCount"), longOf(r, "updatedTs"),
                r.has("favourite") && r.get("favourite").getAsBoolean(),
                str(r, "ownerUuid"), str(r, "ownerName"),
                r.has("templateCopy") && r.get("templateCopy").isJsonPrimitive()
                        && r.get("templateCopy").getAsJsonPrimitive().isBoolean()
                        && r.get("templateCopy").getAsBoolean(),
                noteOf(r), str(r, "reviewComment"), str(r, "reviewVersion"), str(r, "reviewVersionOp"),
                longOf(r, "blocksChars"), CarriageReviewJson.tally(r));
    }

    /**
     * The author's Submit for Review answers on a row, as {@code /carriages/mine} spells them:
     * {@code submitNote: {redstone?, loot?, notes?}} or null. Anything else — absent, null, a bare
     * string — is no answers rather than a failed row. Package-private for tests.
     */
    static SubmitNote noteOf(JsonObject r) {
        if (r == null || !r.has("submitNote") || !r.get("submitNote").isJsonObject()) return SubmitNote.EMPTY;
        JsonObject n = r.getAsJsonObject("submitNote");
        return new SubmitNote(str(n, "redstone"), str(n, "loot"), str(n, "notes"));
    }

    /** One builder the relay knows, as a creator search names them. */
    public record Creator(String uuid, String name, int builds) {}

    /**
     * Builders whose display name (or uuid) contains {@code query} — the name→uuid step that lets a
     * dev build look at somebody else's builds through {@link #listMine}.
     *
     * <p>The relay answers this on the DEV cap only, so on a release build it comes back {@code null}
     * exactly as an unreachable relay does. That is deliberate and not worth distinguishing in game:
     * nothing on a release build asks in the first place.</p>
     *
     * <p>{@code null} on an unreachable or unusable answer, an empty list when nobody matched — the
     * same two-answer convention {@link #listMine} follows.</p>
     */
    public static CompletableFuture<List<Creator>> searchCreators(String query, int limit) {
        return searchCreators(query, limit, false);
    }

    /**
     * As above, against the live pool when {@code useLive}.
     *
     * <p>A different route, not just a different base URL: the relay answers the search on the dev cap
     * alone, so the live one goes through the operator route and the admin secret this machine holds
     * ({@link RelayTarget#adminSearchBase()}). No admin URL configured resolves to {@code null} — the
     * same "could not search" the screen shows for an unreachable relay, which is what it is.</p>
     */
    public static CompletableFuture<List<Creator>> searchCreators(String query, int limit, boolean useLive) {
        String q = query == null ? "" : query;
        if (useLive) {
            String admin = RelayTarget.adminSearchBase();
            if (admin.isEmpty()) return CompletableFuture.completedFuture(null);
            String url = admin + "/carriages/creators?cap=live&q=" + urlEncode(q)
                    + (limit > 0 ? "&limit=" + limit : "");
            return get(url).thenApply(SharedCarriageClient::parseCreators);
        }
        JsonObject body = new JsonObject();
        body.addProperty("q", q);
        if (limit > 0) body.addProperty("limit", limit);
        return post("/carriages/creators", body).thenApply(SharedCarriageClient::parseCreators);
    }

    /**
     * Every builder-authored build in a pool, newest first — what the browser's <b>All builders</b>
     * lists, across owners rather than within one profile.
     *
     * <p>The operator's listing rather than a new endpoint: {@code GET /<admin>/carriages} already
     * answers with every row, metadata only, in the same shape {@link #listMine} does — so the rows
     * come back through {@link #parseBuild} and cannot drift from the ones a profile shows. Admin cap
     * only, like {@link #searchCreators}, and {@code null} without an admin URL for the same reason:
     * no shipped jar carries the secret that reaches it.</p>
     *
     * <p>Three narrowings applied here rather than left to the screen. Rows authored in ordinary PLAY
     * are dropped — a shared carriage picked up by a train is not a builder's submission, and a pool
     * is mostly those. So are unmodified copies of the templates this mod ships ({@code templateCopy},
     * which the operator's listing flags rather than omits): a stock part somebody opened and saved
     * is not a build of theirs, and the relay's own builder search leaves those out for the same
     * reason. What survives is trimmed to {@code limit}, because the endpoint takes no limit
     * of its own and the packet that carries the answer holds 512 rows: trimming late would mean the
     * newest builds silently falling off the end of the wire.</p>
     *
     * <p>It is a big answer — the live pool was 7,989 rows / 6.6 MB on 2026-09-05, of which 552 were
     * builder rows — so this is asked on a press rather than on a timer, and only ever by an operator
     * build.</p>
     *
     * <p>{@code null} on an unreachable or unusable answer, empty when the pool holds nothing — the
     * same two-answer convention every listing here follows.</p>
     */
    public static CompletableFuture<List<ProfileBuild>> listAll(boolean useLive, int limit) {
        return listAll(useLive, limit, false);
    }

    /**
     * As {@link #listAll(boolean, int)}, narrowed on the relay: builder rows that are not stock
     * copies, and with {@code pendingOnly} just the submission queue (submitted / resubmit). A relay
     * older than 0.244.86 ignores the query and answers the whole pool, which the same filters below
     * then narrow here — so the answer is the same either way, only the download differs.
     */
    public static CompletableFuture<List<ProfileBuild>> listAll(boolean useLive, int limit, boolean pendingOnly) {
        String admin = RelayTarget.adminSearchBase();
        if (admin.isEmpty()) return CompletableFuture.completedFuture(null);
        String url = admin + "/carriages?cap=" + (useLive ? "live" : "dev")
            + "&source=" + SOURCE_BUILDER + "&templateCopy=0" + (pendingOnly ? "&review=pending" : "");
        return get(url, POOL_TIMEOUT).thenApply(resp -> {
            JsonObject o = okJson(resp);
            if (o == null || !o.has("carriages") || !o.get("carriages").isJsonArray()) return null;
            List<ProfileBuild> out = new java.util.ArrayList<>();
            for (JsonElement el : o.getAsJsonArray("carriages")) {
                if (!el.isJsonObject()) continue;
                JsonObject r = el.getAsJsonObject();
                if (!r.has("id")) continue;
                ProfileBuild build = parseBuild(r);
                if (SOURCE_PLAY.equals(build.source()) || build.templateCopy()) continue;
                if (pendingOnly && !games.brennan.dungeontrain.builder.relay.BuilderReviewState.isPending(build.review())) continue;
                out.add(build);
            }
            out.sort((a, b) -> Long.compare(b.updatedTs(), a.updatedTs()));
            return List.copyOf(limit > 0 && out.size() > limit ? out.subList(0, limit) : out);
        });
    }

    /** What the relay calls a row uploaded by ordinary play rather than by the Train Builder. */
    private static final String SOURCE_PLAY = "play";
    /** And one saved from the Train Builder — the only rows the pooled browser lists. */
    private static final String SOURCE_BUILDER = "builder";

    /** One reconstructable frame of a build's history: a full snapshot and the deltas since it. */
    public record HistoryFrame(int seq, int baseSeq, String base, List<String> deltas) {}

    /**
     * The seqs at which a build's change history was recorded, oldest first — the relay's admin
     * scrubber index, metadata only. Empty when there is none; null when it could not be asked.
     *
     * <p>Admin cap only, like {@link #searchCreators}: the history is the operator's view of how a
     * build came to be, and a release build has no admin URL to ask with.</p>
     */
    public static CompletableFuture<List<Integer>> historyIndex(int id, boolean useLive) {
        String admin = RelayTarget.adminSearchBase();
        if (admin.isEmpty()) return CompletableFuture.completedFuture(null);
        String url = admin + "/carriages/" + id + "/history?cap=" + (useLive ? "live" : "dev");
        return get(url).thenApply(resp -> {
            JsonObject o = okJson(resp);
            if (o == null || !o.has("history") || !o.get("history").isJsonArray()) return null;
            List<Integer> out = new java.util.ArrayList<>();
            for (JsonElement el : o.getAsJsonArray("history")) {
                if (el.isJsonObject() && el.getAsJsonObject().has("seq")) {
                    out.add(el.getAsJsonObject().get("seq").getAsInt());
                }
            }
            return List.copyOf(out);
        });
    }

    /** The build as it stood at {@code seq}: newest full snapshot at or before it, and the deltas up to it. */
    public static CompletableFuture<HistoryFrame> historyFrame(int id, int seq, boolean useLive) {
        String admin = RelayTarget.adminSearchBase();
        if (admin.isEmpty()) return CompletableFuture.completedFuture(null);
        String url = admin + "/carriages/" + id + "/history/" + seq + "?cap=" + (useLive ? "live" : "dev");
        return get(url).thenApply(resp -> {
            JsonObject o = okJson(resp);
            if (o == null || !o.has("frame") || !o.get("frame").isJsonObject()) return null;
            JsonObject f = o.getAsJsonObject("frame");
            List<String> deltas = new java.util.ArrayList<>();
            if (f.has("deltas") && f.get("deltas").isJsonArray()) {
                for (JsonElement el : f.getAsJsonArray("deltas")) deltas.add(el.getAsString());
            }
            return new HistoryFrame(intOf(f, "seq"), intOf(f, "baseSeq"), str(f, "base"), List.copyOf(deltas));
        });
    }

    /** The creator rows in a search answer, or null when there was no usable answer. */
    private static List<Creator> parseCreators(HttpResponse<String> resp) {
        return parseCreatorArray(okJson(resp));
    }

    /**
     * The {@code creators} array of an already-parsed answer, or null when there isn't a usable one.
     *
     * <p>Split out because a favourites listing carries its builders under the same key and in the
     * same shape as a creator search — one parser, so a change to what a builder row looks like cannot
     * reach one screen and miss the other.</p>
     */
    private static List<Creator> parseCreatorArray(JsonObject o) {
        if (o == null || !o.has("creators") || !o.get("creators").isJsonArray()) return null;
        List<Creator> out = new java.util.ArrayList<>();
        for (JsonElement el : o.getAsJsonArray("creators")) {
            if (!el.isJsonObject()) continue;
            JsonObject r = el.getAsJsonObject();
            String uuid = str(r, "uuid");
            if (uuid.isEmpty()) continue;
            // A builder whose builds all predate name capture is still a builder: fall back to the
            // uuid so the row can be picked rather than dropped for having nothing to print.
            String name = str(r, "name");
            out.add(new Creator(uuid, name.isEmpty() ? uuid : name, intOf(r, "builds")));
        }
        return List.copyOf(out);
    }

    // ---- favourites ---------------------------------------------------------
    //
    // A star is PRIVATE: the relay never aggregates it, never counts it, and never shows one player's
    // to another. It says "show me this again", not "this is good" — so there is nothing here to
    // display as a score and nothing for a build to be ranked by.

    /**
     * Star or un-star one build for this player.
     *
     * <p>Resolves to {@code true} when the relay confirmed the star is now in the state asked for, and
     * {@code false} for every way it might not be — refused, unreachable, unknown build. The screen
     * flips its star optimistically and uses this only to put it back, so "we don't know" and "no" want
     * the same answer: a star left showing filled on a relay that never took it would be a lie the
     * player only discovers on their next visit.</p>
     *
     * <p>Idempotent at the far end — a repeat of a star that already landed answers OK rather than
     * being refused — so a retry costs nothing.</p>
     */
    public static CompletableFuture<Boolean> setFavourite(String uuid, int relayId, boolean on,
                                                          String baseUrl) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid == null ? "" : uuid);
        body.addProperty("id", relayId);
        body.addProperty("favourite", on);
        return post(baseUrl, "/carriages/favourite", body)
                .thenApply(resp -> okJson(resp) != null);
    }

    /** As above for a BUILDER rather than one of their builds. */
    public static CompletableFuture<Boolean> setBuilderFavourite(String uuid, String builderUuid,
                                                                 boolean on, String baseUrl) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid == null ? "" : uuid);
        body.addProperty("builderUuid", builderUuid == null ? "" : builderUuid);
        body.addProperty("favourite", on);
        return post(baseUrl, "/carriages/favourite-builder", body)
                .thenApply(resp -> okJson(resp) != null);
    }

    /** Everything one player has starred: the builds, and the builders. */
    public record Favourites(List<ProfileBuild> builds, List<Creator> builders) {}

    /**
     * This player's whole favourites list.
     *
     * <p>{@code null} on an unreachable or unusable answer, and a {@link Favourites} with two empty
     * lists when they simply have not starred anything — the same two-answer convention
     * {@link #listMine} follows, and for the same reason: "we couldn't ask" and "you have none" are
     * different things to put on a screen.</p>
     *
     * <p>The relay answers builds in {@code /carriages/mine}'s shape and builders in
     * {@code /carriages/creators}', so both halves are parsed by the code those already use.</p>
     */
    public static CompletableFuture<Favourites> listFavourites(String uuid, String baseUrl) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid == null ? "" : uuid);
        return post(baseUrl, "/carriages/favourites", body).thenApply(resp -> {
            JsonObject o = okJson(resp);
            if (o == null) return null;
            List<ProfileBuild> builds = new java.util.ArrayList<>();
            if (o.has("carriages") && o.get("carriages").isJsonArray()) {
                for (JsonElement el : o.getAsJsonArray("carriages")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject r = el.getAsJsonObject();
                    if (!r.has("id")) continue;
                    builds.add(parseBuild(r));
                }
            }
            List<Creator> builders = parseCreatorArray(o);
            return new Favourites(List.copyOf(builds), builders == null ? List.of() : builders);
        });
    }

    /**
     * The block hashes of the builds of {@code kind} an operator has accepted, from this build's own
     * relay — what {@code ApprovedBuildings} compares local files against.
     *
     * <p>{@code null} when the relay could not be asked or does not have the route yet, and an empty
     * set when it answered that nothing is accepted: "we couldn't ask" must not be read as "nothing
     * is", or one dropped request would un-accept everything for the session.</p>
     */
    public static CompletableFuture<java.util.Set<String>> acceptedHashes(String kind) {
        JsonObject body = new JsonObject();
        body.addProperty("kind", kind == null ? "" : kind);
        return post("/carriages/accepted", body).thenApply(resp -> {
            JsonObject o = okJson(resp);
            if (o == null || !o.has("hashes") || !o.get("hashes").isJsonArray()) return null;
            java.util.Set<String> hashes = new java.util.HashSet<>();
            for (JsonElement el : o.getAsJsonArray("hashes")) {
                if (el.isJsonPrimitive() && el.getAsString().matches("[0-9a-f]{64}")) hashes.add(el.getAsString());
            }
            return java.util.Set.copyOf(hashes);
        });
    }

    /** GET a JSON URL; resolves to the HttpResponse, or null on transport failure. */
    private static CompletableFuture<HttpResponse<String>> get(String url) {
        return get(url, REQUEST_TIMEOUT);
    }

    /**
     * The pooled listing's budget. The live pool was 6.6 MB on 2026-09-05 and the ordinary ten
     * seconds timed out on it from a home connection (2026-10-14), which left the Workbench tab
     * showing nothing while every submission sat on the relay.
     */
    private static final Duration POOL_TIMEOUT = Duration.ofSeconds(60);

    /** GET a JSON URL within {@code timeout}; resolves to the HttpResponse, or null on transport failure. */
    private static CompletableFuture<HttpResponse<String>> get(String url, Duration timeout) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(timeout)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .exceptionally(e -> {
                        // The URL carries the admin capability, so it is never logged — only the fact.
                        LOGGER.debug("[DungeonTrain] admin carriage GET failed: {}", e.toString());
                        return null;
                    });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] admin carriage GET failed to start: {}", t.toString());
            return CompletableFuture.completedFuture(null);
        }
    }

    /** Percent-encode one query value. */
    private static String urlEncode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * Put one of this player's builds on the train, or take it back to their profile. Authed by the
     * build's owner {@code secret}.
     *
     * <p>{@link VisibilityResult#inUse()} is an ordinary answer rather than a failure: a build another
     * world is actively holding cannot be withdrawn without stranding that session's edits, so the
     * player is told to try again rather than the relay silently doing nothing.</p>
     */
    public static CompletableFuture<VisibilityResult> publish(int id, String secret, boolean publish) {
        return publish(id, secret, publish, SubmitNote.EMPTY);
    }

    /**
     * As above, with the author's note to the reviewer. Sent on every submit, as
     * {@code note: {redstone?, loot?, notes?}} with the empty fields left out — an empty object clears
     * the stored answers; a relay that does not read the field ignores it.
     */
    public static CompletableFuture<VisibilityResult> publish(int id, String secret, boolean publish, SubmitNote note) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        body.addProperty("secret", secret == null ? "" : secret);
        body.addProperty("publish", publish);
        // Always on a submit, empty included: the relay keeps the stored answers when a submit carries
        // no note at all, so sending one is what lets clearing every box clear them.
        if (publish && note != null) body.add("note", noteJson(note));
        // Which Dungeon Train this submit comes from — a build sent back for a particular version is
        // only re-queued when the submitting client is on it (the relay's resubmit rule).
        body.addProperty("dtVersion", games.brennan.dungeontrain.client.VersionInfo.VERSION);
        return post("/carriages/publish", body).thenApply(resp -> {
            if (resp == null) return new VisibilityResult(CallStatus.ERROR, false, false, "");
            int sc = resp.statusCode();
            if (sc == 403) return new VisibilityResult(CallStatus.FORBIDDEN, false, false, "");
            if (sc == 404) return new VisibilityResult(CallStatus.UNKNOWN, false, false, "");
            JsonObject o = sc / 100 == 2 ? asObject(resp) : null;
            if (o == null) return new VisibilityResult(CallStatus.ERROR, false, false, "");
            boolean ok = o.has("ok") && o.get("ok").getAsBoolean();
            String reason = ok ? "" : str(o, "reason");
            boolean inUse = "in_use".equals(reason);
            boolean needsVersion = "needs_version".equals(reason);
            return new VisibilityResult(ok ? CallStatus.OK : CallStatus.ERROR, ok, inUse, str(o, "token"),
                    needsVersion, needsVersion ? str(o, "version") : "", needsVersion ? str(o, "op") : "");
        });
    }

    /**
     * Replace one build's Submit for Review answers, as its owner — authorised by the owner secret,
     * like publish. Leaves the build and its review state alone.
     */
    public static CompletableFuture<CallStatus> setNote(int id, String secret, SubmitNote note) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        body.addProperty("secret", secret == null ? "" : secret);
        body.add("note", noteJson(note == null ? SubmitNote.EMPTY : note));
        return post("/carriages/note", body).thenApply(SharedCarriageClient::noteStatus);
    }

    /**
     * Replace anybody's build's answers, as the developer — through the admin cap, so only an install
     * holding the admin URL can. {@link CallStatus#ERROR} straight away when there is none.
     */
    public static CompletableFuture<CallStatus> adminSetNote(int id, boolean useLive, SubmitNote note) {
        String admin = RelayTarget.adminSearchBase();
        if (admin.isEmpty()) return CompletableFuture.completedFuture(CallStatus.ERROR);
        JsonObject body = new JsonObject();
        body.add("note", noteJson(note == null ? SubmitNote.EMPTY : note));
        return post(admin, "/carriages/" + id + "/note?cap=" + (useLive ? "live" : "dev"), body)
                .thenApply(SharedCarriageClient::noteStatus);
    }

    /**
     * Record the developer's verdict on anybody's build — Accept, Feedback or Decline, with what the
     * reviewer wants its author to read — through the admin cap, as {@link #adminSetNote} does.
     * {@link CallStatus#ERROR} straight away when this install holds no admin URL. {@code by} is the
     * reviewer's display name, which the relay puts on the owner's inbox copy.
     */
    public static CompletableFuture<CallStatus> adminSetReview(int id, boolean useLive, String review,
                                                              String comment, String by) {
        return adminSetReview(id, useLive, review, comment, by, "", "");
    }

    /**
     * As above with a resubmit rule — the Dungeon Train version the author must come back on and how
     * it reads ({@code exact|gte|lte}). The relay requires one for {@code resubmit} and ignores it for
     * every other verdict.
     */
    public static CompletableFuture<CallStatus> adminSetReview(int id, boolean useLive, String review,
                                                              String comment, String by, String version, String op) {
        String admin = RelayTarget.adminSearchBase();
        if (admin.isEmpty()) return CompletableFuture.completedFuture(CallStatus.ERROR);
        JsonObject body = new JsonObject();
        body.addProperty("review", review == null ? "" : review);
        body.addProperty("comment", comment == null ? "" : comment);
        if (by != null && !by.isBlank()) body.addProperty("by", by);
        if (version != null && !version.isBlank()) {
            body.addProperty("version", version.strip());
            body.addProperty("versionOp", op == null ? "" : op);
        }
        return post(admin, "/carriages/" + id + "/review?cap=" + (useLive ? "live" : "dev"), body)
                .thenApply(SharedCarriageClient::noteStatus);
    }

    /** What a note (or review) write came back with. */
    static CallStatus noteStatus(HttpResponse<String> resp) {
        if (resp == null) {
            logFailure("/carriages/note", null);
            return CallStatus.ERROR;
        }
        int sc = resp.statusCode();
        if (sc == 403) return CallStatus.FORBIDDEN;
        if (sc == 404) return CallStatus.UNKNOWN;
        JsonObject o = sc / 100 == 2 ? asObject(resp) : null;
        return o != null && o.has("ok") && o.get("ok").getAsBoolean() ? CallStatus.OK : CallStatus.ERROR;
    }

    /** The note as the relay reads it: only the fields the author filled in. Package-private for tests. */
    static JsonObject noteJson(SubmitNote note) {
        JsonObject o = new JsonObject();
        if (!note.redstone().isEmpty()) o.addProperty("redstone", note.redstone());
        if (!note.loot().isEmpty()) o.addProperty("loot", note.loot());
        if (!note.notes().isEmpty()) o.addProperty("notes", note.notes());
        return o;
    }

    /**
     * Outcome of a publish/withdraw: whether it took, whether the build is out on someone's train right
     * now, and — on a withdraw — the fresh lease token the relay handed back so editing can continue.
     */
    public record VisibilityResult(CallStatus status, boolean ok, boolean inUse, String token,
                                   boolean needsVersion, String version, String versionOp) {
        public VisibilityResult {
            token = token == null ? "" : token;
            version = version == null ? "" : version;
            versionOp = versionOp == null ? "" : versionOp;
        }

        /** A result with no version rule in play — every answer but a refused resubmit. */
        public VisibilityResult(CallStatus status, boolean ok, boolean inUse, String token) {
            this(status, ok, inUse, token, false, "", "");
        }
    }

    /**
     * Remove one of this player's builds from the relay for good — the My Builds trash button. Authed
     * by the build's owner {@code secret}, like {@link #publish}; answered in the same shape, because
     * the two refusals are the same: {@link VisibilityResult#inUse()} while another world is holding
     * the build, {@link CallStatus#UNKNOWN} when the relay has no such id (already gone). The token
     * is always empty — nothing is handed back from a delete.
     *
     * <p>This world's own id rides along so a lease it holds itself — the one its last save took —
     * never counts as "in use"; {@code force} is the player's "delete anyway" past a lease that
     * genuinely belongs to somebody else.</p>
     */
    public static CompletableFuture<VisibilityResult> deleteBuild(int id, String secret, boolean force) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        body.addProperty("secret", secret == null ? "" : secret);
        body.addProperty("world", WORLD);
        if (force) body.addProperty("force", true);
        return post("/carriages/delete", body).thenApply(resp -> {
            if (resp == null) {
                logFailure("/carriages/delete", null);
                return new VisibilityResult(CallStatus.ERROR, false, false, "");
            }
            int sc = resp.statusCode();
            if (sc == 403) return new VisibilityResult(CallStatus.FORBIDDEN, false, false, "");
            if (sc == 404) return new VisibilityResult(CallStatus.UNKNOWN, false, false, "");
            JsonObject o = sc / 100 == 2 ? asObject(resp) : null;
            if (o == null) {
                logFailure("/carriages/delete", resp);
                return new VisibilityResult(CallStatus.ERROR, false, false, "");
            }
            boolean ok = o.has("ok") && o.get("ok").getAsBoolean();
            boolean inUse = !ok && "in_use".equals(str(o, "reason"));
            return new VisibilityResult(ok ? CallStatus.OK : CallStatus.ERROR, ok, inUse, "");
        });
    }

    /**
     * Take a lease on one build this player owns, so a later save can write to it. Needed whenever the
     * world isn't holding the lease already — after publishing (which frees it) or after the lease
     * expired. {@link ClaimResult#inUse()} means another world has it right now.
     */
    public static CompletableFuture<ClaimResult> claim(int id, String secret, String holderUuid, String holderName) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        body.addProperty("secret", secret == null ? "" : secret);
        if (holderUuid != null && !holderUuid.isEmpty()) body.addProperty("uuid", holderUuid);
        if (holderName != null && !holderName.isEmpty()) body.addProperty("name", holderName);
        body.addProperty("world", WORLD);
        return post("/carriages/claim", body).thenApply(resp -> {
            if (resp == null) {
                logFailure("/carriages/claim", null);
                return new ClaimResult(CallStatus.ERROR, "", false);
            }
            int sc = resp.statusCode();
            if (sc == 403) return new ClaimResult(CallStatus.FORBIDDEN, "", false);
            if (sc == 404) return new ClaimResult(CallStatus.UNKNOWN, "", false);
            JsonObject o = sc / 100 == 2 ? asObject(resp) : null;
            if (o == null) {
                logFailure("/carriages/claim", resp);
                return new ClaimResult(CallStatus.ERROR, "", false);
            }
            boolean ok = o.has("ok") && o.get("ok").getAsBoolean();
            return new ClaimResult(ok ? CallStatus.OK : CallStatus.ERROR, str(o, "token"),
                    !ok && "in_use".equals(str(o, "reason")));
        });
    }

    /** Outcome of a claim: the lease token when it succeeded, or why it didn't. */
    public record ClaimResult(CallStatus status, String token, boolean inUse) {}

    /**
     * One of this player's builds, in full — what {@link #fetchBuild} pulls down so a world that has
     * never seen the build can write it into its own template library.
     *
     * <p>Everything the profile listing carries, plus the three things it deliberately omits: the
     * {@code blocks} blob, the delta log to fold on top of it ({@code baseSeq} is the drop-watermark,
     * exactly as on a {@link PoolLease}), and the owner {@code secret}.</p>
     *
     * <p>The secret is the durable capability the relay issued to whoever first uploaded the build;
     * without it the downloading world could open the build but never save back to its row. It is
     * empty unless the fetch carried an {@link OwnerProof} the relay accepted.</p>
     */
    public record BuildFetch(int id, String kind, String subKind, String buildName, String stage,
                             String visibility, String blocks, int l, int h, int w, int baseSeq,
                             List<DeltaRec> deltas, String secret, String sidecars,
                             Map<String, String> lootPrefabs) {

        public BuildFetch {
            lootPrefabs = lootPrefabs == null ? Map.of() : Map.copyOf(lootPrefabs);
        }

        /** A fetch from a relay that said nothing about loot prefabs. */
        public BuildFetch(int id, String kind, String subKind, String buildName, String stage,
                          String visibility, String blocks, int l, int h, int w, int baseSeq,
                          List<DeltaRec> deltas, String secret, String sidecars) {
            this(id, kind, subKind, buildName, stage, visibility, blocks, l, h, w, baseSeq, deltas,
                    secret, sidecars, Map.of());
        }

        /** Whether the relay has this build out on the train rather than sitting in the profile. */
        public boolean published() {
            return "published".equals(visibility);
        }
    }

    /** Outcome of a fetch: the build when it succeeded, else why not ({@code build} is null). */
    public record FetchResult(CallStatus status, BuildFetch build) {
        static FetchResult failed(CallStatus status) {
            return new FetchResult(status, null);
        }
    }

    /**
     * Proof that the caller is the Minecraft account it names: the {@code serverId} this client
     * joined with, and the account name the relay asks Mojang's {@code hasJoined} about.
     */
    public record OwnerProof(String name, String serverId) {}

    /**
     * Ask the relay for a {@code serverId} to join with, as the first half of an {@link OwnerProof}.
     * Completes with {@code ""} when the relay has no such route (an older relay, which still hands the
     * secret out without one) or cannot be reached — the caller then fetches without a proof.
     */
    public static CompletableFuture<String> ownerProofChallenge(String uuid, String baseUrl) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid == null ? "" : uuid);
        return post(baseUrl, "/carriages/owner-proof", body).thenApply(resp -> {
            JsonObject o = resp == null ? null : okJson(resp);
            if (o == null) {
                if (resp == null || resp.statusCode() != 404) logFailure("/carriages/owner-proof", resp);
                return "";
            }
            return str(o, "serverId");
        });
    }

    /**
     * Swap a proven serverId, or a held pass, for a proof pass ({@code POST /carriages/owner-proof/pass},
     * see {@link OwnerProofPass}). Never completes exceptionally; never logs the pass.
     */
    public static CompletableFuture<OwnerProofPass.Answer> ownerProofPass(String uuid, String name,
                                                                          String serverIdOrPass, String baseUrl) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid == null ? "" : uuid);
        body.addProperty("name", name == null ? "" : name);
        body.addProperty("serverId", serverIdOrPass == null ? "" : serverIdOrPass);
        return post(baseUrl, "/carriages/owner-proof/pass", body).thenApply(resp -> {
            if (resp == null) return OwnerProofPass.answerOf(0, "");
            JsonObject o = okJson(resp);
            return OwnerProofPass.answerOf(resp.statusCode(), o == null ? "" : str(o, "pass"));
        }).exceptionally(t -> OwnerProofPass.Answer.of(OwnerProofPass.Status.FAILED));
    }

    /**
     * Swap a proof pass for a server voucher ({@code POST /carriages/owner-proof/voucher}, see
     * {@link PlayerVouchers}): what a client hands the server it joined. Empty when there is no pass or
     * the relay gives none (an older relay answers 404). Never completes exceptionally; never logs it.
     */
    public static CompletableFuture<String> serverVoucher(String uuid, String name, String pass, String baseUrl) {
        if (pass == null || pass.isEmpty()) return CompletableFuture.completedFuture("");
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid == null ? "" : uuid);
        body.addProperty("name", name == null ? "" : name);
        body.addProperty("serverId", pass);
        return post(baseUrl, "/carriages/owner-proof/voucher", body).thenApply(resp -> {
            JsonObject o = resp == null ? null : okJson(resp);
            String voucher = o == null ? "" : str(o, "voucher");
            return PlayerVouchers.acceptable(voucher) ? voucher : "";
        }).exceptionally(t -> "");
    }

    /**
     * Pull one build down in full, blocks and all.
     *
     * <p>The blocks are served on {@code ownerUuid} alone — previews and downloads of other creators'
     * builds read them this way. The owner {@code secret} is not: owner uuids are public, so the relay
     * hands it back only with an {@link OwnerProof} it has had Mojang confirm (see
     * {@code RelayOwnerProof}). Without one {@link BuildFetch#secret} is empty.
     * {@link #claim} is the opposite shape and cannot serve this: it needs the secret this call
     * recovers, and it takes a lease, which would displace whoever is out riding a published build.</p>
     *
     * <p>{@link CallStatus#FORBIDDEN} means the build belongs to somebody else and
     * {@link CallStatus#UNKNOWN} that the relay no longer has it (evicted, or admin-removed); the
     * caller says different things about those, so they must not collapse into one another.</p>
     */
    public static CompletableFuture<FetchResult> fetchBuild(int id, String ownerUuid) {
        return fetchBuild(id, ownerUuid, RelayTarget.dev());
    }

    /** As above against a named relay — a build is always fetched from the pool it was listed from. */
    public static CompletableFuture<FetchResult> fetchBuild(int id, String ownerUuid, String baseUrl) {
        return fetchBuild(id, ownerUuid, baseUrl, null, FetchPatience.QUICK);
    }

    /** As above with an owner proof, so the relay may hand the secret back; {@code proof} may be null. */
    public static CompletableFuture<FetchResult> fetchBuild(int id, String ownerUuid, String baseUrl,
                                                            OwnerProof proof) {
        return fetchBuild(id, ownerUuid, baseUrl, proof, FetchPatience.QUICK);
    }

    /**
     * As above, with a say in how long to keep trying — see {@link FetchPatience}.
     *
     * <p>A transport failure on the last attempt resolves to {@link CallStatus#TIMEOUT} when it was
     * the clock and {@link CallStatus#ERROR} otherwise; the two read differently to a player. A
     * response the relay actually sent is never retried, whatever its status.</p>
     */
    public static CompletableFuture<FetchResult> fetchBuild(int id, String ownerUuid, String baseUrl,
                                                            OwnerProof proof, FetchPatience patience) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        body.addProperty("uuid", ownerUuid == null ? "" : ownerUuid);
        if (proof != null && !proof.serverId().isEmpty()) {
            body.addProperty("name", proof.name() == null ? "" : proof.name());
            body.addProperty("serverId", proof.serverId());
        }
        FetchPatience p = patience == null ? FetchPatience.QUICK : patience;
        long started = System.currentTimeMillis();
        return RelayRetry.run(p.budgets, p.pause,
                        budget -> postAttempt(baseUrl, "/carriages/fetch", body, budget))
                .thenApply(outcome -> {
                    RelayRetry.Transport last = outcome.last();
                    if (!last.answered()) {
                        logNoResponse("/carriages/fetch", p, outcome.attempts(), last,
                                System.currentTimeMillis() - started);
                        return FetchResult.failed(last.timedOut() ? CallStatus.TIMEOUT : CallStatus.ERROR);
                    }
                    return parseFetch(last.resp());
                });
    }

    // ---- Review Builds (players voting on builds that await approval) ----

    /**
     * How the relay took a Review Builds call. {@link #NOT_AVAILABLE} is a relay without the routes yet,
     * which is "come back later" rather than a fault; {@link #REFUSED} comes with a reason.
     */
    public enum ReviewStatus { OK, REFUSED, NOT_AVAILABLE, ERROR }

    /** The builds a player may review, in the relay's order, and how many Super Stars they have left today. */
    public record ReviewQueue(ReviewStatus status, int superLeft, List<ReviewRow> rows) {}

    /** The answer to a vote. {@code superLeft} is -1 when the relay did not say. */
    public record ReviewVoteResult(ReviewStatus status, String reason, int superLeft) {}

    /** The answer to a comment: {@code state} is {@code approved}, {@code pending}, or empty when removed. */
    public record ReviewCommentResult(ReviewStatus status, String reason, String state) {}

    /** The relay's reason for a build that has left the queue: decided, withdrawn or changed hands. */
    public static final String REASON_NOT_IN_REVIEW = "not_in_review";

    /** Every build awaiting approval that {@code uuid} may review; null when the relay could not be reached. */
    public static CompletableFuture<ReviewQueue> reviewQueue(String uuid, boolean kidSafe, String baseUrl) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        body.addProperty("kidSafe", kidSafe);
        return post(baseUrl, "/carriages/review-queue", body).thenApply(SharedCarriageClient::parseReviewQueue);
    }

    static ReviewQueue parseReviewQueue(HttpResponse<String> resp) {
        if (resp == null) return null;
        ReviewStatus status = reviewStatus(resp);
        List<ReviewRow> rows = status == ReviewStatus.OK ? CarriageReviewJson.rows(asObject(resp)) : null;
        if (rows != null) return new ReviewQueue(status, CarriageReviewJson.integer(asObject(resp), "superLeft"), rows);
        logFailure("/carriages/review-queue", resp);
        return new ReviewQueue(status == ReviewStatus.OK ? ReviewStatus.ERROR : status, 0, List.of());
    }

    /**
     * A queued build's blocks, asked for by its id alone: the relay never tells the mod whose build it is
     * and never hands over a secret here. {@link CallStatus#FORBIDDEN} means it has left the queue.
     */
    public static CompletableFuture<FetchResult> reviewFetch(String uuid, int id, String baseUrl) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        body.addProperty("id", id);
        FetchPatience p = FetchPatience.PATIENT;
        return RelayRetry.run(p.budgets, p.pause, budget -> postAttempt(baseUrl, "/carriages/review-fetch", body, budget))
                .thenApply(outcome -> {
                    RelayRetry.Transport last = outcome.last();
                    if (last.answered()) return parseReviewFetch(last.resp());
                    return FetchResult.failed(last.timedOut() ? CallStatus.TIMEOUT : CallStatus.ERROR);
                });
    }

    static FetchResult parseReviewFetch(HttpResponse<String> resp) {
        if (REASON_NOT_IN_REVIEW.equals(CarriageReviewJson.string(asObject(resp), "reason"))) {
            return FetchResult.failed(CallStatus.FORBIDDEN);
        }
        return parseFetch(resp);
    }

    /** Cast or change a vote. Null when the relay could not be reached. */
    public static CompletableFuture<ReviewVoteResult> reviewVote(String uuid, String name, int id, ReviewVote vote,
                                                                 String baseUrl) {
        JsonObject body = reviewBody(uuid, name, id);
        body.addProperty("vote", vote.id());
        return post(baseUrl, "/carriages/review-vote", body).thenApply(SharedCarriageClient::parseReviewVote);
    }

    static ReviewVoteResult parseReviewVote(HttpResponse<String> resp) {
        if (resp == null) return null;
        JsonObject o = asObject(resp);
        int superLeft = o != null && o.has("superLeft") ? CarriageReviewJson.integer(o, "superLeft") : -1;
        return new ReviewVoteResult(reviewStatus(resp), CarriageReviewJson.string(o, "reason"), superLeft);
    }

    /** Save, replace, or with an empty {@code text} remove, a comment. Null when unreachable. */
    public static CompletableFuture<ReviewCommentResult> reviewComment(String uuid, String name, int id, String text,
                                                                       String baseUrl) {
        JsonObject body = reviewBody(uuid, name, id);
        body.addProperty("text", text);
        return post(baseUrl, "/carriages/review-comment", body).thenApply(SharedCarriageClient::parseReviewComment);
    }

    static ReviewCommentResult parseReviewComment(HttpResponse<String> resp) {
        if (resp == null) return null;
        JsonObject o = asObject(resp);
        return new ReviewCommentResult(reviewStatus(resp), CarriageReviewJson.string(o, "reason"),
                CarriageReviewJson.string(o, "state"));
    }

    private static JsonObject reviewBody(String uuid, String name, int id) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        body.addProperty("name", name == null ? "" : name);
        body.addProperty("id", id);
        return body;
    }

    private static ReviewStatus reviewStatus(HttpResponse<String> resp) {
        if (okJson(resp) != null) return ReviewStatus.OK;
        // A reason beats the HTTP code: a refusal is a refusal whichever status it travelled under.
        if (!CarriageReviewJson.string(asObject(resp), "reason").isEmpty()) return ReviewStatus.REFUSED;
        return resp.statusCode() == 404 ? ReviewStatus.NOT_AVAILABLE : ReviewStatus.ERROR;
    }

    /** Read a fetch response into a result — the HTTP status first, then the body's shape. */
    static FetchResult parseFetch(HttpResponse<String> resp) {
        int sc = resp.statusCode();
        if (sc == 403) return FetchResult.failed(CallStatus.FORBIDDEN);
        if (sc == 404) return FetchResult.failed(CallStatus.UNKNOWN);
        JsonObject o = okJson(resp);
        if (o == null || !o.has("id") || !o.has("blocks") || o.get("blocks").isJsonNull()) {
            logFailure("/carriages/fetch", resp);
            return FetchResult.failed(CallStatus.ERROR);
        }
        JsonObject d = o.has("dims") && o.get("dims").isJsonObject() ? o.getAsJsonObject("dims") : null;
        return new FetchResult(CallStatus.OK, new BuildFetch(
                o.get("id").getAsInt(), str(o, "kind"), str(o, "subKind"), str(o, "buildName"),
                str(o, "stage"), str(o, "visibility"), o.get("blocks").getAsString(),
                intOf(d, "l"), intOf(d, "h"), intOf(d, "w"), intOf(o, "baseSeq"),
                // Empty from a relay that predates the field, which reads as "said nothing" all
                // the way down to TemplateSidecars.apply — an install that leaves local sidecars
                // exactly as they were rather than clearing them.
                parseDeltas(o), str(o, "secret"), str(o, "sidecars"),
                // Empty from a relay that predates the field — "nothing to install", the same
                // way blank sidecars read as "leave mine alone".
                TemplateLootPrefabs.decode(o.get("lootPrefabs"))));
    }

    /** An int field, or 0 when absent/garbled — the same tolerance {@link #str} has for strings. */
    private static int intOf(JsonObject o, String k) {
        try {
            return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsInt() : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static long longOf(JsonObject o, String k) {
        try {
            return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsLong() : 0L;
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    /** The response body as a JSON object, or null — unlike {@link #okJson} this tolerates {@code ok:false}. */
    private static JsonObject asObject(HttpResponse<String> resp) {
        try {
            JsonElement root = JsonParser.parseString(resp.body());
            return root.isJsonObject() ? root.getAsJsonObject() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---- lease (pull an existing pooled carriage; PR C) ----

    /**
     * Lease a carriage from the pool. {@code ownerUuid}, when non-empty, narrows the pool to builds by
     * that one author — this is how a player gets their own work handed back. Null/empty leases from
     * the whole pool, as before. {@code mode} picks which pool entirely (Free Play or normal) and is
     * never optional in effect: the relay reads an absent mode as normal. {@code holderName} names this
     * world's holder so OUR edits are credited by name in whichever world leases it next.
     */
    public static CompletableFuture<Optional<PoolLease>> lease(String holderUuid, String holderName,
                                                               int l, int h, int w,
                                                               List<Integer> exclude, String stage,
                                                               String ownerUuid, String mode) {
        return lease(holderUuid, holderName, l, h, w, exclude, stage, ownerUuid, mode, null, null);
    }

    /**
     * {@link #lease} for a build of a particular shape. {@code kind} null or
     * {@link PoolLease#KIND_CARRIAGE} asks for a carriage exactly as before and sends nothing new on
     * the wire; {@link PoolLease#KIND_PORTAL_ROOM} asks for a dimensional carriage's room of template
     * {@code subKind} at these dims.
     *
     * <p><b>A room lease is checked on the way back.</b> A relay older than the kind field ignores
     * it and serves whatever carriage matches the dims — and a carriage stamped into a room's box
     * is a wall with a corridor door in it. So a room request whose answer does not say
     * {@code portal_room} is handed straight back to the relay and reported as none; the relay has
     * to ship first, and this is what makes the mod safe to ship second.</p>
     */
    public static CompletableFuture<Optional<PoolLease>> lease(String holderUuid, String holderName,
                                                               int l, int h, int w,
                                                               List<Integer> exclude, String stage,
                                                               String ownerUuid, String mode,
                                                               String kind, String subKind) {
        boolean wantsRoom = PoolLease.KIND_PORTAL_ROOM.equals(kind);
        boolean wantsGroup = PoolLease.KIND_CARRIAGE_GROUP.equals(kind);
        JsonObject body = new JsonObject();
        if (kind != null && !kind.isEmpty()) body.addProperty("kind", kind);
        if (subKind != null && !subKind.isEmpty()) body.addProperty("subKind", subKind);
        body.addProperty("uuid", holderUuid == null ? "" : holderUuid);
        // Names this world's holder on the relay, so OUR edits are credited by name in the next world.
        if (holderName != null && !holderName.isEmpty()) body.addProperty("name", holderName);
        body.addProperty("world", WORLD);
        body.add("dims", dims(l, h, w));
        // Only carriages pooled under this stage are eligible; a slot with no stage never leases.
        if (stage != null && !stage.isEmpty()) body.addProperty("stage", stage);
        if (ownerUuid != null && !ownerUuid.isEmpty()) body.addProperty("owner", ownerUuid);
        if (mode != null && !mode.isEmpty()) body.addProperty("mode", mode);
        if (exclude != null && !exclude.isEmpty()) {
            JsonArray arr = new JsonArray();
            for (Integer id : exclude) if (id != null) arr.add(id);
            body.add("exclude", arr);
        }
        // Kid mode narrows the pool to builds the relay flagged kid-safe. Sent only when set, so an
        // Adult world's request is byte-identical to before and an older relay ignores it either way —
        // in which case a Kid world simply gets the unfiltered pool, so the relay must ship first.
        if (games.brennan.dungeontrain.event.SharedCarriageGate.leasesKidSafeOnly()) {
            body.addProperty("kidSafe", true);
        }
        return post("/carriages/lease", body).thenApply(resp -> {
            PoolLease lease = parseLease(okJson(resp), l, h, w);
            if (lease == null) return Optional.empty();
            if (wantsRoom && (!lease.isRoom() || !lease.subKind().equals(subKind))) {
                LOGGER.warn("[DungeonTrain] asked the relay for room '{}' and was served kind={} subKind='{}' "
                        + "(id={}) — an older relay ignores the kind; returning it unused. Update the relay.",
                        subKind, lease.kind(), lease.subKind(), lease.id());
                returnLease(lease.id(), lease.token(), null, null, 0);
                return Optional.empty();
            }
            // Same guard for a group: a relay that can't lease groups answers as a carriage pool, and a
            // one-carriage build is never what a group-long box should be filled with.
            if (wantsGroup && !lease.isGroup()) {
                LOGGER.warn("[DungeonTrain] asked the relay for a carriage group and was served kind={} (id={}) — "
                        + "returning it unused. Update the relay.", lease.kind(), lease.id());
                returnLease(lease.id(), lease.token(), null, null, 0);
                return Optional.empty();
            }
            return Optional.of(lease);
        });
    }

    /**
     * Parse the {@code credits:{creator,editors[],editorCount}} block off a lease response. A relay older
     * than this mod simply omits it, so anything missing/garbled yields {@link Credits#EMPTY} and the game
     * shows no credit line at all.
     */
    private static Credits parseCredits(JsonObject o) {
        if (!o.has("credits") || !o.get("credits").isJsonObject()) return Credits.EMPTY;
        JsonObject c = o.getAsJsonObject("credits");
        String creator = sanitizeName(str(c, "creator"));
        List<String> editors = new java.util.ArrayList<>();
        if (c.has("editors") && c.get("editors").isJsonArray()) {
            for (JsonElement el : c.getAsJsonArray("editors")) {
                if (el == null || !el.isJsonPrimitive()) continue;
                String name = sanitizeName(el.getAsString());
                if (!name.isEmpty()) editors.add(name);
            }
        }
        int count = 0;
        try {
            if (c.has("editorCount") && !c.get("editorCount").isJsonNull()) count = c.get("editorCount").getAsInt();
        } catch (RuntimeException ignored) { /* garbage count → fall back to what we can actually name */ }
        return new Credits(creator, List.copyOf(editors), Math.max(count, editors.size()));
    }

    /**
     * Parse the {@code deaths:{names[],total}} block off a lease response. Forgiving on exactly the same
     * terms as {@link #parseCredits}: a relay older than this mod omits it, so anything missing or
     * garbled yields {@link Deaths#EMPTY} and the game behaves as it did before the death log existed.
     *
     * <p>{@code total} is floored at the number of names actually parsed — a garbled count must never
     * make the game claim fewer deaths than it is about to name.</p>
     */
    private static Deaths parseDeaths(JsonObject o) {
        if (!o.has("deaths") || !o.get("deaths").isJsonObject()) return Deaths.EMPTY;
        JsonObject d = o.getAsJsonObject("deaths");
        List<String> names = new java.util.ArrayList<>();
        if (d.has("names") && d.get("names").isJsonArray()) {
            for (JsonElement el : d.getAsJsonArray("names")) {
                if (el == null || !el.isJsonPrimitive()) continue;
                String name = sanitizeName(el.getAsString());
                if (!name.isEmpty()) names.add(name);
            }
        }
        int total = 0;
        try {
            if (d.has("total") && !d.get("total").isJsonNull()) total = d.get("total").getAsInt();
        } catch (RuntimeException ignored) { /* garbage total → fall back to what we can actually name */ }
        return new Deaths(List.copyOf(names), Math.max(total, names.size()));
    }

    /** A string field, or {@code ""} when absent/null — tolerates a relay that predates the field. */
    /**
     * A {@code /carriages/lease} answer as a {@link PoolLease}, or null for none (no answer, the pool
     * had nothing, or the answer lacks its id, token or blocks). Missing dims fall back to the ones asked
     * for. Package-private for tests.
     */
    static PoolLease parseLease(JsonObject o, int l, int h, int w) {
        if (o == null || (o.has("none") && o.get("none").getAsBoolean())) return null;
        if (!o.has("id") || !o.has("token") || !o.has("blocks")) return null;
        JsonObject d = o.has("dims") && o.get("dims").isJsonObject() ? o.getAsJsonObject("dims") : null;
        int dl = d != null && d.has("l") ? d.get("l").getAsInt() : l;
        int dh = d != null && d.has("h") ? d.get("h").getAsInt() : h;
        int dw = d != null && d.has("w") ? d.get("w").getAsInt() : w;
        int baseSeq = o.has("baseSeq") && !o.get("baseSeq").isJsonNull() ? o.get("baseSeq").getAsInt() : 0;
        return new PoolLease(o.get("id").getAsInt(), o.get("token").getAsString(),
                o.get("blocks").getAsString(), dl, dh, dw, baseSeq, parseDeltas(o), str(o, "owner"),
                parseCredits(o), parseDeaths(o), str(o, "kind"), str(o, "subKind"),
                o.has("fuel") && !o.get("fuel").isJsonNull() ? o.get("fuel").getAsInt() : -1,
                str(o, "originBlocks"), str(o, "nameId"), parsePhotos(o));
    }

    /** The {@code photos:[{id,key?,author,...}]} list off a lease (empty on absence/garbage). Package-private for tests. */
    static List<LeasePhoto> parsePhotos(JsonObject o) {
        if (!o.has("photos") || !o.get("photos").isJsonArray()) return List.of();
        List<LeasePhoto> out = new java.util.ArrayList<>();
        for (JsonElement el : o.getAsJsonArray("photos")) {
            if (!el.isJsonObject()) continue;
            JsonObject p = el.getAsJsonObject();
            int id = intOrMinus(p, "id");
            if (id <= 0) continue;
            out.add(new LeasePhoto(id, str(p, "key"), sanitizeName(str(p, "author")), intOrMinus(p, "viewsLeft"),
                    intOrMinus(p, "views"), intOrMinus(p, "maxViews"), intOrMinus(p, "tributes"),
                    games.brennan.dungeontrain.compat.photo.PhotoCdn.urlOf(p, "image")));
        }
        return List.copyOf(out);
    }

    private static int intOrMinus(JsonObject o, String k) {
        try {
            return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsInt() : -1;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** Adds a build's name id to {@code body}; null or empty says nothing, and the relay keeps what it has. */
    private static void addNameId(JsonObject body, String nameId) {
        if (nameId != null && !nameId.isEmpty()) body.addProperty("nameId", nameId);
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    /**
     * Make a relay-supplied name safe to drop into a chat component. The relay already strips these, but
     * these strings go straight into other players' chat, so never trust the wire: § would otherwise be
     * honoured as a legacy formatting code and control characters can corrupt the line.
     */
    private static String sanitizeName(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length() && sb.length() < MAX_NAME_CHARS; i++) {
            char ch = raw.charAt(i);
            if (ch == '\u00a7' || ch < ' ' || ch == '\u007f') continue;
            sb.append(ch);
        }
        return sb.toString().trim();
    }

    /**
     * The deltas that still have to be folded onto a base blob, in the order to fold them: those
     * above the drop-watermark, ascending by {@code seq}.
     *
     * <p>Stated once because two different paths fold: a leased carriage on its way onto a train, and
     * a build on its way back into an editor. Both are handed {@code blocks + baseSeq + deltas} by
     * the relay, which never parses any of it — the rule for putting them back together lives on this
     * side, and had better be the same rule in both places.</p>
     */
    public static List<DeltaRec> pendingDeltas(List<DeltaRec> deltas, int baseSeq) {
        if (deltas == null || deltas.isEmpty()) return List.of();
        List<DeltaRec> out = new java.util.ArrayList<>(deltas.size());
        for (DeltaRec d : deltas) if (d != null && d.seq() > baseSeq) out.add(d);
        out.sort(java.util.Comparator.comparingInt(DeltaRec::seq));
        return List.copyOf(out);
    }

    /** Parse the {@code deltas:[{seq,cells}]} array off a lease response (empty on absence/garbage). */
    private static List<DeltaRec> parseDeltas(JsonObject o) {
        List<DeltaRec> out = new java.util.ArrayList<>();
        if (o.has("deltas") && o.get("deltas").isJsonArray()) {
            JsonArray arr = o.getAsJsonArray("deltas");
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) continue;
                JsonObject d = el.getAsJsonObject();
                if (d.has("seq") && d.has("cells") && !d.get("cells").isJsonNull()) {
                    out.add(new DeltaRec(d.get("seq").getAsInt(), d.get("cells").getAsString()));
                }
            }
        }
        return out;
    }

    // ---- delta (one per-change upload on a leased carriage) ----

    /**
     * Upload one per-change delta ({@code seq} + opaque base64 {@code cells}) to a leased carriage. The
     * delta doubles as a heartbeat. Resolves to a {@link DeltaResult}: {@code OK} (with {@code
     * compactNeeded} advising a proactive re-baseline), {@code FORBIDDEN}/{@code UNKNOWN} (lost/gone
     * lease), or {@code ERROR} with {@code mustCompact} set when the relay's delta log is full (409).
     */
    public static CompletableFuture<DeltaResult> delta(int id, String token, int seq, String cellsBase64, String text) {
        return delta(id, token, seq, cellsBase64, text, -1);
    }

    /** As above, carrying the build's Drifting Engine Block {@code fuel} (-1 says nothing). */
    public static CompletableFuture<DeltaResult> delta(int id, String token, int seq, String cellsBase64, String text,
                                                       int fuel) {
        return delta(id, token, seq, cellsBase64, text, fuel, null);
    }

    /**
     * As above, carrying the community {@code photos} the WHOLE build holds (null says nothing). A delta
     * names only its changed cells, but the photo list always replaces the relay's, so a photo taken out
     * of a frame is let go on the next delta.
     */
    public static CompletableFuture<DeltaResult> delta(int id, String token, int seq, String cellsBase64, String text,
                                                       int fuel, JsonArray photos) {
        return delta(id, token, seq, cellsBase64, text, fuel, photos, null);
    }

    /**
     * As above, saying which pool the holder's world is in ({@code mode}, null says nothing). A
     * {@code freeplay} upload moves a live-pool carriage into the Free Play pool on the relay for good.
     */
    public static CompletableFuture<DeltaResult> delta(int id, String token, int seq, String cellsBase64, String text,
                                                       int fuel, JsonArray photos, String mode) {
        JsonObject body = new JsonObject();
        addFuel(body, fuel);
        addPhotos(body, photos);
        addMode(body, mode);
        body.addProperty("id", id);
        body.addProperty("token", token);
        body.addProperty("seq", seq);
        body.addProperty("cells", cellsBase64);
        if (text != null && !text.isEmpty()) body.addProperty("text", text);
        return post("/carriages/delta", body).thenApply(resp -> {
            if (resp == null) return new DeltaResult(CallStatus.ERROR, false, false);
            int sc = resp.statusCode();
            if (sc == 409) return new DeltaResult(CallStatus.ERROR, false, true); // log full → re-baseline
            if (sc == 403) return new DeltaResult(CallStatus.FORBIDDEN, false, false);
            if (sc == 404) return new DeltaResult(CallStatus.UNKNOWN, false, false);
            if (sc / 100 != 2) return new DeltaResult(CallStatus.ERROR, false, false);
            boolean compactNeeded = false;
            try {
                JsonElement root = JsonParser.parseString(resp.body());
                if (root.isJsonObject()) {
                    JsonObject o = root.getAsJsonObject();
                    compactNeeded = o.has("compactNeeded") && o.get("compactNeeded").getAsBoolean();
                }
            } catch (Throwable ignored) { /* best-effort flag */ }
            return new DeltaResult(CallStatus.OK, compactNeeded, false);
        });
    }

    // ---- save / heartbeat / return ----

    /**
     * Full save (also a compaction on the relay: clears the delta log, advances {@code baseSeq}),
     * saying nothing about the build's sidecars.
     *
     * <p>This is the in-play path — a rider's edits to a leased carriage. Saying nothing is the point:
     * the relay leaves the field it is not told about alone, so a save made by somebody riding a build
     * cannot blank the sidecars its author uploaded. Only the authoring tool, through
     * {@link #save(int, String, String, String, int, String)}, ever speaks for them.</p>
     */
    public static CompletableFuture<CallStatus> save(int id, String token, String blocksBase64, String text, int baseSeq) {
        return save(id, token, blocksBase64, text, baseSeq, null);
    }

    /** The in-play save carrying the build's Drifting Engine Block {@code fuel} (-1 says nothing). */
    public static CompletableFuture<CallStatus> saveWithFuel(int id, String token, String blocksBase64, String text,
                                                             int baseSeq, int fuel) {
        return saveWithFuel(id, token, blocksBase64, text, baseSeq, fuel, null);
    }

    /** As above, carrying the community {@code photos} the build holds (null says nothing). */
    public static CompletableFuture<CallStatus> saveWithFuel(int id, String token, String blocksBase64, String text,
                                                             int baseSeq, int fuel, JsonArray photos) {
        return saveWithFuel(id, token, blocksBase64, text, baseSeq, fuel, photos, null);
    }

    /** As above, saying which pool the holder's world is in (see {@link #delta} with a mode). */
    public static CompletableFuture<CallStatus> saveWithFuel(int id, String token, String blocksBase64, String text,
                                                             int baseSeq, int fuel, JsonArray photos, String mode) {
        return save(id, token, blocksBase64, text, baseSeq, null, null, fuel, photos, mode);
    }

    /**
     * As above, replacing the build's sidecar document too — the builder/editor re-save path.
     *
     * @param sidecars the document from {@code TemplateSidecars.collect}; null or empty leaves whatever
     *                 the relay already holds, which is what the in-play overload above relies on
     */
    public static CompletableFuture<CallStatus> save(int id, String token, String blocksBase64, String text,
                                                     int baseSeq, String sidecars) {
        return save(id, token, blocksBase64, text, baseSeq, sidecars, null);
    }

    /** As above, with the loot prefabs the build's chests link to — see {@link #submitBuild}. */
    public static CompletableFuture<CallStatus> save(int id, String token, String blocksBase64, String text,
                                                     int baseSeq, String sidecars, String lootPrefabs) {
        return save(id, token, blocksBase64, text, baseSeq, sidecars, lootPrefabs, -1, null, null);
    }

    private static CompletableFuture<CallStatus> save(int id, String token, String blocksBase64, String text,
                                                      int baseSeq, String sidecars, String lootPrefabs, int fuel,
                                                      JsonArray photos, String mode) {
        JsonObject body = new JsonObject();
        addFuel(body, fuel);
        addPhotos(body, photos);
        addMode(body, mode);
        body.addProperty("id", id);
        body.addProperty("token", token);
        body.addProperty("blocks", blocksBase64);
        body.addProperty("baseSeq", baseSeq);
        if (text != null && !text.isEmpty()) body.addProperty("text", text);
        if (sidecars != null && !sidecars.isEmpty()) body.addProperty("sidecars", sidecars);
        addLootPrefabs(body, lootPrefabs);
        return statusPost("/carriages/save", body, blocksBase64);
    }

    /**
     * The {@code fuel} field: the coal left in all the build's Drifting Engine Blocks together. Sent only for a
     * real count; -1 means this world knows nothing about it, and the relay then keeps what it has.
     */
    /** The holder world's pool ({@code normal}/{@code freeplay}); null or empty says nothing. */
    static void addMode(JsonObject body, String mode) {
        if (mode != null && !mode.isEmpty()) body.addProperty("mode", mode);
    }

    private static void addFuel(JsonObject body, int fuel) {
        if (fuel >= 0 && fuel <= games.brennan.dungeontrain.train.engine.DriftEngine.MAX_STORED) {
            body.addProperty("fuel", fuel);
        }
    }

    /**
     * The {@code photos} field: every community photo the build holds, as {@code {id}} or {@code {key}}.
     * It replaces the relay's list, so an empty array means "holds none"; null sends nothing and the
     * relay keeps what it has.
     */
    private static void addPhotos(JsonObject body, JsonArray photos) {
        if (photos != null) body.add("photos", photos);
    }

    /**
     * The {@code lootPrefabs} field: the prefab document is a JSON object of id → file text, sent as
     * an object rather than a string so the relay can file each prefab under the author without a
     * second parse. Silence (null/blank/unparseable) sends nothing, which the relay reads as
     * "leave the links alone".
     */
    static void addLootPrefabs(JsonObject body, String lootPrefabs) {
        if (lootPrefabs == null || lootPrefabs.isBlank()) return;
        try {
            JsonElement doc = JsonParser.parseString(lootPrefabs);
            if (doc.isJsonObject() && doc.getAsJsonObject().size() > 0) body.add("lootPrefabs", doc);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Loot prefabs document would not parse — sending the build without it");
        }
    }

    /**
     * Full save of a build this player OWNS, authed by the build's durable owner {@code secret} rather
     * than by a lease token.
     *
     * <p>The author's counterpart to {@link #save}, which is the rider's path. A lease is a
     * drifting-carriage rule — it keeps two worlds from fighting over one carriage mid-ride — and
     * putting an authored build behind it let any live rider lock its own author out: the save had to
     * {@link #claim} first, and a claim answers {@code in_use} while somebody is out on their train,
     * so an editor save silently stopped syncing. This needs no lease, and takes none: whoever is
     * riding keeps riding.</p>
     *
     * <p>{@code world} is this process's holder token, carried only so the edit trail records where
     * the save came from. {@link CallStatus#UNKNOWN} is a 404, which on this path is ambiguous by
     * design — an unknown build, or a relay too old to have the route — and the caller falls back
     * accordingly.</p>
     */
    public static CompletableFuture<CallStatus> ownerSave(int id, String secret, String blocksBase64,
                                                          String text, int baseSeq) {
        return ownerSave(id, secret, blocksBase64, text, baseSeq, null);
    }

    /**
     * As above, replacing the build's sidecar document too — the author's re-save path, and the
     * counterpart of {@link #save(int, String, String, String, int, String)} on the lease path.
     *
     * @param sidecars the document from {@code TemplateSidecars.collect}; null or empty leaves
     *                 whatever the relay already holds
     */
    public static CompletableFuture<CallStatus> ownerSave(int id, String secret, String blocksBase64,
                                                          String text, int baseSeq, String sidecars) {
        return ownerSave(id, secret, blocksBase64, text, baseSeq, sidecars, null);
    }

    /** As above, with the loot prefabs the build's chests link to — see {@link #submitBuild}. */
    public static CompletableFuture<CallStatus> ownerSave(int id, String secret, String blocksBase64,
                                                          String text, int baseSeq, String sidecars,
                                                          String lootPrefabs) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        body.addProperty("secret", secret == null ? "" : secret);
        body.addProperty("blocks", blocksBase64);
        body.addProperty("baseSeq", baseSeq);
        body.addProperty("world", WORLD);
        if (text != null && !text.isEmpty()) body.addProperty("text", text);
        if (sidecars != null && !sidecars.isEmpty()) body.addProperty("sidecars", sidecars);
        addLootPrefabs(body, lootPrefabs);
        return statusPost("/carriages/owner-save", body, blocksBase64);
    }

    public static CompletableFuture<CallStatus> heartbeat(int id, String token, String holderUuid, String holderName) {
        return heartbeat(id, token, holderUuid, holderName, -1);
    }

    /** As above, carrying the build's Drifting Engine Block {@code fuel} (-1 says nothing). */
    public static CompletableFuture<CallStatus> heartbeat(int id, String token, String holderUuid, String holderName,
                                                          int fuel) {
        return heartbeat(id, token, holderUuid, holderName, fuel, null);
    }

    /**
     * As above, carrying the build's {@code nameId} too. The relay only keeps it when the build has none
     * yet, so every heartbeat may send it: an older build gets this world's, and never more than one.
     */
    public static CompletableFuture<CallStatus> heartbeat(int id, String token, String holderUuid, String holderName,
                                                          int fuel, String nameId) {
        return heartbeat(id, token, holderUuid, holderName, fuel, nameId, null);
    }

    /** As above, saying which pool the holder's world is in (see {@link #delta} with a mode). */
    public static CompletableFuture<CallStatus> heartbeat(int id, String token, String holderUuid, String holderName,
                                                          int fuel, String nameId, String mode) {
        JsonObject body = new JsonObject();
        addFuel(body, fuel);
        addNameId(body, nameId);
        addMode(body, mode);
        body.addProperty("id", id);
        body.addProperty("token", token);
        // Carries the host uuid so the relay can backfill a lease claimed before any player was in the
        // level (world-load spawn) — otherwise those stay attributed to nobody for their whole hold.
        if (holderUuid != null && !holderUuid.isEmpty()) body.addProperty("uuid", holderUuid);
        // The name backfills on the same terms but independently: consent may be granted after the lease
        // was claimed, so the name can legitimately arrive later than the uuid did.
        if (holderName != null && !holderName.isEmpty()) body.addProperty("name", holderName);
        return statusPost("/carriages/heartbeat", body);
    }

    /** Return the lease. A non-empty {@code blocksBase64} does a final compacting save (advances {@code baseSeq}). */
    public static CompletableFuture<CallStatus> returnLease(int id, String token, String blocksBase64, String text, int baseSeq) {
        return returnLease(id, token, blocksBase64, text, baseSeq, -1);
    }

    /**
     * As above, carrying the build's Drifting Engine Block {@code fuel} (-1 says nothing). A build returned at
     * zero is retired: the relay never leases it again.
     */
    public static CompletableFuture<CallStatus> returnLease(int id, String token, String blocksBase64, String text,
                                                            int baseSeq, int fuel) {
        return returnLease(id, token, blocksBase64, text, baseSeq, fuel, null);
    }

    /** As above; {@code photos} (null says nothing) rides only with final blocks, like {@code text}. */
    public static CompletableFuture<CallStatus> returnLease(int id, String token, String blocksBase64, String text,
                                                            int baseSeq, int fuel, JsonArray photos) {
        return returnLease(id, token, blocksBase64, text, baseSeq, fuel, photos, null);
    }

    /** As above, saying which pool the holder's world is in (see {@link #delta} with a mode). */
    public static CompletableFuture<CallStatus> returnLease(int id, String token, String blocksBase64, String text,
                                                            int baseSeq, int fuel, JsonArray photos, String mode) {
        JsonObject body = new JsonObject();
        addFuel(body, fuel);
        addMode(body, mode);
        body.addProperty("id", id);
        body.addProperty("token", token);
        if (blocksBase64 == null || blocksBase64.isEmpty()) return statusPost("/carriages/return", body);
        // A final blob other worlds would refuse is left off: the lease still goes back, and the relay
        // keeps the build as it last accepted it.
        return uploadable(blocksBase64, "/carriages/return").thenCompose(ok -> {
            if (ok) {
                body.addProperty("blocks", blocksBase64);
                body.addProperty("baseSeq", baseSeq);
                if (text != null && !text.isEmpty()) body.addProperty("text", text);
                addPhotos(body, photos);
            }
            return statusPost("/carriages/return", body);
        });
    }

    // ---- death / report (fire-and-forget) ----

    /**
     * Record that a player died aboard this leased carriage. Fire-and-forget like {@link #report}, and
     * for a stronger reason: a Dungeon Train death tears the world down shortly afterwards, so there is
     * no later tick to retry on and nothing to hand a result to. The relay counts each call once, so a
     * dropped call loses one death and a retried one would invent a second — hence exactly one send.
     *
     * <p>{@code uuid} and {@code name} are the DEAD player, not this world's lease holder; both are
     * omitted for a player without network consent, and the relay then counts the death without naming
     * anyone.</p>
     */
    public static void death(int id, String token, String uuid, String name) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        body.addProperty("token", token);
        if (uuid != null && !uuid.isEmpty()) body.addProperty("uuid", uuid);
        if (name != null && !name.isEmpty()) body.addProperty("name", name);
        post("/carriages/death", body); // ignore result
    }


    public static void report(int id, String reporterUuid, String reason) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        if (reporterUuid != null) body.addProperty("uuid", reporterUuid);
        if (reason != null) body.addProperty("reason", reason);
        post("/carriages/report", body); // ignore result
    }

    // ---- transport ----

    static JsonObject dims(int l, int h, int w) {
        JsonObject d = new JsonObject();
        d.addProperty("l", l);
        d.addProperty("h", h);
        d.addProperty("w", w);
        return d;
    }

    /** POST the JSON body to this build's own relay — see {@link RelayTarget#dev()}. */
    private static CompletableFuture<HttpResponse<String>> post(String path, JsonObject body) {
        return post(RelayTarget.dev(), path, body);
    }

    /**
     * POST the JSON body to a named relay; resolves to the HttpResponse (null on transport failure).
     *
     * <p>The base URL is a parameter for one reason only: My Builds' live toggle, which reads the
     * production pool from a dev build. Everything else goes through {@link #post(String, JsonObject)}
     * and cannot address another relay by accident.</p>
     */
    static CompletableFuture<HttpResponse<String>> post(String baseUrl, String path, JsonObject body) {
        return postAttempt(baseUrl, path, body, REQUEST_TIMEOUT).thenApply(RelayRetry.Transport::resp);
    }

    /**
     * One POST within {@code budget}, keeping the failure when there is one.
     *
     * <p>{@link #post} collapses every transport failure to null, which is all its callers can act on.
     * A retrying caller needs more: whether the relay answered at all (the only thing that decides a
     * retry) and, at the end, whether it was the clock — so this resolves to a
     * {@link RelayRetry.Transport} and never completes exceptionally.</p>
     */
    private static CompletableFuture<RelayRetry.Transport> postAttempt(String baseUrl, String path,
                                                                        JsonObject body, Duration budget) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(budget == null ? REQUEST_TIMEOUT : budget)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .thenApply(RelayRetry.Transport::of)
                    .exceptionally(e -> {
                        LOGGER.debug("[DungeonTrain] carriage {} failed: {}", path, e.toString());
                        return RelayRetry.Transport.failed(e);
                    });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] carriage {} failed to start: {}", path, t.toString());
            return CompletableFuture.completedFuture(RelayRetry.Transport.failed(t));
        }
    }

    /**
     * Say that no attempt got an answer, at WARN — with how many were made and how long each had,
     * so a log line can tell "the relay was slow" from "the relay was gone" at a glance.
     */
    private static void logNoResponse(String path, FetchPatience patience, int attempts,
                                      RelayRetry.Transport last, long elapsedMs) {
        StringBuilder budgets = new StringBuilder();
        for (int i = 0; i < attempts && i < patience.budgets.size(); i++) {
            if (i > 0) budgets.append(", ");
            budgets.append(patience.budgets.get(i).toSeconds()).append('s');
        }
        // The elapsed time is here because the budgets alone mislead: a connect that never lands
        // dies on the HttpClient's connect timeout, well inside the budget, and a line reading
        // "(20s, 30s): timed out" after 17s sends the reader hunting for a slow relay that was
        // in fact never reached.
        LOGGER.warn("[DungeonTrain] relay {} failed after {} attempt(s) (budgets {}) in {}ms: {}",
                path, attempts, budgets, elapsedMs,
                last.connectFailed() ? "could not connect"
                        : last.timedOut() ? "timed out" : "no response");
    }

    /** POST that only cares about success/forbidden/unknown for save/heartbeat/return. */
    /**
     * Resolves true when {@code blocks} is within what other worlds will decode
     * ({@link CarriageBlockSnapshot#withinRelayLimits}). The check decodes the blob, so it runs off the
     * caller's thread. Uploading a build no world can read would only put it in every lease's way.
     */
    private static CompletableFuture<Boolean> uploadable(String blocks, String path) {
        if (blocks == null || blocks.isEmpty()) return CompletableFuture.completedFuture(true);
        return CompletableFuture.supplyAsync(() -> {
            boolean ok = CarriageBlockSnapshot.withinRelayLimits(blocks);
            if (!ok) {
                LOGGER.warn("[DungeonTrain] {}: build is over the size other worlds accept ({} chars) — not uploading it.",
                        path, blocks.length());
            }
            return ok;
        });
    }

    /** {@link #post}, unless {@code blocks} is over the size limit: then resolves to null, as no answer does. */
    private static CompletableFuture<HttpResponse<String>> postBlocks(String path, JsonObject body, String blocks) {
        return uploadable(blocks, path).thenCompose(ok -> ok
                ? post(path, body)
                : CompletableFuture.completedFuture(null));
    }

    /** {@link #statusPost}, for a call that carries {@code blocks}; an oversize blob resolves to ERROR. */
    private static CompletableFuture<CallStatus> statusPost(String path, JsonObject body, String blocks) {
        return uploadable(blocks, path).thenCompose(ok -> ok
                ? statusPost(path, body)
                : CompletableFuture.completedFuture(CallStatus.ERROR));
    }

    private static CompletableFuture<CallStatus> statusPost(String path, JsonObject body) {
        return post(path, body).thenApply(resp -> {
            if (resp == null) return CallStatus.ERROR;
            int sc = resp.statusCode();
            if (sc / 100 == 2) return CallStatus.OK;
            if (sc == 403) return CallStatus.FORBIDDEN;
            if (sc == 404) return CallStatus.UNKNOWN;
            return CallStatus.ERROR;
        });
    }

    /**
     * Say why a build-lifecycle call failed, at WARN.
     *
     * <p>{@link #post} reports the underlying exception at DEBUG, and the callers collapse every
     * failure into a single "couldn't upload" for the player — so without this a timeout, a refused
     * connection and an HTTP 400 are indistinguishable in the log, and diagnosing one means reading
     * timestamps. Deliberately NOT inside {@link #post} or {@link #statusPost}: those also carry the
     * in-play save/heartbeat/contribute traffic, which fails on a cadence for any offline player and
     * would turn ordinary offline play into a wall of warnings. Uploading a build is rare and
     * deliberate, so one line per failure earns its place.</p>
     *
     * @param resp the response, or null when there was none — timed out, or never connected
     */
    private static void logFailure(String path, HttpResponse<String> resp) {
        if (resp == null) {
            LOGGER.warn("[DungeonTrain] relay {} failed: no response (timed out after {}s, or could not connect)",
                    path, REQUEST_TIMEOUT.toSeconds());
            return;
        }
        String body = resp.body() == null ? "" : resp.body();
        if (body.length() > 200) {
            body = body.substring(0, 200) + "\u2026";
        }
        LOGGER.warn("[DungeonTrain] relay {} failed: HTTP {} {}", path, resp.statusCode(), body);
    }

    /** Parse a 2xx JSON object with {@code ok:true}, or null. */
    static JsonObject okJson(HttpResponse<String> resp) {
        if (resp == null || resp.statusCode() / 100 != 2) return null;
        try {
            JsonElement root = JsonParser.parseString(resp.body());
            if (!root.isJsonObject()) return null;
            JsonObject o = root.getAsJsonObject();
            return (o.has("ok") && o.get("ok").getAsBoolean()) ? o : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
