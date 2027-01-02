package games.brennan.dungeontrain.combat;

/**
 * How much durability a mob's hit takes off a player's armour and shield. Vanilla wear grows
 * one-for-one with the hit, and deep mobs hit very hard, so past a 16-damage hit the wear keeps
 * growing but slower than the damage. Smaller hits are vanilla. Pure.
 */
public final class GearWearCurve {

    /** The hit, in damage, up to which wear stays vanilla. */
    static final double KNEE_HIT = 16.0;

    /** Vanilla takes a quarter of the hit off each armour piece. */
    static final double ARMOR_KNEE = KNEE_HIT / 4.0;

    /** Wear past the knee grows with the hit to this power; 1 is vanilla. */
    static final double POWER = 0.85;

    private GearWearCurve() {}

    /** Wear on one armour piece, given the vanilla wear; whole points, as armour wears in those. */
    public static float armorWear(float wear) {
        return wear <= ARMOR_KNEE ? wear : Math.round(soften(wear, ARMOR_KNEE));
    }

    /** Damage a shield is worn by, given the damage it blocked. */
    public static float shieldWear(float damage) {
        return (float) soften(damage, KNEE_HIT);
    }

    /** {@code x} up to {@code knee}, then {@code knee * (x / knee)^POWER}: no jump, always rising. */
    static double soften(double x, double knee) {
        return x <= knee ? x : knee * Math.pow(x / knee, POWER);
    }
}
