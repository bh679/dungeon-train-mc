package games.brennan.dungeontrain.ship;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import net.minecraft.server.level.ServerLevel;

import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Deletes a level's train carriages and pumps Sable's container until it has let go of them, so a
 * server about to stop is not left holding their plot chunks (Sable issue 679: vanilla's
 * {@code stopServer} wait loop then never ends, and "Saving world" hangs).
 *
 * <p>Shared by the two places that drain: the client's leave, before it disconnects
 * ({@code client/DeathScreenLayoutHandler}), and {@code event/ShipShutdownEvents} on every server
 * stop. Both used to pump for a fixed second, per level, whether or not anything was left to drain,
 * which held the server thread for 4 s on a four-dimension world. The pump now ends
 * {@link #SETTLE_TICKS} container ticks after the last removed sub-level is gone, with the old
 * second as its cap. Server thread only.</p>
 */
public final class TrainSubLevelDrain {

    /** The longest one level's pump may run: what every drain used to take. */
    public static final long CAP_NANOS = 1_000_000_000L;
    /** Container ticks to keep pumping after the last removed sub-level has left the container. */
    static final int SETTLE_TICKS = 5;

    /** What one level's drain did. */
    public record Result(int deleted, int ticks, long elapsedMs, boolean drained) {
        static final Result NOTHING = new Result(0, 0, 0L, true);
    }

    private TrainSubLevelDrain() {}

    /** Delete every train carriage in {@code level}, then pump until Sable has dropped them. */
    public static Result drain(ServerLevel level) {
        Shipyard shipyard = Shipyards.of(level);
        int deleted = 0;
        for (ManagedShip ship : shipyard.findAll()) {
            if (ship.getKinematicDriver() instanceof TrainTransformProvider) {
                shipyard.delete(ship);
                deleted++;
            }
        }
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return new Result(deleted, 0, 0L, true);
        // Nothing deleted here and nothing already on its way out: no pump. A level with removed
        // sub-levels still queued (deleted by an earlier drain) is pumped like any other.
        if (deleted == 0 && !anyRemoved(container)) return new Result(0, 0, 0L, true);

        long start = System.nanoTime();
        Pump pump = pump(() -> anyRemoved(container), container::tick, System::nanoTime, CAP_NANOS);
        return new Result(deleted, pump.ticks(), (System.nanoTime() - start) / 1_000_000, pump.drained());
    }

    record Pump(int ticks, boolean drained) {}

    /**
     * The pump loop, free of Sable types so it can be unit tested: tick until {@code pending} has been
     * false for {@link #SETTLE_TICKS} ticks in a row, or {@code capNanos} has passed.
     */
    static Pump pump(BooleanSupplier pending, Runnable tick, LongSupplier nanoTime, long capNanos) {
        long deadline = nanoTime.getAsLong() + capNanos;
        int ticks = 0;
        int settled = 0;
        while (nanoTime.getAsLong() < deadline) {
            tick.run();
            ticks++;
            settled = pending.getAsBoolean() ? 0 : settled + 1;
            if (settled >= SETTLE_TICKS) return new Pump(ticks, true);
            Thread.yield();
        }
        return new Pump(ticks, false);
    }

    private static boolean anyRemoved(ServerSubLevelContainer container) {
        for (SubLevel sub : container.getAllSubLevels()) {
            if (sub instanceof ServerSubLevel server && server.isRemoved()) return true;
        }
        return false;
    }
}
