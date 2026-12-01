package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.editor.VariantDoc;
import games.brennan.dungeontrain.editor.VariantState;
import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import games.brennan.dungeontrain.trader.broker.BrokerIdentity;
import games.brennan.dungeontrain.trader.broker.BrokerStopPlan;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

import java.util.Comparator;
import java.util.List;

/**
 * Where a broker sits in a carriage's contents. In a broker-stop window ({@link BrokerStopPlan}) the
 * market room seats one for certain, in its first trader cell that lists the broker (lowest local
 * position, so every stamp of the carriage agrees). Every broker spawned from carriage contents rolls
 * their identity from {@code (seed, carriage, cell)}, so the same carriage always holds the same trader.
 */
final class BrokerSeating {

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    static final ResourceLocation BROKER_ID = ResourceLocation.fromNamespaceAndPath("dungeontrain", "riding_trader");

    private BrokerSeating() {}

    /** The cell a guaranteed broker takes in this carriage, or {@code null} when none is guaranteed. */
    static BlockPos seatFor(String contentsId, VariantDoc sidecar, long seed, int carriagePIdx) {
        if (!BrokerStopPlan.BROKER_STOP_CONTENTS.equals(contentsId)) return null;
        if (BrokerStopPlan.windowOf(seed, carriagePIdx) == null) return null;
        return sidecar.entries().stream()
            .map(e -> (BlockPos) e.localPos())
            .filter(pos -> brokerStateAt(sidecar, pos) != null)
            .min(Comparator.<BlockPos>comparingInt(p -> p.getY()).thenComparingInt(p -> p.getX())
                .thenComparingInt(p -> p.getZ()))
            .orElse(null);
    }

    /** The broker entry among the states at {@code pos}, or {@code null}. */
    static VariantState brokerStateAt(VariantDoc sidecar, BlockPos pos) {
        if (pos == null) return null;
        List<VariantState> states = sidecar.statesAt(pos);
        if (states == null) return null;
        for (VariantState state : states) {
            if (state.isMob() && BROKER_ID.equals(state.entityId())) return state;
        }
        return null;
    }

    /** Gives a broker spawned from carriage contents their seated identity. Other mobs are left alone. */
    static void rollIdentity(Entity mob, long seed, int carriagePIdx, BlockPos localPos) {
        if (mob instanceof BrokerEntity broker) {
            BrokerIdentity identity = BrokerIdentity.roll(seed, carriagePIdx, localPos.asLong());
            broker.applyIdentity(identity);
            LOGGER.info("[DungeonTrain] Broker: {} seated pIdx={} cell={} coat={}", identity.name(), carriagePIdx,
                localPos.toShortString(), identity.coatColour());
        }
    }
}
