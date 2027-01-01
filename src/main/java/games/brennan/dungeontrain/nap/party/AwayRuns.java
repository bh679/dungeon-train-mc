package games.brennan.dungeontrain.nap.party;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.nap.CrashNapBuilder;
import games.brennan.dungeontrain.nap.NapGuests;
import games.brennan.dungeontrain.nap.NapSnapshot;
import games.brennan.dungeontrain.player.leave.LeftBodies;
import games.brennan.dungeontrain.worldgen.WorldGenCycle;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The runs of players who left a world that is about to be thrown away, read from its files. They are kept
 * with the host's save, and wake when each player next joins ({@link GuestArrivals}). A player whose body
 * still stands is safe; one whose body was killed still owes that death.
 */
public final class AwayRuns {

    private static final Logger LOGGER = LogUtils.getLogger();

    private AwayRuns() {}

    /** The world being closed, as {@link #collect} reads it. */
    public record World(Path dir, String levelId, UUID owner, String ownerName, String modVersion,
                        @Nullable WorldGenCycle cycle, double hostX, long nowMs) {}

    /**
     * {@code host} with every absent player's run added. Players in {@code online} are left out, and so are
     * those whose run is already kept or in their own game.
     *
     * @throws IOException when a player's file is there but can't be read: the world must not go
     */
    public static NapParty.Host collect(World world, NapParty.Host host, Set<UUID> online) throws IOException {
        Map<UUID, LeftBodies.Entry> bodies = LeftBodies.read(world.dir());
        Map<UUID, HeldRun> found = new HashMap<>();
        for (UUID player : NapGuests.savedPlayers(world.dir().resolve("playerdata"))) {
            if (player.equals(world.owner()) || online.contains(player) || host.held().containsKey(player)
                    || host.away().contains(player)) continue;
            HeldRun run = build(world, host, player, bodies.get(player));
            if (run != null) found.put(player, run);
        }
        NapParty.Host out = host;
        for (Map.Entry<UUID, HeldRun> e : found.entrySet()) out = out.holding(e.getKey(), e.getValue());
        if (!found.isEmpty()) LOGGER.info("[DungeonTrain] LAN run: {} absent player(s) kept with the host's save", found.size());
        return out;
    }

    /**
     * {@code nap}, built from a crashed world, carrying the run that world shared and everyone saved in it.
     * Unchanged for a world nobody ever joined.
     *
     * @throws IOException as {@link #collect}
     */
    public static NapSnapshot afterCrash(World world, NapSnapshot nap) throws IOException {
        NapParty.Host host = PartyRunData.readShared(world.dir());
        if (host == null && !NapGuests.othersSavedIn(world.dir(), world.owner())) return nap;
        return nap.withParty(collect(world, host == null ? NapParty.Host.begin() : host, Set.of()));
    }

    /** Null for a player with no life to keep: they were dead, or watching after a death. */
    @Nullable
    private static HeldRun build(World world, NapParty.Host host, UUID player, @Nullable LeftBodies.Entry body)
            throws IOException {
        CrashNapBuilder.Result result = CrashNapBuilder.buildGuest(world.dir(), world.levelId(), player,
            world.modVersion(), world.cycle(), world.hostX(), world.nowMs());
        if (result instanceof CrashNapBuilder.Refused refused) {
            if (CrashNapBuilder.NO_LIFE.equals(refused.why())) return null;
            throw new IOException("run of " + player + " could not be kept: " + refused.why());
        }
        CrashNapBuilder.Built built = (CrashNapBuilder.Built) result;
        NapSnapshot nap = RunSignature.sign(host.key(), player, built.nap().withoutWorld(),
                new NapParty.Guest(host.runId(), world.ownerName(), world.levelId()))
            .orElseThrow(() -> new IOException("run of " + player + " could not be signed"));
        boolean owed = body != null && body.state() == LeftBodies.State.KILLED;
        return new HeldRun(nap, built.slot(), owed, owed ? body.cause() : "", owed ? body.killer() : "");
    }
}
