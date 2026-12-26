package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.builder.relay.BuilderReviewState;
import games.brennan.dungeontrain.builder.relay.ReviewTally;
import games.brennan.dungeontrain.builder.relay.SubmitNote;
import games.brennan.dungeontrain.client.builder.BuilderProfileState;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Server → client: this player's relay build profile.
 *
 * <p>The answer to {@link BuilderProfileRequestPacket}, and the reason the profile is a packet at all:
 * the relay client lives on the server side, so the screen cannot ask the relay itself. What crosses
 * here is what the relay already reduced to metadata — no blocks blob — and the client draws each tile
 * from the LOCAL template of the same name.</p>
 *
 * <p>{@code status} distinguishes an empty profile from a relay that couldn't be reached, which the
 * screen must not conflate: one says "you haven't uploaded anything", the other says "we don't know".</p>
 *
 * <p>{@code ownerUuid} says WHOSE profile this is. On a dev build the screen can be showing somebody
 * else's builds, and two asks can be in flight at once — so the screen matches this against the
 * profile it is displaying and drops anything else, rather than drawing one player's builds under
 * another's name. {@code mine} answers the same question for the ordinary case without the screen
 * having to know its own uuid, and {@code ownerName} names the player for their own profile; a
 * foreign one is named by the creator row the screen picked.</p>
 */
public record BuilderProfilePacket(Status status, List<Entry> builds, String ownerUuid,
                                   String ownerName, boolean mine) implements CustomPacketPayload {

    /** Why the list is what it is. */
    public enum Status {
        /** The relay answered; {@link #builds} is the whole profile (possibly empty). */
        OK,
        /** The relay could not be reached, or the answer was unusable. */
        UNAVAILABLE,
        /** Profiles are switched off on this server. Nothing the player can change from here. */
        DISABLED,
        /**
         * Profiles are on, but this player's client has not granted network consent, so none of their
         * builds are on the relay. Unlike {@link #DISABLED} this is the player's own setting to flip.
         *
         * <p>Appended last on purpose: the payload codes this enum by ordinal
         * ({@code buf.readEnum}), so a new constant may only ever be added at the end.</p>
         */
        NO_CONSENT,
        /**
         * Consent has not been mirrored yet — the login sync is still in flight. Distinct from
         * {@link #NO_CONSENT} so a race never tells a consenting player that they declined.
         */
        CONSENT_PENDING
    }

    /**
     * One build in the profile.
     *
     * @param relayId    the relay's id — what a publish action names
     * @param kind       the relay's kind string ({@code carriage}, {@code portal_room}, …)
     * @param subKind    the part/track kind, or empty
     * @param buildName  the template name, which is also how the client finds the local file to draw
     * @param published  whether it is on the train
     * @param flag       the moderation verdict, so a withheld build can say why it isn't appearing
     * @param review     where it stands in the submission queue ({@link BuilderReviewState}). Distinct
     *                   from {@code published}, which is only the author's own intent: a submitted
     *                   build is published AND waiting, and the screen has to say which
     * @param stage      the stage it was authored in, or empty
     * @param changes    how many recorded changes it has — a rough "how much work is in this"
     * @param favourite  whether the VIEWER has starred it — not the owner, which is the same player
     *                   on every path but the dev one, where the builds are somebody else's and the
     *                   stars on them are still your own
     * @param ownerUuid  who built it, and @param ownerName what to call them. Redundant on a profile
     *                   listing, where every build has the same author; load-bearing on a favourites
     *                   listing, which spans owners and captions each tile with whose work it is
     * @param templateCopy the relay recognises it as an unmodified copy of a shipped template. Only
     *                   ever true on the owner's own listing — nobody else is shown these, and no
     *                   count includes them — so the tile can say why it is not counted as a build
     * @param note       what the author answered when submitting it for review — the editor's
     *                   Submitted answers page. Only a profile listing carries it; empty otherwise
     * @param reviewComment what the reviewer told the author alongside the verdict — read with
     *                   {@code review}, and empty when nothing was said. Only a profile listing
     *                   carries it, like {@code note}
     * @param l          the build's length as the relay recorded it on upload; 0 when it did not say
     * @param h          its height, as {@code l}
     * @param w          its width, as {@code l}
     * @param blocksChars how long the stored blocks blob is, in characters — what the build costs to
     *                   bring down. 0 from a relay that did not say
     * @param reviews    what other players voted and said while the build waits for approval. Only a
     *                   profile listing carries it, like {@code note}
     */
    public record Entry(int relayId, String kind, String subKind, String buildName, boolean published,
                        String flag, String review, String stage, int changes,
                        boolean favourite, String ownerUuid, String ownerName, boolean templateCopy,
                        SubmitNote note, String reviewComment, String reviewVersion, String reviewVersionOp,
                        int l, int h, int w, long blocksChars, ReviewTally reviews) {
        public Entry {
            reviews = reviews == null ? ReviewTally.EMPTY : reviews;
            note = note == null ? SubmitNote.EMPTY : note;
            reviewComment = reviewComment == null ? "" : reviewComment;
            reviewVersion = reviewVersion == null ? "" : reviewVersion;
            reviewVersionOp = reviewVersionOp == null ? "" : reviewVersionOp;
            l = Math.max(0, l);
            h = Math.max(0, h);
            w = Math.max(0, w);
            blocksChars = Math.max(0L, blocksChars);
        }

        /** This entry with the votes on it but none of the comments: what a Kid account is shown. */
        Entry withoutReviewComments() {
            return new Entry(relayId, kind, subKind, buildName, published, flag, review, stage, changes, favourite,
                    ownerUuid, ownerName, templateCopy, note, reviewComment, reviewVersion, reviewVersionOp,
                    l, h, w, blocksChars, new ReviewTally(reviews.up(), reviews.down(), reviews.stars(), List.of()));
        }

        /** An entry nobody has reviewed. */
        public Entry(int relayId, String kind, String subKind, String buildName, boolean published,
                     String flag, String review, String stage, int changes,
                     boolean favourite, String ownerUuid, String ownerName, boolean templateCopy,
                     SubmitNote note, String reviewComment, String reviewVersion, String reviewVersionOp,
                     int l, int h, int w, long blocksChars) {
            this(relayId, kind, subKind, buildName, published, flag, review, stage, changes, favourite,
                    ownerUuid, ownerName, templateCopy, note, reviewComment, reviewVersion, reviewVersionOp,
                    l, h, w, blocksChars, ReviewTally.EMPTY);
        }

        /** An entry with no size — the shape from before the relay's dims and blob length rode along. */
        public Entry(int relayId, String kind, String subKind, String buildName, boolean published,
                     String flag, String review, String stage, int changes,
                     boolean favourite, String ownerUuid, String ownerName, boolean templateCopy,
                     SubmitNote note, String reviewComment, String reviewVersion, String reviewVersionOp) {
            this(relayId, kind, subKind, buildName, published, flag, review, stage, changes, favourite,
                    ownerUuid, ownerName, templateCopy, note, reviewComment, reviewVersion, reviewVersionOp,
                    0, 0, 0, 0L);
        }

        /** An entry with a comment but no resubmit rule. */
        public Entry(int relayId, String kind, String subKind, String buildName, boolean published,
                     String flag, String review, String stage, int changes,
                     boolean favourite, String ownerUuid, String ownerName, boolean templateCopy,
                     SubmitNote note, String reviewComment) {
            this(relayId, kind, subKind, buildName, published, flag, review, stage, changes, favourite,
                    ownerUuid, ownerName, templateCopy, note, reviewComment, "", "");
        }

        /** An entry with answers but no reviewer's comment. */
        public Entry(int relayId, String kind, String subKind, String buildName, boolean published,
                     String flag, String review, String stage, int changes,
                     boolean favourite, String ownerUuid, String ownerName, boolean templateCopy,
                     SubmitNote note) {
            this(relayId, kind, subKind, buildName, published, flag, review, stage, changes, favourite,
                    ownerUuid, ownerName, templateCopy, note, "");
        }

        /** This entry with a different verdict, comment and rule — the optimistic flip after a review press. */
        public Entry withReview(String newReview, String newComment, String newVersion, String newOp) {
            return new Entry(relayId, kind, subKind, buildName, published, flag, newReview, stage, changes,
                    favourite, ownerUuid, ownerName, templateCopy, note, newComment, newVersion, newOp,
                    l, h, w, blocksChars, reviews);
        }

        /** An entry with no submission answers — every listing but a profile's. */
        public Entry(int relayId, String kind, String subKind, String buildName, boolean published,
                     String flag, String review, String stage, int changes,
                     boolean favourite, String ownerUuid, String ownerName, boolean templateCopy) {
            this(relayId, kind, subKind, buildName, published, flag, review, stage, changes, favourite,
                    ownerUuid, ownerName, templateCopy, SubmitNote.EMPTY);
        }
    }

    public static final Type<BuilderProfilePacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "builder_profile"));

    /** Bound generously above any real id/name, and low enough that a hostile packet can't allocate wildly. */
    private static final int MAX_STRING = 64;
    private static final int MAX_ENTRIES = 512;
    /** Review comments one listing carries, over all its builds: well inside what one packet may hold. */
    private static final int MAX_COMMENTS = 1000;

    public static final StreamCodec<FriendlyByteBuf, BuilderProfilePacket> STREAM_CODEC =
        StreamCodec.of(
            (buf, packet) -> {
                buf.writeEnum(packet.status);
                buf.writeUtf(packet.ownerUuid, MAX_STRING);
                buf.writeUtf(packet.ownerName, MAX_STRING);
                buf.writeBoolean(packet.mine);
                writeEntries(buf, packet.builds);
            },
            buf -> {
                Status status = buf.readEnum(Status.class);
                String ownerUuid = buf.readUtf(MAX_STRING);
                String ownerName = buf.readUtf(MAX_STRING);
                boolean mine = buf.readBoolean();
                return new BuilderProfilePacket(status, readEntries(buf), ownerUuid, ownerName, mine);
            }
        );

    /**
     * The entry list, on the wire.
     *
     * <p>Shared with {@link BuilderFavouritesPacket}, which carries the same rows for a different
     * question — so the two cannot drift into writing an {@code Entry} differently, which in a
     * hand-written positional codec means reading one wrong.</p>
     *
     * <p>New fields go at the END, for the same reason: the order here IS the format.</p>
     */
    static void writeEntries(FriendlyByteBuf buf, List<Entry> entries) {
        int n = Math.min(entries.size(), MAX_ENTRIES);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            Entry e = entries.get(i);
            buf.writeVarInt(e.relayId());
            buf.writeUtf(e.kind(), MAX_STRING);
            buf.writeUtf(e.subKind(), MAX_STRING);
            buf.writeUtf(e.buildName(), MAX_STRING);
            buf.writeBoolean(e.published());
            buf.writeUtf(e.flag(), MAX_STRING);
            buf.writeUtf(e.review(), MAX_STRING);
            buf.writeUtf(e.stage(), MAX_STRING);
            buf.writeVarInt(e.changes());
            buf.writeBoolean(e.favourite());
            buf.writeUtf(e.ownerUuid(), MAX_STRING);
            buf.writeUtf(e.ownerName(), MAX_STRING);
            buf.writeBoolean(e.templateCopy());
            buf.writeUtf(e.note().redstone(), BuilderProfileActionPacket.NOTE_MAX);
            buf.writeUtf(e.note().loot(), BuilderProfileActionPacket.NOTE_MAX);
            buf.writeUtf(e.note().notes(), BuilderProfileActionPacket.NOTE_MAX);
            buf.writeUtf(e.reviewComment(), BuilderProfileActionPacket.NOTE_MAX);
            buf.writeUtf(e.reviewVersion(), MAX_STRING);
            buf.writeUtf(e.reviewVersionOp(), MAX_STRING);
            buf.writeVarInt(e.l());
            buf.writeVarInt(e.h());
            buf.writeVarInt(e.w());
            buf.writeVarLong(e.blocksChars());
            writeReviews(buf, e.reviews());
        }
    }

    /** The other half of {@link #writeEntries}. */
    static List<Entry> readEntries(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), MAX_ENTRIES);
        List<Entry> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(new Entry(buf.readVarInt(), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING),
                    buf.readUtf(MAX_STRING), buf.readBoolean(), buf.readUtf(MAX_STRING),
                    buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING), buf.readVarInt(),
                    buf.readBoolean(), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING),
                    buf.readBoolean(), new SubmitNote(buf.readUtf(BuilderProfileActionPacket.NOTE_MAX),
                        buf.readUtf(BuilderProfileActionPacket.NOTE_MAX),
                        buf.readUtf(BuilderProfileActionPacket.NOTE_MAX)),
                    buf.readUtf(BuilderProfileActionPacket.NOTE_MAX), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarLong(), readReviews(buf)));
        }
        return List.copyOf(out);
    }

    private static void writeReviews(FriendlyByteBuf buf, ReviewTally reviews) {
        buf.writeVarInt(reviews.up());
        buf.writeVarInt(reviews.down());
        buf.writeVarInt(reviews.stars());
        buf.writeVarInt(reviews.comments().size());
        for (ReviewTally.Comment c : reviews.comments()) {
            buf.writeUtf(c.name(), ReviewTally.NAME_MAX);
            buf.writeUtf(c.text(), ReviewTally.COMMENT_MAX);
            buf.writeVarLong(c.ts());
        }
    }

    private static ReviewTally readReviews(FriendlyByteBuf buf) {
        int up = buf.readVarInt();
        int down = buf.readVarInt();
        int stars = buf.readVarInt();
        int n = Math.min(buf.readVarInt(), ReviewTally.MAX_COMMENTS);
        List<ReviewTally.Comment> comments = new ArrayList<>(Math.max(0, n));
        for (int i = 0; i < n; i++) {
            comments.add(new ReviewTally.Comment(buf.readUtf(ReviewTally.NAME_MAX),
                    buf.readUtf(ReviewTally.COMMENT_MAX), buf.readVarLong()));
        }
        return new ReviewTally(up, down, stars, comments);
    }

    public static BuilderProfilePacket of(Status status, String ownerUuid, String ownerName, boolean mine) {
        return new BuilderProfilePacket(status, List.of(), ownerUuid, ownerName, mine);
    }

    /** Reduce the relay's rows to what the screen draws. */
    public static BuilderProfilePacket of(List<SharedCarriageClient.ProfileBuild> rows,
                                          String ownerUuid, String ownerName, boolean mine) {
        List<Entry> out = new ArrayList<>(Math.min(rows.size(), MAX_ENTRIES));
        int comments = 0;
        for (SharedCarriageClient.ProfileBuild r : rows) {
            if (out.size() >= MAX_ENTRIES) break;
            comments += r.reviews().comments().size();
            out.add(comments > MAX_COMMENTS ? entryOf(r).withoutReviewComments() : entryOf(r));
        }
        return new BuilderProfilePacket(Status.OK, List.copyOf(out), ownerUuid, ownerName, mine);
    }

    /** This listing as {@code player} may see it: a Kid account reads no comments, on its own builds either. */
    BuilderProfilePacket shownTo(ServerPlayer player) {
        if (!ContentModeMirror.isKid(player)) return this;
        return new BuilderProfilePacket(status, builds.stream().map(Entry::withoutReviewComments).toList(),
                ownerUuid, ownerName, mine);
    }

    /**
     * One relay row as the screen's entry. Shared with {@link BuilderFavouritesPacket} so a build
     * described one way in My Builds is described the same way in Favourites.
     */
    static Entry entryOf(SharedCarriageClient.ProfileBuild r) {
        return new Entry(r.id(), r.kind(), r.subKind(), r.buildName(),
                "published".equals(r.visibility()), r.flag(), BuilderReviewState.of(r.review()),
                r.stage(), r.changeCount(), r.favourite(), r.ownerUuid(), r.ownerName(),
                r.templateCopy(), r.note(), r.reviewComment(), r.reviewVersion(), r.reviewVersionOp(),
                r.l(), r.h(), r.w(), r.blocksChars(), r.reviews());
    }

    /** How many entries a listing packet will carry — shared with {@link BuilderFavouritesPacket}. */
    static int maxEntries() {
        return MAX_ENTRIES;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BuilderProfilePacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> BuilderProfileState.accept(packet));
    }
}
