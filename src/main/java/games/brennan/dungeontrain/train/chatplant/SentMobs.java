package games.brennan.dungeontrain.train.chatplant;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.CarriageSpawnSpot;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import games.brennan.dungeontrain.train.Trains;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.goal.RangedAttackGoal;
import net.minecraft.world.entity.animal.SnowGolem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The animals and snowmen the Live chat sends: they come with the mobs of the carriage they were given. Each carries a
 * {@link PlantTagEntity} with its sender's name, which also keeps it out of every shared copy of a carriage.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
final class SentMobs {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String SENT = "dungeontrain_sent_by_chat";
    private static final long GIVE_UP_TICKS = 1200;

    private record Pending(ResourceKey<Level> dimension, UUID train, int carriage, EntityType<?> type, String name, long since) {}

    private static List<Pending> pending = List.of();

    private SentMobs() {}

    /** {@code id} (a vanilla entity) comes to carriage {@code carriage} of {@code train} once people are near. */
    static void await(ServerLevel level, UUID train, int carriage, String id, String name) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.withDefaultNamespace(id));
        List<Pending> next = new ArrayList<>(pending);
        next.add(new Pending(level.dimension(), train, carriage, type, name, level.getGameTime()));
        pending = List.copyOf(next);
    }

    static void tick(ServerLevel level, List<Trains.Carriage> carriages) {
        if (pending.isEmpty()) return;
        pending = pending.stream().filter(p -> !p.dimension().equals(level.dimension()) || !settle(level, carriages, p)).toList();
    }

    /** Whether {@code p} is dealt with: it has come, or it never will. */
    private static boolean settle(ServerLevel level, List<Trains.Carriage> carriages, Pending p) {
        for (Trains.Carriage c : carriages) {
            TrainTransformProvider group = c.provider();
            int slot = p.carriage() - group.getPIdx();
            if (slot < 0 || slot >= group.getGroupSize() || !group.getTrainId().equals(p.train())) continue;
            if (!c.ship().isResident() || !group.isPlacedSuccessfully() || group.hasPendingContentsEntitySpawns()) return false;
            spawn(level, group, slot, p);
            return true;
        }
        return level.getGameTime() - p.since() > GIVE_UP_TICKS;
    }

    private static void spawn(ServerLevel level, TrainTransformProvider group, int slot, Pending p) {
        int pad = group.getGroupSize() > 1 ? CarriagePlacer.halfPadLen(group.dims()) : 0;
        BlockPos origin = group.getShipyardOrigin().offset(pad + slot * group.dims().length(), 0, 0);
        Optional<BlockPos> spot = CarriageSpawnSpot.clearFloorIn(level, p.type(), origin, group.dims());
        if (spot.isEmpty() || !(p.type().create(level) instanceof Mob mob)) {
            LOGGER.info("[DungeonTrain] Live chat {}: no room in carriage {}", p.type(), p.carriage());
            return;
        }
        Vec3 pos = Vec3.atBottomCenterOf(spot.get());
        mob.moveTo(pos.x, pos.y, pos.z, level.random.nextFloat() * 360.0f, 0.0f);
        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(spot.get()), MobSpawnType.EVENT, null);
        mob.addTag(CarriageContentsPlacer.contentsTagFor(p.carriage()));
        mob.addTag(SENT);
        mob.setPersistenceRequired();
        if (!level.addFreshEntity(mob)) return;
        PlantTagEntity tag = PlantTagEntity.of(level, p.name());
        tag.setPos(mob.position());
        if (level.addFreshEntity(tag)) tag.startRiding(mob, true);
        LOGGER.info("[DungeonTrain] Live chat {} came to carriage {}", p.type(), p.carriage());
    }

    /** A snowman from the chat throws at nobody. Its goals are built anew at every load, so this is too. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (event.getLevel().isClientSide() || !(entity instanceof SnowGolem golem) || !golem.getTags().contains(SENT)) return;
        golem.targetSelector.removeAllGoals(goal -> true);
        golem.goalSelector.removeAllGoals(goal -> goal instanceof RangedAttackGoal);
    }

    /** Rain and warm biomes would melt a snowman before the streamer ever reached it. */
    @SubscribeEvent
    public static void onMelt(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof SnowGolem golem) || !golem.getTags().contains(SENT)) return;
        if (event.getSource().is(DamageTypes.DROWN) || event.getSource().is(DamageTypes.ON_FIRE)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        pending = List.of();
    }
}
