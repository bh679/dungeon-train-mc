package games.brennan.dungeontrain.perf;

/**
 * What natural spawning did in a window, next to the time it took ({@code ctSpawn=} in
 * {@code [mspt.phases]}): a slow spawner may be trying often, or building mobs that a guard then
 * refuses, and the time alone cannot say which.
 *
 * <p>A refused mob is built, finalized and handed to the level before NeoForge drops it, so
 * {@code refused} counts work thrown away. The per-guard counts can add up to more than
 * {@code refused}: two guards may refuse the same mob.</p>
 *
 * <p>Counts every level's natural spawner (only a level with a player near runs it) and is drained by
 * whichever {@code [mspt]} line fires first, like {@code gcMs=}. Server thread only; one add per event.</p>
 */
public final class SpawnCounters {

    /** One counted step of the spawner, in the order it happens. */
    public enum Step {
        /** One category tried at one position ({@code spawnCategoryForPosition}). */
        ATTEMPTS("spTries"),
        /** The spawn list looked up ({@code mobsAt}): once to pick a mob, again per pack member. */
        LOOKUPS("spLookups"),
        /** Tries whose start is in sealed twin space (the basement under the bedrock), where nothing may spawn. */
        ATTEMPTS_SEALED("spTriesSealed"),
        LOOKUPS_SEALED("spLookupsSealed"),
        /** Tries for the monster category, the one {@code ambientMonsterCap} limits. */
        ATTEMPTS_MONSTER("spTriesMonster"),
        LOOKUPS_MONSTER("spLookupsMonster"),
        /** A spawn-list lookup a band emptied or trimmed ({@code BandSpawnListGate}), before any mob was built. */
        VETOED("spVetoed"),
        /** A mob built. */
        BUILT("spBuilt"),
        /** A built mob that joined the level. */
        ADDED("spAdded"),
        /** A built and finalized mob that a guard refused. */
        REFUSED("spRefused"),
        REFUSED_DENSITY("spRefDensity"),
        REFUSED_TRAIN("spRefTrain"),
        REFUSED_BASEMENT("spRefBasement"),
        REFUSED_PORTAL("spRefPortal"),
        REFUSED_BAND("spRefBand");

        private final String label;

        Step(String label) {
            this.label = label;
        }

        /** The {@code [mspt.phases]} field this count prints under. */
        public String label() {
            return label;
        }
    }

    private static final long[] COUNTS = new long[Step.values().length];

    /** Whether the try now running started in sealed twin space: its lookups are charged to it. */
    private static boolean sealedTry;

    private SpawnCounters() {}

    /** One try begins. */
    public static void attempt(boolean monster, boolean sealed) {
        sealedTry = sealed;
        count(Step.ATTEMPTS);
        if (sealed) count(Step.ATTEMPTS_SEALED);
        if (monster) count(Step.ATTEMPTS_MONSTER);
    }

    /** One spawn-list lookup inside the running try. */
    public static void lookup(boolean monster) {
        count(Step.LOOKUPS);
        if (sealedTry) count(Step.LOOKUPS_SEALED);
        if (monster) count(Step.LOOKUPS_MONSTER);
    }

    public static void count(Step step) {
        COUNTS[step.ordinal()]++;
    }

    /** Counts since the last call, indexed by {@link Step#ordinal}, and reset. */
    public static long[] drain() {
        long[] out = COUNTS.clone();
        java.util.Arrays.fill(COUNTS, 0L);
        return out;
    }
}
