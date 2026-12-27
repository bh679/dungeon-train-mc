package games.brennan.dungeontrain.player;

import com.mojang.authlib.GameProfile;
import games.brennan.dungeontrain.nap.NapGuests;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;

/**
 * The one rule for whose run a world is: does this player's death (or new run, or tribute room exit)
 * end the world, or do they carry on in it like anyone else?
 *
 * <p>Singleplayer was built on "death is a new world". That only holds while the host is alone. With
 * anyone else on the world the host is one player among several: they respawn on the train as a guest
 * does, and the world stays up. A dedicated server never ends its world.</p>
 *
 * <p>What multiplayer death should become (a party wipe, revives, checkpoints, a shared tribute room,
 * regenerating the world) is deliberately undecided. Every caller that used to ask "is this my own
 * world?" before ending it asks here instead, so that decision is a change to this class alone.</p>
 */
public final class SharedRun {

    private SharedRun() {}

    /**
     * Is anyone but one player on this world right now? More than one player online, or an open network
     * connection that is still logging in ({@link NapGuests#othersConnected}), whom the player count
     * does not include yet.
     */
    public static boolean othersHere(@Nullable MinecraftServer server) {
        if (server == null) return false;
        return othersHere(server.getPlayerCount(), NapGuests.othersConnected(server));
    }

    /** Would {@code player}'s run ending take the world with it? Only the owner of an integrated server, alone on it. */
    public static boolean endsWorld(@Nullable MinecraftServer server, @Nullable ServerPlayer player) {
        return player != null && endsWorld(server, player.getGameProfile());
    }

    /** As above, by profile: the client asks about its own player without holding the server's copy of it. */
    public static boolean endsWorld(@Nullable MinecraftServer server, @Nullable GameProfile profile) {
        if (server == null || profile == null) return false;
        return endsWorld(server.isSingleplayer(), server.isSingleplayerOwner(profile), othersHere(server));
    }

    /**
     * Is this life a shared one as of now? Every life on a dedicated server, and any life while someone
     * else is on the world. Latched per life by {@code event/SharedLifeEvents}.
     */
    public static boolean sharedNow(@Nullable MinecraftServer server) {
        return server != null && sharedNow(server.isDedicatedServer(), othersHere(server));
    }

    /** The pure rules, for tests. */
    static boolean othersHere(int playerCount, boolean remoteConnectionOpen) {
        return playerCount > 1 || remoteConnectionOpen;
    }

    static boolean endsWorld(boolean integratedServer, boolean owner, boolean othersHere) {
        return integratedServer && owner && !othersHere;
    }

    static boolean sharedNow(boolean dedicatedServer, boolean othersHere) {
        return dedicatedServer || othersHere;
    }
}
