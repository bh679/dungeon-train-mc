package games.brennan.dungeontrain.perks.effects.tank;

import games.brennan.dungeontrain.perks.BuiltPerks;
import games.brennan.dungeontrain.perks.PerkEffects;
import games.brennan.dungeontrain.perks.PerkStats;
import games.brennan.dungeontrain.perks.PerkStats.Unit;
import games.brennan.dungeontrain.perks.StackStamp;

/**
 * The Tank class's tier 2/3 perks: ids and the pure numbers behind them. Rank is the perk's active
 * points this life ({@code Perks.rank}); every method returns "no effect" at rank 0. The handlers
 * ({@link TankArmourPerk}, {@link SoupStacking}, {@link TankHealingPerk}, {@link TankTotemPerk})
 * read their rank and apply these numbers.
 *
 * <p>Curves from the perks review (2026-10-27): Totem shrinks by a fixed share per point, so it keeps improving and never reaches zero.
 * Healing (retuned 2026-11-30) waits 60 s at rank 1, 5 s at rank 10, 1 s at rank 20, then 7.5% less per
 * point; once the wait would reach half a second the heal doubles and the wait doubles back, so it
 * never heals every tick ({@link #healStep}). Armour is a flat +2 per point. Stack Soups (2026-11-28)
 * replaced the Hunger perk in the same slot: +2 soups per stack per point.</p>
 */
public final class TankPerks {

    /** Tier 2: +{@value #ARMOUR_PER_RANK} armour points per rank. */
    public static final String ARMOUR = "armour";
    /**
     * Tier 2 Stack Soups: soups stack {@value #SOUP_STACK_PER_RANK} higher per rank. The id is still
     * {@code hunger}, the perk it replaced, so points already spent there carry over.
     */
    public static final String STACK_SOUPS = "hunger";
    /** Tier 3: half a heart every 60 s at rank 1, faster per point, then bigger heals ({@link #healStep}). */
    public static final String HEALING = "healing";
    /** Tier 3: a totem pop without the item, on a {@value #TOTEM_BASE_MINUTES} × {@value #TOTEM_KEEP_PER_RANK}^rank minute cooldown. */
    public static final String TOTEM = "totem";

    static final int TICKS_PER_SECOND = 20;

    static final double ARMOUR_PER_RANK = 2.0;

    static final int SOUP_STACK_PER_RANK = 2;

    /** The wait at rank 1, {@value #HEAL_MID_RANK} and {@value #HEAL_LATE_RANK}; geometric between them. */
    static final double HEAL_BASE_SECONDS = 60.0;
    static final int HEAL_MID_RANK = 10;
    static final double HEAL_MID_SECONDS = 5.0;
    static final int HEAL_LATE_RANK = 20;
    static final double HEAL_LATE_SECONDS = 1.0;
    /** Past rank {@value #HEAL_LATE_RANK}, each point keeps this share of the wait (7.5% faster). */
    static final double HEAL_LATE_KEEP_PER_RANK = 0.925;
    /** A wait at or under this doubles the heal and the wait instead (10 ticks: never every tick). */
    static final double HEAL_MIN_SECONDS = 0.5;
    /** Half a heart: the heal before any doubling. */
    static final float HEAL_AMOUNT = 1.0F;
    /** Doublings stop here (2^30 half hearts), so absurd ranks stay finite. */
    private static final int HEAL_MAX_DOUBLINGS = 30;

    static final double TOTEM_BASE_MINUTES = 30.0;
    static final double TOTEM_KEEP_PER_RANK = 0.93;

    private TankPerks() {}

    /** Marks the built Tank perks, wires Armour's re-apply and registers the menu stats. */
    public static void declare() {
        BuiltPerks.markBuilt(ARMOUR, STACK_SOUPS, HEALING, TOTEM);
        PerkEffects.register(new TankArmourPerk());
        PerkEffects.register(new SoupStacking());
        PerkStats.register(ARMOUR, "armour", r -> PerkStats.plus(armourBonus(r), Unit.ARMOUR));
        PerkStats.register(STACK_SOUPS, "stack", r -> PerkStats.num(soupStackSize(r), Unit.PLAIN));
        // "Heals ½♥ every Ns" while the heal is half a heart; "Heals N♥" + "Every Ns" once it has doubled.
        PerkStats.register(HEALING, "heals_every", r -> healStep(Math.max(1, r)).doubled()
                ? null : PerkStats.num(healIntervalSeconds(Math.max(1, r)), Unit.SECONDS));
        PerkStats.register(HEALING, "heals", r -> healStep(Math.max(1, r)).doubled()
                ? PerkStats.num(healAmount(Math.max(1, r)), Unit.HEARTS) : null);
        PerkStats.register(HEALING, "every", r -> healStep(Math.max(1, r)).doubled()
                ? PerkStats.num(healIntervalSeconds(Math.max(1, r)), Unit.SECONDS) : null);
        PerkStats.register(TOTEM, "cooldown", r -> PerkStats.num(totemCooldownMinutes(r), Unit.MINUTES));
    }

    /** Flat armour points added to the player for {@code rank}; 0 at rank 0. */
    public static double armourBonus(int rank) {
        if (rank <= 0) return 0.0;
        return ARMOUR_PER_RANK * rank;
    }

    /** Soup stack size at {@code rank}: vanilla 1 at rank 0, then 3, 5, 7, … up to the game's 99. */
    public static int soupStackSize(int rank) {
        long size = 1L + (long) SOUP_STACK_PER_RANK * Math.max(0, rank);
        return (int) Math.min(StackStamp.MAX_STACK, size);
    }

    /**
     * The stamp a soup stack of {@code count} gets at {@code rank}, when the item's own max is
     * {@code defaultMax}: never below either, never past 99.
     */
    public static int soupStamp(int rank, int count, int defaultMax) {
        int floor = Math.max(Math.max(1, defaultMax), Math.max(1, count));
        return Math.min(StackStamp.MAX_STACK, Math.max(soupStackSize(rank), floor));
    }

    /** One heal: {@code amount} hit points every {@code seconds}. {@code doubled}: more than half a heart. */
    public record HealStep(double seconds, float amount) {
        public boolean doubled() {
            return amount > HEAL_AMOUNT;
        }
    }

    /**
     * The wait before doubling: 60 s at rank 1, 5 s at 10, 1 s at 20 (geometric between those), then
     * 7.5% less per point. 0 when inactive.
     */
    static double baseHealSeconds(int rank) {
        if (rank <= 0) return 0.0;
        if (rank <= HEAL_MID_RANK) {
            return between(HEAL_BASE_SECONDS, HEAL_MID_SECONDS, rank - 1, HEAL_MID_RANK - 1);
        }
        if (rank <= HEAL_LATE_RANK) {
            return between(HEAL_MID_SECONDS, HEAL_LATE_SECONDS, rank - HEAL_MID_RANK, HEAL_LATE_RANK - HEAL_MID_RANK);
        }
        return HEAL_LATE_SECONDS * Math.pow(HEAL_LATE_KEEP_PER_RANK, rank - HEAL_LATE_RANK);
    }

    /** Geometric step {@code step} of {@code steps} from {@code from} to {@code to}. */
    private static double between(double from, double to, int step, int steps) {
        return from * Math.pow(to / from, (double) step / steps);
    }

    /**
     * The heal at {@code rank}: half a heart on {@link #baseHealSeconds}, except that while the wait is
     * {@value #HEAL_MIN_SECONDS} s or less the heal and the wait both double. Rank 25 heals half a heart
     * every 0.68 s, rank 30 one heart every 0.92 s, rank 40 two hearts every 0.84 s. Rank 0 gives a
     * zero wait and no heal.
     */
    public static HealStep healStep(int rank) {
        if (rank <= 0) return new HealStep(0.0, 0.0F);
        double seconds = baseHealSeconds(rank);
        float amount = HEAL_AMOUNT;
        for (int i = 0; i < HEAL_MAX_DOUBLINGS && seconds <= HEAL_MIN_SECONDS; i++) {
            seconds *= 2.0;
            amount *= 2.0F;
        }
        // Past the last doubling (rank ~290) the heal stops growing rather than the wait shrinking.
        if (seconds <= HEAL_MIN_SECONDS) seconds = HEAL_LATE_SECONDS;
        return new HealStep(seconds, amount);
    }

    /** Seconds between heals ({@link #healStep}); never under {@value #HEAL_MIN_SECONDS}; 0 when inactive. */
    public static double healIntervalSeconds(int rank) {
        return healStep(rank).seconds();
    }

    /** Hit points per heal ({@link #healStep}): 1 (half a heart) until the wait reaches half a second; 0 when inactive. */
    public static float healAmount(int rank) {
        return healStep(rank).amount();
    }

    /** {@link #healIntervalSeconds} in ticks, at least one; 0 when inactive. */
    static int healIntervalTicks(int rank) {
        if (rank <= 0) return 0;
        return Math.max(1, (int) Math.round(healIntervalSeconds(rank) * TICKS_PER_SECOND));
    }

    /** Totem cooldown in minutes: 27.9, 25.9, 24.1, … 14.5 at rank 10, shrinking on; 0 when inactive. */
    public static double totemCooldownMinutes(int rank) {
        if (rank <= 0) return 0.0;
        return TOTEM_BASE_MINUTES * Math.pow(TOTEM_KEEP_PER_RANK, rank);
    }

    /** {@link #totemCooldownMinutes} in ticks; 0 when inactive. */
    static long totemCooldownTicks(int rank) {
        return Math.round(totemCooldownMinutes(rank) * 60.0 * TICKS_PER_SECOND);
    }
}
