package games.brennan.dungeontrain.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.mortuusars.exposure.world.camera.frame.Frame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Per-player "current run" state, attached to {@link net.minecraft.world.entity.player.Player}
 * via NeoForge AttachmentType. Holds streak-style counters that exist for
 * the duration of a single life and reset on respawn.
 *
 * <p>Counters split into two groups:</p>
 *
 * <p><b>Achievement / difficulty-driving:</b></p>
 * <ul>
 *   <li>{@link #uniqueChests} — distinct chest/barrel block positions
 *       opened in the current streak; drives the
 *       "open 100 chests without opening the same one twice" advancement.</li>
 *   <li>{@link #cartsSinceDeath} — total <em>absolute</em> carriages traversed
 *       since last death (forward + backward both count); drives the
 *       carts-in-run tiers.</li>
 *   <li>{@link #cartsBackwardSinceDeath} — backward-only subtotal of
 *       {@link #cartsSinceDeath}; read by the per-life challenge advancements.</li>
 *   <li>{@link #travelledCarriageIndex} — signed net carriages traversed by
 *       the player as leader this life (forward positive, backward negative).
 *       Drives mob difficulty: the spawn-time tier is computed from
 *       {@code max(this counter)} across all online players, so a single death
 *       resets the player's own contribution to 0 and the next mob spawn falls
 *       back to whatever any other player still has.</li>
 * </ul>
 *
 * <p><b>Death-screen stats (this run only, reset on respawn):</b></p>
 * <ul>
 *   <li>{@link #mobKills} — entities killed by this player.</li>
 *   <li>{@link #distanceBlocks} — accumulated world-space movement while
 *       boarded; sums train-carried + on-train walking distance.</li>
 *   <li>{@link #echoesKilled}, {@link #maxCarriagesNoChest} — per-run feats fed to the public
 *       leaderboards. Deliberately NOT in {@link #CODEC}, matching {@code booksWrittenCount} and the
 *       other transient death-screen stats here: the codec is already at RecordCodecBuilder's
 *       16-field cap, and nesting an existing field to make room would silently zero an in-progress
 *       life's counters on upgrade. The cost is that a mid-life logout restarts these two, exactly as
 *       it already does for books written; the LIFETIME echo-kill tally lives in
 *       {@code GlobalPlayerStats} and is unaffected.</li>
 *   <li>{@link #containersOpened} — flat counter of chest/barrel opens +
 *       decorated-pot breaks. (Pre-debounce — counts distinct interactions,
 *       not unique positions like {@link #uniqueChests}.)</li>
 *   <li>{@link #booksReadCount} — written-book right-click count.</li>
 *   <li>{@link #weaponKills} — per-item kill tally used to resolve the
 *       most-used weapon at death.</li>
 * </ul>
 *
 * <p>Persisted via {@link #CODEC} so the streak survives logout / world
 * reload. Manually cleared by {@code AchievementEvents} on
 * {@link net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent}
 * — NeoForge does NOT auto-copy player attachments across the respawn
 * clone, so "do nothing" already gives us the reset; we explicitly null
 * out anyway to be defensive.</p>
 */
public final class PlayerRunState {

    /**
     * How many tamed entity types the run remembers by name. The count itself is exact; this only
     * bounds the list the death report names, which no surface shows more than a handful of.
     */
    private static final int TAMED_NAMES_CAP = 16;
    /** How many disposable-camera frames a run keeps for the death screen's photo page. */
    public static final int CAMERA_FRAMES_CAP = 24;

    public static final Codec<PlayerRunState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        BlockPos.CODEC.listOf().optionalFieldOf("uniqueChests", List.of()).forGetter(PlayerRunState::uniqueChestsList),
        Codec.INT.optionalFieldOf("cartsSinceDeath", 0).forGetter(PlayerRunState::cartsSinceDeath),
        Codec.INT.optionalFieldOf("cartsBackwardSinceDeath", 0).forGetter(PlayerRunState::cartsBackwardSinceDeath),
        Codec.INT.optionalFieldOf("travelledCarriageIndex", 0).forGetter(PlayerRunState::travelledCarriageIndex),
        Codec.INT.optionalFieldOf("mobKills", 0).forGetter(PlayerRunState::mobKills),
        Codec.DOUBLE.optionalFieldOf("distanceBlocks", 0.0).forGetter(PlayerRunState::distanceBlocks),
        Codec.INT.optionalFieldOf("containersOpened", 0).forGetter(PlayerRunState::containersOpened),
        Codec.INT.optionalFieldOf("booksReadCount", 0).forGetter(PlayerRunState::booksReadCount),
        Codec.unboundedMap(Codec.STRING, Codec.INT)
            .optionalFieldOf("weaponKills", Map.of()).forGetter(PlayerRunState::weaponKillsSnapshot),
        Codec.INT.optionalFieldOf("playerKills", 0).forGetter(PlayerRunState::playerKills),
        Codec.DOUBLE.optionalFieldOf("damageDealt", 0.0).forGetter(PlayerRunState::damageDealt),
        Codec.DOUBLE.optionalFieldOf("damageTaken", 0.0).forGetter(PlayerRunState::damageTaken),
        UUIDUtil.CODEC.listOf().optionalFieldOf("encounteredMobs", List.of()).forGetter(PlayerRunState::encounteredMobsList),
        UUIDUtil.CODEC.listOf().optionalFieldOf("befriendedMobs", List.of()).forGetter(PlayerRunState::befriendedMobsList),
        Codec.LONG.optionalFieldOf("trainTimeTicks", 0L).forGetter(PlayerRunState::trainTimeTicks),
        // The 16th and last field a codec group holds. Lenient: a name that no longer reads can't cost the run.
        MinionKill.CODEC.lenientOptionalFieldOf("minionKill").forGetter(PlayerRunState::minionKill)
    ).apply(instance, PlayerRunState::new));

    private final Set<BlockPos> uniqueChests;
    private int cartsSinceDeath;
    private int cartsBackwardSinceDeath;
    private int travelledCarriageIndex;
    private int mobKills;
    private double distanceBlocks;
    private int containersOpened;
    private int booksReadCount;
    /** Item-id (e.g. {@code minecraft:iron_sword}) → number of mob kills credited to that weapon this run. */
    private final Map<String, Integer> weaponKills;
    /** PlayerMob kills this run — subset of {@link #mobKills} (which counts all entities). */
    private int playerKills;
    /** Total damage this player dealt to other entities this run (health points). */
    private double damageDealt;
    /** Total damage this player took this run (health points). */
    private double damageTaken;
    /** The first kill a summoned or converted mob made for a player who had harmed nobody; null for none. */
    @Nullable
    private MinionKill minionKill;
    /**
     * Echoes this player has KILLED this run. Distinct from the encounter tally — meeting an echo and
     * putting one down are different feats, and only the second one is this.
     */
    private int echoesKilled;
    /**
     * Echoes met this life that also went into the lifetime echoes-met total (so not on a cheated run).
     * The nap farewell's "a life ongoing" takes it back out of that total, which accrues live, to show
     * the lives before this one. In-memory and nap-carried, like {@link #echoesKilled}.
     */
    private int echoesMet;
    /** Carriages passed since the last loot container was opened this run. Reset by {@link #openedLootContainer}. */
    private int carriagesSinceChest;
    /** High-water mark of {@link #carriagesSinceChest} this run — the longest stretch gone without looting. */
    private int maxCarriagesNoChest;
    /** Distinct PlayerMobs come near this run (drives the death-screen "encountered" stat). */
    private final Set<UUID> encounteredMobs;
    /** Distinct PlayerMobs that liked this player (feeling above the friend threshold) this run — the death-screen "friends" tally. */
    private final Set<UUID> befriendedMobs;
    /**
     * PlayerMobs this player has KILLED this run. A killed passenger is struck from
     * {@link #befriendedMobs} and can never re-enter it — you don't get to count someone
     * as a friend you made after putting them down.
     *
     * <p>Also load-bearing against a re-add: a killed mob lingers in the level for its death
     * animation, so the next proximity scan would otherwise see it (still liking you) and put
     * it straight back in the friends set.</p>
     *
     * <p><b>In-memory only — deliberately NOT in {@link #CODEC}</b> (the 16-field cap, see
     * {@link #narrativeLetters}). Nothing is lost: a dead mob never comes back, so after a
     * relog it can neither be re-befriended nor re-killed.</p>
     */
    private final Set<UUID> killedMobs;
    /** Server ticks spent boarded this run (boarded-only; resets on death). Time twin of {@link #distanceBlocks}. */
    private long trainTimeTicks;
    /**
     * Distinct narrative letters read at a lectern this run, keyed
     * {@code storyBasename + "#" + letterIndex}. Dedupes page-turns / re-opens
     * so each lectern story counts {@link #booksReadCount} once. Reset on death
     * (per-run), so re-reading a story in a later life counts again.
     *
     * <p><b>In-memory only — deliberately NOT in {@link #CODEC}.</b> The codec's
     * {@code RecordCodecBuilder.group(...)} caps at 16 fields and the other
     * counters already fill it; persisting this would force an existing field
     * into a nested sub-record (resetting it for everyone mid-run on update).
     * {@code booksReadCount} itself IS persisted, so a normal logout keeps the
     * tally — only the dedup memory resets, at worst over-counting by one if a
     * player relogs mid-run and re-opens a lectern they already read.</p>
     */
    private final Set<String> narrativeLetters;
    /**
     * Books this player wrote & contributed to the community shared-book pool this run —
     * the death-screen "books written" tally (twin of {@link #booksReadCount}).
     * Incremented from the sign-book mixin each time a book is uploaded + burned.
     *
     * <p><b>In-memory only — deliberately NOT in {@link #CODEC}</b> (the 16-field cap, see
     * {@link #narrativeLetters}). Writing a book is a rare discrete action; the only cost of not
     * persisting is that writing one then relogging mid-run resets the tally to 0.</p>
     */
    private int booksWrittenCount;
    /**
     * Whether a book this player wrote is still waiting to be found: set by writing one, spent by
     * walking into a library of their own books. While it stands, that library weighs more in the
     * dimension lottery ({@code PortalOwnShelves}) — a reward per book, not a state of the run, so
     * the next library is as rare as it was until they write again.
     *
     * <p>In memory only, for the reason {@link #booksWrittenCount} is.</p>
     */
    private boolean ownShelfBoostPending;
    /**
     * The own-books library this player last walked into, or {@link #NO_OWN_SHELF_PAIR}. Kept so
     * standing in one is a single visit: a book signed inside the room is not spent by the same
     * room on the next occupancy scan.
     */
    private int lastOwnShelfPair = NO_OWN_SHELF_PAIR;
    /** {@link #lastOwnShelfPair} before any visit. Pair keys are carriage indices, never this. */
    private static final int NO_OWN_SHELF_PAIR = Integer.MIN_VALUE;
    /**
     * Death Notes and Love Notes this player has SIGNED this run — the per-run twins of the
     * {@code deathnotes_written} / {@code lovenotes_written} leaderboards, and what a Faulthurst
     * stat book reports for them.
     *
     * <p>Only the WRITING half of each note subject has a per-run meaning at all: how many people
     * a note reached, and how the fight ended in their world, are answered by their save and not
     * this one.</p>
     *
     * <p><b>In-memory only — deliberately NOT in {@link #CODEC}</b> (the 16-field cap, see
     * {@link #narrativeLetters}), exactly as for {@link #booksWrittenCount} beside them: signing a
     * note is a rare discrete act, and the only cost is that signing one then relogging mid-run
     * resets the tally.</p>
     */
    private int deathNotesWritten;
    private int loveNotesWritten;
    /**
     * This life's photo tallies — the one-life twins of the photo leaderboards, counted where the
     * relay is told ({@code SharedPhotos}), so the Faulthurst note and the board agree. Photos taken
     * (shared prints), Tributes paid (to found photos and to the player's own prints), and shared
     * photos with a passenger / a monster / an animal in frame ({@code PhotoSubjectTally}).
     *
     * <p>In-memory only, NOT in {@link #CODEC}, for the same 16-field reason as the note counts above:
     * a relog mid-life resets the note's number, never the relay's board.</p>
     */
    private int photosTaken;
    private int photosTributed;
    private int photosPassengers;
    private int photosHostile;
    private int photosAnimals;
    /**
     * This life's photo stats for the death screen's photo page: every shot with any camera
     * ({@code PhotoAdvancementEvents}), other players' photos and albums looked at
     * ({@code SharedPhotos}, {@code FoundAlbums}), every Tribute paid, uploaded or not, and the
     * emeralds those Tributes cost. Wider than the leaderboard twins above, which count only what
     * the relay is told. In-memory only, NOT in {@link #CODEC}, for the same 16-field reason.
     */
    private int photoShots;
    private int photosViewed;
    private int tributesMade;
    private int tributeEmeralds;
    /**
     * This life's seconds on the Live Feed — on air with the Live Eye ({@code LiveTvAdvancements}),
     * and watching it ({@code LiveWatchTally}, as the client reports its consented, ranked polls) —
     * the one-life twins of the "Longest Stream" / "Longest Viewer" boards. In-memory only, NOT in
     * {@link #CODEC}, for the same 16-field reason as the photo counts above.
     */
    private long liveStreamSeconds;
    private long liveWatchSeconds;
    /**
     * Visual identity of the PlayerMob that likes this player most this run — the
     * death-screen "friend" portrait — captured while it is loaded near the player
     * and only kept when its feeling clears the friend threshold (see
     * {@code RunStatsEvents}). {@code null} if no mob liked you enough. The
     * companion {@link #friendFeeling} keeps the warmest feeling so a stronger
     * friend supersedes a weaker one.
     *
     * <p><b>In-memory only — deliberately NOT in {@link #CODEC}</b> (the 16-field
     * cap, see {@link #narrativeLetters}). It only needs to live until the death
     * packet is built; the client rebuilds the portrait from the packet.</p>
     */
    private PlayerMobAppearance friendAppearance;
    /** Warmest feeling-toward-this-player (0–10) behind {@link #friendAppearance}; lower can be superseded. */
    private float friendFeeling = Float.NEGATIVE_INFINITY;
    /**
     * UUID of the PlayerMob behind {@link #friendAppearance}, so killing that particular mob can
     * drop the portrait. {@code null} when no friend has been captured. Transient, as the
     * appearance beside it is.
     */
    private UUID friendUuid;
    /**
     * Visual identity of the MOST-RECENT PlayerMob killed this run, or
     * {@code null} if none (last-wins — overwritten each kill). Same transient,
     * non-codec rationale as {@link #friendAppearance}.
     */
    private PlayerMobAppearance killedAppearance;
    /**
     * Dungeon Train advancements (ids) earned this life, in earn order — the
     * death-screen "accolades" row on the cargo page. Recorded by
     * {@code AchievementEvents.onAdvancementEarn} (genuine earns only, never the
     * login replay), read into the death packet at death.
     *
     * <p><b>In-memory only — deliberately NOT in {@link #CODEC}</b> (the 16-field
     * cap, see {@link #narrativeLetters}). It only needs to live until the death
     * packet is built; the client resolves icons/titles from its own advancement
     * tree. A logout mid-run drops the list (same trade-off as
     * {@link #friendAppearance}).</p>
     */
    private final Set<ResourceLocation> earnedAdvancements;
    /**
     * Community shared-books already SERVED (resolved into the player's hand) this life, mapped to the
     * signed carriage index the player was at when served. Drives the shared-book loot selector's
     * no-duplicate-per-life rule and the "carriage scrolled far behind" re-serve escape (a served book
     * becomes eligible again only while unread AND its serve-carriage is {@code >= FAR_THRESHOLD} behind
     * the player's current {@link #travelledCarriageIndex}). See {@code SharedBookSelector}.
     *
     * <p><b>In-memory only — deliberately NOT in {@link #CODEC}</b> (the 16-field cap, see
     * {@link #narrativeLetters}). Per-life dedup is a soft nicety; a relog mid-run at worst lets one
     * already-served book be offered again, which is harmless.</p>
     */
    private final Map<Integer, Integer> servedBookToCarriage;
    /**
     * Animals tamed this run, in taming order — the death-screen and death-report "tamed" tally.
     * {@link #tamedCount} is the true total; this list keeps only the first
     * {@link #TAMED_NAMES_CAP} entity types, which is all the report ever names.
     *
     * <p><b>In-memory only — deliberately NOT in {@link #CODEC}</b> (the 16-field cap, see
     * {@link #narrativeLetters}). Taming is a discrete, memorable act; the cost of not persisting
     * is that taming then relogging mid-run resets the tally, exactly as for
     * {@link #booksWrittenCount}.</p>
     */
    private final List<ResourceLocation> tamedAnimals;
    /** Animals tamed this run — exact, even past {@link #TAMED_NAMES_CAP} named types. */
    private int tamedCount;
    /**
     * Disposable-camera frames taken this run, oldest first — the death screen's photo page shows
     * them. Capped at {@link #CAMERA_FRAMES_CAP}; later shots past the cap are not kept.
     *
     * <p><b>In-memory only — deliberately NOT in {@link #CODEC}</b>, like {@link #tamedAnimals}: a
     * relog mid-run forgets the shots taken so far (the photographs themselves are unaffected).</p>
     */
    private final List<Frame> cameraFrames = new ArrayList<>();
    /**
     * The nap gate: once this life has woken from a nap, the world X it napped at and the way it was
     * travelling (+1 toward +X, -1 toward -X; 0 = never napped). Behind that point the new world's
     * carriages are re-rolled copies of ones already cleared, so the count-based counters step DOWN
     * there instead of up ({@link #counterStep}). Lasts until death.
     *
     * <p>Not in {@link #CODEC} (full): carried across a nap by {@link #napExtras}, and across a relog
     * in the woken world by {@code nap/NapGateData}.</p>
     */
    private double napGateX;
    private int napGateDir;
    /**
     * How many times this life has been saved by a nap (Save and Quit at a train bed or anchor).
     * Stored only, for now: nothing shows it, the server log names it. Reset by a death.
     *
     * <p>Not in {@link #CODEC} (full): carried across a nap by {@link #napExtras} (the nap being
     * saved counts itself there, {@link #withNapSaved}), and across a relog in the woken world by
     * {@code nap/NapGateData}.</p>
     */
    private int napSaves;

    public PlayerRunState() {
        this.uniqueChests = new HashSet<>();
        this.cartsSinceDeath = 0;
        this.cartsBackwardSinceDeath = 0;
        this.travelledCarriageIndex = 0;
        this.mobKills = 0;
        this.distanceBlocks = 0.0;
        this.containersOpened = 0;
        this.booksReadCount = 0;
        this.weaponKills = new HashMap<>();
        this.playerKills = 0;
        this.damageDealt = 0.0;
        this.damageTaken = 0.0;
        this.encounteredMobs = new HashSet<>();
        this.befriendedMobs = new HashSet<>();
        this.killedMobs = new HashSet<>();
        this.trainTimeTicks = 0L;
        this.echoesKilled = 0;
        this.echoesMet = 0;
        this.carriagesSinceChest = 0;
        this.maxCarriagesNoChest = 0;
        this.tamedAnimals = new ArrayList<>();
        this.tamedCount = 0;
        this.narrativeLetters = new HashSet<>();
        this.earnedAdvancements = new LinkedHashSet<>();
        this.servedBookToCarriage = new HashMap<>();
    }

    public PlayerRunState(List<BlockPos> uniqueChests,
                          int cartsSinceDeath,
                          int cartsBackwardSinceDeath,
                          int travelledCarriageIndex,
                          int mobKills,
                          double distanceBlocks,
                          int containersOpened,
                          int booksReadCount,
                          Map<String, Integer> weaponKills,
                          int playerKills,
                          double damageDealt,
                          double damageTaken,
                          List<UUID> encounteredMobs,
                          List<UUID> befriendedMobs,
                          long trainTimeTicks,
                          Optional<MinionKill> minionKill) {
        this.minionKill = minionKill.orElse(null);
        this.uniqueChests = new HashSet<>(uniqueChests);
        this.cartsSinceDeath = cartsSinceDeath;
        this.cartsBackwardSinceDeath = cartsBackwardSinceDeath;
        this.travelledCarriageIndex = travelledCarriageIndex;
        this.mobKills = mobKills;
        this.distanceBlocks = distanceBlocks;
        this.containersOpened = containersOpened;
        this.booksReadCount = booksReadCount;
        this.weaponKills = new HashMap<>(weaponKills);
        this.playerKills = playerKills;
        this.damageDealt = damageDealt;
        this.damageTaken = damageTaken;
        this.encounteredMobs = new HashSet<>(encounteredMobs);
        this.befriendedMobs = new HashSet<>(befriendedMobs);
        this.killedMobs = new HashSet<>();
        this.trainTimeTicks = trainTimeTicks;
        this.echoesKilled = 0;
        this.echoesMet = 0;
        this.carriagesSinceChest = 0;
        this.maxCarriagesNoChest = 0;
        this.tamedAnimals = new ArrayList<>();
        this.tamedCount = 0;
        this.narrativeLetters = new HashSet<>();
        this.earnedAdvancements = new LinkedHashSet<>();
        this.servedBookToCarriage = new HashMap<>();
    }

    /**
     * Record one animal tamed this run. The count is always incremented; the type is remembered by
     * name only while the list is under {@link #TAMED_NAMES_CAP}.
     *
     * @return the new tamed total
     */
    public int recordTame(ResourceLocation entityType) {
        return recordTame(entityType, 1);
    }

    /**
     * {@link #recordTame(ResourceLocation)} by a {@link #counterStep}. A step down takes one off the
     * count and, when the count falls below the named list, the latest name with it.
     */
    public int recordTame(ResourceLocation entityType, int step) {
        if (step < 0) {
            tamedCount = stepped(tamedCount, step);
            while (tamedAnimals.size() > tamedCount) tamedAnimals.remove(tamedAnimals.size() - 1);
            return tamedCount;
        }
        if (tamedAnimals.size() < TAMED_NAMES_CAP) {
            tamedAnimals.add(entityType);
        }
        return ++tamedCount;
    }

    /** Animals tamed this run. */
    public int tamedCount() {
        return tamedCount;
    }

    /** The tamed entity types, in taming order — at most {@link #TAMED_NAMES_CAP} of them. */
    public List<ResourceLocation> tamedAnimals() {
        return List.copyOf(tamedAnimals);
    }

    /** Remember a disposable-camera frame taken this run (ignored once {@link #CAMERA_FRAMES_CAP} are kept). */
    public void recordCameraFrame(Frame frame) {
        if (frame != null && cameraFrames.size() < CAMERA_FRAMES_CAP) {
            cameraFrames.add(frame);
        }
    }

    /**
     * Swap in re-pointed copies of this run's camera frames, order kept (a nap keeps their pictures
     * outside the world, {@code CarriedPhotos}); at most {@link #CAMERA_FRAMES_CAP} are kept.
     */
    public void replaceCameraFrames(List<Frame> frames) {
        cameraFrames.clear();
        for (Frame frame : frames) {
            if (frame != null && cameraFrames.size() < CAMERA_FRAMES_CAP) cameraFrames.add(frame);
        }
    }

    /** Drop the camera frames {@code keep} rejects (a nap woke without their pictures). Returns how many went. */
    public int retainCameraFrames(java.util.function.Predicate<Frame> keep) {
        int before = cameraFrames.size();
        cameraFrames.removeIf(keep.negate());
        return before - cameraFrames.size();
    }

    /** Disposable-camera frames taken this run, oldest first — at most {@link #CAMERA_FRAMES_CAP}. */
    public List<Frame> cameraFrames() {
        return List.copyOf(cameraFrames);
    }

    // --- Nap carry -------------------------------------------------------------------------------

    private static final String X_ECHOES_KILLED = "echoesKilled";
    private static final String X_ECHOES_MET = "echoesMet";
    private static final String X_CARRIAGES_SINCE_CHEST = "carriagesSinceChest";
    private static final String X_MAX_CARRIAGES_NO_CHEST = "maxCarriagesNoChest";
    private static final String X_KILLED_MOBS = "killedMobs";
    private static final String X_NARRATIVE_LETTERS = "narrativeLetters";
    private static final String X_BOOKS_WRITTEN = "booksWritten";
    private static final String X_OWN_SHELF_BOOST = "ownShelfBoostPending";
    private static final String X_DEATH_NOTES = "deathNotesWritten";
    private static final String X_LOVE_NOTES = "loveNotesWritten";
    private static final String X_PHOTOS_TAKEN = "photosTaken";
    private static final String X_PHOTOS_TRIBUTED = "photosTributed";
    private static final String X_PHOTOS_PASSENGERS = "photosPassengers";
    private static final String X_PHOTOS_HOSTILE = "photosHostile";
    private static final String X_PHOTOS_ANIMALS = "photosAnimals";
    private static final String X_PHOTO_SHOTS = "photoShots";
    private static final String X_PHOTOS_VIEWED = "photosViewed";
    private static final String X_TRIBUTES_MADE = "tributesMade";
    private static final String X_TRIBUTE_EMERALDS = "tributeEmeralds";
    private static final String X_LIVE_STREAM = "liveStreamSeconds";
    private static final String X_LIVE_WATCH = "liveWatchSeconds";
    private static final String X_FRIEND = "friendAppearance";
    private static final String X_FRIEND_FEELING = "friendFeeling";
    private static final String X_FRIEND_UUID = "friendUuid";
    private static final String X_KILLED = "killedAppearance";
    private static final String X_EARNED = "earnedAdvancements";
    private static final String X_SERVED_BOOKS = "servedBooks";
    private static final String X_TAMED = "tamedAnimals";
    private static final String X_TAMED_COUNT = "tamedCount";
    private static final String X_CAMERA_FRAMES = "cameraFrames";
    private static final String X_NAP_GATE_X = "napGateX";
    private static final String X_NAP_GATE_DIR = "napGateDir";
    private static final String X_NAP_SAVES = "napSaves";

    /**
     * Every field of this life that {@link #CODEC} leaves out, for a nap: the codec fields already
     * travel inside the napped player's tag, so between the two the woken life is this one.
     *
     * <p>Left out on purpose: {@link #lastOwnShelfPair}, which names a library room of the napped
     * world. That world is deleted, so the first own-books library of the new one should count as a
     * visit, exactly as it does after a relog.</p>
     *
     * @param registries for the item stacks of the friend/killed portraits and the camera frames;
     *                   null writes them without registry context (enchantments and other
     *                   data-driven components may then be dropped)
     */
    public CompoundTag napExtras(HolderLookup.Provider registries) {
        CompoundTag t = new CompoundTag();
        t.putInt(X_ECHOES_KILLED, echoesKilled);
        t.putInt(X_ECHOES_MET, echoesMet);
        t.putInt(X_CARRIAGES_SINCE_CHEST, carriagesSinceChest);
        t.putInt(X_MAX_CARRIAGES_NO_CHEST, maxCarriagesNoChest);
        t.put(X_KILLED_MOBS, NapExtrasNbt.uuids(killedMobs));
        t.put(X_NARRATIVE_LETTERS, NapExtrasNbt.strings(narrativeLetters));
        t.putInt(X_BOOKS_WRITTEN, booksWrittenCount);
        t.putBoolean(X_OWN_SHELF_BOOST, ownShelfBoostPending);
        t.putInt(X_DEATH_NOTES, deathNotesWritten);
        t.putInt(X_LOVE_NOTES, loveNotesWritten);
        t.putInt(X_PHOTOS_TAKEN, photosTaken);
        t.putInt(X_PHOTOS_TRIBUTED, photosTributed);
        t.putInt(X_PHOTOS_PASSENGERS, photosPassengers);
        t.putInt(X_PHOTOS_HOSTILE, photosHostile);
        t.putInt(X_PHOTOS_ANIMALS, photosAnimals);
        t.putInt(X_PHOTO_SHOTS, photoShots);
        t.putInt(X_PHOTOS_VIEWED, photosViewed);
        t.putInt(X_TRIBUTES_MADE, tributesMade);
        t.putInt(X_TRIBUTE_EMERALDS, tributeEmeralds);
        t.putLong(X_LIVE_STREAM, liveStreamSeconds);
        t.putLong(X_LIVE_WATCH, liveWatchSeconds);
        if (friendAppearance != null) {
            t.put(X_FRIEND, NapExtrasNbt.appearance(friendAppearance, registries));
            t.putFloat(X_FRIEND_FEELING, friendFeeling);
            if (friendUuid != null) t.putUUID(X_FRIEND_UUID, friendUuid);
        }
        if (killedAppearance != null) t.put(X_KILLED, NapExtrasNbt.appearance(killedAppearance, registries));
        t.put(X_EARNED, NapExtrasNbt.ids(earnedAdvancements));
        t.put(X_SERVED_BOOKS, NapExtrasNbt.intMap(servedBookToCarriage));
        t.put(X_TAMED, NapExtrasNbt.ids(tamedAnimals));
        t.putInt(X_TAMED_COUNT, tamedCount);
        t.put(X_CAMERA_FRAMES, NapExtrasNbt.frames(cameraFrames, registries));
        if (napGateDir != 0) {
            t.putDouble(X_NAP_GATE_X, napGateX);
            t.putInt(X_NAP_GATE_DIR, napGateDir);
        }
        t.putInt(X_NAP_SAVES, napSaves);
        return t;
    }

    /**
     * A copy of {@code extras} ({@link #napExtras}) counting one more nap save: the nap being written
     * is this life's next save. The live run state is left alone, so a nap that fails to save does
     * not count. A nap from before the count existed reads as 0, so its next save is the first.
     */
    public static CompoundTag withNapSaved(CompoundTag extras) {
        CompoundTag out = extras == null ? new CompoundTag() : extras.copy();
        out.putInt(X_NAP_SAVES, Math.max(0, out.getInt(X_NAP_SAVES)) + 1);
        return out;
    }

    /**
     * Extras holding only a nap save count, for a nap built from a crashed save
     * ({@code nap/CrashNapBuilder}): the other extras are never written to disk, so a crash loses them
     * the way a relog does. Empty for a count of 0, which {@link #applyNapExtras} skips.
     */
    public static CompoundTag extrasWithNapSaves(int saves) {
        CompoundTag out = new CompoundTag();
        if (saves > 0) out.putInt(X_NAP_SAVES, saves);
        return out;
    }

    /** The nap save count {@code extras} carries ({@link #napExtras}), 0 when it has none. */
    public static int napSavesIn(CompoundTag extras) {
        return extras == null ? 0 : Math.max(0, extras.getInt(X_NAP_SAVES));
    }

    /**
     * Restore what {@link #napExtras} wrote, onto the run state the woken player was just loaded
     * with. Replaces each field; a key the nap lacks (an older nap) leaves that field at its
     * fresh-load value. Mutates this attachment in place, as every other run-state writer does.
     */
    public void applyNapExtras(CompoundTag t, HolderLookup.Provider registries) {
        if (t == null || t.isEmpty()) return;
        echoesKilled = t.getInt(X_ECHOES_KILLED);
        echoesMet = t.getInt(X_ECHOES_MET);
        carriagesSinceChest = t.getInt(X_CARRIAGES_SINCE_CHEST);
        maxCarriagesNoChest = t.getInt(X_MAX_CARRIAGES_NO_CHEST);
        killedMobs.clear();
        killedMobs.addAll(NapExtrasNbt.uuids(t, X_KILLED_MOBS));
        befriendedMobs.removeAll(killedMobs);
        narrativeLetters.clear();
        narrativeLetters.addAll(NapExtrasNbt.strings(t, X_NARRATIVE_LETTERS));
        booksWrittenCount = t.getInt(X_BOOKS_WRITTEN);
        ownShelfBoostPending = t.getBoolean(X_OWN_SHELF_BOOST);
        lastOwnShelfPair = NO_OWN_SHELF_PAIR;
        deathNotesWritten = t.getInt(X_DEATH_NOTES);
        loveNotesWritten = t.getInt(X_LOVE_NOTES);
        photosTaken = t.getInt(X_PHOTOS_TAKEN);
        photosTributed = t.getInt(X_PHOTOS_TRIBUTED);
        photosPassengers = t.getInt(X_PHOTOS_PASSENGERS);
        photosHostile = t.getInt(X_PHOTOS_HOSTILE);
        photosAnimals = t.getInt(X_PHOTOS_ANIMALS);
        photoShots = t.getInt(X_PHOTO_SHOTS);
        photosViewed = t.getInt(X_PHOTOS_VIEWED);
        tributesMade = t.getInt(X_TRIBUTES_MADE);
        tributeEmeralds = t.getInt(X_TRIBUTE_EMERALDS);
        liveStreamSeconds = t.getLong(X_LIVE_STREAM);
        liveWatchSeconds = t.getLong(X_LIVE_WATCH);
        friendAppearance = NapExtrasNbt.appearance(t, X_FRIEND, registries);
        friendFeeling = friendAppearance == null ? Float.NEGATIVE_INFINITY : t.getFloat(X_FRIEND_FEELING);
        friendUuid = friendAppearance != null && t.hasUUID(X_FRIEND_UUID) ? t.getUUID(X_FRIEND_UUID) : null;
        killedAppearance = NapExtrasNbt.appearance(t, X_KILLED, registries);
        earnedAdvancements.clear();
        earnedAdvancements.addAll(NapExtrasNbt.ids(t, X_EARNED));
        servedBookToCarriage.clear();
        servedBookToCarriage.putAll(NapExtrasNbt.intMap(t, X_SERVED_BOOKS));
        tamedAnimals.clear();
        List<ResourceLocation> tamed = NapExtrasNbt.ids(t, X_TAMED);
        tamedAnimals.addAll(tamed.subList(0, Math.min(tamed.size(), TAMED_NAMES_CAP)));
        tamedCount = Math.max(t.getInt(X_TAMED_COUNT), tamedAnimals.size());
        cameraFrames.clear();
        List<Frame> frames = NapExtrasNbt.frames(t, X_CAMERA_FRAMES, registries);
        cameraFrames.addAll(frames.subList(0, Math.min(frames.size(), CAMERA_FRAMES_CAP)));
        int dir = t.getInt(X_NAP_GATE_DIR);
        napGateDir = dir == 0 ? 0 : Integer.signum(dir);
        napGateX = napGateDir == 0 ? 0.0 : t.getDouble(X_NAP_GATE_X);
        napSaves = napSavesIn(t);
    }

    /** Times this life has been saved by a nap ({@link #napSaves}). */
    public int napSaves() {
        return napSaves;
    }

    /** After a relog in a woken world ({@code nap/NapGateData}): the count it holds, never lowering this one. */
    public void restoreNapSaves(int saves) {
        napSaves = Math.max(napSaves, saves);
    }

    // --- Nap gate --------------------------------------------------------------------------------

    /**
     * The way a life was going when it napped: the sign of its net carriages travelled
     * ({@link #travelledCarriageIndex}), or {@code facing} when that is 0. Facing at the bed is only
     * where the pillow pointed; net travel is where the run was actually heading.
     */
    public static int travelDirection(int travelledCarriageIndex, int facing) {
        if (travelledCarriageIndex != 0) return Integer.signum(travelledCarriageIndex);
        return facing < 0 ? -1 : 1;
    }

    /**
     * Gate this life at a nap taken at {@code x}, heading {@code dir}. A second nap in the same
     * direction only moves the point further ahead, never back; one heading the other way replaces it.
     */
    public void setNapGate(double x, int dir) {
        int d = dir < 0 ? -1 : 1;
        if (napGateDir == d && (x - napGateX) * d <= 0) return;
        napGateX = x;
        napGateDir = d;
    }

    /** Drop the nap gate (debug only; a death drops it through {@link #resetDeathStats}). */
    public void clearNapGate() {
        napGateX = 0.0;
        napGateDir = 0;
    }

    /** True once this life has woken from a nap. */
    public boolean napGated() { return napGateDir != 0; }

    public double napGateX() { return napGateX; }

    public int napGateDir() { return napGateDir; }

    /**
     * +1 when a count-based counter should grow for activity at {@code x}, -1 when it should shrink:
     * -1 only behind the nap point of a gated life.
     */
    public int counterStep(double x) {
        if (napGateDir == 0) return 1;
        return (x - napGateX) * napGateDir >= 0 ? 1 : -1;
    }

    private static int stepped(int value, int step) {
        return Math.max(0, value + (step < 0 ? -1 : 1));
    }

    public Set<BlockPos> uniqueChests() {
        return uniqueChests;
    }

    /** Codec-friendly view (List, not Set). */
    public List<BlockPos> uniqueChestsList() {
        return new ArrayList<>(uniqueChests);
    }

    /** Total absolute carriages traversed since last death (forward + backward). */
    public int cartsSinceDeath() {
        return cartsSinceDeath;
    }

    /** Subtotal of {@link #cartsSinceDeath} accumulated from backward movement. */
    public int cartsBackwardSinceDeath() {
        return cartsBackwardSinceDeath;
    }

    /** Derived forward subtotal: {@code cartsSinceDeath - cartsBackwardSinceDeath}. */
    public int cartsForwardSinceDeath() {
        return cartsSinceDeath - cartsBackwardSinceDeath;
    }

    public int mobKills() {
        return mobKills;
    }

    public double distanceBlocks() {
        return distanceBlocks;
    }

    public int containersOpened() {
        return containersOpened;
    }

    public int booksReadCount() {
        return booksReadCount;
    }

    public int booksWrittenCount() {
        return booksWrittenCount;
    }

    /**
     * Attempt to add {@code pos} to the unique-chests set.
     *
     * @return {@code true} if the position was new (streak grew),
     *         {@code false} if it was already present (streak resets — caller
     *         is responsible for clearing and re-adding).
     */
    public boolean addChestPos(BlockPos pos) {
        return uniqueChests.add(pos.immutable());
    }

    /**
     * Take one chest off the streak (a chest opened behind the nap point): a carried stand-in first,
     * else any position. No-op on an empty streak.
     */
    public void shrinkChestStreak() {
        BlockPos drop = null;
        for (BlockPos pos : uniqueChests) {
            if (pos.getY() == CARRIED_CHEST_Y) { drop = pos; break; }
            if (drop == null) drop = pos;
        }
        if (drop != null) uniqueChests.remove(drop);
    }

    /** Drop every chest position, carried-over ones included: the streak is over. */
    public void clearChests() {
        uniqueChests.clear();
    }

    /**
     * Number of chests in the current streak: the distinct positions opened in this world, plus any
     * the streak carried from a napped world ({@link #forgetChestPositionsKeepingCount}).
     */
    public int chestStreak() {
        return uniqueChests.size();
    }

    /**
     * Y of the stand-in entries a nap leaves in {@link #uniqueChests}. No chest can be opened there,
     * so a stand-in never matches a real position: it only counts.
     */
    static final int CARRIED_CHEST_Y = Integer.MIN_VALUE;

    /**
     * Keep the streak's count but forget where its chests were: for a nap woken in a new world, where
     * the old positions mean nothing and could match a new chest, wrongly resetting the streak.
     *
     * <p>Each position becomes a stand-in at {@link #CARRIED_CHEST_Y}, so the count is still the set's
     * size: it persists through the attachment codec on a later relog with no new field (the codec is
     * full), {@link #chestStreak} and the advancement trigger read it unchanged, and a duplicate open
     * that {@link #clearChests clears} the streak drops the carried count with it.</p>
     */
    public void forgetChestPositionsKeepingCount() {
        int count = uniqueChests.size();
        uniqueChests.clear();
        for (int i = 0; i < count; i++) {
            uniqueChests.add(new BlockPos(i, CARRIED_CHEST_Y, 0));
        }
    }

    /** Chests in the streak carried from a napped world, whose positions were forgotten. */
    public int uniqueChestsCarried() {
        int carried = 0;
        for (BlockPos pos : uniqueChests) {
            if (pos.getY() == CARRIED_CHEST_Y) carried++;
        }
        return carried;
    }

    /**
     * Record a leader-anchor carriage delta. Both forward (positive) and
     * backward (negative) movement add {@code |signedDelta|} to the
     * absolute {@link #cartsSinceDeath} counter; backward movement also
     * advances {@link #cartsBackwardSinceDeath}.
     *
     * @return the new absolute {@link #cartsSinceDeath} after the update.
     */
    public int recordCartMovement(int signedDelta) {
        if (signedDelta == 0) return cartsSinceDeath;
        int abs = Math.abs(signedDelta);
        cartsSinceDeath += abs;
        if (signedDelta < 0) cartsBackwardSinceDeath += abs;
        // Same absolute measure feeds the chest-free streak: riding a carriage counts whichever way
        // you went, and the streak only ends when you actually open something.
        carriagesSinceChest += abs;
        if (carriagesSinceChest > maxCarriagesNoChest) maxCarriagesNoChest = carriagesSinceChest;
        return cartsSinceDeath;
    }

    /** Signed net carriages traversed by this player as leader since their last death. */
    public int travelledCarriageIndex() {
        return travelledCarriageIndex;
    }

    /**
     * Add a signed leader-anchor delta to {@link #travelledCarriageIndex}.
     * Mirrors {@link #recordCartMovement} but preserves sign — mob difficulty
     * uses {@code abs(travelledCarriageIndex) / carriagesPerTier} to compute
     * tier, so backward movement reduces tier (matches the prior behavior of
     * the now-deprecated global counter).
     */
    public void advanceTravelled(int signedDelta) {
        if (signedDelta == 0) return;
        travelledCarriageIndex += signedDelta;
    }

    /**
     * Book one leader advance: {@link #advanceTravelled} plus {@link #recordCartMovement}, in that
     * order, returning the post-advance {@link #travelledCarriageIndex}. The carriage milestones are
     * evaluated off this return value, so a threshold is met on the advance that reaches it rather
     * than one advance later.
     */
    public int recordLeaderAdvance(int signedDelta) {
        advanceTravelled(signedDelta);
        recordCartMovement(signedDelta);
        return travelledCarriageIndex;
    }

    public int incrementMobKills() {
        return incrementMobKills(1);
    }

    /** {@link #incrementMobKills()} by a {@link #counterStep}: -1 takes one off, never below 0. */
    public int incrementMobKills(int step) {
        return mobKills = stepped(mobKills, step);
    }

    /**
     * Snapshot view of weapon-kill counts for codec serialization. Returns a
     * fresh copy; callers must not mutate.
     */
    public Map<String, Integer> weaponKillsSnapshot() {
        return new HashMap<>(weaponKills);
    }

    /**
     * Record one mob-kill credit against {@code weapon}. Empty stacks are
     * tracked as {@code minecraft:air} (bare-hand kills) so they can be
     * distinguished from "no kills yet" in the death-screen item slot.
     */
    public void recordWeaponKill(ItemStack weapon) {
        recordWeaponKill(weapon, 1);
    }

    /** {@link #recordWeaponKill(ItemStack)} by a {@link #counterStep}; a weapon stepped to 0 is dropped. */
    public void recordWeaponKill(ItemStack weapon, int step) {
        Item item = weapon.isEmpty() ? net.minecraft.world.item.Items.AIR : weapon.getItem();
        stepWeaponKill(BuiltInRegistries.ITEM.getKey(item).toString(), step);
    }

    void stepWeaponKill(String id, int step) {
        int next = stepped(weaponKills.getOrDefault(id, 0), step);
        if (next == 0) weaponKills.remove(id);
        else weaponKills.put(id, next);
    }

    /**
     * Resolve the most-used weapon for this run as a fresh ItemStack(count=1),
     * or {@code ItemStack.EMPTY} if no kills have been recorded. Ties broken
     * by insertion order (HashMap iteration is undefined, accepted — the
     * tied weapons would all be reasonable answers).
     */
    public ItemStack mostUsedWeapon() {
        String bestId = null;
        int bestCount = 0;
        for (Map.Entry<String, Integer> e : weaponKills.entrySet()) {
            if (e.getValue() > bestCount) {
                bestCount = e.getValue();
                bestId = e.getKey();
            }
        }
        if (bestId == null) return ItemStack.EMPTY;
        ResourceLocation rl = ResourceLocation.tryParse(bestId);
        if (rl == null) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.get(rl);
        if (item == net.minecraft.world.item.Items.AIR) return ItemStack.EMPTY;
        return new ItemStack(item);
    }

    /**
     * Take {@code blocks} back off the per-run distance counter, never below zero — the train was rolled
     * back over them after the player went AFK ({@code AfkRewind}). Negatives are ignored.
     */
    public double subtractDistance(double blocks) {
        if (blocks <= 0.0 || !Double.isFinite(blocks)) return distanceBlocks;
        distanceBlocks = Math.max(0.0, distanceBlocks - blocks);
        return distanceBlocks;
    }

    /** Add {@code blocks} to the per-run distance counter. Negatives are ignored. */
    public double addDistance(double blocks) {
        if (blocks <= 0.0 || !Double.isFinite(blocks)) return distanceBlocks;
        distanceBlocks += blocks;
        return distanceBlocks;
    }

    /** Server ticks spent boarded this run (boarded-only). Drives the single-life time advancements. */
    public long trainTimeTicks() {
        return trainTimeTicks;
    }

    /** Add {@code ticks} to the per-run boarded-time counter. Negatives are ignored. Returns the new total. */
    public long addTrainTimeTicks(long ticks) {
        if (ticks <= 0L) return trainTimeTicks;
        trainTimeTicks += ticks;
        return trainTimeTicks;
    }

    /**
     * Count one container toward the death-screen tally. Does NOT touch the chest-free streak —
     * {@link #openedLootContainer()} is the one that ends it.
     */
    public int incrementContainersOpened() {
        return incrementContainersOpened(1);
    }

    /** {@link #incrementContainersOpened()} by a {@link #counterStep}. */
    public int incrementContainersOpened(int step) {
        return containersOpened = stepped(containersOpened, step);
    }

    /**
     * Count a chest or barrel: the tally, and the end of the chest-free streak.
     *
     * <p>Separate from {@link #incrementContainersOpened()} because a decorated pot is not loot in
     * the sense this streak means. The "Contained Loop" advancement has always let vases pass — only
     * the chest/barrel path stamps its marker — while the streak behind the leaderboard board reset
     * on anything that raised the counter, so smashing a vase quietly ended a run the advancement
     * considered still alive. Two streaks under one name, disagreeing. Now they agree, and the board
     * means what its heading says: chests and barrels.</p>
     */
    public int openedLootContainer() {
        return openedLootContainer(1);
    }

    /** {@link #openedLootContainer()} with the tally moved by a {@link #counterStep}. */
    public int openedLootContainer(int step) {
        carriagesSinceChest = 0; // the streak is over — the high-water mark keeps what it was worth
        return incrementContainersOpened(step);
    }

    /** Echoes killed this run. */
    public int echoesKilled() {
        return echoesKilled;
    }

    public int incrementEchoesKilled() {
        return incrementEchoesKilled(1);
    }

    /** {@link #incrementEchoesKilled()} by a {@link #counterStep}. */
    public int incrementEchoesKilled(int step) {
        return echoesKilled = stepped(echoesKilled, step);
    }

    /** Echoes met this life that counted toward the lifetime total (see {@link #echoesMet}). */
    public int echoesMet() {
        return echoesMet;
    }

    public void countEchoMet() {
        echoesMet++;
    }

    /** The longest run of carriages passed without opening a container this run. */
    public int maxCarriagesNoChest() {
        return maxCarriagesNoChest;
    }

    /**
     * Carriages passed while harming nobody — this run's pacifist distance, measured in carriages.
     * Derived rather than counted: the inputs are already tracked, and any harm disqualifies the
     * whole run ({@link #harmedNobody}), so there is no partial streak to keep.
     */
    public int pacifistCarriages() {
        return harmedNobody() ? Math.abs(travelledCarriageIndex) : 0;
    }

    public int incrementBooksRead() {
        return incrementBooksRead(1);
    }

    /** {@link #incrementBooksRead()} by a {@link #counterStep}. */
    public int incrementBooksRead(int step) {
        return booksReadCount = stepped(booksReadCount, step);
    }

    public int incrementBooksWritten() {
        ownShelfBoostPending = true;
        return ++booksWrittenCount;
    }

    /** Whether a book written this run has yet to be met in a library — see the field. */
    public boolean ownShelfBoostPending() {
        return ownShelfBoostPending;
    }

    /**
     * Note that this player is standing in the own-books library of {@code pairKey}. Arriving in
     * one spends the pending boost; staying in it, or coming back to the same one, does not.
     */
    public void visitOwnShelves(int pairKey) {
        if (lastOwnShelfPair == pairKey) return;
        lastOwnShelfPair = pairKey;
        ownShelfBoostPending = false;
    }

    /** Death Notes signed this run. */
    public int deathNotesWritten() {
        return deathNotesWritten;
    }

    public int incrementDeathNotesWritten() {
        return ++deathNotesWritten;
    }

    /** Love Notes signed this run. */
    public int loveNotesWritten() {
        return loveNotesWritten;
    }

    public int incrementLoveNotesWritten() {
        return ++loveNotesWritten;
    }

    /** Shared photos taken this run. */
    public int photosTaken() { return photosTaken; }

    /** Tributes paid this run — to found photos and to the player's own prints. */
    public int photosTributed() { return photosTributed; }

    /** Shared photos this run with another player, a PlayerMob or a villager in frame. */
    public int photosPassengers() { return photosPassengers; }

    /** Shared photos this run with a hostile mob in frame. */
    public int photosHostile() { return photosHostile; }

    /** Shared photos this run with a peaceful creature in frame. */
    public int photosAnimals() { return photosAnimals; }

    /** One shared photo, and what was in it. */
    public void recordPhotoTaken(boolean passengers, boolean hostile, boolean animals) {
        recordPhotoTaken(passengers, hostile, animals, 1);
    }

    /** {@link #recordPhotoTaken(boolean, boolean, boolean)} by a {@link #counterStep}. */
    public void recordPhotoTaken(boolean passengers, boolean hostile, boolean animals, int step) {
        photosTaken = stepped(photosTaken, step);
        if (passengers) photosPassengers = stepped(photosPassengers, step);
        if (hostile) photosHostile = stepped(photosHostile, step);
        if (animals) photosAnimals = stepped(photosAnimals, step);
    }

    public int incrementPhotosTributed() {
        return ++photosTributed;
    }

    /** Frames taken this run with any camera. */
    public int photoShots() { return photoShots; }

    public void incrementPhotoShots() { incrementPhotoShots(1); }

    /** {@link #incrementPhotoShots()} by a {@link #counterStep}. */
    public void incrementPhotoShots(int step) { photoShots = stepped(photoShots, step); }

    /** Other players' photos and albums looked at this run. */
    public int photosViewed() { return photosViewed; }

    public void incrementPhotosViewed() { photosViewed++; }

    /** Tributes paid this run, to found photos and to own prints, uploaded or not. */
    public int tributesMade() { return tributesMade; }

    /** Emeralds paid in Tributes this run. */
    public int tributeEmeralds() { return tributeEmeralds; }

    /** One Tribute paid, at {@code cost} emeralds. */
    public void recordTribute(int cost) {
        tributesMade++;
        tributeEmeralds += Math.max(0, cost);
    }

    /** Seconds on air with the Live Eye this run. */
    public long liveStreamSeconds() { return liveStreamSeconds; }

    /** Seconds spent watching the Live Feed this run. */
    public long liveWatchSeconds() { return liveWatchSeconds; }

    public void addLiveStreamSeconds(long seconds) {
        if (seconds > 0) liveStreamSeconds += seconds;
    }

    public void addLiveWatchSeconds(long seconds) {
        if (seconds > 0) liveWatchSeconds += seconds;
    }

    /**
     * Record a narrative letter (key {@code storyBasename + "#" + letterIndex})
     * read at a lectern this run.
     *
     * @return {@code true} if newly read this run — the caller increments the
     *         death-screen books-read tally; {@code false} if already counted
     *         (a page-turn or re-open of the same letter).
     */
    public boolean recordNarrativeRead(String key) {
        return narrativeLetters.add(key);
    }

    /**
     * Record that community shared-book {@code bookId} was served to this player this life, at signed
     * carriage index {@code carriageIndex}. Last-serve wins (a later re-serve after the far-behind escape
     * updates the recorded carriage). See {@code SharedBookSelector}.
     */
    public void markServed(int bookId, int carriageIndex) {
        servedBookToCarriage.put(bookId, carriageIndex);
    }

    /** Whether community shared-book {@code bookId} has been served to this player this life. */
    public boolean wasServed(int bookId) {
        return servedBookToCarriage.containsKey(bookId);
    }

    /** Every community shared-book served to this player this life, as a read-only view. */
    public java.util.Set<Integer> servedBookIds() {
        return java.util.Collections.unmodifiableSet(servedBookToCarriage.keySet());
    }

    /**
     * The signed carriage index at which {@code bookId} was served this life, or {@code null} if it has
     * not been served. Used by the far-behind re-serve escape.
     */
    public Integer servedCarriage(int bookId) {
        return servedBookToCarriage.get(bookId);
    }

    /**
     * Record a Dungeon Train advancement (id) earned this life for the
     * death-screen accolades row. Earn order preserved; duplicates ignored.
     *
     * @return {@code true} if newly recorded this run.
     */
    public boolean recordEarnedAdvancement(ResourceLocation id) {
        return earnedAdvancements.add(id);
    }

    /** In-memory view of Dungeon Train advancements earned this life, in earn order. */
    public List<ResourceLocation> earnedAdvancements() {
        return new ArrayList<>(earnedAdvancements);
    }

    /** PlayerMob kills this run (subset of {@link #mobKills}). */
    public int playerKills() {
        return playerKills;
    }

    /** {@link #incrementPlayerKills()} by a {@link #counterStep}. */
    public int incrementPlayerKills(int step) {
        return playerKills = stepped(playerKills, step);
    }

    public int incrementPlayerKills() {
        return ++playerKills;
    }

    public double damageDealt() {
        return damageDealt;
    }

    /** Still a pacifist this life: no damage dealt, and no kill by a mob they summoned or converted. */
    public boolean harmedNobody() {
        return damageDealt <= 0.0 && minionKill == null;
    }

    /** The minion's kill that ended this life's pacifism, if that is what ended it. */
    public Optional<MinionKill> minionKill() {
        return Optional.ofNullable(minionKill);
    }

    /** Records {@code kill} if it is what ends this life's pacifism; false when that was already over. */
    public boolean recordMinionKill(MinionKill kill) {
        if (!harmedNobody()) return false;
        minionKill = kill;
        return true;
    }

    public double damageTaken() {
        return damageTaken;
    }

    /** Add {@code amount} to the per-run damage-dealt counter. Non-finite / ≤0 ignored. */
    public double addDamageDealt(double amount) {
        if (amount <= 0.0 || !Double.isFinite(amount)) return damageDealt;
        damageDealt += amount;
        return damageDealt;
    }

    /** Add {@code amount} to the per-run damage-taken counter. Non-finite / ≤0 ignored. */
    public double addDamageTaken(double amount) {
        if (amount <= 0.0 || !Double.isFinite(amount)) return damageTaken;
        damageTaken += amount;
        return damageTaken;
    }

    /** Codec-friendly view (List, not Set). */
    public List<UUID> encounteredMobsList() {
        return new ArrayList<>(encounteredMobs);
    }

    /**
     * Record a PlayerMob this player has come near this run.
     *
     * @return {@code true} if newly encountered this run, {@code false} if
     *         already counted (caller uses this to drive the all-time
     *         encounter counter exactly once per distinct mob per run).
     */
    public boolean recordEncounter(UUID mobUuid) {
        return encounteredMobs.add(mobUuid);
    }

    /** Number of distinct PlayerMobs encountered this run. */
    public int encounteredCount() {
        return encounteredMobs.size();
    }

    /** Codec-friendly view (List, not Set). */
    public List<UUID> befriendedMobsList() {
        return new ArrayList<>(befriendedMobs);
    }

    /**
     * Record a PlayerMob that likes this player (above the friend threshold) this
     * run — the death-screen "friends" tally; fed by the proximity scan.
     *
     * <p>A mob this player has killed this run ({@link #recordKilledPlayerMob}) is never
     * recorded — including on the scans that still see it during its death animation.</p>
     *
     * @return {@code true} if newly recorded this run, {@code false} if already counted or killed.
     */
    public boolean recordBefriended(UUID mobUuid) {
        if (killedMobs.contains(mobUuid)) return false;
        return befriendedMobs.add(mobUuid);
    }

    /**
     * Record a PlayerMob this player killed this run: it leaves the friends tally (and can't
     * re-enter it), and if it was the friend portrait's subject that portrait is dropped so a
     * still-living friend can take its place on a later scan.
     *
     * @return {@code true} if the kill un-friended a mob that was counted, {@code false} otherwise.
     */
    public boolean recordKilledPlayerMob(UUID mobUuid) {
        killedMobs.add(mobUuid);
        if (mobUuid.equals(friendUuid)) {
            friendAppearance = null;
            friendUuid = null;
            friendFeeling = Float.NEGATIVE_INFINITY;
        }
        return befriendedMobs.remove(mobUuid);
    }

    /** Number of distinct PlayerMobs that liked this player (above the friend threshold) this run. */
    public int befriendedCount() {
        return befriendedMobs.size();
    }

    /** Visual identity of the warmest PlayerMob friend this run (likes you most, above threshold), or {@code null}. */
    public PlayerMobAppearance friendAppearance() {
        return friendAppearance;
    }

    /** The feeling (0–10) behind {@link #friendAppearance}, or {@link Float#NEGATIVE_INFINITY} if none captured. */
    public float friendFeeling() {
        return friendFeeling;
    }

    /** Keep the warmest friend's appearance this run — a higher feeling supersedes the current one. */
    public void captureFriendAppearance(UUID mobUuid, PlayerMobAppearance appearance, float feeling) {
        if (appearance != null && feeling > friendFeeling) {
            friendAppearance = appearance;
            friendUuid = mobUuid;
            friendFeeling = feeling;
        }
    }

    /** Visual identity of the most-recent PlayerMob killed this run, or {@code null}. */
    public PlayerMobAppearance killedAppearance() {
        return killedAppearance;
    }

    /** Capture the most-recently killed mob's appearance (last-wins). */
    public void setKilledAppearance(PlayerMobAppearance appearance) {
        killedAppearance = appearance;
    }

    /** Reset cart counters and travelled-carriage-index (called on respawn). */
    public void resetCarts() {
        cartsSinceDeath = 0;
        cartsBackwardSinceDeath = 0;
        travelledCarriageIndex = 0;
    }

    /** Reset the death-screen stat counters. */
    public void resetDeathStats() {
        mobKills = 0;
        distanceBlocks = 0.0;
        trainTimeTicks = 0L;
        containersOpened = 0;
        booksReadCount = 0;
        booksWrittenCount = 0;
        ownShelfBoostPending = false;
        lastOwnShelfPair = NO_OWN_SHELF_PAIR;
        deathNotesWritten = 0;
        loveNotesWritten = 0;
        photosTaken = 0;
        photosTributed = 0;
        photosPassengers = 0;
        photosHostile = 0;
        photosAnimals = 0;
        photoShots = 0;
        photosViewed = 0;
        tributesMade = 0;
        tributeEmeralds = 0;
        liveStreamSeconds = 0L;
        liveWatchSeconds = 0L;
        narrativeLetters.clear();
        earnedAdvancements.clear();
        servedBookToCarriage.clear();
        weaponKills.clear();
        playerKills = 0;
        damageDealt = 0.0;
        damageTaken = 0.0;
        minionKill = null;
        encounteredMobs.clear();
        befriendedMobs.clear();
        killedMobs.clear();
        friendAppearance = null;
        friendUuid = null;
        friendFeeling = Float.NEGATIVE_INFINITY;
        killedAppearance = null;
        echoesKilled = 0;
        echoesMet = 0;
        carriagesSinceChest = 0;
        maxCarriagesNoChest = 0;
        napGateX = 0.0;
        napGateDir = 0;
        napSaves = 0;
    }

    /** Reset everything (called on respawn). */
    public void resetAll() {
        clearChests();
        resetCarts();
        resetDeathStats();
    }
}
