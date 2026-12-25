package games.brennan.dungeontrain.train.engine;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.sable.CarriagePlotResolver;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import games.brennan.dungeontrain.train.Trains;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.slf4j.Logger;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Setting a Drifting Engine Block down in an ordinary carriage makes it a drifting one.
 *
 * <p>Registering a drifting carriage needs what only the spawn knew — the slot's stage and shell
 * variant — so the spawn path {@link #remember remembers} them for every carriage that could drift
 * (an enclosed slot with a stage, outside a portal). Placing an engine in one of those registers it
 * fresh, exactly as a shared slot is at spawn; it uploads the first time anyone changes it.</p>
 *
 * <p>A Group carriage (one shell spanning the whole run) is remembered with its whole box on every
 * slot it covers, so an engine anywhere along it registers the one group-long build.</p>
 *
 * <p>Bounded like {@code PlacedCarriageFacts}: a long run passes unboundedly many carriages, and
 * anything far behind has been culled anyway.</p>
 */
public final class EngineConversion {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_ENTRIES = 4096;

    /**
     * What the spawn knew about a carriage that could drift. {@code groupBox} is the whole run's box
     * when the slot is part of a Group carriage, null when the slot is a carriage of its own.
     */
    record Candidate(String stageId, String variantId, CarriageDims groupBox) {}

    /** The build an engine turns into a drifting one: its first carriage, corner, box and relay kind. */
    record Target(int pIdx, BlockPos origin, CarriageDims box, String kind) {}

    private static final Map<Integer, Candidate> BY_PIDX = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, Candidate> eldest) {
            return size() > MAX_ENTRIES;
        }
    };

    private EngineConversion() {}

    /** Spawn path: the carriage at {@code pIdx} could drift if an engine were set down in it. */
    public static synchronized void remember(int pIdx, String stageId, String variantId) {
        BY_PIDX.put(pIdx, new Candidate(stageId, variantId, null));
    }

    /**
     * Spawn path: the Group carriage over the {@code groupSize} carriages from {@code anchorPIdx} could
     * drift, as one build of {@code groupBox}, if an engine were set down anywhere in it.
     */
    public static synchronized void rememberGroup(int anchorPIdx, int groupSize, CarriageDims groupBox,
                                                  String stageId, String variantId) {
        Candidate group = new Candidate(stageId, variantId, groupBox);
        for (int slot = 0; slot < groupSize; slot++) BY_PIDX.put(anchorPIdx + slot, group);
    }

    public static synchronized void clear() {
        BY_PIDX.clear();
    }

    static synchronized Candidate candidate(int pIdx) {
        return BY_PIDX.get(pIdx);
    }

    /**
     * The build {@code cand} describes, for an engine in {@code slot} of the group anchored at
     * {@code anchorPIdx} whose first carriage has its corner at {@code runOrigin}.
     */
    static Target target(Candidate cand, int anchorPIdx, int slot, BlockPos runOrigin, CarriageDims dims) {
        if (cand.groupBox() != null) {
            return new Target(anchorPIdx, runOrigin, cand.groupBox(),
                    SharedCarriageClient.PoolLease.KIND_CARRIAGE_GROUP);
        }
        return new Target(anchorPIdx + slot, runOrigin.offset(slot * dims.length(), 0, 0), dims,
                SharedCarriageClient.PoolLease.KIND_CARRIAGE);
    }

    /**
     * An engine was just set down at {@code pos} (shipyard space) outside any drifting build. Registers
     * the carriage holding it as a fresh drifting carriage. Returns the new instance, or null when the
     * position is not in a carriage that could drift.
     */
    public static SharedCarriageRegistry.Instance convert(ServerLevel level, BlockPos pos, int coal) {
        if (!games.brennan.dungeontrain.event.SharedCarriageGate.canDriftNow()) return null;
        var sub = CarriagePlotResolver.subLevelAt(level, new ChunkPos(pos));
        if (sub == null) return null;
        UUID subLevelId = sub.getUniqueId();
        for (Trains.Carriage c : Trains.allCarriages(level)) {
            ManagedShip ship = c.ship();
            if (!ship.subLevelId().equals(subLevelId)) continue;
            TrainTransformProvider provider = c.provider();
            CarriageDims dims = provider.dims();
            int groupSize = provider.getGroupSize();
            int start = groupSize > 1 ? CarriagePlacer.halfPadLen(dims) : 0;
            BlockPos groupOrigin = provider.getShipyardOrigin();
            int dx = pos.getX() - groupOrigin.getX() - start;
            if (dx < 0) return null;
            int slot = dx / dims.length();
            if (slot >= groupSize) return null;
            Candidate cand = candidate(provider.getPIdx() + slot);
            if (cand == null) return null;
            Target target = target(cand, provider.getPIdx(), slot, groupOrigin.offset(start, 0, 0), dims);
            if (!inBox(pos, target.origin(), target.box())) return null;
            int pIdx = target.pIdx();
            SharedCarriageRegistry.Instance inst = SharedCarriageRegistry.register(level, subLevelId,
                    provider.getTrainId(), pIdx, target.origin(), target.box(), cand.variantId(), false, false, "",
                    null, null, 0, cand.stageId(), SharedCarriageClient.Credits.EMPTY,
                    SharedCarriageClient.Deaths.EMPTY, target.kind());
            inst.setFuel(coal);
            inst.setNameId(games.brennan.dungeontrain.train.id.BuildNameIds.forCarriage(level, pIdx));
            // Queue the whole box: the carriage has never been uploaded, and the first flush must carry all of it.
            inst.enqueue(pos);
            inst.markBlockEdited();
            LOGGER.info("[DungeonTrain] Drifting Engine Block set down in {} pIdx={} — it drifts now (stage={}).",
                    target.kind(), pIdx, cand.stageId());
            return inst;
        }
        return null;
    }

    private static boolean inBox(BlockPos pos, BlockPos origin, CarriageDims dims) {
        int x = pos.getX() - origin.getX(), y = pos.getY() - origin.getY(), z = pos.getZ() - origin.getZ();
        return x >= 0 && x < dims.length() && y >= 0 && y < dims.height() && z >= 0 && z < dims.width();
    }
}
