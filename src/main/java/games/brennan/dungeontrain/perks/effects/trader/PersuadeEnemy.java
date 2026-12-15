package games.brennan.dungeontrain.perks.effects.trader;

import games.brennan.dungeontrain.perks.BuiltPerks;
import games.brennan.dungeontrain.perks.PerkStats;
import games.brennan.dungeontrain.perks.PerkStats.Unit;

/**
 * Trader tier 2 perk "Persuade Enemy": give a mob that is after you something it likes
 * ({@link PersuadeGifts}) and it leaves you alone for a while. More points make that longer; the more
 * health the mob has left, the shorter it is, so wearing it down first pays. The effect is in
 * {@link PersuadeEnemyEvents}.
 */
public final class PersuadeEnemy {

    public static final String ID = "persuade-enemy";

    /** Seconds a mob of {@link #REFERENCE_HEARTS} is distracted for before any points. Balancing knob. */
    static final double BASE_SECONDS = 10.0;
    /** Seconds each point adds for a mob of {@link #REFERENCE_HEARTS}. Balancing knob. */
    static final double SECONDS_PER_RANK = 5.0;
    /** The hearts at which the time is exactly base + points: a zombie's. */
    static final int REFERENCE_HEARTS = 10;
    /** The card's second example: a big mob, a ravager's hearts. */
    static final int BIG_MOB_HEARTS = 50;

    private static final float HEALTH_PER_HEART = 2.0F;
    private static final int TICKS_PER_SECOND = 20;

    private PersuadeEnemy() {}

    /** Marks Persuade Enemy built; its stats are how long a gift works on a small and a big mob. */
    public static void declare() {
        BuiltPerks.markBuilt(ID);
        registerStat(REFERENCE_HEARTS);
        registerStat(BIG_MOB_HEARTS);
    }

    private static void registerStat(int hearts) {
        PerkStats.register(ID, "distract_" + hearts,
            r -> PerkStats.num(Math.round(seconds(r, hearts * HEALTH_PER_HEART)), Unit.SECONDS));
    }

    /** Seconds a gift distracts a mob with {@code health} hit points left; 0 without the perk. */
    public static double seconds(int rank, float health) {
        if (rank <= 0) return 0.0;
        double hearts = Math.max(1.0F, health) / HEALTH_PER_HEART;
        return (BASE_SECONDS + SECONDS_PER_RANK * rank) * Math.sqrt(REFERENCE_HEARTS / hearts);
    }

    /** {@link #seconds} in game ticks. */
    public static long ticks(int rank, float health) {
        return Math.round(seconds(rank, health) * TICKS_PER_SECOND);
    }
}
