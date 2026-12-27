package games.brennan.dungeontrain.advancement;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import games.brennan.dungeonbackup.api.Located;
import games.brennan.dungeontrain.cheat.ProfileIntegrity;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import games.brennan.dungeontrain.data.SealedJson;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cumulative per-player gameplay stats that persist <em>outside</em> any
 * individual world save, parallel to {@link GlobalAchievementStore}.
 * Lives at {@code <minecraft>/config/dungeontrain-stats/<uuid>.json}.
 *
 * <p>Tracked stats:
 * <ul>
 *   <li>{@code trainTicks} — total accumulated server ticks a player has
 *       been on a carriage. Drives the "Enjoying the Ride", "Settling In",
 *       "I Live Here Now", and "Help, I Can't Get Off" milestones, and the
 *       death screen's "total aboard" all-lives stat.</li>
 *   <li>{@code randomBooksRead} — total right-clicks on random-book items.
 *       Re-reads count. Drives the "Taking Notes" milestone.</li>
 *   <li>{@code startingBooksRead} — total right-clicks on starting-book
 *       items. Re-reads count. Drives the "The Same But Different"
 *       milestone.</li>
 *   <li>{@code playersEncountered} — total distinct PlayerMobs the player
 *       has come near across all runs. Drives the "Strangers on a Train"
 *       milestone.</li>
 *   <li>{@code totalDeaths}, {@code totalCarriages}, {@code totalDistance},
 *       {@code totalFriends}, {@code totalBooks} — lifetime run totals
 *       accumulated at death from the just-ended run's {@code PlayerRunState}
 *       (see {@code RunStatsEvents}). Feed the death screen's "all your lives"
 *       page. Each is the running sum of every run's per-life counter.</li>
 *   <li>{@code distanceBlocks} — cumulative boarded distance (metres) accrued
 *       continuously as the player rides. Drives the lifetime distance
 *       milestones ("Going the Distance", "Million Metre Club", …).</li>
 *   <li>{@code totalDisplacement} — how far from the start of a life the player
 *       got, summed over every life. Distinct from both odometers above: it is
 *       ground actually covered down the line, not path length. Feeds the public
 *       "distance covered" leaderboard.</li>
 *   <li>{@code building} — ticks spent AUTHORING rather than riding: in a
 *       Train Builder world and in the train editor, kept apart and
 *       summed for the public "longest building" leaderboard.</li>
 * </ul>
 * All counters accrue across worlds and sessions; switching worlds does
 * not reset them.</p>
 *
 * <p>Disk-I/O strategy: in-memory cache backs all reads/writes during a
 * server session. Cache is loaded lazily on first access per UUID, written
 * back to disk on player logout, server stop, and on every milestone
 * threshold cross — so a crash mid-session loses at most ~30 minutes of
 * accumulated state, not the lifetime total.</p>
 */
public final class GlobalPlayerStats {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Pre-relocation home, still read while a file is left there. */
    private static final String LEGACY_DIR_NAME = "dungeontrain-stats";
    static final String SEAL_STORE = "stats";
    private static final String SEAL_PARTITION = "all";

    /**
     * Lifetime damage dealt / taken (health points). Bundled into one nested field so the top-level
     * {@link Data} codec stays within {@link RecordCodecBuilder}'s 16-field {@code group(...)} cap.
     */
    public record Damage(double dealt, double taken) {
        public static final Codec<Damage> CODEC = RecordCodecBuilder.create(in -> in.group(
            Codec.DOUBLE.optionalFieldOf("dealt", 0.0).forGetter(Damage::dealt),
            Codec.DOUBLE.optionalFieldOf("taken", 0.0).forGetter(Damage::taken)
        ).apply(in, Damage::new));
        public static final Damage EMPTY = new Damage(0.0, 0.0);
    }

    /**
     * Lifetime echo counters. Nested for the same reason {@link Damage} is — the top-level
     * {@link Data} codec is at {@link RecordCodecBuilder}'s 16-field {@code group(...)} cap, so a new
     * counter has to share a slot with a related one rather than claim a seventeenth.
     *
     * <p>{@code encountered} is the long-standing "Echos come across" tally, which used to be a
     * top-level {@code totalEchos} field; {@link #migrateLegacy} moves it in so existing stat files
     * keep their counts. {@code killed} is new and starts at zero for everyone — there is no history
     * to recover, because nothing was ever counting it.</p>
     */
    public record Echoes(long encountered, long killed) {
        public static final Codec<Echoes> CODEC = RecordCodecBuilder.create(in -> in.group(
            Codec.LONG.optionalFieldOf("encountered", 0L).forGetter(Echoes::encountered),
            Codec.LONG.optionalFieldOf("killed", 0L).forGetter(Echoes::killed)
        ).apply(in, Echoes::new));
        public static final Echoes EMPTY = new Echoes(0L, 0L);
    }

    /**
     * The three lifetime distance figures, nested together — and the reason the nesting happened is
     * the third of them.
     *
     * <p>{@link Data} was sitting exactly on {@link RecordCodecBuilder}'s 16-field {@code group(...)}
     * cap with {@code totalDistance} and {@code distanceBlocks} both at the top level, so the new
     * {@code displacement} counter had nowhere to go. Folding the two existing ones into one record
     * costs two slots and buys back three fields' worth of room — and groups the figures that are
     * easiest to confuse with each other where the difference can be stated once:</p>
     *
     * <ul>
     *   <li>{@code runs} — each life's odometer, summed at death. Was the top-level
     *       {@code totalDistance}.</li>
     *   <li>{@code blocks} — the same kind of measure but accrued live as the player rides, and the
     *       one the distance advancements read. Was the top-level {@code distanceBlocks}.</li>
     *   <li>{@code displacement} — NOT an odometer. How far from where a life began the player
     *       actually got ({@code endX - spawnX}), summed over every life. Both counters above are
     *       path lengths, inflated by walking laps on a carriage; this one is ground covered.</li>
     * </ul>
     *
     * <p>{@link #migrateLegacy} moves the first two in from the top level, so an existing stat file
     * keeps its metres. {@code displacement} starts at zero for everyone — nothing was ever
     * counting it.</p>
     */
    public record Distance(double runs, double blocks, double displacement) {
        public static final Codec<Distance> CODEC = RecordCodecBuilder.create(in -> in.group(
            Codec.DOUBLE.optionalFieldOf("runs", 0.0).forGetter(Distance::runs),
            Codec.DOUBLE.optionalFieldOf("blocks", 0.0).forGetter(Distance::blocks),
            Codec.DOUBLE.optionalFieldOf("displacement", 0.0).forGetter(Distance::displacement)
        ).apply(in, Distance::new));
        public static final Distance EMPTY = new Distance(0.0, 0.0, 0.0);
    }

    /**
     * Lifetime time spent AUTHORING content, in server ticks — the one pair of counters here that is
     * not about riding the train.
     *
     * <p>Split by where the time was spent, deliberately. {@code builderTicks} is building in a
     * {@code dungeontrain:builder} world (the Train Builder); {@code editorTicks} is building anywhere
     * else, which is the train editor. {@code BuildingTimeEvents} says what counts. The
     * public board reports their SUM ({@link #totalTicks()}) — the two tools are one activity to a reader — but keeping them apart
     * is what lets a later change treat them differently (a per-tool board) without
     * invalidating the history already on disk.</p>
     *
     * <p>Nested for the same reason {@link Damage} and {@link Echoes} are: {@link Data} sits on
     * {@link RecordCodecBuilder}'s 16-field {@code group(...)} cap, and one nested object costs one
     * slot however many counters it holds.</p>
     */
    public record Building(long builderTicks, long editorTicks) {
        public static final Codec<Building> CODEC = RecordCodecBuilder.create(in -> in.group(
            Codec.LONG.optionalFieldOf("builderTicks", 0L).forGetter(Building::builderTicks),
            Codec.LONG.optionalFieldOf("editorTicks", 0L).forGetter(Building::editorTicks)
        ).apply(in, Building::new));
        public static final Building EMPTY = new Building(0L, 0L);

        /** Every tick spent building, whichever tool it was spent in. */
        public long totalTicks() { return builderTicks + editorTicks; }
    }

    /**
     * How many lives a player has been through, counted two ways.
     *
     * <p>{@code deaths} is the long-standing {@code totalDeaths}: it skips Free Play runs, because it
     * feeds the leaderboard and the death narrative. {@code games} counts every death, Free Play
     * included — "how much has this player played", which is what a feedback answer wants to say
     * about its author.</p>
     *
     * <p>Unlike the other grouped counters this one is <b>not</b> a nested object on disk. It is a
     * {@link MapCodec}, so both keys stay at the top level of the file: {@code totalDeaths} keeps the
     * address it has always had (an older jar opening a newer file still finds it), and the pair
     * costs {@link Data} one {@code group(...)} slot rather than two. A file with no
     * {@code totalGames} starts it from {@code totalDeaths} — the Free Play deaths before this
     * counter existed were never recorded, so that is the closest true figure.</p>
     */
    public record Lives(long deaths, long games) {
        public static final MapCodec<Lives> MAP_CODEC = RecordCodecBuilder.mapCodec(in -> in.group(
            Codec.LONG.optionalFieldOf("totalDeaths", 0L).forGetter(Lives::deaths),
            Codec.LONG.optionalFieldOf("totalGames").forGetter(l -> Optional.of(l.games()))
        ).apply(in, (deaths, games) -> new Lives(deaths, games.orElse(deaths))));
        public static final Lives EMPTY = new Lives(0L, 0L);
    }

    public record Data(
            long trainTicks, long randomBooksRead, long startingBooksRead, long playersEncountered,
            Lives lives, long totalCarriages, long totalFriends, long totalBooks,
            // Appended for the all-lives death-page icon row (see NarrativeDeathScreen.drawLives).
            // New fields go at the END so the existing plus* helpers only gain an unchanged tail.
            // Damage dealt/taken, the echo counters and the three distances each share a nested
            // record to respect the 16-field group cap.
            long totalBooksWritten, long totalContainers, long totalMobKills, long totalPlayerKills,
            Echoes echoes, Damage damage, Distance distance, Building building) {

        public static final Codec<Data> CODEC = RecordCodecBuilder.create(in -> in.group(
            Codec.LONG.optionalFieldOf("trainTicks", 0L).forGetter(Data::trainTicks),
            Codec.LONG.optionalFieldOf("randomBooksRead", 0L).forGetter(Data::randomBooksRead),
            Codec.LONG.optionalFieldOf("startingBooksRead", 0L).forGetter(Data::startingBooksRead),
            Codec.LONG.optionalFieldOf("playersEncountered", 0L).forGetter(Data::playersEncountered),
            Lives.MAP_CODEC.forGetter(Data::lives),
            Codec.LONG.optionalFieldOf("totalCarriages", 0L).forGetter(Data::totalCarriages),
            Codec.LONG.optionalFieldOf("totalFriends", 0L).forGetter(Data::totalFriends),
            Codec.LONG.optionalFieldOf("totalBooks", 0L).forGetter(Data::totalBooks),
            Codec.LONG.optionalFieldOf("totalBooksWritten", 0L).forGetter(Data::totalBooksWritten),
            Codec.LONG.optionalFieldOf("totalContainers", 0L).forGetter(Data::totalContainers),
            Codec.LONG.optionalFieldOf("totalMobKills", 0L).forGetter(Data::totalMobKills),
            Codec.LONG.optionalFieldOf("totalPlayerKills", 0L).forGetter(Data::totalPlayerKills),
            Echoes.CODEC.optionalFieldOf("echoes", Echoes.EMPTY).forGetter(Data::echoes),
            Damage.CODEC.optionalFieldOf("damage", Damage.EMPTY).forGetter(Data::damage),
            Distance.CODEC.optionalFieldOf("distance", Distance.EMPTY).forGetter(Data::distance),
            Building.CODEC.optionalFieldOf("building", Building.EMPTY).forGetter(Data::building)
        ).apply(in, Data::new));

        public static final Data EMPTY = new Data(0L, 0L, 0L, 0L, Lives.EMPTY, 0L, 0L, 0L, 0L, 0L, 0L, 0L, Echoes.EMPTY, Damage.EMPTY, Distance.EMPTY, Building.EMPTY);

        // Convenience accessors so callers read the nested counters like any other total.
        public long totalDeaths() { return lives.deaths(); }
        public long totalGames() { return lives.games(); }
        public long totalEchos() { return echoes.encountered(); }
        public long totalEchoesKilled() { return echoes.killed(); }
        public double totalDamageDealt() { return damage.dealt(); }
        public double totalDamageTaken() { return damage.taken(); }
        public double totalDistance() { return distance.runs(); }
        public double distanceBlocks() { return distance.blocks(); }
        public double totalDisplacement() { return distance.displacement(); }
        public long builderTicks() { return building.builderTicks(); }
        public long editorTicks() { return building.editorTicks(); }
        public long buildingTicks() { return building.totalTicks(); }

        // Field-wise copy-with-increment helpers so the static adders below stay one-liners and the
        // 15-arg constructor is written in exactly one place per field. The trailing three are the
        // nested records; a helper that does not touch one passes it through unchanged.
        Data plusTrainTicks(long d)         { return new Data(trainTicks + d, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, distance, building); }
        Data plusRandomBooks(long d)        { return new Data(trainTicks, randomBooksRead + d, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, distance, building); }
        Data plusStartingBooks(long d)      { return new Data(trainTicks, randomBooksRead, startingBooksRead + d, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, distance, building); }
        Data plusPlayersEncountered(long d) { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered + d, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, distance, building); }
        Data plusDeaths(long d)             { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, new Lives(lives.deaths() + d, lives.games()), totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, distance, building); }
        Data plusGames(long d)              { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, new Lives(lives.deaths(), lives.games() + d), totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, distance, building); }
        Data plusCarriages(long d)          { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages + d, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, distance, building); }
        Data plusFriends(long d)            { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends + d, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, distance, building); }
        Data plusBooks(long d)              { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks + d, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, distance, building); }
        Data plusBooksWritten(long d)       { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten + d, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, distance, building); }
        Data plusContainers(long d)         { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers + d, totalMobKills, totalPlayerKills, echoes, damage, distance, building); }
        Data plusMobKills(long d)           { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills + d, totalPlayerKills, echoes, damage, distance, building); }
        Data plusPlayerKills(long d)        { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills + d, echoes, damage, distance, building); }
        Data plusEchos(long d)              { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, new Echoes(echoes.encountered() + d, echoes.killed()), damage, distance, building); }
        Data plusEchoesKilled(long d)       { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, new Echoes(echoes.encountered(), echoes.killed() + d), damage, distance, building); }
        Data plusDamageDealt(double d)      { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, new Damage(damage.dealt() + d, damage.taken()), distance, building); }
        Data plusDamageTaken(double d)      { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, new Damage(damage.dealt(), damage.taken() + d), distance, building); }
        Data plusDistance(double d)         { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, new Distance(distance.runs() + d, distance.blocks(), distance.displacement()), building); }
        Data plusDistanceBlocks(double d)   { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, new Distance(distance.runs(), distance.blocks() + d, distance.displacement()), building); }
        Data plusDisplacement(double d)     { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, new Distance(distance.runs(), distance.blocks(), distance.displacement() + d), building); }
        Data plusBuilderTicks(long d)       { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, distance, new Building(building.builderTicks() + d, building.editorTicks())); }
        Data plusEditorTicks(long d)        { return new Data(trainTicks, randomBooksRead, startingBooksRead, playersEncountered, lives, totalCarriages, totalFriends, totalBooks, totalBooksWritten, totalContainers, totalMobKills, totalPlayerKills, echoes, damage, distance, new Building(building.builderTicks(), building.editorTicks() + d)); }
    }

    /** In-memory cache. Holds the full {@link Data} record per UUID. */
    private static final Map<UUID, Data> CACHE = new ConcurrentHashMap<>();
    /** Players whose file had no seal on an install that had sealed before: kept, not vouched for. */
    private static final Set<UUID> UNVERIFIED = ConcurrentHashMap.newKeySet();
    /** Players whose file was caught edited: written back with the taint under the seal. */
    private static final Set<UUID> TAINTED = ConcurrentHashMap.newKeySet();

    private GlobalPlayerStats() {}

    /**
     * {@code <gameDir>/dungeontrain/stats/<uuid>.json}, falling back to the pre-relocation
     * {@code config/dungeontrain-stats/} copy while one still exists. See {@link PlayerDataPaths}
     * for why player data left {@code config/}.
     */
    public static Path file(UUID playerUuid) {
        return located(playerUuid).read();
    }

    static Located located(UUID playerUuid) {
        return PlayerDataPaths.locate(PlayerDataPaths.STATS, LEGACY_DIR_NAME, playerUuid + ".json");
    }

    /** The player's full cached record, loading from disk on first access. */
    private static Data current(UUID uuid) {
        return CACHE.computeIfAbsent(uuid, GlobalPlayerStats::loadFromDisk);
    }

    // ---- Getters (read disk on first access per UUID) ----

    public static long trainTicks(UUID uuid)          { return current(uuid).trainTicks(); }

    /** Were this player's stats read from a file the store could not vouch for? */
    public static boolean isUnverified(UUID uuid) {
        current(uuid);
        return UNVERIFIED.contains(uuid);
    }
    public static long randomBooksRead(UUID uuid)     { return current(uuid).randomBooksRead(); }
    public static long startingBooksRead(UUID uuid)   { return current(uuid).startingBooksRead(); }
    public static long playersEncountered(UUID uuid)  { return current(uuid).playersEncountered(); }
    public static long totalDeaths(UUID uuid)         { return current(uuid).totalDeaths(); }
    /** Every death, Free Play included — see {@link Lives}. */
    public static long totalGames(UUID uuid)          { return current(uuid).totalGames(); }
    public static long totalCarriages(UUID uuid)      { return current(uuid).totalCarriages(); }
    public static double totalDistance(UUID uuid)     { return current(uuid).totalDistance(); }
    public static long totalFriends(UUID uuid)        { return current(uuid).totalFriends(); }
    public static long totalBooks(UUID uuid)          { return current(uuid).totalBooks(); }
    public static double distanceBlocks(UUID uuid)    { return current(uuid).distanceBlocks(); }
    public static double totalDisplacement(UUID uuid) { return current(uuid).totalDisplacement(); }
    public static long totalBooksWritten(UUID uuid)   { return current(uuid).totalBooksWritten(); }
    public static long totalContainers(UUID uuid)     { return current(uuid).totalContainers(); }
    public static long totalMobKills(UUID uuid)       { return current(uuid).totalMobKills(); }
    public static long totalPlayerKills(UUID uuid)    { return current(uuid).totalPlayerKills(); }
    public static long totalEchos(UUID uuid)          { return current(uuid).totalEchos(); }
    public static long totalEchoesKilled(UUID uuid)   { return current(uuid).totalEchoesKilled(); }
    public static double totalDamageDealt(UUID uuid)  { return current(uuid).totalDamageDealt(); }
    public static double totalDamageTaken(UUID uuid)  { return current(uuid).totalDamageTaken(); }
    public static long builderTicks(UUID uuid)        { return current(uuid).builderTicks(); }
    public static long editorTicks(UUID uuid)         { return current(uuid).editorTicks(); }
    /** Every tick this player has spent building — the Train Builder and the editor together. */
    public static long buildingTicks(UUID uuid)       { return current(uuid).buildingTicks(); }

    // ---- Adders. All monotone-increasing: non-positive deltas are ignored. ----

    public static long addTrainTicks(UUID uuid, long delta) {
        if (delta <= 0) return trainTicks(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusTrainTicks(delta)).trainTicks();
    }

    public static long addRandomBooksRead(UUID uuid, long delta) {
        if (delta <= 0) return randomBooksRead(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusRandomBooks(delta)).randomBooksRead();
    }

    public static long addStartingBooksRead(UUID uuid, long delta) {
        if (delta <= 0) return startingBooksRead(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusStartingBooks(delta)).startingBooksRead();
    }

    public static long addPlayersEncountered(UUID uuid, long delta) {
        if (delta <= 0) return playersEncountered(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusPlayersEncountered(delta)).playersEncountered();
    }

    public static long addDeaths(UUID uuid, long delta) {
        if (delta <= 0) return totalDeaths(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusDeaths(delta)).totalDeaths();
    }

    /** Count a death of any kind, Free Play included — see {@link Lives}. @return the new total */
    public static long addGames(UUID uuid, long delta) {
        if (delta <= 0) return totalGames(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusGames(delta)).totalGames();
    }

    public static long addCarriages(UUID uuid, long delta) {
        if (delta <= 0) return totalCarriages(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusCarriages(delta)).totalCarriages();
    }

    public static double addDistance(UUID uuid, double delta) {
        if (delta <= 0) return totalDistance(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusDistance(delta)).totalDistance();
    }

    public static long addFriends(UUID uuid, long delta) {
        if (delta <= 0) return totalFriends(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusFriends(delta)).totalFriends();
    }

    public static long addBooks(UUID uuid, long delta) {
        if (delta <= 0) return totalBooks(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusBooks(delta)).totalBooks();
    }

    /** Echoes this player has KILLED — distinct from {@link #addEchos}, which counts ones met. */
    public static long addEchoesKilled(UUID uuid, long delta) {
        if (delta <= 0) return totalEchoesKilled(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusEchoesKilled(delta)).totalEchoesKilled();
    }

    /**
     * Add {@code delta} metres to the player's cumulative boarded-distance
     * counter and return the new total. Monotone-increasing; non-finite / ≤0
     * deltas are ignored. Drives the lifetime distance advancements.
     */
    public static double addDistanceBlocks(UUID uuid, double delta) {
        if (delta <= 0.0 || !Double.isFinite(delta)) return distanceBlocks(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusDistanceBlocks(delta)).distanceBlocks();
    }

    /**
     * Add one life's <em>displacement</em> — how far from where that life began the player got —
     * to the cumulative counter, and return the new total. Called once per death with
     * {@code endX - spawnX}; a life that ended behind where it started contributes nothing rather
     * than eating into the total, which is what keeps this monotone like every counter here.
     * Feeds the public "distance covered" leaderboard.
     */
    public static double addDisplacement(UUID uuid, double delta) {
        if (delta <= 0.0 || !Double.isFinite(delta)) return totalDisplacement(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusDisplacement(delta)).totalDisplacement();
    }

    // ---- All-lives death-page icon-row accumulators (accrued at death / live). ----

    public static long addBooksWritten(UUID uuid, long delta) {
        if (delta <= 0) return totalBooksWritten(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusBooksWritten(delta)).totalBooksWritten();
    }

    public static long addContainers(UUID uuid, long delta) {
        if (delta <= 0) return totalContainers(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusContainers(delta)).totalContainers();
    }

    public static long addMobKills(UUID uuid, long delta) {
        if (delta <= 0) return totalMobKills(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusMobKills(delta)).totalMobKills();
    }

    public static long addPlayerKills(UUID uuid, long delta) {
        if (delta <= 0) return totalPlayerKills(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusPlayerKills(delta)).totalPlayerKills();
    }

    public static long addEchos(UUID uuid, long delta) {
        if (delta <= 0) return totalEchos(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusEchos(delta)).totalEchos();
    }

    public static double addDamageDealt(UUID uuid, double delta) {
        if (delta <= 0.0 || !Double.isFinite(delta)) return totalDamageDealt(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusDamageDealt(delta)).totalDamageDealt();
    }

    public static double addDamageTaken(UUID uuid, double delta) {
        if (delta <= 0.0 || !Double.isFinite(delta)) return totalDamageTaken(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusDamageTaken(delta)).totalDamageTaken();
    }

    /** Ticks spent in a Train Builder world. @return the new builder-only total */
    public static long addBuilderTicks(UUID uuid, long delta) {
        if (delta <= 0) return builderTicks(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusBuilderTicks(delta)).builderTicks();
    }

    /** Ticks spent up at the sky-editor plots in an ordinary world. @return the new editor-only total */
    public static long addEditorTicks(UUID uuid, long delta) {
        if (delta <= 0) return editorTicks(uuid);
        return CACHE.compute(uuid, (k, e) -> (e != null ? e : loadFromDisk(k)).plusEditorTicks(delta)).editorTicks();
    }

    /** Flush a single player's cached stats to disk. No-op if not in cache. */
    public static void flush(UUID uuid) {
        Data data = CACHE.get(uuid);
        if (data == null) return;
        saveToDisk(uuid, data);
    }

    /** Flush every cached player's stats. Called from server-stop hook. */
    public static void flushAll() {
        Map<UUID, Data> snapshot = new HashMap<>(CACHE);
        for (var entry : snapshot.entrySet()) {
            saveToDisk(entry.getKey(), entry.getValue());
        }
    }

    /** Drop the cached entry for {@code uuid} after persistence. Used on logout. */
    public static void evict(UUID uuid) {
        CACHE.remove(uuid);
    }

    /**
     * Wipe the player's lifetime stats: drop the cached record <em>before</em> unlinking the file, so
     * a later {@link #flushAll} in the same JVM cannot write the old totals back over the deletion.
     * Used by the Video Tools profile reset.
     *
     * @return true when a file was actually removed
     */
    public static boolean deleteFor(UUID uuid) throws IOException {
        UNVERIFIED.remove(uuid);
        TAINTED.remove(uuid);
        ProfileIntegrity.clear(uuid);
        CACHE.remove(uuid);
        // Both addresses — a legacy copy left behind by a partial migration must not outlive the
        // reset and reappear.
        boolean removed = false;
        for (Path path : located(uuid).all()) {
            removed |= Files.deleteIfExists(path);
        }
        return removed;
    }

    /**
     * Carry the counters that used to be top-level fields into the nested objects that now hold
     * them: {@code totalEchos} into {@code echoes}, and {@code totalDistance} /
     * {@code distanceBlocks} into {@code distance}. Without this every existing player's tallies
     * would silently read as zero the first time they loaded — the codec would simply not find the
     * fields it now looks for, and the distance ones carry every metre behind "Going the Distance"
     * and the "Million Metre Club".
     *
     * <p>Each nested object is only built when it is absent, so this is a no-op after the first
     * save and cannot overwrite a migrated file with the stale top-level copy that Gson leaves in
     * place. Package-private so the migration is unit-testable — it is the one piece of this class
     * that can lose a player's history if it is wrong.</p>
     */
    static JsonElement migrateLegacy(JsonElement element) {
        if (!(element instanceof JsonObject obj)) return element;
        if (!obj.has("echoes") && obj.has("totalEchos")) {
            JsonObject echoes = new JsonObject();
            echoes.add("encountered", obj.get("totalEchos"));
            obj.add("echoes", echoes);
        }
        if (!obj.has("distance") && (obj.has("totalDistance") || obj.has("distanceBlocks"))) {
            JsonObject distance = new JsonObject();
            if (obj.has("totalDistance")) distance.add("runs", obj.get("totalDistance"));
            if (obj.has("distanceBlocks")) distance.add("blocks", obj.get("distanceBlocks"));
            obj.add("distance", distance);
        }
        return obj;
    }

    private static Data loadFromDisk(UUID uuid) {
        Path path = file(uuid);
        if (!Files.isRegularFile(path)) return Data.EMPTY;
        JsonElement raw;
        try (Reader reader = Files.newBufferedReader(path)) {
            raw = JsonParser.parseReader(reader);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] GlobalPlayerStats: I/O error reading {}: {}",
                path, e.getMessage());
            return Data.EMPTY;
        }
        JsonElement element = migrateLegacy(raw);
        var result = Data.CODEC.parse(JsonOps.INSTANCE, element);
        if (result.error().isPresent() || !raw.isJsonObject()) {
            LOGGER.warn("[DungeonTrain] GlobalPlayerStats: parse failed for {}: {}",
                path, result.error().map(e -> e.message()).orElse("not an object"));
            return Data.EMPTY;
        }
        Data data = result.result().orElse(Data.EMPTY);
        // Verified as written, before the legacy migration reshapes it: a migrated file is unsealed.
        SealedJson.Verdict verdict = SealedJson.verify(raw.getAsJsonObject(), scope(uuid), path);
        switch (verdict.provenance()) {
            case TAMPERED -> taint(uuid, path, data);
            case UNVERIFIED -> {
                UNVERIFIED.add(uuid);
                LOGGER.error("[DungeonTrain] GlobalPlayerStats: {} has no seal and was written after this install "
                    + "began sealing; its totals are kept but not vouched for.", path.getFileName());
            }
            default -> {
                if (verdict.tainted()) taint(uuid, path, data);
                // This install's own history from before it sealed: seal it now, while it still is.
                else if (verdict.unsealed()) saveToDisk(uuid, data);
            }
        }
        return data;
    }

    /** The file was caught edited: mark the player and write the taint back under the seal. */
    private static void taint(UUID uuid, Path path, Data data) {
        TAINTED.add(uuid);
        ProfileIntegrity.markTampered(uuid, "The lifetime stats " + path.getFileName());
        saveToDisk(uuid, data);
    }

    private static String scope(UUID uuid) {
        return SealedJson.scope(SEAL_STORE, uuid, SEAL_PARTITION);
    }

    private static synchronized void saveToDisk(UUID uuid, Data data) {
        Path path = file(uuid);
        try {
            Files.createDirectories(path.getParent());
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] GlobalPlayerStats: failed to create dir {}: {}",
                path.getParent(), e.getMessage());
            return;
        }
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        var result = Data.CODEC.encodeStart(JsonOps.INSTANCE, data);
        if (result.error().isPresent()) {
            LOGGER.error("[DungeonTrain] GlobalPlayerStats: encode failed: {}",
                result.error().get().message());
            return;
        }
        JsonObject element = SealedJson.seal(result.result().orElseThrow().getAsJsonObject(),
            scope(uuid), TAINTED.contains(uuid));
        try (Writer writer = Files.newBufferedWriter(tmp)) {
            writer.write(element.toString());
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] GlobalPlayerStats: write tmp {} failed: {}",
                tmp, e.getMessage());
            return;
        }
        try {
            Files.move(tmp, path,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e2) {
                LOGGER.error("[DungeonTrain] GlobalPlayerStats: rename {} -> {} failed: {}",
                    tmp, path, e2.getMessage());
            }
        }
    }
}
