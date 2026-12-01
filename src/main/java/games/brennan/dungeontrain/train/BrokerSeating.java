package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import games.brennan.dungeontrain.trader.broker.BrokerIdentity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;

/**
 * Names the Riding Traders that spawn from eggs placed in carriage templates. There is no spawning
 * system of their own: a trader appears only where a template's egg rolls him. Each one rolls their
 * identity from {@code (seed, carriage, cell)}, so the same carriage always holds the same trader.
 */
final class BrokerSeating {

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    private BrokerSeating() {}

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
