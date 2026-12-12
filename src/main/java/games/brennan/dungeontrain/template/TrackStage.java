package games.brennan.dungeontrain.template;

import games.brennan.dungeontrain.worldgen.TrainPhase;

import java.util.Locale;
import java.util.Optional;

/**
 * The <b>track stages</b>: the bands where tracks and tunnels change look, which the Track Stage
 * placeholder blocks ({@code trackstage_*}) resolve by. Not the carriage {@link Stage}s: a track
 * stage is chosen by the {@link TrainPhase} at the spot, the same split the track and tunnel
 * templates gate on ({@code nethertracks} / {@code darktunnel} in the Nether, {@code sculktracks} /
 * {@code sculktunnel} in the Deeper Dark, the rest everywhere else).
 */
public enum TrackStage {
    DEFAULT("default", "Default"),
    NETHER("nether", "Nether"),
    DEEPER_DARK("deeper_dark", "Deeper Dark");

    private final String id;
    private final String displayName;

    TrackStage(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    /** Store key and wire id. */
    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    /** The track stage a spot in {@code phase} belongs to; null ⇒ {@link #DEFAULT}. */
    public static TrackStage forPhase(TrainPhase phase) {
        if (phase == TrainPhase.NETHER) return NETHER;
        if (phase == TrainPhase.DEEPER_DARK) return DEEPER_DARK;
        return DEFAULT;
    }

    /** True when a template gated to {@code phase} is part of this band. */
    public boolean covers(TrainPhase phase) {
        return forPhase(phase) == this;
    }

    public static Optional<TrackStage> byId(String id) {
        if (id == null) return Optional.empty();
        String key = id.trim().toLowerCase(Locale.ROOT);
        for (TrackStage s : values()) {
            if (s.id.equals(key)) return Optional.of(s);
        }
        return Optional.empty();
    }
}
