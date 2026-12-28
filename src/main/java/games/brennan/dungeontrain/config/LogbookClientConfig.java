package games.brennan.dungeontrain.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Whether the Logbook beside a Drifting Engine Block's screen is open, as the player last left it. */
public final class LogbookClientConfig {

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue OPEN;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("logbook");
        OPEN = b
            .comment("Show the Logbook beside the Drifting Engine Block's screen. Set by the book button on that screen.")
            .define("open", false);
        b.pop();
        SPEC = b.build();
    }

    private LogbookClientConfig() {}

    /** Closed until the config loads, as it is for a new player. */
    public static boolean open() { return SPEC.isLoaded() && OPEN.get(); }

    public static void setOpen(boolean value) {
        if (!SPEC.isLoaded() || OPEN.get() == value) return;
        OPEN.set(value);
        OPEN.save();
    }
}
