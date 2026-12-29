package games.brennan.dungeontrain.trainperks;

/**
 * How likely each rarer perk apple is at a Diff-Level, with no last level: the price of perk ranks never
 * stops rising, so the odds never stop improving. The early levels follow the drawn curves
 * ({@link AppleTierCurve#BITE}, {@link AppleTierCurve#CORE}); past them a formula takes over with no jump.
 *
 * <p>Violet Cores climb towards 100% for ever. Celestial Bites are a growing share of the apples that are not
 * Violet Cores, so they rise to about 46% near level 350, then give way. Taken as shares of what is left, the
 * two can never pass 100% together.
 */
final class AppleOdds {

    /** Last level on the drawn Celestial Bite curve. */
    static final int BITE_CURVE_END = 100;
    /** Last level on the drawn Violet Core curve. */
    static final int CORE_CURVE_END = 150;
    /** Levels past its curve at which half of the remaining way to all Violet Cores is covered. */
    private static final double CORE_HALF_WAY = 700;
    /** Levels past its curve at which half of the plain share left at its end has turned into Bites. */
    private static final double BITE_HALF_WAY = 206;
    /** All apples, in per cent. */
    private static final double ALL = 100;

    private AppleOdds() {}

    /** Chance of a Violet Core at {@code level}, in per cent: rises for ever, never reaches 100. */
    static double core(int level) {
        if (level <= CORE_CURVE_END) return AppleTierCurve.CORE.at(level);
        double leftAtEnd = ALL - AppleTierCurve.CORE.at(CORE_CURVE_END);
        return ALL - leftAtEnd * fade(level - CORE_CURVE_END, CORE_HALF_WAY);
    }

    /** Chance of a Celestial Bite at {@code level}, in per cent. */
    static double bite(int level) {
        if (level <= BITE_CURVE_END) return AppleTierCurve.BITE.at(level);
        double shareAtEnd = AppleTierCurve.BITE.at(BITE_CURVE_END) / (ALL - core(BITE_CURVE_END));
        double share = 1 - (1 - shareAtEnd) * fade(level - BITE_CURVE_END, BITE_HALF_WAY);
        return (ALL - core(level)) * share;
    }

    /** 1 at the start, a half after {@code halfWay} levels, falling towards 0 for ever. */
    private static double fade(int levelsPast, double halfWay) {
        return halfWay / (halfWay + levelsPast);
    }
}
