package games.brennan.dungeontrain.building;

import games.brennan.dungeontrain.worldgen.TrainPhase;

import java.util.regex.Pattern;

/**
 * A tab of buildings in the editor and the bands its buildings may start in.
 *
 * @param id       stable key buildings point at ({@code ruins}); never shown
 * @param name     what the tab says ({@code Ruins})
 * @param bandMask {@link TrainPhase#bit()} of every band its buildings may start in; only
 *                 {@link BuildingCategorySettings#HOSTABLE} bands are ever set
 */
public record BuildingCategory(String id, String name, int bandMask) {

    /** A category id: the same rule building names use. */
    public static final Pattern ID = Pattern.compile("^[a-z0-9_]{1,32}$");

    /** Longest tab name. */
    public static final int MAX_NAME_LENGTH = 24;

    public BuildingCategory {
        if (id == null || !ID.matcher(id).matches()) throw new IllegalArgumentException("Bad category id: " + id);
        name = cleanName(name, id);
        bandMask &= BuildingCategorySettings.HOSTABLE_MASK;
    }

    /** True when its buildings may start in {@code band}. */
    public boolean uses(TrainPhase band) {
        return band != null && (bandMask & band.bit()) != 0;
    }

    /** This category with {@code band} turned {@code on} or off. */
    public BuildingCategory withBand(TrainPhase band, boolean on) {
        int bit = band.bit();
        return new BuildingCategory(id, name, on ? bandMask | bit : bandMask & ~bit);
    }

    /** This category called {@code newName}. */
    public BuildingCategory withName(String newName) {
        return new BuildingCategory(id, newName, bandMask);
    }

    /** {@code raw} trimmed and capped, or {@code fallback} when blank. */
    static String cleanName(String raw, String fallback) {
        String n = raw == null ? "" : raw.strip();
        if (n.isEmpty()) n = fallback;
        return n.length() > MAX_NAME_LENGTH ? n.substring(0, MAX_NAME_LENGTH) : n;
    }

    /** An id made from a display name: lower-cased, non-alphanumerics to {@code _}, capped. Empty when nothing is left. */
    public static String idFrom(String name) {
        if (name == null) return "";
        String s = name.strip().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
        s = s.replaceAll("^_+|_+$", "");
        return s.length() > 32 ? s.substring(0, 32) : s;
    }
}
