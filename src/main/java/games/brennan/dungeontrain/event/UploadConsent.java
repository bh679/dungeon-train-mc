package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.config.DungeonTrainConfig;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * The one rule for whether this server may send anything about a player off the machine: the machine's
 * own internet answer AND that player's.
 *
 * <ul>
 *   <li><b>The machine</b> ({@link ServerProfiles#internet}): a dedicated server's {@code internet} key,
 *       or a singleplayer/LAN host's own stored answer. A LAN host who said no sends nothing about
 *       their guests either: it is their connection.</li>
 *   <li><b>The player</b> ({@link NetworkConsentMirror}): what their client said, unknown counting as
 *       no. A player who joined a server that uses the internet accepted that to get in (the join
 *       handshake), so there it is always yes; a guest of a LAN host is covered the same way.</li>
 * </ul>
 *
 * <p>Neither half stands in for the other. In particular "this is a dedicated server" is never by
 * itself a yes ({@code UploadConsentSourceTest} keeps that shortcut from coming back).</p>
 */
public final class UploadConsent {

    private UploadConsent() {}

    /** May anything about {@code player} leave this machine. */
    public static boolean allowed(ServerPlayer player) {
        if (player == null) return false;
        return allowed(ServerProfiles.internet(player.getServer()), NetworkConsentMirror.isGranted(player));
    }

    /** The rule itself. Pure. */
    static boolean allowed(boolean machineAnswer, boolean playerAnswer) {
        return machineAnswer && playerAnswer;
    }

    /** {@link #allowed} plus the operator's telemetry switch: the gate for {@code /telemetry/*} about a player. */
    public static boolean telemetry(ServerPlayer player) {
        return DungeonTrainConfig.isWorldInfoToRelay() && allowed(player);
    }

    /** The machine's answer alone, for the few sends that are about no particular player. */
    public static boolean machine(MinecraftServer server) {
        return ServerProfiles.internet(server);
    }

    /** {@link #machine} for the running server; no server, no. */
    public static boolean machine() {
        return machine(ServerLifecycleHooks.getCurrentServer());
    }
}
