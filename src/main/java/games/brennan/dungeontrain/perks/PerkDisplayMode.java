package games.brennan.dungeontrain.perks;

import java.util.Locale;
import java.util.Optional;

/**
 * How a cosmic apple shows the perks: the 2D menu ({@code client/perks/PerksScreen}), the 3D Engine Star
 * ({@link EngineStarPlacement}) or the sky constellation over the Cosmic Carpet
 * ({@link ConstellationWindowPlacement}). {@link #AUTO}, the default, takes turns between 3D and sky,
 * one life each. Chosen with {@code /perks <id>} ({@code command/PerkDisplayCommand}).
 */
public enum PerkDisplayMode {
    AUTO("auto"),
    TWO_D("2d"),
    THREE_D("3d"),
    SKY("sky");

    private final String id;

    PerkDisplayMode(String id) {
        this.id = id;
    }

    /** The word typed in the command and saved in the perk file. */
    public String id() {
        return id;
    }

    /** The mode named {@code id}, any case; empty for anything else. */
    public static Optional<PerkDisplayMode> parse(String id) {
        if (id == null) return Optional.empty();
        String want = id.trim().toLowerCase(Locale.ROOT);
        for (PerkDisplayMode mode : values()) {
            if (mode.id.equals(want)) return Optional.of(mode);
        }
        return Optional.empty();
    }

    /**
     * The view an apple uses: {@code setting} when the player picked one, else 3D for an even count of
     * ended lives (the first life is 3D) and sky for an odd one. Never {@link #AUTO}.
     */
    public static PerkDisplayMode resolve(PerkDisplayMode setting, int livesEnded) {
        if (setting != null && setting != AUTO) return setting;
        return Math.floorMod(livesEnded, 2) == 0 ? THREE_D : SKY;
    }
}
