package games.brennan.dungeontrain.editor;

import java.util.Objects;

/**
 * The chance a loot pool gives an item at least once, for the loot (C) menu's % cell.
 *
 * <p>A roll picks {@code K} entries by weight, {@code K} uniform in the pool's fill range (the roller's
 * rules: {@link ContainerContentsPool#FILL_ALL} is the container's slot count, and a vault's Basic tier
 * never rolls fewer than one, as {@code VaultLoot#rollTiers} insists). An item whose rows weigh {@code p}
 * of the pool is missed by one roll with chance {@code avg over K of (1 - p)^K}. A vault's two tiers roll
 * independently, so the item is missed by the whole vault when both tiers miss it.</p>
 *
 * <p>Shulker contents are not looked into: a packed shulker is one item. Pure, so it is unit-tested.</p>
 */
public final class LootChance {

    private LootChance() {}

    /**
     * The chance {@code tier}'s roll gives row {@code index}'s item at least once, counting that row's own
     * weight only. 0 for an index outside the tier.
     */
    public static double tierChance(ContainerContentsPool pool, ContainerContentsPool.Tier tier, int index,
                                    int slots, boolean vault) {
        ContainerContentsPool t = pool.tier(tier);
        if (index < 0 || index >= t.size()) return 0.0;
        int total = t.totalWeight();
        if (total <= 0) return 0.0;
        double p = (double) t.entries().get(index).weight() / total;
        return 1.0 - miss(t, p, slots, vault && tier == ContainerContentsPool.Tier.BASIC);
    }

    /**
     * The chance the whole pool, both tiers on a vault, gives {@code entry}'s item at least once: every
     * row with the same {@link #key} counts, in either tier.
     */
    public static double allChance(ContainerContentsPool pool, ContainerContentsEntry entry, int slots,
                                   boolean vault) {
        String key = key(entry);
        double missAll = missOf(pool.tier(ContainerContentsPool.Tier.BASIC), key, slots, vault);
        if (vault && pool.best() != null) {
            missAll *= missOf(pool.tier(ContainerContentsPool.Tier.BEST), key, slots, false);
        }
        return 1.0 - missAll;
    }

    /** What makes two rows the same item: the id, and the potion or shulker contents if any. */
    static String key(ContainerContentsEntry e) {
        return e.itemId() + "#" + Objects.toString(e.potionId(), "") + "#" + Objects.toString(e.contents(), "");
    }

    private static double missOf(ContainerContentsPool tier, String key, int slots, boolean atLeastOne) {
        int total = tier.totalWeight();
        if (total <= 0) return 1.0;
        int w = 0;
        for (ContainerContentsEntry e : tier.entries()) if (key(e).equals(key)) w += e.weight();
        return miss(tier, (double) w / total, slots, atLeastOne);
    }

    /** The chance a roll of {@code tier} misses an item of weight share {@code p}, averaged over its K range. */
    private static double miss(ContainerContentsPool tier, double p, int slots, boolean atLeastOne) {
        int max = tier.fillMax() == ContainerContentsPool.FILL_ALL ? slots : Math.min(tier.fillMax(), slots);
        int min = Math.max(0, Math.min(tier.fillMin(), max));
        if (atLeastOne) {
            min = Math.max(1, min);
            max = Math.max(min, max);
        }
        if (max <= 0) return 1.0;
        double sum = 0;
        for (int k = min; k <= max; k++) sum += Math.pow(1.0 - p, k);
        return sum / (max - min + 1);
    }

    /** {@code chance} (0-1) as basis points (0-10000) for the wire. */
    public static int basisPoints(double chance) {
        return (int) Math.round(Math.max(0.0, Math.min(1.0, chance)) * 10_000);
    }
}
