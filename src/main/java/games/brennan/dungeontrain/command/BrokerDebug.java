package games.brennan.dungeontrain.command;

import games.brennan.dungeontrain.registry.ModEntities;
import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import games.brennan.dungeontrain.trader.broker.BrokerIdentity;
import games.brennan.dungeontrain.trader.broker.BrokerStopPlan;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * {@code /dungeontrain debug brokers}: a dev view of the consignment brokers.
 * <ul>
 *   <li>{@code lineup}: one broker per coat colour in a row in front of you, each with a different
 *       name, facing you; every other one holds their pack open at the front. For checking the look.</li>
 *   <li>{@code pack open|close}: swings the pack of every trader within 16 blocks.</li>
 *   <li>{@code stops}: the next broker-stop windows from carriage 0 for this world's seed.</li>
 * </ul>
 */
final class BrokerDebug {

    private static final double SPACING = 1.6;
    private static final double DISTANCE = 5.0;
    private static final int STOP_WINDOWS_SHOWN = 8;

    private BrokerDebug() {}

    static int lineup(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Vec3 at = source.getPosition();
        float yaw = source.getRotation().y;
        Vec3 forward = Vec3.directionFromRotation(0f, yaw);
        Vec3 right = new Vec3(-forward.z, 0, forward.x);
        BrokerIdentity.Coat[] coats = BrokerIdentity.Coat.values();
        int spawned = 0;
        for (int i = 0; i < coats.length; i++) {
            BrokerEntity broker = ModEntities.BROKER.get().create(level);
            if (broker == null) continue;
            double offset = (i - (coats.length - 1) / 2.0) * SPACING;
            Vec3 pos = at.add(forward.scale(DISTANCE)).add(right.scale(offset));
            float faceYaw = yaw + 180f;
            broker.moveTo(pos.x, pos.y, pos.z, faceYaw, 0f);
            broker.setYHeadRot(faceYaw);
            broker.setYBodyRot(faceYaw);
            broker.applyIdentity(new BrokerIdentity(i * 5, i, level.getSeed() + i));
            broker.setPersistenceRequired();
            if (i % 2 == 1) broker.openPack(BrokerEntity.PACK_OPEN_UNTIL_CLOSED);
            if (level.addFreshEntity(broker)) spawned++;
        }
        int count = spawned;
        source.sendSuccess(() -> Component.literal("[DungeonTrain] brokers: spawned " + count + " (one per coat)")
            .withStyle(ChatFormatting.GREEN), true);
        return spawned;
    }

    static int pack(CommandSourceStack source, boolean open) {
        var traders = source.getLevel().getEntitiesOfClass(BrokerEntity.class,
            net.minecraft.world.phys.AABB.ofSize(source.getPosition(), 32, 16, 32), BrokerEntity::isAlive);
        for (BrokerEntity trader : traders) {
            if (open) trader.openPack(BrokerEntity.PACK_OPEN_UNTIL_CLOSED);
            else trader.closePack();
        }
        int count = traders.size();
        source.sendSuccess(() -> Component.literal("[DungeonTrain] brokers: pack " + (open ? "open" : "closed")
            + " on " + count), false);
        return count;
    }

    static int stops(CommandSourceStack source) {
        // Carriages roll from the world's own generation seed, not the level seed.
        long seed = games.brennan.dungeontrain.world.DungeonTrainWorldData
            .get(source.getServer().overworld()).getGenerationConfig().seed();
        StringBuilder out = new StringBuilder("[DungeonTrain] broker-stop windows (start..end, a stop is the first room-sized shell): ");
        for (int k = 0; k < STOP_WINDOWS_SHOWN; k++) {
            int start = BrokerStopPlan.windowStart(seed, k);
            if (k > 0) out.append(", ");
            out.append(start).append("..").append(start + BrokerStopPlan.WINDOW - 1);
        }
        String text = out.toString();
        source.sendSuccess(() -> Component.literal(text), false);
        return 1;
    }
}
