package games.brennan.dungeontrain.config;

import games.brennan.dungeontrain.cheat.LiveKickRule;
import games.brennan.dungeontrain.cheat.ServerPlayMode;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * How a server treats the players on it: whether it uses the internet, whether it is an Adult or a Kid
 * server, whether it is Live or Free Play, and whether friends can hurt each other. Its own small file ({@code dungeontrain-multiplayer-server.toml}) so an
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
    public static final ServerPlayMode DEFAULT_PLAY_MODE = ServerPlayMode.LIVE;
    public static final int DEFAULT_KICKS_BEFORE_BAN = 3;
    private static final int MAX_KICKS_BEFORE_BAN = 1000;

    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue INTERNET;
    private static final ModConfigSpec.EnumValue<ContentMode> CONTENT_MODE;
    private static final ModConfigSpec.BooleanValue FRIENDLY_FIRE;
    private static final ModConfigSpec.EnumValue<ServerPlayMode> PLAY_MODE;
    private static final ModConfigSpec.IntValue KICKS_BEFORE_BAN;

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
        PLAY_MODE = b
                .comment("Dedicated servers only. LIVE or FREE_PLAY. Restart the server after changing it.",
                        "LIVE: runs count, and cheats are not allowed. A player who tries one is warned first.",
                        "If they go ahead they are kicked and the cheat does not happen. A player with an",
                        "unapproved mod is kicked too. Cheat commands from the console are refused.",
                        "FREE_PLAY: everyone here is in Free Play. Cheats work and nobody is kicked.")
                .defineEnum("playMode", DEFAULT_PLAY_MODE);
        KICKS_BEFORE_BAN = b
                .comment("Live servers only. How many times a player is kicked for cheating before the next",
                        "one is a ban. 0: banned the first time. -1: never banned, only kicked.",
                        "Undo a ban with /pardon. Take kicks back with /dungeontrain server kicks reset <player>.")
                .defineInRange("kicksBeforeBan", DEFAULT_KICKS_BEFORE_BAN, LiveKickRule.NEVER_BAN, MAX_KICKS_BEFORE_BAN);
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

    /** What a dedicated server is set to. {@code cheat/LiveServer} reads it once, as the server starts. */
    public static ServerPlayMode playMode() {
        return SPEC.isLoaded() ? PLAY_MODE.get() : DEFAULT_PLAY_MODE;
    }

    /** Kicks before a ban on a Live server; {@link LiveKickRule#NEVER_BAN} for no bans. */
    public static int kicksBeforeBan() {
        return SPEC.isLoaded() ? KICKS_BEFORE_BAN.get() : DEFAULT_KICKS_BEFORE_BAN;
    }

    /** Whether players can hurt each other and each other's mobs. The default until the config has loaded. */
    public static boolean friendlyFire() {
        return SPEC.isLoaded() ? FRIENDLY_FIRE.get() : DEFAULT_FRIENDLY_FIRE;
    }
}
