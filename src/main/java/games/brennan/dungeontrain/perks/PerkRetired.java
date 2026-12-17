package games.brennan.dungeontrain.perks;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Active points on a perk this build no longer has (a perk taken out of the tree) come back to the
 * player. Unlock levels need no such step: {@link PerkProfiles} keeps only known ids live and
 * {@link PerkTree#unlockCostOf(Map)} ignores the rest, so their Advancement Points return by themselves.
 */
public final class PerkRetired {

    private PerkRetired() {}

    /** The ranks still on known perks (in the order given), and the active points the dropped ranks cost. */
    public record Result(Map<String, Integer> kept, int refund) {
        public boolean changed() {
            return refund > 0;
        }
    }

    /**
     * Drops ranks on unknown ids. The refund is what those ranks added to this life's spend: the cost
     * of every rank held less the cost of the ranks kept, since each rank costs more than the last.
     */
    public static Result retire(Map<String, Integer> active, Predicate<String> known) {
        Map<String, Integer> kept = new LinkedHashMap<>();
        int all = 0;
        int keptRanks = 0;
        for (Map.Entry<String, Integer> e : active.entrySet()) {
            int ranks = Math.max(0, e.getValue() == null ? 0 : e.getValue());
            all += ranks;
            if (known.test(e.getKey())) {
                kept.put(e.getKey(), e.getValue());
                keptRanks += ranks;
            }
        }
        int refund = PerkRankCost.totalCost(all) - PerkRankCost.totalCost(keptRanks);
        return new Result(Collections.unmodifiableMap(kept), Math.max(0, refund));
    }

    /** {@link #retire} against the live registry. */
    static Result retire(Map<String, Integer> active) {
        PerkRegistry.bootstrap();
        return retire(active, PerkRegistry::isKnown);
    }
}
