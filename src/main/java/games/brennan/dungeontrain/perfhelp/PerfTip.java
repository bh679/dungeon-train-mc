package games.brennan.dungeontrain.perfhelp;

import java.util.Locale;
import java.util.Optional;

/** A piece of performance advice, or a button on one, by name. The label is what Discord shows. */
public enum PerfTip {
    DH("Distant Horizons"),
    RENDER_DISTANCE("render distance"),
    SHADERS("shaders"),
    PHOTOS("ride photo size"),
    CARRIAGES("train length"),
    MEMORY("game memory"),
    UPDATE("update Dungeon Train"),
    FASTER_SKY("Faster sky"),
    /** "Leave it alone" / "No thanks": the player turned the advice down. */
    DECLINED("turned it down");

    private final String label;

    PerfTip(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The tip a {@code LagTips} id names; empty for one added there and not here. */
    public static Optional<PerfTip> byId(String id) {
        for (PerfTip t : values()) if (t.id().equals(id)) return Optional.of(t);
        return Optional.empty();
    }
}
