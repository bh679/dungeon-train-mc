package games.brennan.dungeontrain.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * What a DEDICATED server is, for the players joining it: whether it uses the internet, and whether it
 * is an Adult or a Kid server. Its own small file ({@code dungeontrain-multiplayer-server.toml}) so an
 * operator finds both answers in one place.
 *
 * <p>A dedicated server has nobody to show the consent card to, so these two keys are its answer to it.
 * A singleplayer or LAN world never reads them: there the host's own answers stand
 * ({@code event/ServerProfiles}).</p>
 */
public final class MultiplayerServerConfig {

    public static final boolean DEFAULT_INTERNET = true;
    public static final ContentMode DEFAULT_CONTENT_MODE = ContentMode.ADULT;

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue INTERNET;
    private static final ModConfigSpec.EnumValue<ContentMode> CONTENT_MODE;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("server");
        INTERNET = b
                .comment("Dedicated servers only. Whether this server uses the internet for its players:",
                        "leaderboards, community content, reports to the developer, Discord posts.",
                        "true: a player whose own internet setting is off is asked to accept before joining.",
                        "false: the server sends nothing about its players, and nobody is asked. It still",
                        "downloads shared content (books, photos, rooms).")
                .define("internet", DEFAULT_INTERNET);
        CONTENT_MODE = b
                .comment("Dedicated servers only. Who this server is for: ADULT or KID.",
                        "Only players in the same mode can join. KID turns off lectern stories, shared",
                        "carriages and other players' rooms for the whole server.")
                .defineEnum("contentMode", DEFAULT_CONTENT_MODE);
        b.pop();
        SPEC = b.build();
    }

    private MultiplayerServerConfig() {}

    /** A dedicated server's own internet answer. The default until the config has loaded. */
    public static boolean internet() {
        return SPEC.isLoaded() ? INTERNET.get() : DEFAULT_INTERNET;
    }

    /** A dedicated server's mode. The default until the config has loaded. */
    public static ContentMode contentMode() {
        return SPEC.isLoaded() ? CONTENT_MODE.get() : DEFAULT_CONTENT_MODE;
    }
}
