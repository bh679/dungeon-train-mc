package games.brennan.dungeontrain.compat.photo;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.player.LifeKey;
import games.brennan.dungeontrain.player.PlayerRunState;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.EnchiridionAdvancements;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import games.brennan.dungeontrain.advancement.GlobalTributeStats;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.discord.PhotoPaperComposite;
import games.brennan.dungeontrain.discord.PlayerMobPhotoReporter;
import games.brennan.dungeontrain.discord.PhotoUpscale;
import games.brennan.dungeontrain.discord.RunPosition;
import games.brennan.dungeontrain.discord.TributePhotoReporter;
import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.narrative.PluralRules;
import games.brennan.dungeontrain.narrative.WorldLanguage;
import games.brennan.dungeontrain.event.SharedBookGate;
import games.brennan.dungeontrain.event.StartingBookEvents;
import games.brennan.dungeontrain.net.relay.RelayOutbox;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.registry.ModItems;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import io.github.mortuusars.exposure.Exposure;
import io.github.mortuusars.exposure.ExposureServer;
import io.github.mortuusars.exposure.data.ColorPalettes;
import io.github.mortuusars.exposure.world.camera.frame.Frame;
import io.github.mortuusars.exposure.world.level.storage.ExposureData;
import io.github.mortuusars.exposure.world.level.storage.ExposureIdentifier;
import io.github.mortuusars.exposure.world.level.storage.ExposureRepository;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import games.brennan.dungeontrain.perks.effects.archivist.follow.FollowService;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import games.brennan.dungeontrain.compat.photo.PoolSelection.PoolPhoto;

/**
 * Community photos — the picture counterpart of shared books. A disposable-camera print is uploaded
 * to the relay, losslessly, when it is printed (never from a Free Play run); photos from other players are kept in a small
 * pre-decoded pool and handed out as ordinary Exposure photographs when a container rolls
 * {@code dungeontrain:random_playerphoto}.
 *
 * <p>On the relay a photo lives by attention: every open uses one of its views, and a player can
 * pay Tribute — emeralds — to refill them. This class reports the opens, takes the emeralds, and
 * sends a photo back when the relay says a tributed photo had already been removed.</p>
 *
 * <p>All image work is off the server thread: encoding runs while the print animation plays,
 * decoding when the pool refreshes. A container roll only copies an already-decoded image into
 * Exposure's own store, under an id of this world, so Exposure renders it like any local photo.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class SharedPhotos {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Frame extra-data key carrying the relay id of a found photo. */
    public static final String SHARED_ID_KEY = "dt_shared_photo_id";
    /** Frame extra-data key carrying the photographer's name on a found photo. */
    public static final String SHARED_AUTHOR_KEY = "dt_shared_photo_author";
    /** Frame extra-data key naming who last paid Tribute, on a photographer's own returning photo. */
    public static final String SHARED_TRIBUTED_BY_KEY = "dt_shared_photo_tributed_by";

    /** Frame extra-data key carrying how many times a found photo has been tributed, as far as this copy knows. */
    public static final String SHARED_TRIBUTES_KEY = "dt_shared_photo_tributes";

    /** Frame extra-data key carrying how many views a found photo had left when it was handed out. */
    public static final String SHARED_VIEWS_LEFT_KEY = "dt_shared_photo_views_left";

    /** Frame extra-data key carrying how many people had opened a found photo when it was handed out. */
    public static final String SHARED_VIEWS_KEY = "dt_shared_photo_views";

    /** Frame extra-data key carrying the views a Tribute refills a found photo to (more once a Tribute has earned it more reach). */
    public static final String SHARED_MAX_VIEWS_KEY = "dt_shared_photo_max_views";

    /**
     * Views a photo goes back to after a one-emerald Tribute, its photographer's own included (the
     * relay's PLAYER_PHOTOS_VIEWS); a dearer Tribute from someone else earns more
     * ({@link TributePayment#reach}). Before its first Tribute a photo has fewer
     * (PLAYER_PHOTOS_FRESH_VIEWS, 3).
     */
    public static final int VIEWS_MAX = 5;

    /** Frame extra-data key carrying the key a print was uploaded with, so its photographer can boost it later. */
    public static final String UPLOAD_KEY = "dt_upload_key";

    /** Emeralds the first Tribute to a photo costs; each Tribute it has had adds one. */
    public static final int TRIBUTE_BASE_COST = 1;

    static final String SUBMIT_PATH = "/photos/submit";
    static final String VIEW_PATH = "/photos/view";
    static final String TRIBUTE_PATH = "/photos/tribute";
    static final String RESTORE_PATH = "/photos/restore";
    static final String BOOST_PATH = "/photos/boost";
    static final String WITHDRAW_PATH = "/photos/withdraw";
    /** A player's report on a found photo, with its reason ({@link PhotoReports}). */
    static final String REPORT_PATH = "/photos/report";

    /** Chat line families, keyed {@code <key>.1..N} in the lang files. */
    private static final int SEND_OFF_LINES = 5;
    private static final int FAMILIAR_LINES = 5;
    private static final int FAMILIAR_TRIBUTED_LINES = 3;
    private static final int TRIBUTE_PAID_LINES = 4;

    /** The client uploads the pixels to the server separately; they can trail the print by a moment. */
    private static final int PIXEL_WAIT_TICKS = 100;
    private static final int REFRESH_PERIOD_TICKS = 600;
    private static final int FIRST_REFRESH_DELAY_TICKS = 100;
    /** A join asks for a pool the relay has checked against the newcomer, this soon. */
    private static final int JOIN_REFRESH_DELAY_TICKS = 20;
    /** A refresh that falls due while one is still in flight tries again this soon. */
    private static final int BUSY_RETRY_TICKS = 20;
    /** An ordinary find held longer than this is dropped, unseen: its views and Tributes have gone stale. */
    static final long HELD_MAX_AGE_MS = 60 * 60 * 1000L;
    static final int POOL_FETCH_LIMIT = 10;
    private static final int POOL_MAX = 40;
    /** Unopened chest photos kept for frames; each holds its decoded image, so as many as the pool. */
    private static final int UNOPENED_MAX = POOL_MAX;
    /** How many handed-out or opened photo ids this server remembers, so it never asks for them again. */
    private static final int SPENT_MAX = 300;
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    // HTTP/1.1 on purpose: over plain http the default client first asks to upgrade to HTTP/2, and the
    // relay closes that connection without answering.
    static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1).connectTimeout(REQUEST_TIMEOUT).build();

    private record PendingUpload(UUID playerId, String author, String exposureId, String key, JsonObject meta, int ticksLeft) {
        PendingUpload tick() { return new PendingUpload(playerId, author, exposureId, key, meta, ticksLeft - 1); }
    }

    /** A PlayerMob's photo of {@code playerId}, waiting for the client's pixels before it is posted to Discord. */
    private record PendingMobPost(UUID playerId, String photographer, String exposureId, int ticksLeft) {
        PendingMobPost tick() { return new PendingMobPost(playerId, photographer, exposureId, ticksLeft - 1); }
    }

    /** Server thread only. */
    private static List<PendingUpload> pendingUploads = List.of();
    private static List<PendingMobPost> pendingMobPosts = List.of();
    private static volatile List<PoolPhoto> pool = List.of();
    /** Ids already handed out or opened here, oldest first. Guarded by its own monitor. */
    private static final List<Integer> spent = new ArrayList<>();
    /** Found photos a player has already been greeted for, by relay id. Server thread only. */
    private static final Map<UUID, Set<Integer>> greeted = new HashMap<>();
    /**
     * Photos chest loot took from the pool that nobody has opened yet, oldest first. Frames hang these
     * while the pool is empty: the relay hands a game few photos per window and a chest takes one as it
     * is stamped, looked in or not. Written only under {@link #UNOPENED_LOCK}.
     */
    private static volatile List<PoolPhoto> unopened = List.of();
    private static final Object UNOPENED_LOCK = new Object();
    /** When each photo was last hung in a frame, as a {@link #hangCount} stamp. Server thread only. */
    private static final Map<Integer, Long> hungAt = new HashMap<>();
    private static long hangCount;
    private static final AtomicBoolean fetchInFlight = new AtomicBoolean();
    private static int ticksUntilRefresh = FIRST_REFRESH_DELAY_TICKS;
    /** Approved photos the relay holds, from the last pool answer; -1 until one arrives. */
    private static volatile int relayTotal = -1;

    private SharedPhotos() {}

    private static String newKey() { return UUID.randomUUID().toString().replace("-", ""); }

    /**
     * Which life a photo event happened in, for the relay's one-life photo boards: this life's id
     * (minted on its first photo event), whether it is Free Play, and the version playing it. The
     * relay scores a life only when all three are stated and it is not Free Play — the same rule as
     * every other one-life board. Upload meta already carries the version as {@code version}.
     */
    static void lifeFields(ServerPlayer player, JsonObject json, boolean withVersion) {
        json.addProperty("lifeId", LifeKey.of(player));
        json.addProperty("freePlay", RunIntegrity.isOffRecord(player));
        if (withVersion) {
            ModList.get().getModContainerById(DungeonTrain.MOD_ID)
                    .ifPresent(mod -> json.addProperty("modVersion", mod.getModInfo().getVersion().toString()));
        }
    }

    private static String bare(UUID id) { return id.toString().replace("-", ""); }

    private static Component line(String family, int count, ServerPlayer player, Object... args) {
        int n = 1 + player.getRandom().nextInt(count);
        return Component.translatable(family + "." + n, args).withStyle(ChatFormatting.GRAY);
    }

    // ---- upload ---------------------------------------------------------------

    /** Called the tick a disposable camera prints: queue the photograph for the relay if it may be shared. */
    public static void queueUpload(ServerPlayer player, ItemStack photograph) {
        if (photograph.isEmpty()) return;
        Frame printed = photograph.get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
        // Projected frames are images from outside the game — never shared.
        if (printed == null || printed.isProjected() || !printed.identifier().isId()) return;
        PhotoSubjectTally.Shot shot = PhotoSubjectTally.takeShot(printed.identifier().id());
        // The advancements this shot earned ride on the print, so the viewer shows them — shared or not.
        List<PhotoAdvancementBadges.Badge> badges = PhotoAdvancementBadges.forIds(player.server, shot.advancements());
        Frame frame = badges.isEmpty() ? printed
                : printed.toMutable().updateExtraData(tag -> PhotoAdvancementBadges.write(tag, badges)).toImmutable();
        if (frame != printed) photograph.set(Exposure.DataComponents.PHOTOGRAPH_FRAME, frame);
        if (!SharedBookGate.canContribute(player)) return;
        PhotoSubjectTally.Subjects subjects = shot.subjects();
        // This life's tally, for the Faulthurst note that twins the one-life photo boards.
        player.getData(ModDataAttachments.PLAYER_RUN_STATE.get())
                .recordPhotoTaken(subjects.passengers(), subjects.hostile(), subjects.animals(),
                        games.brennan.dungeontrain.nap.NapGateData.step(player));
        // A Free Play photo stays with its photographer: it is never sent to be found by other players.
        if (RunIntegrity.isOffRecord(player)) return;
        String key = newKey();
        // The print carries its upload key, so a Tribute from its photographer can boost it later.
        photograph.set(Exposure.DataComponents.PHOTOGRAPH_FRAME, frame.toMutable().updateExtraData(tag -> tag.putString(UPLOAD_KEY, key)).toImmutable());
        List<PendingUpload> next = new ArrayList<>(pendingUploads);
        next.add(new PendingUpload(player.getUUID(), player.getGameProfile().getName(),
                frame.identifier().id(), key, buildMeta(player, frame.extraData(), shot), PIXEL_WAIT_TICKS));
        pendingUploads = List.copyOf(next);
    }

    /**
     * The photographer paid Tribute to their own print: ask the relay to raise its upload
     * to {@link #VIEWS_MAX} views, like any first Tribute. Safe to send before the upload itself — the relay holds the
     * boost until the photo arrives. Returns false when the print was never uploaded (no key).
     */
    public static boolean boostOwnUpload(ServerPlayer player, ItemStack print, int cost) {
        String key = uploadKey(print);
        if (key.isBlank()) return false;
        JsonObject body = new JsonObject();
        body.addProperty("uuid", bare(player.getUUID()));
        body.addProperty("key", key);
        // Name and price feed the relay's photo leaderboards (Most Photos Tributed, Most Emeralds Tributed).
        body.addProperty("name", player.getGameProfile().getName());
        body.addProperty("cost", cost);
        lifeFields(player, body, true);
        RelayOutbox.get().enqueue(BOOST_PATH, body.toString(), player.getUUID());
        player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).incrementPhotosTributed();
        return true;
    }

    /** The upload key a print was queued with, or blank when it was never sent to be shared. */
    public static String uploadKey(ItemStack print) {
        Frame frame = print.get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
        return frame == null ? "" : frame.extraData().getString(UPLOAD_KEY);
    }

    /**
     * The photographer trashed their own print: it must never be found. Still waiting here for its
     * pixels, it is simply dropped; already on its way, the relay is asked to withdraw it — safe to
     * arrive before the upload, which the relay then refuses. Returns false when it was never queued.
     */
    public static boolean withdrawOwnUpload(ServerPlayer player, ItemStack print) {
        String key = uploadKey(print);
        if (key.isBlank()) return false;
        List<PendingUpload> kept = pendingUploads.stream().filter(upload -> !key.equals(upload.key())).toList();
        if (kept.size() < pendingUploads.size()) {
            pendingUploads = kept;
            return true;
        }
        JsonObject body = new JsonObject();
        body.addProperty("uuid", bare(player.getUUID()));
        body.addProperty("key", key);
        RelayOutbox.get().enqueue(WITHDRAW_PATH, body.toString());
        return true;
    }

    /**
     * A PlayerMob photographed {@code subject} with a gifted camera ({@code PlayerMobPhotoGoal}): post the
     * picture to the passenger log, credited to the mob, once the subject's client has delivered the
     * pixels. The subject is the one in the photo, so it is their sharing consent that is asked
     * ({@link SharedBookGate#canContribute}). Never uploaded to the relay's found-photo pool: the mob
     * keeps the only print.
     */
    public static void queueMobPhotoPost(ServerPlayer subject, String photographer, String exposureId) {
        if (subject == null || exposureId == null || exposureId.isBlank() || !SharedBookGate.canContribute(subject)) return;
        List<PendingMobPost> next = new ArrayList<>(pendingMobPosts);
        next.add(new PendingMobPost(subject.getUUID(), photographer, exposureId, PIXEL_WAIT_TICKS));
        pendingMobPosts = List.copyOf(next);
    }

    /**
     * Exposure's data storage key for an exposure id — what {@code ExposureRepository.load} resolves
     * (Exposure 1.9.19: {@code "exposures/" + id} in the overworld's {@code DimensionDataStorage}).
     */
    private static final String EXPOSURE_STORAGE_PREFIX = ExposureRepository.EXPOSURES_DIRECTORY_NAME + "/";

    /**
     * The exposure under {@code id}, from memory or disk, without Exposure's ERROR line when it is
     * absent.
     *
     * <p>{@code ExposureRepository.load} answers the same question but logs
     * {@code "Exposure '…' was not loaded. File … does not exist"} at ERROR for a miss, and the
     * callers here ask precisely when a miss is expected: a found photo not yet copied into this
     * world, an upload still in flight. Across 92 player bug reports that was up to 118 ERROR lines
     * a session. Minecraft's own {@code DimensionDataStorage.get} is silent on a missing file and
     * is where {@code load} reads from, so this asks it directly.</p>
     */
    static Optional<ExposureData> peekExposure(MinecraftServer server, String id) {
        if (server == null || id == null || id.isBlank()) return Optional.empty();
        ExposureData data = server.overworld().getDataStorage()
                .get(ExposureData.factory(), EXPOSURE_STORAGE_PREFIX + id);
        return Optional.ofNullable(data);
    }

    /**
     * {@link #peekExposure} while a client upload is awaited; on the last tick the real
     * {@code load} answers instead, so a drift in Exposure's storage key can delay a photo by the
     * wait, never lose it.
     */
    private static Optional<ExposureData> awaitedExposure(MinecraftServer server, ExposureRepository repository,
                                                          String id, int ticksLeft) {
        if (ticksLeft > 1) return peekExposure(server, id);
        return repository.load(id).getData();
    }

    private static void tickMobPosts(MinecraftServer server) {
        if (pendingMobPosts.isEmpty()) return;
        ExposureRepository repository = ExposureServer.exposureRepository();
        List<PendingMobPost> waiting = new ArrayList<>();
        for (PendingMobPost post : pendingMobPosts) {
            Optional<ExposureData> data = awaitedExposure(server, repository, post.exposureId(), post.ticksLeft());
            if (data.isPresent()) {
                encodeThen(server, data.get(), (w, h, pixels, palette) -> discordPng(w, h, pixels, palette, Optional.empty()),
                        post.exposureId(), png -> {
                            ServerPlayer subject = server.getPlayerList().getPlayer(post.playerId());
                            if (subject != null) PlayerMobPhotoReporter.post(subject, post.photographer(), png);
                        });
            } else if (post.ticksLeft() > 1) {
                waiting.add(post.tick());
            } else {
                LOGGER.warn("[DungeonTrain] PlayerMob photo {} never reached the server; not posted.", post.exposureId());
            }
        }
        pendingMobPosts = List.copyOf(waiting);
    }

    /** Where and when the photo was taken: the frame's own details plus the photographer's run. */
    private static JsonObject buildMeta(ServerPlayer player, CompoundTag extraData, PhotoSubjectTally.Shot shot) {
        JsonObject meta = frameMeta(extraData);
        // Who or what was in the shot, for the relay's passenger / monster / animal photo boards.
        if (shot.subjects().any()) meta.add("subjects", shot.subjects().toJson());
        // The Enchiridion advancements this shot earned its photographer, for the website's Tributes page.
        if (!shot.advancements().isEmpty()) meta.add("advancements", advancementsJson(shot.advancements()));
        lifeFields(player, meta, false);
        meta.addProperty("takenTs", System.currentTimeMillis());
        ModList.get().getModContainerById(DungeonTrain.MOD_ID)
                .ifPresent(mod -> meta.addProperty("version", mod.getModInfo().getVersion().toString()));
        try {
            Integer cart = TrainCarriageAppender.lastCarriageIndex(player.getUUID());
            if (cart != null) meta.addProperty("cart", cart);
            meta.addProperty("runSec", player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).trainTimeTicks() / 20);
            RunPosition position = RunPosition.of(player);
            if (position.distanceTravelled() != null) meta.addProperty("distance", position.forwardMetres());
            if (position.band() != null) meta.addProperty("band", position.band());
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] Photo run details unavailable: {}", e.toString());
        }
        return meta;
    }

    static JsonArray advancementsJson(List<String> advancements) {
        JsonArray out = new JsonArray();
        advancements.forEach(out::add);
        return out;
    }

    static JsonObject frameMeta(CompoundTag extraData) {
        JsonObject meta = new JsonObject();
        if (extraData.contains("biome")) meta.addProperty("biome", extraData.getString("biome"));
        if (extraData.contains("dimension")) meta.addProperty("dimension", extraData.getString("dimension"));
        if (extraData.contains("day_time")) meta.addProperty("dayTime", extraData.getInt("day_time"));
        if (extraData.getBoolean("selfie")) meta.addProperty("selfie", true);
        return meta;
    }

    static JsonObject buildPayload(String uuid, String author, String key, byte[] png, JsonObject meta) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        body.addProperty("author", author == null ? "" : author);
        body.addProperty("key", key);
        body.addProperty("image", Base64.getEncoder().encodeToString(png));
        body.add("meta", meta);
        return body;
    }

    private static void tickUploads(MinecraftServer server) {
        if (pendingUploads.isEmpty()) return;
        ExposureRepository repository = ExposureServer.exposureRepository();
        List<PendingUpload> waiting = new ArrayList<>();
        for (PendingUpload upload : pendingUploads) {
            Optional<ExposureData> data = awaitedExposure(server, repository, upload.exposureId(), upload.ticksLeft());
            if (data.isPresent()) {
                encodeThen(server, data.get(), upload.exposureId(), png -> {
                    RelayOutbox.get().enqueue(SUBMIT_PATH,
                            buildPayload(bare(upload.playerId()), upload.author(), upload.key(), png, upload.meta()).toString());
                    ServerPlayer player = server.getPlayerList().getPlayer(upload.playerId());
                    if (player != null) player.sendSystemMessage(line("chat.dungeontrain.shared_photo", SEND_OFF_LINES, player));
                });
            } else if (upload.ticksLeft() > 1) {
                waiting.add(upload.tick());
            } else {
                LOGGER.warn("[DungeonTrain] Photo {} never reached the server; not shared.", upload.exposureId());
            }
        }
        pendingUploads = List.copyOf(waiting);
    }

    /** {@link #discordPng} off-thread, then hand the PNG to {@code then} back on the server thread. */
    static void encodeForDiscord(MinecraftServer server, ExposureData data, Optional<int[]> paper, String label,
                                 java.util.function.Consumer<byte[]> then) {
        encodeThen(server, data, (w, h, pixels, palette) -> discordPng(w, h, pixels, palette, paper), label, then);
    }

    /** Encode off-thread, then hand the PNG to {@code then} back on the server thread. */
    private static void encodeThen(MinecraftServer server, ExposureData data, String label, java.util.function.Consumer<byte[]> then) {
        encodeThen(server, data, PhotoPngCodec::encode, label, then);
    }

    /** Turns a photo's palette indices into the bytes to send. Runs off the server thread. */
    @FunctionalInterface
    private interface Encoder {
        byte[] encode(int width, int height, byte[] pixels, int[] palette) throws java.io.IOException;
    }

    /** As above, with the bytes made by {@code encoder} — the relay's true pixels, or {@link #discordPng}. */
    private static void encodeThen(MinecraftServer server, ExposureData data, Encoder encoder, String label,
                                   java.util.function.Consumer<byte[]> then) {
        int width = data.getWidth();
        int height = data.getHeight();
        byte[] pixels = data.getPixels().clone();
        int[] palette = ColorPalettes.get(server.registryAccess(), data.getPaletteId()).value().colors();
        CompletableFuture
                .supplyAsync(() -> {
                    try {
                        return encoder.encode(width, height, pixels, palette);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                })
                .whenComplete((png, error) -> server.execute(() -> {
                    if (error != null) {
                        LOGGER.warn("[DungeonTrain] Could not encode photo {} for sharing: {}", label, error.toString());
                    } else {
                        then.accept(png);
                    }
                }));
    }

    /**
     * The photo for Discord: enlarged ({@link PhotoUpscale}) so it shows at a viewable size in an
     * embed, and laid on its paper with the paper's tears ({@link PhotoPaperComposite}) when the paper
     * could be read. Only the Discord post uses this; uploads to the relay keep the true pixels.
     */
    static byte[] discordPng(int width, int height, byte[] pixels, int[] palette, Optional<int[]> paper) throws java.io.IOException {
        int factor = PhotoUpscale.factorFor(width, height);
        int scaledWidth = width * factor;
        int scaledHeight = height * factor;
        byte[] scaled = PhotoUpscale.nearest(pixels, width, height, factor);
        if (paper.isEmpty()) return PhotoPngCodec.encode(scaledWidth, scaledHeight, scaled, palette);
        int[] argb = new int[scaled.length];
        for (int i = 0; i < scaled.length; i++) {
            int index = scaled[i] & 0xFF;
            argb[i] = index < palette.length ? palette[index] : 0;
        }
        PhotoPaperComposite.Composite composite = PhotoPaperComposite.compose(paper.get(), argb, scaledWidth, scaledHeight);
        return PhotoPngCodec.encodeArgb(composite.width(), composite.height(), composite.argb());
    }

    // ---- views and Tribute ----------------------------------------------------

    /** The relay id of a found photo, or 0 for anything else. */
    public static int sharedId(ItemStack stack) {
        Frame frame = stack.get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
        return frame == null ? 0 : frame.extraData().getInt(SHARED_ID_KEY);
    }

    /** Views a found photo had left when it was handed out, or {@link #VIEWS_MAX} for anything else. */
    public static int viewsLeft(ItemStack stack) {
        Frame frame = stack.get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
        return frame == null || !frame.extraData().contains(SHARED_VIEWS_LEFT_KEY) ? VIEWS_MAX : frame.extraData().getInt(SHARED_VIEWS_LEFT_KEY);
    }

    /** Views a Tribute refills a found photo to, or {@link #VIEWS_MAX} when the relay didn't say. */
    public static int maxViews(ItemStack stack) {
        Frame frame = stack.get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
        return frame == null || !frame.extraData().contains(SHARED_MAX_VIEWS_KEY) ? VIEWS_MAX : frame.extraData().getInt(SHARED_MAX_VIEWS_KEY);
    }

    /** How many people had opened a found photo before it was handed out. */
    public static int viewsSeen(ItemStack stack) {
        Frame frame = stack.get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
        return frame == null ? 0 : Math.max(0, frame.extraData().getInt(SHARED_VIEWS_KEY));
    }

    /** Emeralds a Tribute to this found photo costs: one more for every Tribute it has already had. */
    public static int tributeCost(ItemStack stack) {
        Frame frame = stack.get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
        return TRIBUTE_BASE_COST + (frame == null ? 0 : Math.max(0, frame.extraData().getInt(SHARED_TRIBUTES_KEY)));
    }

    /** The hand holding a found photo, if either does. */
    private static Optional<InteractionHand> heldSharedHand(ServerPlayer player) {
        return Stream.of(InteractionHand.values()).filter(hand -> sharedId(player.getItemInHand(hand)) > 0).findFirst();
    }

    private static JsonObject action(ServerPlayer player, int photoId) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", bare(player.getUUID()));
        body.addProperty("photoId", photoId);
        body.addProperty("key", newKey());
        return body;
    }

    /**
     * The player closed the photo viewer. If they were looking at a found photo, tell the relay it
     * was opened, then let the photo drop and burn. Returns whether a found photo was in hand.
     */
    public static boolean reportView(ServerPlayer player) {
        Optional<InteractionHand> hand = heldSharedHand(player);
        if (hand.isEmpty()) return false;
        ItemStack held = player.getItemInHand(hand.get());
        AdvancementPhotoCapture.during(held, () -> recordView(player, sharedId(held)));
        player.setItemInHand(hand.get(), ItemStack.EMPTY);
        StartingBookEvents.dropAndBurn(player, held);
        // As far as this copy knows: the views it came with, less the one just taken.
        int left = Math.max(0, viewsLeft(held) - 1);
        String key = left == 0 ? "chat.dungeontrain.photo_viewed.last"
                : left == 1 ? "chat.dungeontrain.photo_viewed.one" : "chat.dungeontrain.photo_viewed.more";
        player.sendSystemMessage(Component.translatable(key, left).withStyle(ChatFormatting.GRAY));
        return true;
    }

    private static void recordView(ServerPlayer player, int photoId) {
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, EnchiridionAdvancements.VIEWED_FOUND_PHOTO);
        markSpent(photoId);
        updateUnopened(photos -> PoolSelection.without(photos, Set.of(photoId)));
        player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).incrementPhotosViewed();
        RelayOutbox.get().enqueue(VIEW_PATH, action(player, photoId).toString(), player.getUUID());
    }

    /**
     * The player chose Tribute for the found photo in hand: the emeralds are taken, the relay is
     * told (the view first, so the Tribute's fresh views come after it), and the photo burns in
     * green flames.
     */
    public static void payTribute(ServerPlayer player) {
        Optional<InteractionHand> hand = heldSharedHand(player);
        if (hand.isEmpty()) return;
        ItemStack held = player.getItemInHand(hand.get());
        int photoId = sharedId(held);
        int cost = tributeCost(held);
        if (!TributePayment.canPay(player, cost)) {
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.photo_tribute.cannot_afford").withStyle(ChatFormatting.GRAY));
            return;
        }
        // The photo leaves the hand first: any change from a broken emerald block lands in its slot.
        player.setItemInHand(hand.get(), ItemStack.EMPTY);
        TributePayment.pay(player, cost);
        boolean ownPhoto = isOwnPhoto(held, player.getGameProfile().getName());
        // Big Spender's running total: clean runs only, so Free Play emeralds can't bank progress for later.
        int totalToOthers = ownPhoto ? 0
                : RunIntegrity.isOffRecord(player) ? GlobalTributeStats.totalPaidToOthers(player.getUUID())
                : GlobalTributeStats.addPaidToOthers(player.getUUID(), cost);
        AdvancementPhotoCapture.during(held, () -> {
            ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, EnchiridionAdvancements.TRIBUTED_PHOTO);
            ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player,
                    ownPhoto ? EnchiridionAdvancements.TRIBUTED_OWN_PHOTO : EnchiridionAdvancements.TRIBUTED_OTHERS_PHOTO);
            ModAdvancementTriggers.PHOTO_TRIBUTE.get().trigger(player, ownPhoto, cost, totalToOthers);
            recordView(player, photoId);
        });
        JsonObject body = action(player, photoId);
        body.addProperty("name", player.getGameProfile().getName());
        // The price paid, for the relay's Most Emeralds Tributed board.
        body.addProperty("cost", cost);
        lifeFields(player, body, true);
        RelayOutbox.get().enqueue(TRIBUTE_PATH, body.toString(), player.getUUID());
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        run.incrementPhotosTributed();
        run.recordTribute(cost);
        announceTribute(player, held, photoId, cost);
        StartingBookEvents.dropAndBurnApproved(player, held);
        player.sendSystemMessage(tributePaidLine(player, cost, TributePayment.reach(cost, maxViews(held), ownPhoto)));
    }

    /**
     * The chat line for a Tribute just paid, to any photo: {@code %1$s} is the price as a whole clause
     * ("3 emeralds", in the reader's plural form), {@code %2$s} how many people can now see it.
     */
    public static Component tributePaidLine(ServerPlayer player, int cost, int views) {
        Component emeralds = PluralRules.clause(WorldInfoReporter.clientLanguage(player), "chat.dungeontrain.photo_tribute.emeralds", cost);
        return line("chat.dungeontrain.photo_tribute.paid", TRIBUTE_PAID_LINES, player, emeralds, views);
    }

    /**
     * Show the tributed photo in the public passenger log ({@link TributePhotoReporter}). Clean runs
     * only — a Free Play Tribute still keeps the photo alive, it just isn't announced. The picture
     * comes from this world's copy, the same one {@link #restore} sends back; no copy, no post.
     * And only a personal best: the most emeralds this player has ever paid for one Tribute
     * ({@link GlobalTributeStats}). Only Tributes that could post count toward that record.
     */
    private static void announceTribute(ServerPlayer player, ItemStack held, int photoId, int cost) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        // The player's own Discord gets every Tribute; the public feed keeps its rules below.
        boolean personal = TributePhotoReporter.hasPersonalWebhook(player);
        boolean clean = !RunIntegrity.isOffRecord(player);
        if (!clean && !personal) return;
        Frame frame = held.get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
        String photographer = frame == null ? "" : frame.extraData().getString(SHARED_AUTHOR_KEY);
        // The frame carries the Tributes the photo had when handed out; this one is the next.
        int tributeNumber = (frame == null ? 0 : Math.max(0, frame.extraData().getInt(SHARED_TRIBUTES_KEY))) + 1;
        String exposureId = exposureIdFor(DungeonTrain.relayBaseUrl(), photoId);
        Optional<ExposureData> data = peekExposure(server, exposureId);
        if (data.isEmpty()) {
            LOGGER.debug("[DungeonTrain] Tributed photo {} has no copy in this world; not posted.", photoId);
            return;
        }
        boolean announce = clean && GlobalTributeStats.recordIfHighest(player.getUUID(), cost);
        if (clean && !announce) {
            LOGGER.debug("[DungeonTrain] Tribute of {} to photo {} is not {}'s best (best {}); not posted publicly.",
                    cost, photoId, player.getGameProfile().getName(), GlobalTributeStats.highestTributePaid(player.getUUID()));
        }
        if (!announce && !personal) return;
        // As the tributer held it: how many hands before theirs, and the paper those views had worn.
        int hands = viewsSeen(held) + 1;
        int viewsLeft = viewsLeft(held);
        Optional<int[]> paper = PhotoPaperTextures.paper(WornPhotographs.forViewsLeft(viewsLeft, maxViews(held), photoId));
        encodeThen(server, data.get(), (w, h, pixels, palette) -> discordPng(w, h, pixels, palette, paper), exposureId,
                png -> {
                    if (announce) {
                        TributePhotoReporter.post(player, photographer, photoId, tributeNumber, cost, hands, viewsLeft, png);
                    }
                    if (personal) {
                        TributePhotoReporter.postPersonal(player, TributePhotoReporter.title(player.getGameProfile().getName(), photographer),
                                TributePhotoReporter.description(tributeNumber, cost, hands, viewsLeft), png);
                    }
                });
    }

    /** Registration only — no network, no game state. Called once at mod construction. */
    public static void registerResponses() {
        RelayOutbox.get().onResponse(TRIBUTE_PATH, SharedPhotos::onTributeResponse);
    }

    /** HTTP thread. The relay answers {@code deleted: true} when the tributed photo's image was already removed. */
    private static void onTributeResponse(String requestBody, int status, String responseBody) {
        try {
            if (status != 200 || !tributeWantsRestore(responseBody)) return;
            int photoId = JsonParser.parseString(requestBody).getAsJsonObject().get("photoId").getAsInt();
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) server.execute(() -> restore(server, photoId));
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] Photo tribute response not understood: {}", e.toString());
        }
    }

    static boolean tributeWantsRestore(String responseBody) {
        JsonObject response = JsonParser.parseString(responseBody).getAsJsonObject();
        return response.has("deleted") && response.get("deleted").getAsBoolean();
    }

    /** Send the picture back from this world's copy. */
    private static void restore(MinecraftServer server, int photoId) {
        String exposureId = exposureIdFor(DungeonTrain.relayBaseUrl(), photoId);
        Optional<ExposureData> data = peekExposure(server, exposureId);
        if (data.isEmpty()) {
            LOGGER.warn("[DungeonTrain] Tributed photo {} is no longer in this world; it cannot be sent back.", photoId);
            return;
        }
        encodeThen(server, data.get(), exposureId, png -> {
            JsonObject body = new JsonObject();
            body.addProperty("photoId", photoId);
            body.addProperty("image", Base64.getEncoder().encodeToString(png));
            RelayOutbox.get().enqueue(RESTORE_PATH, body.toString());
        });
    }

    // ---- pool -----------------------------------------------------------------

    private static void markSpent(int photoId) {
        synchronized (spent) {
            spent.remove((Integer) photoId);
            spent.add(photoId);
            if (spent.size() > SPENT_MAX) spent.remove(0);
        }
        pool = pool.stream().filter(photo -> photo.id() != photoId).toList();
    }

    private static void updateUnopened(UnaryOperator<List<PoolPhoto>> change) {
        synchronized (UNOPENED_LOCK) { unopened = change.apply(unopened); }
    }

    /** Drop unopened chest photos grown stale, or never checked against someone now {@code online}. */
    private static void pruneUnopened(long now, Set<String> online) {
        // No spent ids: every one of these is spent already, which is why it is here.
        updateUnopened(photos -> PoolSelection.prune(photos, now, HELD_MAX_AGE_MS, online, List.of()));
    }

    private static List<Integer> spentIds() {
        synchronized (spent) { return List.copyOf(spent); }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        tickUploads(server);
        tickMobPosts(server);
        if (--ticksUntilRefresh > 0) return;
        // Still waiting on the last answer: try again shortly rather than a whole period later, so a
        // join's refresh is never lost behind one already in flight.
        if (fetchInFlight.get()) {
            ticksUntilRefresh = BUSY_RETRY_TICKS;
            return;
        }
        ticksUntilRefresh = REFRESH_PERIOD_TICKS;
        // Nobody here to find a photo: nothing to fetch until someone joins.
        if (server.getPlayerList().getPlayerCount() == 0) return;
        if (SharedBookGate.canDiscover()) refreshPool(server);
    }

    /**
     * A newcomer: drop what the relay never checked against them (they may have opened it in another
     * world), and ask for a pool that it has, shortly.
     */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.getServer() == null) return;
        Set<String> online = new HashSet<>(onlineUuids(player.getServer()));
        online.add(bare(player.getUUID()));
        pool = PoolSelection.prune(pool, System.currentTimeMillis(), HELD_MAX_AGE_MS, online, spentIds());
        pruneUnopened(System.currentTimeMillis(), online);
        ticksUntilRefresh = Math.min(ticksUntilRefresh, JOIN_REFRESH_DELAY_TICKS);
    }

    private static Set<String> onlineUuids(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream().map(p -> bare(p.getUUID()))
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        pendingUploads = List.of();
        pool = List.of();
        updateUnopened(photos -> List.of());
        relayTotal = -1;
        greeted.clear();
        synchronized (spent) { spent.clear(); }
        hungAt.clear();
        hangCount = 0;
        ticksUntilRefresh = FIRST_REFRESH_DELAY_TICKS;
        FollowedPhotos.clear();
    }

    private static void refreshPool(MinecraftServer server) {
        if (!fetchInFlight.compareAndSet(false, true)) return;
        long now = System.currentTimeMillis();
        Set<String> online = onlineUuids(server);
        List<PoolPhoto> held = PoolSelection.prune(pool, now, HELD_MAX_AGE_MS, online, spentIds());
        pool = held;
        pruneUnopened(now, online);
        String base = DungeonTrain.relayBaseUrl();
        StringBuilder url = new StringBuilder(base).append("/photos/pool?limit=").append(POOL_FETCH_LIMIT);
        // Who is here, so the relay can skip what they have already opened and lead with their own tributed photos.
        if (!online.isEmpty()) url.append("&uuids=").append(String.join(",", online));
        // The Tribute prices they still need a photo at, so the relay can hold those photos to a floor.
        List<Integer> needCosts = PhotoTierNeed.costsOf(server);
        String needs = PhotoTierNeed.param(needCosts);
        if (!needs.isEmpty()) url.append("&needs=").append(needs);
        String exclude = Stream.concat(held.stream().map(PoolPhoto::id), spentIds().stream())
                .map(String::valueOf).collect(Collectors.joining(","));
        if (!exclude.isEmpty()) url.append("&exclude=").append(exclude);
        // A Kid-mode host (or none we can resolve: fail closed, as the book pool does) asks for kid-safe
        // photos only, and hears which held ones were reported since (`notKidSafe`) so they are dropped.
        if (WorldLanguage.hostFetchesKidSafeBooks(server)) url.append("&kidsafe=1");
        AtomicReference<Set<Integer>> notKidSafe = new AtomicReference<>(Set.of());
        HttpRequest request = HttpRequest.newBuilder(URI.create(url.toString()))
                .timeout(REQUEST_TIMEOUT).header("Accept", "application/json").GET().build();
        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApplyAsync(response -> {
                    String body = okBody(response);
                    List<PoolSelection.Row> rows = PoolSelection.parseRows(body, total -> relayTotal = total);
                    notKidSafe.set(PoolSelection.parseNotKidSafe(body));
                    List<PoolPhoto> kept = PoolSelection.without(held, notKidSafe.get());
                    // Only what there is room for, plus what must not be lost: the rest stay on the relay.
                    List<PoolSelection.Row> chosen = PoolSelection.toDownload(rows, kept, POOL_MAX, needCosts);
                    return PoolSelection.download(chosen, kept, imageFetcher(base), now, online);
                })
                .whenComplete((fetched, error) -> {
                    fetchInFlight.set(false);
                    if (error != null) {
                        LOGGER.debug("[DungeonTrain] Shared-photo pool refresh failed: {}", error.toString());
                        return;
                    }
                    server.execute(() -> {
                        // Someone may have joined while this was in flight: what wasn't checked against them goes.
                        List<PoolPhoto> vetted = PoolSelection.prune(fetched, System.currentTimeMillis(),
                                HELD_MAX_AGE_MS, onlineUuids(server), spentIds());
                        Set<Integer> drop = notKidSafe.get();
                        if (!drop.isEmpty()) LOGGER.debug("[DungeonTrain] Dropping {} photo(s) no longer kid-safe.", drop.size());
                        pool = PoolSelection.merge(PoolSelection.without(pool, drop), PoolSelection.without(vetted, drop),
                                spentIds(), POOL_MAX, needCosts);
                        // The relay judges these too: they are spent, so they went out in `exclude`.
                        updateUnopened(photos -> PoolSelection.without(photos, drop));
                    });
                });
    }

    private static String okBody(HttpResponse<String> response) {
        if (response.statusCode() != 200) throw new IllegalStateException("pool answered " + response.statusCode());
        return response.body();
    }

    /** Images from the relay at {@code base}, over {@link #HTTP}. */
    static PoolSelection.ImageFetcher imageFetcher(String base) {
        return new PoolSelection.ImageFetcher() {
            @Override
            public Optional<byte[]> fetch(int id) throws Exception {
                return fetch(id, "");
            }

            @Override
            public Optional<byte[]> fetch(PoolSelection.Row row) throws Exception {
                return fetch(row.id(), row.image());
            }

            // The relay's CDN copy when the pool names one (keeps the bytes off the relay box), else the relay.
            private Optional<byte[]> fetch(int id, String cdnUrl) throws Exception {
                HttpResponse<byte[]> bytes = PhotoCdn.send(HTTP, cdnUrl, base + "/photos/" + id + "/image", REQUEST_TIMEOUT);
                return bytes.statusCode() == 200 ? Optional.of(bytes.body()) : Optional.empty();
            }
        };
    }

    /** Off-thread: download and decode every photo in the response; {@code onTotal} hears the pool's size. */
    static List<PoolPhoto> fetchNew(String base, HttpResponse<String> response, IntConsumer onTotal) {
        List<PoolSelection.Row> rows = PoolSelection.parseRows(okBody(response), onTotal);
        return PoolSelection.download(rows, List.of(), imageFetcher(base), System.currentTimeMillis(), Set.of());
    }

    // ---- found photo ----------------------------------------------------------

    static String exposureIdFor(String base, int photoId) {
        return "dt_shared_" + Integer.toHexString(base.hashCode()) + "_" + photoId;
    }

    /** Who took the photo in {@code stack}: a found photo's credited name, else the frame's photographer. Blank if none. */
    /** True when {@code playerName} took the found photo {@code stack} — the relay can hand you back your own. */
    static boolean isOwnPhoto(ItemStack stack, String playerName) {
        return isOwnAuthor(authorOf(stack), playerName);
    }

    /** Whether a photo's credited author is {@code playerName} (blank authors are nobody's). */
    static boolean isOwnAuthor(String author, String playerName) {
        return author != null && !author.isBlank() && author.equals(playerName);
    }

    public static String authorOf(ItemStack stack) {
        Frame frame = stack.get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
        if (frame == null) return "";
        String shared = frame.extraData().getString(SHARED_AUTHOR_KEY);
        return shared.isBlank() ? frame.photographer().name() : shared;
    }

    /** A photographer who picks up their own photo from the train is told so, once per photo. */
    @SubscribeEvent
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Frame frame = event.getTo().get(Exposure.DataComponents.PHOTOGRAPH_FRAME);
        if (frame == null || !frame.extraData().contains(SHARED_ID_KEY)) return;
        if (!player.getGameProfile().getName().equals(frame.extraData().getString(SHARED_AUTHOR_KEY))) return;
        int id = frame.extraData().getInt(SHARED_ID_KEY);
        if (!greeted.computeIfAbsent(player.getUUID(), key -> new HashSet<>()).add(id)) return;
        String tributedBy = frame.extraData().getString(SHARED_TRIBUTED_BY_KEY);
        player.sendSystemMessage(tributedBy.isBlank()
                ? line("chat.dungeontrain.familiar_photo", FAMILIAR_LINES, player)
                : line("chat.dungeontrain.familiar_photo.tributed", FAMILIAR_TRIBUTED_LINES, player, tributedBy));
    }

    /**
     * Per-mille chance a photo slot with nothing to hand out becomes a disposable camera instead (the
     * rest become a player book): the fewer approved photos the relay holds, the likelier. An unknown
     * count (offline, discovery off, first answer pending) counts as none, so cameras still turn up.
     */
    public static int cameraFallbackPerMille() {
        return cameraFallbackPerMille(relayTotal);
    }

    static int cameraFallbackPerMille(int total) {
        if (total < 1_000) return 300;
        if (total < 5_000) return 125;
        if (total < 10_000) return 50;
        return 0;
    }

    /**
     * A community photo as an Exposure photograph, or {@link ItemStack#EMPTY} when none is available.
     * A photographer's own tributed photo goes out first; each photo is handed out once.
     */
    public static ItemStack rollFound(long seed) {
        return rollFound(seed, true);
    }

    /**
     * {@link #rollFound(long)} without handing the photo out: it stays in the pool. For the editor's
     * Test the Carriage, which re-stamps on every reroll and would otherwise drain the pool. A dev
     * build's own pool is near-empty, so this previews the live relay's ({@link LivePreviewPhotos}).
     */
    public static ItemStack previewFound(long seed) {
        if (!SharedBookGate.canDiscover()) return ItemStack.EMPTY;
        if (LivePreviewPhotos.sameAsOwnPool()) return rollFound(seed, false);
        return LivePreviewPhotos.preview(seed);
    }

    /**
     * A pool photo picked by {@code seed} alone, left in the pool: no spend, no Favourite Author, and
     * no tributed-first preference. For a dimensional room's tiled copies, which re-stamp as the
     * window slides; spending there would drain the pool, and the tributed-first rule would hang the
     * same photo in every copy frame. With the pool empty, an unopened chest photo ({@link #unopened}).
     */
    public static ItemStack pickFound(long seed) {
        if (!SharedBookGate.canDiscover()) return ItemStack.EMPTY;
        List<PoolPhoto> photos = PoolSelection.hangable(pool, unopened);
        if (photos.isEmpty()) return ItemStack.EMPTY;
        return stackFor(photos.get(pickIndex(seed, photos.size())), DungeonTrain.relayBaseUrl(), true);
    }

    /** Index into a pool of {@code size} for {@code seed}. Pure, for the test. */
    static int pickIndex(long seed, int size) {
        return (int) Math.floorMod(seed, (long) size);
    }

    private static ItemStack rollFound(long seed, boolean spend) {
        return rollFoundFor(seed, spend, null);
    }

    /**
     * A found photo for a frame resolved near {@code near} (null: nobody near). With Favourite Author, a
     * share of them are unseen photos by the authors {@code near} follows ({@link FollowedPhotos}); the
     * rest, and every miss, are the shared pool's pick. The find counts toward {@code near}'s life.
     */
    public static ItemStack rollFound(long seed, ServerPlayer near) {
        return rollFoundFor(seed, true, near);
    }

    private static ItemStack rollFoundFor(long seed, boolean spend, ServerPlayer near) {
        if (!SharedBookGate.canDiscover()) return ItemStack.EMPTY;
        PoolPhoto photo = near == null ? null : followedPick(seed, near);
        boolean followed = photo != null;
        if (photo == null) {
            List<PoolPhoto> photos = pool;
            if (photos.isEmpty()) return ItemStack.EMPTY;
            photo = photos.stream().filter(p -> !p.tributedBy().isBlank()).findFirst()
                    .orElseGet(() -> photos.get((int) Math.floorMod(seed, (long) photos.size())));
        }
        ItemStack stack = stackFor(photo, DungeonTrain.relayBaseUrl(), true);
        if (spend && !stack.isEmpty()) {
            markSpent(photo.id());
            if (!followed) {
                PoolPhoto taken = photo;
                updateUnopened(photos -> PoolSelection.remember(photos, taken, UNOPENED_MAX));
            }
            if (near != null) FollowService.recordFound(near, photo.authorToken(), photo.author());
        }
        return stack;
    }

    /**
     * A found photo for a {@code random_playerphoto} frame resolved near {@code near} (null: nobody
     * near), or {@link ItemStack#EMPTY} when there is none to show.
     *
     * <p>Unlike {@link #rollFound(long, ServerPlayer)} the pool's photo is <b>not</b> spent: a frame is
     * stamped ahead of the train whether or not anyone looks at it, and the relay hands a game only a
     * few photos per window, so spending one per frame emptied the pool within minutes and left every
     * later frame blank. The photo is spent when a player opens it ({@link #recordView}). Frames take
     * the photo hung longest ago ({@link PoolSelection#leastRecentlyHung}), so neighbours differ.</p>
     *
     * <p>With the pool empty (chest loot still spends from it), frames hang the photos chests took that
     * nobody has opened yet ({@link #unopened}), so a frame waits only until the first photo arrives.</p>
     *
     * <p>Spent as before: a Favourite Author pick (its own source) and an owed tributed photo, which
     * the relay returns once and would otherwise hang in every frame.</p>
     */
    public static ItemStack hangFound(long seed, ServerPlayer near) {
        if (!SharedBookGate.canDiscover()) return ItemStack.EMPTY;
        PoolPhoto followed = near == null ? null : followedPick(seed, near);
        if (followed != null) return spendFor(followed, near);
        List<PoolPhoto> pooled = pool;
        List<PoolPhoto> fromChests = unopened;
        List<PoolPhoto> photos = PoolSelection.hangable(pooled, fromChests);
        if (photos.isEmpty()) return ItemStack.EMPTY;
        Optional<PoolPhoto> owed = photos.stream().filter(p -> !p.tributedBy().isBlank()).findFirst();
        if (owed.isPresent()) return spendFor(owed.get(), near);
        List<Integer> ids = photos.stream().map(PoolPhoto::id).toList();
        hungAt.keySet().retainAll(Stream.concat(pooled.stream(), fromChests.stream())
                .map(PoolPhoto::id).collect(Collectors.toSet()));
        PoolPhoto photo = photos.get(PoolSelection.leastRecentlyHung(ids, hungAt, seed));
        ItemStack stack = stackFor(photo, DungeonTrain.relayBaseUrl(), true);
        if (!stack.isEmpty()) {
            hungAt.put(photo.id(), ++hangCount);
            if (near != null) FollowService.recordFound(near, photo.authorToken(), photo.author());
        }
        return stack;
    }

    /** {@code photo} as a found photograph, spent from the pool and counted as {@code near}'s find. */
    private static ItemStack spendFor(PoolPhoto photo, ServerPlayer near) {
        ItemStack stack = stackFor(photo, DungeonTrain.relayBaseUrl(), true);
        if (!stack.isEmpty()) {
            markSpent(photo.id());
            if (near != null) FollowService.recordFound(near, photo.authorToken(), photo.author());
        }
        return stack;
    }

    /** Favourite Author's roll for {@code near}: a followed author's unseen photo, or null for the normal pick. */
    private static PoolPhoto followedPick(long seed, ServerPlayer near) {
        double share = FollowService.share(near);
        if (share <= 0 || followRoll(seed) >= share) return null;
        PoolPhoto photo = FollowedPhotos.take(near, FollowService.findableTokens(near), spentIds());
        LOGGER.debug("[DungeonTrain] Favourite Author: frame photo for {} -> {}", near.getScoreboardName(),
            photo == null ? "none held yet" : "photo " + photo.id() + " from a followed author");
        return photo;
    }

    /** A uniform [0, 1) from {@code seed}, independent of the pool index drawn from it. */
    static double followRoll(long seed) {
        long z = seed ^ 0x464F4C4C4F57L; // "FOLLOW"
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        return (z >>> 11) * 0x1.0p-53;
    }

    /**
     * {@code photo} as a found photograph from the relay at {@code base}, or {@link ItemStack#EMPTY}.
     * Only a {@code relayLinked} stack carries the relay id, so only it reports views and Tributes —
     * a photo previewed from another relay must never send its id to this build's.
     */
    static ItemStack stackFor(PoolPhoto photo, String base, boolean relayLinked) {
        try {
            String exposureId = exposureIdFor(base, photo.id());
            ExposureRepository repository = ExposureServer.exposureRepository();
            // A first handout copies the photo into this world; a miss is the normal case, not an error.
            if (peekExposure(ServerLifecycleHooks.getCurrentServer(), exposureId).isEmpty()) {
                PhotoPngCodec.Decoded image = photo.image();
                repository.save(exposureId, new ExposureData(image.width(), image.height(), image.pixels(),
                        ColorPalettes.DEFAULT.location(), ExposureData.Tag.EMPTY));
            }
            List<PhotoAdvancementBadges.Badge> badges = PhotoAdvancementBadges.forIds(
                    ServerLifecycleHooks.getCurrentServer(), photo.advancements());
            Frame frame = Frame.create()
                    .setIdentifier(ExposureIdentifier.id(exposureId))
                    .updateExtraData(tag -> {
                        PhotoAdvancementBadges.write(tag, badges);
                        if (!relayLinked) return;
                        tag.putInt(SHARED_ID_KEY, photo.id());
                        tag.putString(SHARED_AUTHOR_KEY, photo.author());
                        tag.putInt(SHARED_TRIBUTES_KEY, photo.tributes());
                        tag.putInt(SHARED_VIEWS_LEFT_KEY, photo.viewsLeft());
                        tag.putInt(SHARED_VIEWS_KEY, photo.views());
                        tag.putInt(SHARED_MAX_VIEWS_KEY, photo.maxViews());
                        if (!photo.tributedBy().isBlank()) tag.putString(SHARED_TRIBUTED_BY_KEY, photo.tributedBy());
                    })
                    .toImmutable();
            ItemStack stack = new ItemStack(ModItems.FOUND_PHOTOGRAPH.get());
            stack.set(Exposure.DataComponents.PHOTOGRAPH_FRAME, frame);
            stack.set(Exposure.DataComponents.PHOTOGRAPH_TYPE, frame.type());
            if (!photo.author().isBlank()) {
                stack.set(DataComponents.LORE, new ItemLore(List.of(
                        Component.translatable("item.dungeontrain.shared_photo.by", photo.author())
                                .withStyle(Style.EMPTY.withColor(ChatFormatting.GRAY).withItalic(false)))));
            }
            return stack;
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not place shared photo {}: {}", photo.id(), e.toString());
            return ItemStack.EMPTY;
        }
    }
}
