package games.brennan.dungeontrain.editor;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Who may change what a world's train is made of: the world's host, or an operator.
 *
 * <p>The templates, the loot prefabs and the custom-content choice belong to the whole server, so one
 * player's say reaches everybody on it. The host counts with cheats off, where they hold no permission
 * level at all: My Builds opens from the pause menu of an ordinary single-player world.</p>
 */
public final class EditorAuthority {

    /** What the editor's own edits ask for. */
    public static final int PERMISSION_LEVEL = 2;

    /** The one line a refused player reads. */
    public static final String REFUSED_KEY = "chat.dungeontrain.host_or_op_only";

    private EditorAuthority() {}

    /** The rule itself, from plain values. */
    static boolean allows(boolean host, boolean operator) {
        return host || operator;
    }

    /** Whether {@code player} may change this world's train content. False for null. */
    public static boolean canManage(ServerPlayer player) {
        if (player == null) return false;
        return allows(isHost(player), player.hasPermissions(PERMISSION_LEVEL));
    }

    /** As above for a command: the server console and command blocks carry their own permission level. */
    public static boolean canManage(CommandSourceStack source) {
        if (source == null) return false;
        ServerPlayer player = source.getPlayer();
        return allows(player != null && isHost(player), source.hasPermission(PERMISSION_LEVEL));
    }

    private static boolean isHost(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        return server != null && server.isSingleplayerOwner(player.getGameProfile());
    }
}
