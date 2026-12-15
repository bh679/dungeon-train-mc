package games.brennan.dungeontrain.perks.effects.warlock;

import games.brennan.dungeontrain.perks.BuiltPerks;
import games.brennan.dungeontrain.perks.PerkStats;
import games.brennan.dungeontrain.perks.PerkStats.Unit;
import net.minecraft.resources.ResourceLocation;

/**
 * The Warlock's perks: ids and the pure maths behind them (designed with Brennan, 2026-11-26; see
 * {@code docs/design/perks-unbuilt-designs.md}). Rank is the perk's active points this life; every
 * method returns the "off" value at rank 0. Health is in hit points, two to a heart.
 */
public final class WarlockPerks {

    /** Tier 1: thrown snowballs, eggs, wind charges and the items {@link ThrowKind} adds hurt and hinder. */
    public static final String THROWABLES = "throwables";
    /** Tier 2: call a player or a PlayerMob met this life to you. */
    public static final String TELEPORT_PLAYER = "teleport-player";
    /** Tier 3, "Sacrificial Lightning": look at a mob and attack with an empty hand to strike it with lightning, paid in health. */
    public static final String SUMMON_LIGHTNING = "summon-lightning";
    /** Tier 3: sneak and right-click a hostile mob with an empty hand to turn it to your side for a while. */
    public static final String CONVERT_MOB = "convert-mob";

    static final double THROW_EFFECT_SECONDS = 2.0;
    /** A thrown fire charge's blast at 1 point (a ghast's small fireball), and what each step adds. */
    static final float MIN_BLAST = 1.0f, BLAST_STEP = 0.5f;
    /** An egg's chicken chance at 1 point is this over the health left (20% on a full zombie)... */
    static final double EGG_CHANCE_HEALTH = 400.0;
    /** ...and each point past the first adds this much of it. */
    static final double EGG_CHANCE_PER_POINT = 0.1;
    /** The health the menu's chicken chance is shown against: a full zombie. */
    public static final float EGG_CHANCE_SHOWN_HEALTH = 20f;
    /** Health left, in hit points, per point at which a pearl swaps its thrower with the mob it hit: 2♥. */
    static final float PEARL_SWAP_HEALTH_PER_POINT = 4f;
    /** How much further a throw goes per point, as a share of its vanilla distance. */
    static final double THROW_RANGE_PER_POINT = 0.1;
    /** Throw speed for a distance, under a thrown item's gravity and drag: speed = distance to this power. */
    static final double THROW_SPEED_EXPONENT = 0.65;
    static final int TELEPORT_COOLDOWN_SECONDS = 300;
    static final double COOLDOWN_FALLOFF = 0.9;
    static final double CONVERT_SECONDS = 15.0;
    static final double CONVERT_COOLDOWN_SECONDS = 120.0;
    /** Convert Mob's cooldown closes in on this with points but never reaches it. */
    static final double CONVERT_COOLDOWN_MIN_SECONDS = 20.0;
    /** Max health a converted mob gains per point, as a share of its base. */
    static final double CONVERT_HEALTH_PER_RANK = 0.2;
    /** The thinnest a bolt is drawn, against a vanilla one. */
    static final double MIN_BOLT_THICKNESS = 0.25;
    /** How far Summon Lightning reaches, in blocks. */
    public static final double LIGHTNING_RANGE = 32.0;
    /** How far a converted mob looks for hostiles to fight, in blocks. */
    public static final double CONVERT_FIGHT_RANGE = 16.0;

    /**
     * Summon Lightning's ladder as Brennan set it, points 1 to 25: bolt damage and health cost, in hit
     * points. From 26 on, the cost drops ½♥ at double the last gap (49, 97, 193 ...) and the damage
     * climbs 1♥ a point, holding on each point the cost drops, as the table does.
     */
    private static final int[] LIGHTNING_DAMAGE = {
        10, 11, 11, 12, 12, 13, 14, 14, 15, 16, 18, 20, 20, 21, 23, 24, 26, 28, 30, 32, 34, 36, 38, 40, 40};
    private static final int[] LIGHTNING_COST = {
        8, 8, 7, 7, 6, 6, 6, 5, 5, 5, 5, 5, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 4, 3};
    /** The table's last cost drop (point 25) and the gap before it (13 to 25). */
    private static final int LAST_TABLE_DROP = 25, LAST_TABLE_GAP = 12;

    private WarlockPerks() {}

    /** Marks the built Warlock perks and registers their menu stats. */
    public static void declare() {
        BuiltPerks.markBuilt(THROWABLES, TELEPORT_PLAYER, SUMMON_LIGHTNING, CONVERT_MOB);
        PerkStats.registerStepped(THROWABLES, "damage", r -> PerkStats.num(throwDamage(r), Unit.HEARTS));
        PerkStats.register(THROWABLES, "duration", r -> PerkStats.num(throwEffectTicks(r) / 20.0, Unit.SECONDS));
        PerkStats.registerStepped(THROWABLES, "blast", r -> PerkStats.num(throwBlastPower(r), Unit.PLAIN));
        PerkStats.register(THROWABLES, "egg_chance",
            r -> PerkStats.num(eggChancePercent(r, EGG_CHANCE_SHOWN_HEALTH), Unit.PERCENT));
        PerkStats.register(THROWABLES, "pearl_swap", r -> PerkStats.num(pearlSwapHealth(r), Unit.HEARTS));
        PerkStats.register(THROWABLES, "throw_range", r -> PerkStats.plus(throwRangeBonus(r) * 100.0, Unit.PERCENT));
        // the order the Throws screen shows them in (client/perks/ThrowablesPane)
        PerkStats.registerIcons(THROWABLES, item("snowball"), item("egg"), item("wind_charge"), item("slime_ball"),
            item("clay_ball"), item("nether_brick"), item("fire_charge"), item("magma_cream"), item("wither_skeleton_skull"),
            item("ender_pearl"));
        PerkStats.registerStatIcon(THROWABLES, "damage", item("iron_sword"));
        PerkStats.registerStatIcon(THROWABLES, "duration", item("clock"));
        PerkStats.registerStatIcon(THROWABLES, "blast", item("tnt"));
        PerkStats.registerStatIcon(THROWABLES, "egg_chance", item("egg"));
        PerkStats.registerStatIcon(THROWABLES, "pearl_swap", item("ender_pearl"));
        PerkStats.registerStatIcon(THROWABLES, "throw_range", item("arrow"));
        PerkStats.register(TELEPORT_PLAYER, "cooldown", r -> PerkStats.num(teleportCooldownTicks(r) / 20.0, Unit.SECONDS));
        PerkStats.register(SUMMON_LIGHTNING, "damage", r -> PerkStats.num(lightningDamage(r), Unit.HEARTS));
        PerkStats.registerStepped(SUMMON_LIGHTNING, "cost", r -> PerkStats.num(lightningCost(r), Unit.HEARTS));
        PerkStats.registerStepped(SUMMON_LIGHTNING, "cost_chance", r -> lightningCostPercent(r) >= 100.0 ? null
            : PerkStats.num(lightningCostPercent(r), Unit.PERCENT));
        PerkStats.register(CONVERT_MOB, "duration", r -> PerkStats.num(convertTicks(r) / 20.0, Unit.SECONDS));
        PerkStats.register(CONVERT_MOB, "health", r -> PerkStats.plus(convertHealthBonus(r) * 100.0, Unit.PERCENT));
        PerkStats.register(CONVERT_MOB, "cooldown", r -> PerkStats.num(convertCooldownTicks(r) / 20.0, Unit.SECONDS));
    }

    private static ResourceLocation item(String path) {
        return ResourceLocation.withDefaultNamespace(path);
    }

    /** Vanilla's own damage for a player's wind charge, in hit points, on top of {@link #throwDamage}. */
    public static final float WIND_CHARGE_DAMAGE = 1.0f;

    // ---- Throwables -----------------------------------------------------------------------------

    /** How many triangular numbers (1, 3, 6, 10, 15 ...) are at or below {@code rank}. */
    static int triangularSteps(int rank) {
        int k = 0;
        while ((long) (k + 1) * (k + 2) / 2 <= rank) k++;
        return k;
    }

    /** Hit points a throw does per triangular step: 2♥. */
    static final float THROW_DAMAGE_PER_STEP = 4f;

    /** Throw damage in hit points: 2♥ at 1 point, 2♥ more at 3, 6, 10, 15, 21 ... */
    public static float throwDamage(int rank) {
        return rank <= 0 ? 0f : THROW_DAMAGE_PER_STEP * triangularSteps(rank);
    }

    /** How long a throw's slow or frostbite lasts, in ticks: 2·√points seconds to one decimal. */
    public static int throwEffectTicks(int rank) {
        if (rank <= 0) return 0;
        return (int) Math.round(oneDecimal(THROW_EFFECT_SECONDS * Math.sqrt(rank)) * 20.0);
    }

    /** A thrown fire charge's explosion power: 1, then ½ more at 3, 6, 10, 15 ... points, with no cap (TNT's 4 at 28). */
    public static float throwBlastPower(int rank) {
        if (rank <= 0) return 0f;
        return MIN_BLAST + BLAST_STEP * (triangularSteps(rank) - 1);
    }


    /**
     * The chance, in percent, that an egg turns what it hit into a chicken: 400 over the health it has
     * left after the hit, raised by a tenth of itself per point past the first, up to 100.
     */
    public static double eggChancePercent(int rank, float healthLeft) {
        if (rank <= 0) return 0.0;
        if (healthLeft <= 0f) return 100.0;
        double chance = EGG_CHANCE_HEALTH / healthLeft * (1.0 + EGG_CHANCE_PER_POINT * (rank - 1));
        return Math.min(100.0, chance);
    }

    /** The most health, in hit points, a mob can have left for a pearl to swap places with it: 2♥ a point. */
    public static float pearlSwapHealth(int rank) {
        return rank <= 0 ? 0f : PEARL_SWAP_HEALTH_PER_POINT * rank;
    }

    /** Whether a pearl swaps its thrower with a mob that has {@code health} hit points left. */
    static boolean pearlSwaps(int rank, float health) {
        return rank > 0 && health > 0f && health <= pearlSwapHealth(rank);
    }

    /** How much further throws go, as a share of their vanilla distance: a tenth a point. */
    public static double throwRangeBonus(int rank) {
        return rank <= 0 ? 0.0 : THROW_RANGE_PER_POINT * rank;
    }

    /** What to multiply a throw's speed by to reach {@link #throwRangeBonus} further. */
    public static float throwSpeedFactor(int rank) {
        return (float) Math.pow(1.0 + throwRangeBonus(rank), THROW_SPEED_EXPONENT);
    }

    /** How long a thrown wither skeleton skull withers, in ticks: as the Wither's own skulls on Normal. */
    static final int SKULL_WITHER_TICKS = 200;

    /** How near, in blocks, something must be for a blinded mob to go after it. */
    public static final double BLIND_REACH = 3.0;

    /** Whether a blinded mob can go after something {@code distanceSqr} (blocks, squared) from its body. */
    static boolean blindCanTarget(double distanceSqr) {
        return distanceSqr <= BLIND_REACH * BLIND_REACH;
    }

    /** What a thrower with the perk can throw. All but snowballs, eggs and wind charges are new throws. */
    public enum ThrowKind { SNOWBALL, SLIMEBALL, MAGMA_CREAM, FIRE_CHARGE, EGG, WIND_CHARGE, CLAY_BALL, NETHER_BRICK, WITHER_SKULL }

    /** What a throw does to what it hits, on top of {@link #throwDamage}. */
    public enum ThrowEffect {
        /** Slowness I and fully frozen (vanilla freeze damage) for the time. */
        FREEZE,
        /** Slowness II for the time. */
        SLOW,
        /** Set alight for the time. */
        IGNITE,
        /** An explosion of {@link ThrowOutcome#blastPower} where it lands; breaks blocks. */
        EXPLODE,
        /** On a chance from the health left: a mob becomes a baby chicken, a player a chicken, for the time. */
        CHICKEN,
        /** Vanilla's push only. */
        PUSH,
        /** Mining Fatigue II for the time. */
        FATIGUE,
        /** Blindness for the time; a mob can't go after anything beyond {@link #BLIND_REACH}. */
        BLIND,
        /** {@link #EXPLODE}, and Wither II on everything the blast reaches. */
        WITHER_BLAST
    }

    /**
     * Everything a throw of {@code kind} does at {@code rank} points, in one place: the effect, its time
     * in ticks (0 when it has none), its potion effect's level (0 none, 1 is I) and blast power.
     */
    public record ThrowOutcome(ThrowEffect effect, float damageHp, int ticks, int level, float blastPower) {}

    public static ThrowOutcome throwOutcome(ThrowKind kind, int rank) {
        float damage = throwDamage(rank);
        int ticks = throwEffectTicks(rank);
        return switch (kind) {
            case SNOWBALL -> new ThrowOutcome(ThrowEffect.FREEZE, damage, ticks, 1, 0f);
            case SLIMEBALL -> new ThrowOutcome(ThrowEffect.SLOW, damage, ticks, 2, 0f);
            case MAGMA_CREAM -> new ThrowOutcome(ThrowEffect.IGNITE, damage, ticks, 0, 0f);
            case FIRE_CHARGE -> new ThrowOutcome(ThrowEffect.EXPLODE, damage, 0, 0, throwBlastPower(rank));
            case EGG -> new ThrowOutcome(ThrowEffect.CHICKEN, damage, ticks, 0, 0f);
            case WIND_CHARGE -> new ThrowOutcome(ThrowEffect.PUSH, damage, 0, 0, 0f);
            case CLAY_BALL -> new ThrowOutcome(ThrowEffect.FATIGUE, damage, ticks, 2, 0f);
            case NETHER_BRICK -> new ThrowOutcome(ThrowEffect.BLIND, damage, ticks, 1, 0f);
            case WITHER_SKULL -> new ThrowOutcome(ThrowEffect.WITHER_BLAST, damage, SKULL_WITHER_TICKS, 2, throwBlastPower(rank));
        };
    }

    // ---- Teleport Player ------------------------------------------------------------------------

    /** Cooldown after a call, in ticks: 300 s, 10% less a point, whole seconds, never under 1 s. */
    public static int teleportCooldownTicks(int rank) {
        if (rank <= 0) return 0;
        long seconds = Math.round(TELEPORT_COOLDOWN_SECONDS * Math.pow(COOLDOWN_FALLOFF, rank - 1));
        return (int) Math.max(1, seconds) * 20;
    }

    /**
     * The chance, in percent, that a PlayerMob answers a call: always when it likes you (its reaction to
     * you is a greeting), otherwise 10% per point of its friendliness trait (0 to 10).
     */
    public static int playerMobAcceptPercent(boolean likesYou, int friendliness) {
        if (likesYou) return 100;
        return Math.max(0, Math.min(10, friendliness)) * 10;
    }

    // ---- Summon Lightning -----------------------------------------------------------------------

    /** The points past the table where the cost drops: 49, 97, 193 ... (the gap doubles each time). */
    static int costDropsPast(int rank) {
        int drops = 0;
        long gap = LAST_TABLE_GAP * 2L, at = LAST_TABLE_DROP + gap;
        while (at <= rank) {
            drops++;
            gap *= 2;
            at += gap;
        }
        return drops;
    }

    /** Bolt damage in hit points: Brennan's table to 25, then 1♥ a point, holding where the cost drops. */
    public static float lightningDamage(int rank) {
        if (rank <= 0) return 0f;
        if (rank <= LIGHTNING_DAMAGE.length) return LIGHTNING_DAMAGE[rank - 1];
        int past = rank - LIGHTNING_DAMAGE.length;
        return LIGHTNING_DAMAGE[LIGHTNING_DAMAGE.length - 1] + 2f * (past - costDropsPast(rank));
    }

    /** Health a cast costs, in hit points; never under ½♥, which past that turns into a chance. */
    public static float lightningCost(int rank) {
        if (rank <= 0) return 0f;
        if (rank <= LIGHTNING_COST.length) return LIGHTNING_COST[rank - 1];
        return Math.max(1, LIGHTNING_COST[LIGHTNING_COST.length - 1] - costDropsPast(rank));
    }

    /**
     * The chance, in percent, that a cast takes its cost: 100% until the cost reaches ½♥, then each
     * further drop halves it (50%, 25% ...).
     */
    public static double lightningCostPercent(int rank) {
        if (rank <= 0) return 0.0;
        if (rank <= LIGHTNING_COST.length) return 100.0;
        int pastHalf = costDropsPast(rank) - (LIGHTNING_COST[LIGHTNING_COST.length - 1] - 1);
        return pastHalf <= 0 ? 100.0 : 100.0 / Math.pow(2, pastHalf);
    }

    /**
     * How thick a Sacrificial Lightning bolt is against a vanilla one, by its damage in hit points: half at
     * 5♥, vanilla at 10♥, double at 40♥, and on, ever more slowly (1 + ½·log₂(hearts ÷ 10)).
     */
    public static float boltThickness(float damageHp) {
        double hearts = Math.max(1.0, damageHp / 2.0);
        return (float) Math.max(MIN_BOLT_THICKNESS, 1.0 + 0.5 * Math.log(hearts / 10.0) / Math.log(2.0));
    }

    /** How many bolts strike: one per 5♥ of damage up to 20♥ (4), then one more per 10♥; never fewer than 1. */
    public static int boltCount(float damageHp) {
        double hearts = damageHp / 2.0;
        if (hearts <= 20.0) return (int) Math.max(1, Math.floor(hearts / 5.0));
        return 4 + (int) Math.floor((hearts - 20.0) / 10.0);
    }

    /** How loud the thunder is: twice the bolt's thickness (a vanilla-thick bolt is heard 32 blocks off). */
    public static float thunderVolume(float damageHp) {
        return 2.0f * boltThickness(damageHp);
    }

    /** Whether a cast at {@code healthHp} could kill the caster: then it is just a punch. A chance cost never kills. */
    public static boolean tooWeakToCast(int rank, float healthHp) {
        return lightningCostPercent(rank) >= 100.0 && healthHp <= lightningCost(rank);
    }

    // ---- Convert Mob ----------------------------------------------------------------------------

    /** How long a converted mob fights for you, in ticks: 15·√points seconds to one decimal. */
    public static int convertTicks(int rank) {
        if (rank <= 0) return 0;
        return (int) Math.round(oneDecimal(CONVERT_SECONDS * Math.sqrt(rank)) * 20.0);
    }

    /** Extra max health a converted mob gets, as a share of its base: +20% a point. */
    public static double convertHealthBonus(int rank) {
        return rank <= 0 ? 0.0 : CONVERT_HEALTH_PER_RANK * rank;
    }

    /**
     * Cooldown after converting, in ticks: 120 s at 1 point, then the part above 20 s shrinks 10% a point,
     * so it eases towards 20 s without reaching it (to one decimal, never shown under 20.1 s).
     */
    public static int convertCooldownTicks(int rank) {
        if (rank <= 0) return 0;
        double above = (CONVERT_COOLDOWN_SECONDS - CONVERT_COOLDOWN_MIN_SECONDS) * Math.pow(COOLDOWN_FALLOFF, rank - 1);
        double seconds = Math.max(CONVERT_COOLDOWN_MIN_SECONDS + 0.1, oneDecimal(CONVERT_COOLDOWN_MIN_SECONDS + above));
        return (int) Math.round(seconds * 20.0);
    }

    static double oneDecimal(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
