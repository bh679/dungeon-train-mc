package games.brennan.dungeontrain.perfhelp;

/** A setting that costs frames, watched after a player was given performance advice. The label is what Discord shows. */
public enum PerfSetting {
    RENDER_DISTANCE("Render distance"),
    SIMULATION_DISTANCE("Simulation distance"),
    GRAPHICS("Graphics"),
    FRAME_CAP("Frame cap"),
    VSYNC("Vsync"),
    SHADERS("Shaders"),
    DH_MODE("Distant Horizons setting"),
    DH_DRAWING("Distant Horizons drawing"),
    DH_BUILDING("Distant Horizons building terrain"),
    DH_STEP("Distant Horizons lowered by"),
    RIDE_PHOTOS("Ride photos"),
    DEATH_RECORDING("Death recording"),
    CARRIAGES("Train length"),
    FASTER_SKY("Faster sky"),
    LIVE_FEED("Live Feed viewing"),
    STREAMING("Streaming"),
    STREAM_SIZE("Stream size"),
    GAME_MEMORY("Game memory"),
    VERSION("Dungeon Train version");

    private final String label;

    PerfSetting(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** What Dungeon Train moves by itself unless its Distant Horizons setting is ON. */
    public boolean movedByAuto() {
        return this == DH_DRAWING || this == DH_BUILDING || this == DH_STEP;
    }

    /** The relay's id for it. */
    public String id() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
