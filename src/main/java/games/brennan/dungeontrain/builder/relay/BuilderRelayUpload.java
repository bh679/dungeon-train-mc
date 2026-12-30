package games.brennan.dungeontrain.builder.relay;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.builder.BuilderSave;
import games.brennan.dungeontrain.building.BuildingUpload;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.discord.BuildSubmitReporter;
import games.brennan.dungeontrain.editor.EditorAuthority;
import games.brennan.dungeontrain.editor.TemplateLootPrefabs;
import games.brennan.dungeontrain.editor.TemplateSidecars;
import games.brennan.dungeontrain.editor.relay.EditorRelayWrite;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.event.SharedCarriageMode;
import games.brennan.dungeontrain.net.BuilderUploadStatusPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.relay.RelayTarget;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import games.brennan.dungeontrain.train.CarriageBlockSnapshot;
import games.brennan.dungeontrain.train.CarriageEntitySnapshot;
import games.brennan.dungeontrain.train.CarriageSnapshotTemplate;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.concurrent.CompletableFuture;

/**
 * Sends a Train Builder save to the player's relay profile.
 *
 * <p>Runs after {@link BuilderSave} has written the template to disk, and never instead of it: the
 * local file is the build, and the relay copy is a second home for it. So every failure here is
 * reported and dropped — a relay that is down, a build too big for the wire, a lease somebody else is
 * holding — and the player still has exactly what they saved.</p>
 *
 * <p>Two phases, split by which thread may do them. The capture reads the world, so it happens
 * synchronously on the server thread while the blocks are still the ones that were just saved; the
 * upload is a network call and resolves later, back on the server thread, to record what the relay
 * assigned and tell the player.</p>
 *
 * <p>A build goes up <b>private</b>: {@code visibility=profile}, which the relay keeps out of the pool
 * entirely. Putting it on the train is a separate, deliberate act — see
 * {@link #submitToTrain}.</p>
 */
public final class BuilderRelayUpload {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * The relay's own cap on a blocks blob is ~700k base64 chars. Refusing a hair below it means the
     * player is told their build is too big by the game, in the builder, rather than by a 400 from a
     * server they can't see.
     */
    public static final int MAX_BLOCKS_CHARS = 690_000;

    private BuilderRelayUpload() {}

    /**
     * Everything a save sends besides its blocks: the sidecar document and the loot-prefab document,
     * both from {@code afterSave}'s read of the files the save just wrote. Bundled so the several
     * upload routes below pass one thing through rather than growing a parameter per document.
     */
    record Extras(String sidecars, String lootPrefabs) {}

    /**
     * Whether this player's builder saves may be uploaded at all: the server has to have opted in, and
     * the player's own client has to have granted network consent. Fail-closed, and the same posture
     * {@code SharedCarriageGate.canContribute} takes for in-play contributions.
     */
    public static boolean canUpload(ServerPlayer player) {
        if (player == null) return false;
        return DungeonTrainConfig.isBuilderProfileEnabled() && NetworkConsentMirror.isGranted(player);
    }

    /**
     * Upload what a save just wrote.
     *
     * <p>The first upload of a template {@code submit}s it and keeps the lease the relay hands back —
     * that lease is what an unpublished build IS, on the relay's side, and holding it is also what
     * keeps the row safe from the pool's ring eviction. Later saves of the same template {@code save}
     * through that lease, so a build has one profile entry however many times it is saved.</p>
     *
     * @param stageId the stage the build belongs to, from whichever tool did the saving — a builder
     *                world's current stage, or an editor template's own stage link. A parameter
     *                rather than a read of {@code DungeonTrainWorldData.builderStage()} because that
     *                field describes a builder world and means nothing in an ordinary one.
     */
    public static void afterSave(ServerPlayer player, ServerLevel level, BuilderSave.Written written,
                                 String stageId) {
        afterSave(player, level, written, stageId, null);
    }

    /**
     * As above, for a save whose blocks are the <b>file</b> rather than the plot.
     *
     * <p>{@code template} is the stored template NBT the save just wrote, or null to capture
     * {@code written}'s volume from the world as every train piece does. A building is the one kind
     * that passes it: its file is not its plot — the save trims the empty margin and keeps the air
     * inside, which a world capture would undo — and the relay's hash of the upload has to be the
     * hash of that file, because that is what an accepted building is later recognised by
     * ({@link BuildingUpload}).</p>
     */
    public static void afterSave(ServerPlayer player, ServerLevel level, BuilderSave.Written written,
                                 String stageId, CompoundTag template) {
        if (written == null || !canUpload(player)) return;
        String gateKey = BuilderRelayBuilds.keyOf(BuilderRelayKinds.idOf(written.kind()), written.subKind(), written.id());
        if (SUBMITS.isSubmitting(gateKey)) {
            // This build's first upload is still out. Wait for it, so this save lands on the row it
            // makes instead of submitting a second one (see BuilderSubmitGate).
            SUBMITS.holdLatest(gateKey, () -> afterSave(player, level, written, stageId, template));
            return;
        }
        String blocks;
        String text;
        int mobsLeftOut = 0;
        try {
            if (template != null) {
                BuildingUpload.Upload upload = BuildingUpload.of(template);
                mobsLeftOut = upload.leftOut();
                blocks = CarriageBlockSnapshot.encode(upload.snapshot());
                text = CarriageSnapshotTemplate.textOf(upload.snapshot());
            } else {
                CarriageBlockSnapshot.Captured captured = CarriageBlockSnapshot.captureLevel(
                        level, written.origin(), written.size(), level.registryAccess(),
                        DungeonTrainConfig.getSharedCarriageMaxEntities(), CarriageEntitySnapshot.Rule.AUTHORED);
                mobsLeftOut = captured.entities().leftOut();
                blocks = CarriageBlockSnapshot.encode(captured.tag());
                text = captured.text();
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Builder relay upload: could not capture '{}': {}", written.id(), t.toString());
            tell(player, "gui.dungeontrain.builder.profile.upload_failed", ChatFormatting.RED, written.id());
            settle(player, written, false, 0);
            return;
        }
        if (blocks.length() > MAX_BLOCKS_CHARS) {
            LOGGER.info("[DungeonTrain] Builder relay upload: '{}' is {} chars, over the {} limit — kept local only.",
                    written.id(), blocks.length(), MAX_BLOCKS_CHARS);
            tell(player, "gui.dungeontrain.builder.profile.too_big", ChatFormatting.YELLOW, written.id());
            settle(player, written, false, 0);
            return;
        }

        // From here the upload is really going out: the client shows "Uploading…" until the settle.
        DungeonTrainNet.sendTo(player, new BuilderUploadStatusPacket(
                kindName(written), written.id(), BuilderUploadStatusPacket.STARTED, 0));

        // Everything about the template that is not its blocks — see TemplateSidecars. Read from the
        // files on disk rather than plumbed through BuilderSave.Written and the save packet: those
        // files are the source of truth for both the builder and the editor call site, and the save
        // that just ran has already written them.
        // An editor whole room rides as a CARRIAGE build, but its sidecars are not the carriage
        // shell's of the same name — read them from the whole room's own stores.
        boolean wholeRoom = EditorRelayWrite.isWholeRoom(written);
        TemplateSidecars.Collected collected = wholeRoom
                ? TemplateSidecars.collectWholeRoomReport(written.subKind(), written.id())
                : TemplateSidecars.collectReport(written.kind(), written.subKind(), written.id());
        String sidecars = collected.doc();
        if (!collected.dropped().isEmpty()) {
            // Said out loud: a build that went up without its chest loot or variant pools looks
            // complete here and arrives hollow everywhere else, and nobody would know why.
            tell(player, collected.lostContainers()
                            ? "gui.dungeontrain.builder.profile.sidecars_dropped_loot"
                            : "gui.dungeontrain.builder.profile.sidecars_dropped",
                    ChatFormatting.YELLOW, written.id());
        }
        if (mobsLeftOut > 0) {
            // For the same reason: the save here keeps these mobs, so nothing else would say so.
            tell(player, "gui.dungeontrain.builder.profile.mobs_left_out", ChatFormatting.YELLOW,
                    written.id(), mobsLeftOut);
        }
        // And the loot prefabs those sidecars' chest links name — the ones this install authored.
        // Read from the same files, for the same reason; see TemplateLootPrefabs.
        String lootPrefabs = wholeRoom
                ? TemplateLootPrefabs.collectWholeRoom(written.id())
                : TemplateLootPrefabs.collect(written.kind(), written.subKind(), written.id());
        Extras extras = new Extras(sidecars, lootPrefabs);

        DungeonTrainWorldData data = DungeonTrainWorldData.get(level);
        String key = gateKey;
        BuilderRelayBuilds.Entry known = data.builderRelayBuilds().get(key);
        if (known != null && !known.token().isEmpty()) {
            saveThrough(player, level, key, known, blocks, text, extras, written);
            return;
        }
        if (known != null) {
            // Known build, but this world isn't holding the lease — it was published, or the lease
            // expired. The owner secret is authority enough to write anyway. Without one (a relay
            // dedupe, which no longer hands a secret or a lease back) it has to be recovered first.
            if (!known.secret().isEmpty()) {
                ownerSave(player, level, key, known, blocks, text, extras, written);
            } else {
                adoptThenSave(player, level, key, known, blocks, text, extras, written);
            }
            return;
        }
        if (!SUBMITS.begin(key)) {
            SUBMITS.holdLatest(key, () -> afterSave(player, level, written, stageId, template));
            return;
        }
        submitNew(player, level, key, blocks, text, extras, written, stageId);
    }

    /** One first upload per build at a time — see {@link BuilderSubmitGate}. */
    private static final BuilderSubmitGate SUBMITS = new BuilderSubmitGate();

    /**
     * End {@code key}'s first upload, however it went, and run the save that waited for it. Must be
     * reached on every path out of {@link #submitNew}: a key left claimed would hold every later save
     * of that build forever.
     */
    private static void releaseSubmit(ServerLevel level, String key) {
        Runnable waiting = SUBMITS.finish(key);
        if (waiting != null) onServer(level, waiting);
    }

    /**
     * First upload of this template from this world: save onto the player's own earlier upload of it
     * if there is one, else create the profile entry and remember what came back.
     *
     * <p>The earlier upload matters because an editor world is new every launch, so a world with no
     * record of a build is the normal case and not evidence that it was never uploaded.</p>
     *
     * <p>Creating is preceded by a check that there is room. A profile at the relay's cap does not reject the
     * next upload — it accepts it and deletes the author's oldest build to make room, silently. This
     * is the one path that adds a row, so it is the one place that can catch that before it happens
     * and let the player choose what goes instead. A save that stops here is still saved locally;
     * only the relay copy is withheld.</p>
     */
    private static void submitNew(ServerPlayer player, ServerLevel level, String key, String blocks, String text,
                                  Extras extras, BuilderSave.Written written, String stageId) {
        SharedCarriageClient.listMineWithCap(player.getUUID().toString(), player.getUUID().toString(),
                        RelayTarget.dev())
                .thenAccept(mine -> onServer(level, () -> {
                    SharedCarriageClient.ProfileBuild earlier = mine == null || !RelayOwnerProof.canProve(player)
                            ? null : BuilderRelayBuilds.newestFiledUnder(mine.builds(), key);
                    if (earlier != null) {
                        saveOntoEarlier(player, level, key, earlier.id(), mine, blocks, text, extras, written, stageId);
                        return;
                    }
                    submitIfRoom(player, level, key, mine, blocks, text, extras, written, stageId);
                }))
                .exceptionally(t -> {
                    releaseSubmit(level, key);
                    return failed(player, level, written, t);
                });
    }

    /**
     * Save onto a row the player uploaded from another world: recover its owner secret, remember it
     * here, and write as the owner. Without the secret (an offline account, a row since deleted) the
     * save is uploaded as a new build, as it would be with no earlier row.
     */
    private static void saveOntoEarlier(ServerPlayer player, ServerLevel level, String key, int earlierId,
                                        SharedCarriageClient.Mine mine, String blocks, String text,
                                        Extras extras, BuilderSave.Written written, String stageId) {
        BuilderRelayUpload.<Void>adopt(player, earlierId, verdict -> {
                    LOGGER.info("[DungeonTrain] Builder relay upload: '{}' is already build {}, but its key was not"
                            + " recovered ({}); uploading as new.", written.id(), earlierId, verdict);
                    onServer(level, () ->
                            submitIfRoom(player, level, key, mine, blocks, text, extras, written, stageId));
                    return null;
                }, (adoptedKey, adopted, kind) -> {
                    LOGGER.info("[DungeonTrain] Builder relay upload: '{}' saves onto earlier build {}.",
                            written.id(), earlierId);
                    onServer(level, () -> {
                        DungeonTrainWorldData live = DungeonTrainWorldData.get(level);
                        live.builderRelayBuilds().put(key, adopted);
                        live.markBuilderRelayBuildsDirty();
                        // Released only once this write is answered, so a save that waited lands after it.
                        ownerSave(player, level, key, adopted, blocks, text, extras, written)
                                .whenComplete((done, t) -> releaseSubmit(level, key));
                    });
                    return CompletableFuture.completedFuture(null);
                })
                .exceptionally(t -> {
                    releaseSubmit(level, key);
                    return failed(player, level, written, t);
                });
    }

    /** Create a new row, if the profile has room for one. Server thread; {@code mine} may be null. */
    private static void submitIfRoom(ServerPlayer player, ServerLevel level, String key,
                                     SharedCarriageClient.Mine mine, String blocks, String text,
                                     Extras extras, BuilderSave.Written written, String stageId) {
        // A failed listing is not evidence of a full profile. Upload rather than block —
        // the relay is the authority, and refusing a save because a check could not be
        // made would be the worse failure.
        if (mine != null && BuilderProfileCap.isFull(BuilderProfileCap.used(mine.builds()), mine.cap())) {
            tell(player, "gui.dungeontrain.builder.profile.full", ChatFormatting.YELLOW,
                    mine.cap());
            settle(player, written, false, 0);
            releaseSubmit(level, key);
            return;
        }
        submitNewNow(player, level, key, blocks, text, extras, written, stageId);
    }

    /** The upload itself, once there is known to be room for it. */
    private static void submitNewNow(ServerPlayer player, ServerLevel level, String key, String blocks,
                                     String text, Extras extras, BuilderSave.Written written,
                                     String stageId) {
        SharedCarriageClient.submitBuild(
                player.getUUID().toString(), player.getGameProfile().getName(), blocks,
                written.size().getX(), written.size().getY(), written.size().getZ(),
                text, stageId == null ? "" : stageId, poolFor(),
                BuilderRelayKinds.idOf(written.kind()), written.subKind(), written.id(), "profile",
                extras.sidecars(), extras.lootPrefabs())
                .thenAccept(result -> onServer(level, () -> {
                    if (result.isEmpty()) {
                        tell(player, "gui.dungeontrain.builder.profile.upload_failed", ChatFormatting.RED, written.id());
                        settle(player, written, false, 0);
                        releaseSubmit(level, key);
                        return;
                    }
                    SharedCarriageClient.BuildUpload up = result.get();
                    DungeonTrainWorldData live = DungeonTrainWorldData.get(level);
                    live.builderRelayBuilds().put(key,
                            new BuilderRelayBuilds.Entry(up.id(), up.secret(), up.token(), false));
                    live.markBuilderRelayBuildsDirty();
                    tell(player, "gui.dungeontrain.builder.profile.saved", ChatFormatting.GRAY, written.id());
                    settle(player, written, true, up.id());
                    // After the record is written, so the waiting save finds it and saves through it.
                    releaseSubmit(level, key);
                }))
                .exceptionally(t -> {
                    releaseSubmit(level, key);
                    return failed(player, level, written, t);
                });
    }

    /** A later save of a template this world still holds the lease on. */
    private static void saveThrough(ServerPlayer player, ServerLevel level, String key,
                                    BuilderRelayBuilds.Entry entry, String blocks, String text,
                                    Extras extras, BuilderSave.Written written) {
        SharedCarriageClient.save(entry.relayId(), entry.token(), blocks, text, 0, extras.sidecars(), extras.lootPrefabs())
                .thenAccept(status -> onServer(level, () -> {
                    if (status == SharedCarriageClient.CallStatus.OK) {
                        tell(player, "gui.dungeontrain.builder.profile.saved", ChatFormatting.GRAY, written.id());
                        settle(player, written, true, entry.relayId());
                        return;
                    }
                    if (status == SharedCarriageClient.CallStatus.UNKNOWN) {
                        // The relay no longer has this build (evicted, or an admin removed it). Forget
                        // it here too, so the next save uploads it fresh instead of retrying forever.
                        DungeonTrainWorldData live = DungeonTrainWorldData.get(level);
                        live.builderRelayBuilds().remove(key);
                        live.markBuilderRelayBuildsDirty();
                        tell(player, "gui.dungeontrain.builder.profile.gone", ChatFormatting.YELLOW, written.id());
                        settle(player, written, false, 0);
                        return;
                    }
                    if (status == SharedCarriageClient.CallStatus.FORBIDDEN) {
                        // Somebody else took the lease. Drop the stale token and write as the owner
                        // instead — the same route afterSave takes for a build it holds no lease on.
                        BuilderRelayBuilds.Entry tokenless = entry.withToken("");
                        DungeonTrainWorldData live = DungeonTrainWorldData.get(level);
                        live.builderRelayBuilds().put(key, tokenless);
                        live.markBuilderRelayBuildsDirty();
                        if (!tokenless.secret().isEmpty()) {
                            ownerSave(player, level, key, tokenless, blocks, text, extras, written);
                        } else {
                            claimThenSave(player, level, key, tokenless, blocks, text, extras, written);
                        }
                        return;
                    }
                    LOGGER.warn("[DungeonTrain] Builder relay upload: saving '{}' through its lease failed — {}",
                            written.id(), status);
                    tell(player, "gui.dungeontrain.builder.profile.upload_failed", ChatFormatting.RED, written.id());
                    settle(player, written, false, 0);
                }))
                .exceptionally(t -> failed(player, level, written, t));
    }

    /**
     * Save a build this world holds no lease on, as its owner.
     *
     * <p>The author's save is authoritative and nobody may block it. Taking a lease first — which is
     * what this path used to do — meant any stranger out riding a published build answered
     * {@code in_use}, and the player was told their build "is out on someone's train" for a save that
     * had already succeeded locally and would never sync however many times they repeated it. A lease
     * is a drifting-carriage rule, for two worlds editing one carriage mid-ride; an authored template
     * has one owner, and the {@code secret} the relay issued at submit is that ownership.</p>
     *
     * <p>Nobody is displaced: the relay writes the blob and leaves the rider's lease alone.</p>
     *
     * @return completes once the relay has answered this write
     */
    private static CompletableFuture<Void> ownerSave(ServerPlayer player, ServerLevel level, String key,
                                                     BuilderRelayBuilds.Entry entry, String blocks, String text,
                                                     Extras extras, BuilderSave.Written written) {
        return SharedCarriageClient.ownerSave(entry.relayId(), entry.secret(), blocks, text, 0, extras.sidecars(), extras.lootPrefabs())
                .thenAccept(status -> onServer(level, () -> {
                    if (status == SharedCarriageClient.CallStatus.OK) {
                        tell(player, "gui.dungeontrain.builder.profile.saved", ChatFormatting.GRAY, written.id());
                        settle(player, written, true, entry.relayId());
                        return;
                    }
                    if (status == SharedCarriageClient.CallStatus.UNKNOWN) {
                        // A 404 is either the build being gone or a relay too old to have the route,
                        // and this call can't tell them apart. The lease path can — its own 404 is
                        // unambiguous — so hand over to it rather than guessing.
                        claimThenSave(player, level, key, entry, blocks, text, extras, written);
                        return;
                    }
                    LOGGER.warn("[DungeonTrain] Builder relay upload: saving '{}' as its owner failed — {}",
                            written.id(), status);
                    tell(player, "gui.dungeontrain.builder.profile.upload_failed", ChatFormatting.RED, written.id());
                    settle(player, written, false, 0);
                }))
                .exceptionally(t -> failed(player, level, written, t));
    }

    /**
     * Save a build this world knows the relay id of but holds neither a lease nor a secret for.
     *
     * <p>That is a re-upload the relay deduped onto an existing row: it answers with the id alone,
     * because identical blocks under a public uuid are not proof of authorship. The secret is
     * recovered through {@link #adopt} — which needs this client to prove it is the owner — then
     * remembered, and the save goes through as the owner. Unproven, the local save stands and the
     * player is told why the relay copy did not follow.</p>
     */
    private static void adoptThenSave(ServerPlayer player, ServerLevel level, String key,
                                      BuilderRelayBuilds.Entry known, String blocks, String text,
                                      Extras extras, BuilderSave.Written written) {
        BuilderRelayUpload.<Void>adopt(player, known.relayId(), verdict -> {
                    onServer(level, () -> {
                        if (player != null) player.sendSystemMessage(adoptionMessage(verdict));
                        settle(player, written, false, 0);
                    });
                    return null;
                }, (adoptedKey, adopted, kind) -> {
                    onServer(level, () -> {
                        DungeonTrainWorldData live = DungeonTrainWorldData.get(level);
                        live.builderRelayBuilds().put(key, adopted);
                        live.markBuilderRelayBuildsDirty();
                        ownerSave(player, level, key, adopted, blocks, text, extras, written);
                    });
                    return CompletableFuture.completedFuture(null);
                })
                .exceptionally(t -> failed(player, level, written, t));
    }

    /**
     * Take the lease back, then save through it.
     *
     * <p>The one outcome that is not an error: another world is holding the build right now — someone
     * is playing with a carriage this player published. Their local save already happened, so this says
     * so and stops, rather than yanking a carriage out from under a live session.</p>
     */
    private static void claimThenSave(ServerPlayer player, ServerLevel level, String key,
                                      BuilderRelayBuilds.Entry entry, String blocks, String text,
                                      Extras extras, BuilderSave.Written written) {
        SharedCarriageClient.claim(entry.relayId(), entry.secret(),
                        player.getUUID().toString(), player.getGameProfile().getName())
                .thenAccept(claim -> onServer(level, () -> {
                    if (claim.status() == SharedCarriageClient.CallStatus.OK && !claim.token().isEmpty()) {
                        DungeonTrainWorldData live = DungeonTrainWorldData.get(level);
                        BuilderRelayBuilds.Entry leased = entry.withToken(claim.token());
                        live.builderRelayBuilds().put(key, leased);
                        live.markBuilderRelayBuildsDirty();
                        saveThrough(player, level, key, leased, blocks, text, extras, written);
                        return;
                    }
                    if (claim.inUse()) {
                        tell(player, "gui.dungeontrain.builder.profile.in_use", ChatFormatting.YELLOW, written.id());
                        settle(player, written, false, 0);
                        return;
                    }
                    if (claim.status() == SharedCarriageClient.CallStatus.UNKNOWN) {
                        DungeonTrainWorldData live = DungeonTrainWorldData.get(level);
                        live.builderRelayBuilds().remove(key);
                        live.markBuilderRelayBuildsDirty();
                        tell(player, "gui.dungeontrain.builder.profile.gone", ChatFormatting.YELLOW, written.id());
                        settle(player, written, false, 0);
                        return;
                    }
                    tell(player, "gui.dungeontrain.builder.profile.upload_failed", ChatFormatting.RED, written.id());
                    settle(player, written, false, 0);
                }))
                .exceptionally(t -> failed(player, level, written, t));
    }

    /**
     * Offer one of this player's builds to the operator, or take it back — the My Builds screen's action.
     *
     * <p>Publishing hands the build to the relay's submission queue and frees this world's lease with
     * it, so the entry's token is cleared; the next save of that template claims it back. Resolves to
     * the message the screen shows.</p>
     *
     * <p>Every kind may be submitted. The pool refusal in {@link #publishWith} is the one thing that is
     * still a carriage question: a carriage is what a train slot holds, so submitting one to a world
     * whose pool is off would be asking for something that world has switched away — while a portal
     * room or a shell part is asking to be looked at, which the pool has no say over.</p>
     *
     * <p>A build this world has no secret for is not refused: {@link #adopt} recovers one from the
     * relay first, so what can be submitted is what the player owns rather than what this particular
     * world happened to upload.</p>
     */
    public static CompletableFuture<Component> submitToTrain(ServerPlayer player, ServerLevel level,
                                                             int relayId, boolean publish, SubmitNote note) {
        return submitToTrain(player, level, relayId, publish, note, null);
    }

    /**
     * As {@link #submitToTrain(ServerPlayer, ServerLevel, int, boolean, SubmitNote)} with the
     * client's picture of the build, which rides on the Discord announcement a successful submit
     * posts ({@link BuildSubmitReporter}). Null or empty is "no picture"; a withdraw ignores it.
     */
    public static CompletableFuture<Component> submitToTrain(ServerPlayer player, ServerLevel level,
                                                             int relayId, boolean publish, SubmitNote note,
                                                             byte[] render) {
        return withSecret(player, level, relayId,
                (key, entry, kind) -> publishWith(player, level, key, entry, kind, publish, note, render));
    }

    /**
     * Remove one of this player's builds from the relay for good — the My Builds trash button.
     *
     * <p>The same ownership path as {@link #submitToTrain}: the world's own record first, the relay's
     * {@code fetch} to recover a secret otherwise. What differs is the aftermath. On success this
     * world's record of the build is dropped, so the next save of that template uploads it afresh
     * rather than trying to write to a dead id — and so the title-screen reconcile, which offers to
     * restore any recorded build the relay no longer lists, does not quietly bring it back. The local
     * template file is untouched: the player asked for the relay copy to go, not their work.</p>
     *
     * <p>A refusal is the relay's to make: {@code in_use} while another world is holding the build,
     * which the message wording shares with a refused withdraw because it is the same situation.</p>
     */
    public static CompletableFuture<DeleteOutcome> deleteBuild(ServerPlayer player, ServerLevel level,
                                                               int relayId, boolean force) {
        return withSecretOr(player, level, relayId, DeleteOutcome::ofAdoption, (key, entry, kind) ->
                SharedCarriageClient.deleteBuild(entry.relayId(), entry.secret(), force).thenApply(result -> {
                    if (result.ok() && key != null) {
                        onServer(level, () -> {
                            DungeonTrainWorldData live = DungeonTrainWorldData.get(level);
                            live.builderRelayBuilds().remove(key);
                            live.markBuilderRelayBuildsDirty();
                        });
                    }
                    return DeleteOutcome.of(result);
                }));
    }

    /**
     * The owner's answer to an edit the developer sent back ({@link WorkbenchSendEdits}): accept makes
     * it their build on the relay and then re-downloads it over this install's copy, so the template
     * here matches; otherwise the relay drops it and their build stands as it was.
     *
     * <p>The secret path every My Builds action takes ({@link #withSecret}). The re-download replaces
     * the local template by name but stops on unsaved editor changes, as any download does — the chat
     * line then says so, and Load from My Builds finishes it.</p>
     */
    public static CompletableFuture<Component> answerSuggestion(ServerPlayer player, ServerLevel level,
                                                                int relayId, boolean accept) {
        return withSecret(player, level, relayId, (key, entry, kind) ->
                games.brennan.dungeontrain.net.relay.SuggestionClient.decide(RelayTarget.dev(), entry.relayId(),
                                entry.secret(), accept)
                        .thenCompose(status -> {
                            if (status != SharedCarriageClient.CallStatus.OK || !accept) {
                                return CompletableFuture.completedFuture(suggestionMessage(status, accept));
                            }
                            return BuilderRelayDownload.download(player, level, relayId,
                                            BuilderRelayInstall.Resolution.REPLACE, "", "", "", false, false, "")
                                    .thenApply(result -> result.outcome() == BuilderRelayDownload.Outcome.INSTALLED
                                            ? suggestionMessage(status, true)
                                            : msg("gui.dungeontrain.builder.profile.suggestion.accepted_relay_only",
                                                    ChatFormatting.YELLOW));
                        }));
    }

    /** The chat line for the relay's answer to accept/keep. Package-private for tests. */
    static Component suggestionMessage(SharedCarriageClient.CallStatus status, boolean accept) {
        return switch (status) {
            case OK -> accept
                    ? msg("gui.dungeontrain.builder.profile.suggestion.accepted", ChatFormatting.GREEN)
                    : msg("gui.dungeontrain.builder.profile.suggestion.kept", ChatFormatting.GREEN);
            case UNKNOWN -> msg("gui.dungeontrain.builder.profile.suggestion.none", ChatFormatting.YELLOW);
            case FORBIDDEN -> msg("gui.dungeontrain.builder.profile.not_yours", ChatFormatting.YELLOW);
            case ERROR, TIMEOUT -> msg("gui.dungeontrain.builder.profile.action_failed", ChatFormatting.RED);
        };
    }

    /**
     * How a delete ended, as the screen needs to hear it. Coded by ordinal on the wire — append only.
     *
     * <p>Three refusals kept apart on purpose: a build in use is a question ("delete anyway?"), a
     * build the relay no longer has is already what the player wanted, and a build that is not
     * theirs is not a button they should have been able to press.</p>
     */
    public enum DeleteOutcome {
        DELETED, IN_USE, GONE, NOT_YOURS, FAILED;

        /** The relay's answer to the delete itself — the part worth pinning in a test. */
        static DeleteOutcome of(SharedCarriageClient.VisibilityResult result) {
            if (result.ok()) return DELETED;
            if (result.inUse()) return IN_USE;
            if (result.status() == SharedCarriageClient.CallStatus.UNKNOWN) return GONE;
            if (result.status() == SharedCarriageClient.CallStatus.FORBIDDEN) return NOT_YOURS;
            return FAILED;
        }

        /** A delete that never got as far as the relay because no secret could be found for it. */
        static DeleteOutcome ofAdoption(Adoption verdict) {
            return verdict == Adoption.GONE ? GONE : NOT_YOURS;
        }

        /** The chat line for this outcome, coloured as the profile screen's other messages are. */
        public Component message() {
            return switch (this) {
                case DELETED -> msg("gui.dungeontrain.builder.profile.deleted", ChatFormatting.GREEN);
                case IN_USE -> msg("gui.dungeontrain.builder.profile.in_use_withdraw", ChatFormatting.YELLOW);
                case GONE -> msg("gui.dungeontrain.builder.profile.gone_short", ChatFormatting.YELLOW);
                case NOT_YOURS -> msg("gui.dungeontrain.builder.profile.not_yours", ChatFormatting.YELLOW);
                case FAILED -> msg("gui.dungeontrain.builder.profile.delete_failed", ChatFormatting.RED);
            };
        }
    }

    /**
     * What to do once a build's owner secret is in hand: {@code key} is this world's record of the
     * build, or null when the secret was recovered from the relay and no record exists here.
     */
    @FunctionalInterface
    interface WithSecret<T> {
        CompletableFuture<T> run(String key, BuilderRelayBuilds.Entry entry, String kindId);
    }

    /**
     * Find the secret that authorises acting on one of this player's builds, then act.
     *
     * <p>This world's own record first — a world that uploaded the build answers from its saved data.
     * Otherwise the relay is asked to hand the secret back on the owner's uuid ({@link #adopt}), so
     * what can be acted on is what the player owns rather than what this particular world happened
     * to upload.</p>
     */
    private static CompletableFuture<Component> withSecret(ServerPlayer player, ServerLevel level,
                                                           int relayId, WithSecret<Component> action) {
        return withSecretOr(player, level, relayId, BuilderRelayUpload::adoptionMessage, action);
    }

    /** As above for any result type: {@code refused} says what a failed secret recovery becomes. */
    private static <T> CompletableFuture<T> withSecretOr(ServerPlayer player, ServerLevel level, int relayId,
                                                         java.util.function.Function<Adoption, T> refused,
                                                         WithSecret<T> action) {
        DungeonTrainWorldData data = DungeonTrainWorldData.get(level);
        String key = data.builderRelayBuilds().keyForRelayId(relayId);
        BuilderRelayBuilds.Entry entry = key == null ? null : data.builderRelayBuilds().get(key);
        if (entry == null || entry.secret().isEmpty() || !EditorAuthority.canManage(player)) {
            // This world has no secret for the build, or the asker is a guest in it: the world's record
            // says nothing about whose build it is, and the secret is the whole authority over it.
            // Recover one rather than refuse — see adopt(), which asks for proof of who they are.
            return adopt(player, relayId, refused, action);
        }
        return action.run(key, entry, BuilderRelayBuilds.kindOfKey(key));
    }

    /** What a failed secret recovery says to the player, for the submit path. */
    static Component adoptionMessage(Adoption verdict) {
        return switch (verdict) {
            case GONE -> msg("gui.dungeontrain.builder.profile.gone_short", ChatFormatting.YELLOW);
            case UNPROVEN -> msg("gui.dungeontrain.builder.profile.needs_signin", ChatFormatting.YELLOW);
            default -> msg("gui.dungeontrain.builder.profile.not_yours", ChatFormatting.YELLOW);
        };
    }

    /**
     * Submit a build this world holds no secret for, by asking the relay for one.
     *
     * <p>A build's secret is issued once, to whoever uploaded it, and is kept in the uploading world's
     * saved data — so "your build" and "a build this world uploaded" are not the same set. They come
     * apart routinely: the title-screen reconcile ({@code BuilderReconcileRunner}) restores builds to
     * the relay before any world is loaded and has nowhere to write the secrets it gets back, and a
     * build uploaded from one world is listed by My Builds in every world. Refusing those with "this
     * world didn't upload that build" made a build the player owns, and is looking at, unsubmittable
     * for reasons they cannot see or fix.</p>
     *
     * <p>{@code /carriages/fetch} returns the secret only with a {@link RelayOwnerProof}: owner uuids
     * are public, so the relay has Mojang confirm this client really is that account before handing
     * over write authority. A proof is only possible on the host's own client (single-player or the
     * LAN host, signed in) — anywhere else this answers {@link Adoption#UNPROVEN}, and the build can
     * still be acted on from the world that uploaded it. {@link BuilderRelayDownload}'s remember step
     * recovers the secret the same way.</p>
     *
     * <p>It costs a fetch of the whole blocks blob to read one field, which is why this is the fallback
     * and not the path: a world that uploaded the build answers from its own saved data.</p>
     */
    private static <T> CompletableFuture<T> adopt(ServerPlayer player, int relayId,
                                                  java.util.function.Function<Adoption, T> refused,
                                                  WithSecret<T> action) {
        String owner = player == null ? "" : player.getUUID().toString();
        String relay = RelayTarget.dev();
        return RelayOwnerProof.obtain(player, relay).thenCompose(proof ->
                SharedCarriageClient.fetchBuild(relayId, owner, relay, proof).thenCompose(result -> {
            SharedCarriageClient.BuildFetch build = result.build();
            Adoption verdict = adoptionOf(result.status(), build, proof != null);
            if (proof != null && result.status() == SharedCarriageClient.CallStatus.OK && verdict != Adoption.ADOPT) {
                // A proof the relay no longer honours (it restarted, or the window lapsed): drop it,
                // so the next attempt proves afresh rather than presenting the same dead one.
                RelayOwnerProof.forget(player, relay);
            }
            if (verdict != Adoption.ADOPT) {
                return CompletableFuture.completedFuture(refused.apply(verdict));
            }
            String key = BuilderRelayBuilds.keyOf(build.kind(), build.subKind(), build.buildName());
            // No lease token: this adoption took none, so the next save of the template claims one —
            // the path afterSave already takes for a build it knows but is not holding.
            BuilderRelayBuilds.Entry adopted =
                    new BuilderRelayBuilds.Entry(build.id(), build.secret(), "", build.published());
            return action.run(key, adopted, build.kind());
        }));
    }

    /** A build's owner secret, or why there is none to be had. {@code secret} is empty unless ADOPT. */
    record SecretLookup(String secret, Adoption verdict) {}

    /**
     * The owner secret for one of the player's builds: this world's saved one, else recovered from the
     * relay the way {@link #adopt} does. For writes that need the secret but are not a publish.
     */
    static CompletableFuture<SecretLookup> secretFor(ServerPlayer player, ServerLevel level, int relayId) {
        return withSecretOr(player, level, relayId, verdict -> new SecretLookup("", verdict),
                (key, entry, kind) -> CompletableFuture.completedFuture(new SecretLookup(entry.secret(), Adoption.ADOPT)));
    }

    /** What a fetch made in {@link #adopt} means for the submission that asked for it. */
    enum Adoption {
        /** The build is this player's and came back with its secret: file it and carry on. */
        ADOPT,
        /**
         * No claim on that row. FORBIDDEN (somebody else's build), a garbled answer and a build
         * stored before secrets existed all land here — from the player's side they are one thing:
         * this is not a build they can submit, and no retry changes that.
         */
        NOT_YOURS,
        /** The relay has no such id — evicted, or deleted by an operator. */
        GONE,
        /**
         * The build may well be theirs, but this client could not prove it (a dedicated server, a LAN
         * guest, an offline account), so the relay kept the secret. Said differently from NOT_YOURS
         * because the player can do something about it: act from the world that uploaded it, or from
         * single-player signed in.
         */
        UNPROVEN
    }

    /**
     * The decision above, as a pure function of what the relay said — the part worth pinning in a test.
     *
     * <p>Split out for the same reason {@code BuilderRelayReconcile.classify} is: the call around it
     * needs a live relay and a loaded world, while the reading of its answer is three cases that must
     * not drift.</p>
     */
    static Adoption adoptionOf(SharedCarriageClient.CallStatus status, SharedCarriageClient.BuildFetch build,
                               boolean proven) {
        if (status == SharedCarriageClient.CallStatus.UNKNOWN) return Adoption.GONE;
        if (status != SharedCarriageClient.CallStatus.OK || build == null) return Adoption.NOT_YOURS;
        if (!build.secret().isEmpty()) return Adoption.ADOPT;
        return proven ? Adoption.NOT_YOURS : Adoption.UNPROVEN;
    }

    /** The publish call itself, once a secret is in hand — the tail both paths above share. */
    private static CompletableFuture<Component> publishWith(ServerPlayer player, ServerLevel level, String key,
                                                            BuilderRelayBuilds.Entry entry,
                                                            String kindId, boolean publish, SubmitNote note,
                                                            byte[] render) {
        if (publish && BuilderRelayKinds.canJoinTheTrain(kindId)
                && !DungeonTrainConfig.isSharedCarriagesEnabled()) {
            // Nothing leases from the pool while the feature is off, so publishing a carriage would put
            // it somewhere nothing can reach. Say so rather than appearing to succeed. Every other kind
            // is submitted to be read by a person, not spawned, so the switch does not speak for it.
            return CompletableFuture.completedFuture(
                    msg("gui.dungeontrain.builder.profile.pool_off", ChatFormatting.YELLOW));
        }
        return SharedCarriageClient.publish(entry.relayId(), entry.secret(), publish, note).thenApply(result -> {
            if (result.ok()) {
                onServer(level, () -> {
                    DungeonTrainWorldData live = DungeonTrainWorldData.get(level);
                    // Publishing frees the lease; withdrawing hands a fresh one back.
                    live.builderRelayBuilds().put(key,
                            entry.withPublished(publish).withToken(publish ? "" : result.token()));
                    live.markBuilderRelayBuildsDirty();
                    // Announce it only now the relay has it; a withdraw is nobody's news.
                    if (publish) {
                        BuildSubmitReporter.postSafely(player, entry.relayId(), kindId,
                                BuilderRelayBuilds.subKindOfKey(key), BuilderRelayBuilds.idOfKey(key),
                                note, render);
                    }
                });
                return msg(publish ? "gui.dungeontrain.builder.profile.published"
                        : "gui.dungeontrain.builder.profile.withdrawn", ChatFormatting.GREEN);
            }
            if (result.inUse()) return msg("gui.dungeontrain.builder.profile.in_use_withdraw", ChatFormatting.YELLOW);
            if (result.needsVersion()) {
                // Sent back by the reviewer for a particular version, and this client is not on it.
                return Component.translatable("gui.dungeontrain.builder.profile.needs_version",
                        BuilderReviewState.ruleText(result.version(), result.versionOp()).getString())
                        .withStyle(ChatFormatting.YELLOW);
            }
            if (result.status() == SharedCarriageClient.CallStatus.UNKNOWN) {
                return msg("gui.dungeontrain.builder.profile.gone_short", ChatFormatting.YELLOW);
            }
            return msg("gui.dungeontrain.builder.profile.action_failed", ChatFormatting.RED);
        });
    }

    /** Characters of reviewer note kept — the same cap the packet and the screen carry. */
    public static final int NOTE_MAX = 1000;

    /**
     * The author's note to the reviewer, made safe to forward: line endings normalised, control
     * characters other than newline dropped, trimmed, and cut at {@link #NOTE_MAX}. Null is an empty
     * note. Applied on the server before the note is sent anywhere, because the client's cap is a
     * courtesy and a client is not something the relay should have to trust.
     */
    public static String cleanNote(String note) {
        if (note == null || note.isEmpty()) return "";
        StringBuilder out = new StringBuilder(note.length());
        for (int i = 0; i < note.length(); i++) {
            char c = note.charAt(i);
            if (c == '\r') {
                if (i + 1 < note.length() && note.charAt(i + 1) == '\n') continue;
                out.append('\n');
            } else if (c == '\n' || c == '\t' || !Character.isISOControl(c)) {
                out.append(c);
            }
        }
        String cleaned = out.toString().strip();
        return cleaned.length() > NOTE_MAX ? cleaned.substring(0, NOTE_MAX).strip() : cleaned;
    }

    /**
     * Which relay pool a builder upload joins: always the <b>normal</b> one.
     *
     * <p>{@link SharedCarriageMode} would say {@code freeplay} for every builder world, because a
     * builder world is creative and any creative player taints a world's pool. That rule is about
     * cheated <em>runs</em> not contaminating legitimate ones — but the Train Builder is the authoring
     * tool, where creative is the whole point, and reading it as cheating would quarantine every build
     * ever made in it away from the trains it was made for.</p>
     */
    static String poolFor() {
        return SharedCarriageMode.NORMAL;
    }

    /** Run on the server thread — every world-data write below happens there, not on an HTTP callback. */
    private static void onServer(ServerLevel level, Runnable action) {
        MinecraftServer server = level.getServer();
        if (server == null) return;
        server.execute(action);
    }

    /**
     * Tell the client how this save's upload ended — exactly once per save, beside the chat line that
     * says the same thing in words. {@code relayId} is the build's row when it landed, else 0.
     */
    private static void settle(ServerPlayer player, BuilderSave.Written written, boolean ok, int relayId) {
        if (player == null || written == null) return;
        DungeonTrainNet.sendTo(player, new BuilderUploadStatusPacket(kindName(written), written.id(),
                ok ? BuilderUploadStatusPacket.DONE : BuilderUploadStatusPacket.FAILED, relayId));
    }

    /** The photo-kind name the client's tile art is keyed on. */
    private static String kindName(BuilderSave.Written written) {
        return written.kind() == null ? "" : written.kind().name();
    }

    /** A relay call that threw rather than answered: report it like any other failed upload. */
    private static Void failed(ServerPlayer player, ServerLevel level, BuilderSave.Written written, Throwable t) {
        LOGGER.warn("[DungeonTrain] Builder relay upload: '{}' failed — {}", written.id(), t.toString());
        onServer(level, () -> {
            tell(player, "gui.dungeontrain.builder.profile.upload_failed", ChatFormatting.RED, written.id());
            settle(player, written, false, 0);
        });
        return null;
    }

    private static void tell(ServerPlayer player, String key, ChatFormatting colour, Object... args) {
        if (player == null) return;
        player.sendSystemMessage(Component.translatable(key, args).withStyle(colour));
    }

    private static Component msg(String key, ChatFormatting colour) {
        return Component.translatable(key).withStyle(colour);
    }

    /** A snapshot tag's size, for tests and diagnostics — the wire form is what the relay caps. */
    static int encodedLength(CompoundTag tag) throws java.io.IOException {
        return CarriageBlockSnapshot.encode(tag).length();
    }
}
