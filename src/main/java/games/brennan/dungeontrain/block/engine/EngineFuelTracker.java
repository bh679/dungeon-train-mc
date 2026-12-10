package games.brennan.dungeontrain.block.engine;

import games.brennan.dungeontrain.train.SharedBuild;
import games.brennan.dungeontrain.train.SharedBuildBlockEntityEdits;
import games.brennan.dungeontrain.train.SharedCarriageLookup;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import games.brennan.dungeontrain.train.engine.EngineStamp;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Keeps a drifting build's live fuel in step with the coal in its Drifting Engine Blocks: the total of
 * every engine in it. The count travels to the relay with the build's next save, delta, heartbeat or
 * return, and the changed engine's cell is queued so the blob catches up too.
 */
public final class EngineFuelTracker {

    private EngineFuelTracker() {}

    /**
     * The engine at {@code pos} went from {@code before} to {@code coal}. Server thread only. A rise from cold
     * is credited to whoever is feeding it ({@link EngineFuelAdvancements}).
     */
    static void onEngineChanged(ServerLevel level, EngineBlockEntity engine, int before, int coal) {
        BlockPos pos = engine.getBlockPos();
        SharedBuild build = buildAt(level, pos);
        if (build == null || build.isCulled()) return;
        int total = EngineStamp.totalCoal(level, build, null);
        if (total < 0) total = coal;
        int buildBefore = EngineFuelAdvancements.buildBefore(build.fuel(), total, before, coal);
        if (build.fuel() != total) {
            build.setFuel(total);
            SharedBuildBlockEntityEdits.onBlockEntityEdited(level, pos);
        }
        EngineFuelAdvancements.onFuelled(level, engine, build, before, coal, buildBefore, total);
    }

    /**
     * The engine at {@code pos} is gone. The build keeps whatever its other engines hold; with none left
     * it has no fuel, so it retires when it leaves this world unless someone sets an engine back down. A
     * culled build is being torn down, not broken, and keeps the fuel it had.
     */
    static void onEngineRemoved(ServerLevel level, BlockPos pos) {
        SharedBuild build = buildAt(level, pos);
        if (build == null || build.isCulled()) return;
        build.setFuel(Math.max(0, EngineStamp.totalCoal(level, build, pos)));
    }

    /**
     * The build's fuel: its tracked count, or when that is unknown (-1) the coal in its engines now. Still -1
     * only when neither is known, which callers treat as fuelled rather than hold against the build.
     */
    public static int fuelOf(ServerLevel level, SharedBuild build) {
        int tracked = build.fuel();
        return tracked >= 0 ? tracked : EngineStamp.totalCoal(level, build, null);
    }

    /** The drifting carriage or dimensional room holding {@code pos}, or null. */
    public static SharedBuild buildAt(ServerLevel level, BlockPos pos) {
        SharedBuild carriage = SharedCarriageLookup.byBlockPos(level, pos);
        if (carriage != null) return carriage;
        return SharedRoomRegistry.isEmpty() ? null : SharedRoomRegistry.byWorldPos(level, pos);
    }
}
