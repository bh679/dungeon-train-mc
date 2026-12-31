package games.brennan.dungeontrain.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * How a server treats the players on it: whether it uses the internet, whether it is an Adult or a Kid
 * server, and whether friends can hurt each other. Its own small file ({@code dungeontrain-multiplayer-server.toml}) so an
 * operator finds the answers in one place.
 *
 * <p>A dedicated server has nobody to show the consent card to, so {@code internet} and
 * {@code contentMode} are its answer to it. A singleplayer or LAN world never reads those two: there the host's own answers stand
 * ({@code event/ServerProfiles}). {@code friendlyFire} counts everywhere, a LAN world included.</p>
 */
public final class MultiplayerServerConfig {

    public static final boolean DEFAULT_INTERNET = true;
    public static final ContentMode DEFAULT_CONTENT_MODE = ContentMode.ADULT;
    public static final boolean DEFAULT_FRIENDLY_FIRE = false;

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue INTERNET;
    private static final ModConfigSpec.EnumValue<ContentMode> CONTENT_MODE;
    private static final ModConfigSpec.BooleanValue FRIENDLY_FIRE;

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
        FRIENDLY_FIRE = b
                .comment("Whether players can hurt each other, and each other's pets and summoned mobs.",
                        "false: friends can't hurt friends. true: they can. Also read when you open a world to LAN.",
                        "On a dedicated server, pvp=false in server.properties still stops players hurting players.")
                .define("friendlyFire", DEFAULT_FRIENDLY_FIRE);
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

    /** Whether players can hurt each other and each other's mobs. The default until the config has loaded. */
    public static boolean friendlyFire() {
        return SPEC.isLoaded() ? FRIENDLY_FIRE.get() : DEFAULT_FRIENDLY_FIRE;
    }
}
