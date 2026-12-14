package games.brennan.dungeontrain.perks;

import java.util.List;

/**
 * How a player's perks show among their effects (Options > Dungeon Train > Train > Perk effects):
 * the one Perks effect, one effect per perk, or one per perk until they hold {@link #COLLAPSE_AT},
 * then the one Perks effect.
 */
public final class PerkEffectsView {

    public static final String ONE = "one";
    public static final String EACH = "each";
    public static final String FEW = "few";
    /** The choices, in the options button's cycle order. */
    public static final List<String> IDS = List.of(ONE, EACH, FEW);
    /** What a player sees until they pick: one per perk until {@link #COLLAPSE_AT}. */
    public static final String DEFAULT = FEW;
    /** In {@link #FEW}, this many perks or more collapse into the one Perks effect. */
    public static final int COLLAPSE_AT = 4;

    private PerkEffectsView() {}

    /** Should each held perk show as its own effect, given the chosen view and how many perks are held? */
    public static boolean showEach(String view, int perksHeld) {
        if (EACH.equals(view)) return true;
        if (FEW.equals(view)) return perksHeld < COLLAPSE_AT;
        return false;
    }
}
