package games.brennan.dungeontrain.building;

import java.util.Locale;

/**
 * How thickly buildings stand in a band: the share of the Lost City placement grid's starts a band keeps
 * ({@link BuildingCategorySettings#densityOf}). One step per band, shared by every category that uses it.
 *
 * <p>{@link #SPRINKLE} is the WWOO stretch's foretaste rate and {@link #CITY} the Lost City run's full rate,
 * so the defaults reproduce what generated before categories existed. In the Lost City band the step scales
 * the run's fade-in rather than replacing it.</p>
 */
public enum BuildingDensity {
    SPRINKLE(0.024D),
    SCATTERED(0.08D),
    VILLAGE(0.25D),
    TOWN(0.60D),
    CITY(1.0D);

    private final double share;

    BuildingDensity(double share) {
        this.share = share;
    }

    /** The share of grid starts kept, in {@code (0, 1]}. */
    public double share() {
        return share;
    }

    /** Lower-cased token, as commands and the JSON file write it. */
    public String token() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The step after this one, or this one at {@link #CITY}. */
    public BuildingDensity next() {
        return this == CITY ? CITY : values()[ordinal() + 1];
    }

    /** The step before this one, or this one at {@link #SPRINKLE}. */
    public BuildingDensity previous() {
        return this == SPRINKLE ? SPRINKLE : values()[ordinal() - 1];
    }

    /** Parse a {@link #token}; null when unknown. */
    public static BuildingDensity byToken(String token) {
        if (token == null) return null;
        String t = token.trim().toLowerCase(Locale.ROOT);
        for (BuildingDensity d : values()) {
            if (d.token().equals(t)) return d;
        }
        return null;
    }
}
