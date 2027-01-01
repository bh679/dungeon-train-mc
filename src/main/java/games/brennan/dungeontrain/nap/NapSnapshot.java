package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.market.MarketHandOver;
import games.brennan.dungeontrain.nap.party.NapParty;
import games.brennan.dungeontrain.worldgen.WorldGenCycle;
import net.minecraft.nbt.CompoundTag;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Everything a nap keeps: the player as vanilla saves them (inventory, XP, effects, every mod's data
 * attachments including DT's run state), where they were on the train, and how the run stood.
 *
 * <p>{@code levelId} is the save folder the nap came from. It is deleted when the nap is taken, and
 * again by the title-screen sweep if it survived (a crash between saving and deleting), so a nap and
 * its world never both exist. {@code napId} is written to the applied list when the nap wakes, so a
 * copied file can't wake twice ({@link NapStore}).</p>
 *
 * @param x          world X the player napped at
 * @param carriage   carriage number there ({@code x} over the calibrated carriage length)
 * @param band       band label at {@code x} ({@code BandLabel.bandAt}), for the log and the wake check
 * @param direction  +1 when the player faced +X along the train, -1 for -X
 * @param worldDepth the world's carriage counter ({@code BoardingProgressData}), raised again on waking
 * @param cheated    the run was Free Play, from any source; the woken run stays Free Play
 * @param advancementsJson the player's advancements file from the napped world, verbatim; empty when none
 * @param statsJson  the player's stats file from the napped world, verbatim; empty when none
 * @param narrative  the world's narrative progress for the player ({@code NarrativeProgressData#exportFor});
 *                   empty when none. All three are absent from naps saved before they existed.
 * @param runExtras  the run-state fields the attachment codec has no room for
 *                   ({@code PlayerRunState#napExtras}); empty when none (naps saved before it existed)
 * @param difficultyOffset the napped world's admin difficulty travelled-offset
 *                   ({@code DungeonTrainWorldData#getDifficultyTravelledOffset}); 0 = automatic, and
 *                   for naps saved before it existed
 * @param wakeLevelId the save folder this nap is waking in, written before the train spawns there
 *                   ({@link NapBinding}); empty while unbound, and for naps saved before it existed
 * @param place      where the train stood in the band layout, and the napped world's reverse-slide state;
 *                   null for naps saved before it existed (and in worlds with no layout), which wake by X alone
 * @param pIdx       the real number of the carriage the bed stood in, which the woken train continues from
 *                   ({@link NapWake#pIdxBase}); null when unknown (naps saved before it existed, crash naps)
 * @param market     the napped world's market record, which the world it wakes in goes on from; null when
 *                   that world never ran the market, and for naps saved before it existed
 * @param echoLife   PlayerMob's record of this life, which its echo is made from ({@code compat.EchoLifeCarry});
 *                   empty when none, and for naps saved before it existed
 * @param potApple   the time on the train towards the next pot apple and the apples waiting for a pot
 *                   ({@code trainperks.TimedPotAppleCarry}); empty when none, and for naps saved before it existed
 * @param party      which shared world the run belongs to ({@link NapParty}); null for a solo save from before it existed
 */
public record NapSnapshot(UUID napId, long savedAtEpochMs, String modVersion, String levelId,
                          CompoundTag player, double x, int carriage, String band, int direction,
                          int worldDepth, boolean cheated, String difficulty,
                          String advancementsJson, String statsJson, CompoundTag narrative,
                          CompoundTag runExtras, int difficultyOffset, String wakeLevelId,
                          Place place, Integer pIdx, MarketHandOver market, CompoundTag echoLife,
                          CompoundTag potApple, NapParty party) {

    /**
     * The train's place in the band layout when the nap was taken ({@link WorldGenCycle#bandPosition}),
     * with the napped world's reverse-slide state ({@code worldgen.ReverseSlide}): behind spawn the band
     * at an X depends on that slide, so the woken world takes it too.
     */
    public record Place(WorldGenCycle.BandPosition position, long originX, long reachX, long earned, long slide) {}

    private static final String TAG_ID = "napId";
    private static final String TAG_SAVED = "savedAt";
    private static final String TAG_VERSION = "modVersion";
    private static final String TAG_LEVEL = "levelId";
    private static final String TAG_PLAYER = "player";
    private static final String TAG_X = "x";
    private static final String TAG_CARRIAGE = "carriage";
    private static final String TAG_BAND = "band";
    private static final String TAG_DIRECTION = "direction";
    private static final String TAG_DEPTH = "worldDepth";
    private static final String TAG_CHEATED = "cheated";
    private static final String TAG_DIFFICULTY = "difficulty";
    private static final String TAG_ADVANCEMENTS = "advancements";
    private static final String TAG_STATS = "stats";
    private static final String TAG_NARRATIVE = "narrative";
    private static final String TAG_RUN_EXTRAS = "runExtras";
    private static final String TAG_DIFFICULTY_OFFSET = "difficultyOffset";
    private static final String TAG_WAKE_LEVEL = "wakeLevelId";
    private static final String TAG_PLACE = "place";
    private static final String TAG_PIDX = "pIdx";
    private static final String TAG_MARKET = "market";
    private static final String TAG_ECHO_LIFE = "echoLife";
    private static final String TAG_POT_APPLE = "potApple";
    public static final String TAG_PARTY = "party";

    public NapSnapshot {
        direction = direction < 0 ? -1 : 1;
        band = band == null ? "" : band;
        difficulty = difficulty == null ? "" : difficulty;
        advancementsJson = advancementsJson == null ? "" : advancementsJson;
        statsJson = statsJson == null ? "" : statsJson;
        narrative = narrative == null ? new CompoundTag() : narrative;
        runExtras = runExtras == null ? new CompoundTag() : runExtras;
        wakeLevelId = wakeLevelId == null ? "" : wakeLevelId;
        echoLife = echoLife == null ? new CompoundTag() : echoLife;
        potApple = potApple == null ? new CompoundTag() : potApple;
    }

    /** A nap with no carriage number (the form naps had before {@link #pIdx}). */
    public NapSnapshot(UUID napId, long savedAtEpochMs, String modVersion, String levelId,
                       CompoundTag player, double x, int carriage, String band, int direction,
                       int worldDepth, boolean cheated, String difficulty,
                       String advancementsJson, String statsJson, CompoundTag narrative,
                       CompoundTag runExtras, int difficultyOffset, String wakeLevelId, Place place) {
        this(napId, savedAtEpochMs, modVersion, levelId, player, x, carriage, band, direction, worldDepth,
            cheated, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset, wakeLevelId,
            place, null, null, null, null, null);
    }

    /** A nap with no band place (the form naps had before {@link Place}). */
    public NapSnapshot(UUID napId, long savedAtEpochMs, String modVersion, String levelId,
                       CompoundTag player, double x, int carriage, String band, int direction,
                       int worldDepth, boolean cheated, String difficulty,
                       String advancementsJson, String statsJson, CompoundTag narrative,
                       CompoundTag runExtras, int difficultyOffset, String wakeLevelId) {
        this(napId, savedAtEpochMs, modVersion, levelId, player, x, carriage, band, direction, worldDepth,
            cheated, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset, wakeLevelId, null);
    }

    /** An unbound nap (not yet tied to the world it wakes in). */
    public NapSnapshot(UUID napId, long savedAtEpochMs, String modVersion, String levelId,
                       CompoundTag player, double x, int carriage, String band, int direction,
                       int worldDepth, boolean cheated, String difficulty,
                       String advancementsJson, String statsJson, CompoundTag narrative,
                       CompoundTag runExtras, int difficultyOffset) {
        this(napId, savedAtEpochMs, modVersion, levelId, player, x, carriage, band, direction, worldDepth,
            cheated, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset, "");
    }

    /** True once the nap has started waking in a world ({@link NapBinding}). */
    public boolean bound() {
        return !wakeLevelId.isEmpty();
    }

    /** This nap tied to the save folder {@code levelId}: from now on it wakes only there. */
    public NapSnapshot boundTo(String levelId) {
        return new NapSnapshot(napId, savedAtEpochMs, modVersion, this.levelId, player, x, carriage, band, direction,
            worldDepth, cheated, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset,
            levelId, place, pIdx, market, echoLife, potApple, party);
    }

    /** This nap with its X replaced (the X it wakes at, once resolved from {@link #place}). */
    public NapSnapshot withX(double newX) {
        return new NapSnapshot(napId, savedAtEpochMs, modVersion, levelId, player, newX, carriage, band, direction,
            worldDepth, cheated, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset,
            wakeLevelId, place, pIdx, market, echoLife, potApple, party);
    }

    /** This nap as a Free Play run (its file couldn't be vouched for: {@link NapStore.Loaded#tampered}). */
    public NapSnapshot asFreePlay() {
        return new NapSnapshot(napId, savedAtEpochMs, modVersion, levelId, player, x, carriage, band, direction,
            worldDepth, true, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset,
            wakeLevelId, place, pIdx, market, echoLife, potApple, party);
    }

    /** This nap with the train's band place {@code place}. */
    public NapSnapshot withPlace(Place place) {
        return new NapSnapshot(napId, savedAtEpochMs, modVersion, levelId, player, x, carriage, band, direction,
            worldDepth, cheated, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset,
            wakeLevelId, place, pIdx, market, echoLife, potApple, party);
    }

    /** This nap with the bed carriage's real number {@code pIdx} (null: unknown). */
    public NapSnapshot withPIdx(Integer pIdx) {
        return new NapSnapshot(napId, savedAtEpochMs, modVersion, levelId, player, x, carriage, band, direction,
            worldDepth, cheated, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset,
            wakeLevelId, place, pIdx, market, echoLife, potApple, party);
    }

    /** This nap carrying the napped world's market record {@code market} (null: it had none). */
    public NapSnapshot withMarket(MarketHandOver market) {
        return new NapSnapshot(napId, savedAtEpochMs, modVersion, levelId, player, x, carriage, band, direction,
            worldDepth, cheated, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset,
            wakeLevelId, place, pIdx, market, echoLife, potApple, party);
    }

    /** This nap carrying PlayerMob's record of the life {@code echoLife} (empty: none). */
    public NapSnapshot withEchoLife(CompoundTag echoLife) {
        return new NapSnapshot(napId, savedAtEpochMs, modVersion, levelId, player, x, carriage, band, direction,
            worldDepth, cheated, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset,
            wakeLevelId, place, pIdx, market, echoLife, potApple, party);
    }

    /** This nap carrying the pot apple clock and apples owed {@code potApple} (empty: none). */
    public NapSnapshot withPotApple(CompoundTag potApple) {
        return new NapSnapshot(napId, savedAtEpochMs, modVersion, levelId, player, x, carriage, band, direction,
            worldDepth, cheated, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset,
            wakeLevelId, place, pIdx, market, echoLife, potApple, party);
    }

    /** A nap without the run-state extras or a difficulty offset. */
    public NapSnapshot(UUID napId, long savedAtEpochMs, String modVersion, String levelId,
                       CompoundTag player, double x, int carriage, String band, int direction,
                       int worldDepth, boolean cheated, String difficulty,
                       String advancementsJson, String statsJson, CompoundTag narrative) {
        this(napId, savedAtEpochMs, modVersion, levelId, player, x, carriage, band, direction, worldDepth,
            cheated, difficulty, advancementsJson, statsJson, narrative, new CompoundTag(), 0);
    }

    /** A nap without the previous life's advancements, stats or narrative progress. */
    public NapSnapshot(UUID napId, long savedAtEpochMs, String modVersion, String levelId,
                       CompoundTag player, double x, int carriage, String band, int direction,
                       int worldDepth, boolean cheated, String difficulty) {
        this(napId, savedAtEpochMs, modVersion, levelId, player, x, carriage, band, direction, worldDepth,
            cheated, difficulty, "", "", new CompoundTag());
    }

    /** This nap tied to a shared world by {@code party} (null: a run of its own). */
    public NapSnapshot withParty(NapParty party) {
        return new NapSnapshot(napId, savedAtEpochMs, modVersion, levelId, player, x, carriage, band, direction,
            worldDepth, cheated, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset,
            wakeLevelId, place, pIdx, market, echoLife, potApple, party);
    }

    /** This nap naming no save folder: a guest's, whose world is on someone else's computer. */
    public NapSnapshot withoutWorld() {
        return new NapSnapshot(napId, savedAtEpochMs, modVersion, "", player, x, carriage, band, direction,
            worldDepth, cheated, difficulty, advancementsJson, statsJson, narrative, runExtras, difficultyOffset,
            "", place, pIdx, market, echoLife, potApple, party);
    }

    /** The guest's half when this run belongs to someone else's world, else null: it wakes only there. */
    public NapParty.Guest guestOf() {
        return party instanceof NapParty.Guest guest ? guest : null;
    }

    /** The folder the client keeps this run's ride photos under: the napped world, or the save itself for a guest. */
    public String photoKey() {
        return levelId.isEmpty() ? "lan-" + napId : levelId;
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID(TAG_ID, napId);
        tag.putLong(TAG_SAVED, savedAtEpochMs);
        tag.putString(TAG_VERSION, modVersion);
        tag.putString(TAG_LEVEL, levelId);
        tag.put(TAG_PLAYER, player.copy());
        tag.putDouble(TAG_X, x);
        tag.putInt(TAG_CARRIAGE, carriage);
        tag.putString(TAG_BAND, band);
        tag.putInt(TAG_DIRECTION, direction);
        tag.putInt(TAG_DEPTH, worldDepth);
        tag.putBoolean(TAG_CHEATED, cheated);
        tag.putString(TAG_DIFFICULTY, difficulty);
        // Bytes, not a string tag: NBT strings stop at 64 KB and a long run's advancements can pass that.
        if (!advancementsJson.isEmpty()) tag.putByteArray(TAG_ADVANCEMENTS, advancementsJson.getBytes(StandardCharsets.UTF_8));
        if (!statsJson.isEmpty()) tag.putByteArray(TAG_STATS, statsJson.getBytes(StandardCharsets.UTF_8));
        if (!narrative.isEmpty()) tag.put(TAG_NARRATIVE, narrative.copy());
        if (!runExtras.isEmpty()) tag.put(TAG_RUN_EXTRAS, runExtras.copy());
        if (difficultyOffset != 0) tag.putInt(TAG_DIFFICULTY_OFFSET, difficultyOffset);
        if (!wakeLevelId.isEmpty()) tag.putString(TAG_WAKE_LEVEL, wakeLevelId);
        if (place != null && place.position() != null) tag.put(TAG_PLACE, placeTag(place));
        if (pIdx != null) tag.putInt(TAG_PIDX, pIdx);
        if (market != null) tag.put(TAG_MARKET, market.toTag());
        if (!echoLife.isEmpty()) tag.put(TAG_ECHO_LIFE, echoLife.copy());
        if (!potApple.isEmpty()) tag.put(TAG_POT_APPLE, potApple.copy());
        if (party != null) tag.put(TAG_PARTY, party.toTag());
        return tag;
    }

    /** Null when {@code tag} is not a nap (no id or no player). */
    public static NapSnapshot fromTag(CompoundTag tag) {
        if (!tag.hasUUID(TAG_ID) || !tag.contains(TAG_PLAYER)) return null;
        return new NapSnapshot(tag.getUUID(TAG_ID), tag.getLong(TAG_SAVED), tag.getString(TAG_VERSION),
            tag.getString(TAG_LEVEL), tag.getCompound(TAG_PLAYER), tag.getDouble(TAG_X), tag.getInt(TAG_CARRIAGE),
            tag.getString(TAG_BAND), tag.getInt(TAG_DIRECTION), tag.getInt(TAG_DEPTH), tag.getBoolean(TAG_CHEATED),
            tag.getString(TAG_DIFFICULTY), text(tag, TAG_ADVANCEMENTS), text(tag, TAG_STATS),
            tag.getCompound(TAG_NARRATIVE), tag.getCompound(TAG_RUN_EXTRAS), tag.getInt(TAG_DIFFICULTY_OFFSET),
            tag.getString(TAG_WAKE_LEVEL), tag.contains(TAG_PLACE) ? placeOf(tag.getCompound(TAG_PLACE)) : null,
            tag.contains(TAG_PIDX, net.minecraft.nbt.Tag.TAG_INT) ? tag.getInt(TAG_PIDX) : null,
            tag.contains(TAG_MARKET) ? MarketHandOver.fromTag(tag.getCompound(TAG_MARKET)) : null,
            tag.getCompound(TAG_ECHO_LIFE), tag.getCompound(TAG_POT_APPLE),
            tag.contains(TAG_PARTY) ? NapParty.fromTag(tag.getCompound(TAG_PARTY)) : null);
    }

    private static CompoundTag placeTag(Place p) {
        CompoundTag t = new CompoundTag();
        t.putBoolean("reversed", p.position().reversed());
        t.putInt("run", p.position().run());
        t.putInt("slot", p.position().slot());
        t.putLong("local", p.position().local());
        t.putLong("originX", p.originX());
        t.putLong("reachX", p.reachX());
        t.putLong("earned", p.earned());
        t.putLong("slide", p.slide());
        return t;
    }

    /** Null when the tag is not a whole place (a damaged file): the nap then wakes by X alone. */
    private static Place placeOf(CompoundTag t) {
        for (String k : new String[] {"reversed", "run", "slot", "local", "originX", "reachX", "earned", "slide"}) {
            if (!t.contains(k)) return null;
        }
        return new Place(new WorldGenCycle.BandPosition(t.getBoolean("reversed"), t.getInt("run"), t.getInt("slot"),
            t.getLong("local")), t.getLong("originX"), t.getLong("reachX"), t.getLong("earned"), t.getLong("slide"));
    }

    private static String text(CompoundTag tag, String key) {
        return new String(tag.getByteArray(key), StandardCharsets.UTF_8);
    }
}
