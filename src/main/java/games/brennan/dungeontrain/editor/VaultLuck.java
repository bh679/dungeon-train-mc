package games.brennan.dungeontrain.editor;

import net.minecraft.util.RandomSource;

/**
 * What Luck and Bad Luck do to a vault's reward. Pure rules; {@code mixin/VaultServerMixin} rolls them.
 *
 * <p>Luck adds whole extra rolls on top of the reward, half a level at a time: each two levels give one
 * more roll of the Best tier. An odd level adds a roll that is Best or Basic on a coin flip; an even level
 * adds a 50% chance of one Basic roll.</p>
 *
 * <table>
 *   <tr><th>Luck</th><th>Extra rolls</th></tr>
 *   <tr><td>I</td><td>1 roll, Best or Basic</td></tr>
 *   <tr><td>II</td><td>1 Best, 50% of 1 Basic</td></tr>
 *   <tr><td>III</td><td>1 Best, 1 roll Best or Basic</td></tr>
 *   <tr><td>IV</td><td>2 Best, 50% of 1 Basic</td></tr>
 *   <tr><td>V+</td><td>2 Best, 1 roll Best or Basic</td></tr>
 * </table>
 *
 * <p>A vault with no Best tier counts each Best roll as a Basic roll. Bad Luck instead holds back part of
 * the reward's Basic items: a quarter with Bad Luck I, half with Bad Luck II and worse. The Best items are
 * never touched, and at least one item always stays, since vanilla refuses the key on an empty reward.</p>
 */
public final class VaultLuck {

    /** Quarters of the Basic items Bad Luck I and Bad Luck II-and-up hold back. */
    private static final int[] BAD_LUCK_QUARTERS = {1, 2};

    private VaultLuck() {}

    /** Extra rolls Luck adds: {@code best} of the Best tier, {@code basic} of the Basic tier. */
    public record Plan(int best, int basic) {
        public static final Plan NONE = new Plan(0, 0);

        public int total() {
            return best + basic;
        }

        /** This plan for a vault with no Best tier: every roll is Basic. */
        public Plan withoutBest() {
            return new Plan(0, best + basic);
        }
    }

    /**
     * The extra rolls for {@code luck}. {@code coin} settles the level's one chance: for an odd level whether
     * its last roll is Best (true) or Basic; for an even level whether the extra Basic roll happens.
     */
    public static Plan planFor(float luck, boolean coin) {
        int level = LuckyBonusRoller.levelOf(luck);
        if (level <= 0) return Plan.NONE;
        int best = level / 2;
        if (level % 2 == 1) return coin ? new Plan(best + 1, 0) : new Plan(best, 1);
        return new Plan(best, coin ? 1 : 0);
    }

    /**
     * How many of {@code basicCount} Basic items Bad Luck holds back from a reward of {@code totalCount}
     * items: a quarter (Bad Luck I) or half (Bad Luck II and worse) of them, a fraction rounding up as a
     * chance so the average is exact, and never the reward's last item. Zero without Bad Luck.
     */
    public static int basicLostFor(float luck, int basicCount, int totalCount, RandomSource random) {
        int level = LuckyBonusRoller.levelOf(luck);
        if (level >= 0 || basicCount <= 0 || totalCount <= 1) return 0;
        int quarters = BAD_LUCK_QUARTERS[Math.min(-level, BAD_LUCK_QUARTERS.length) - 1];
        int scaled = basicCount * quarters;
        int lost = scaled / 4 + (random.nextInt(4) < scaled % 4 ? 1 : 0);
        return Math.min(lost, Math.min(basicCount, totalCount - 1));
    }
}
