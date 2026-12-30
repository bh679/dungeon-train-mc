package games.brennan.dungeontrain.train.chatplant;

import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.event.PoliticalFilterMirror;
import games.brennan.dungeontrain.registry.ModEntities;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.Shipyards;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import org.joml.Vector3d;

/**
 * The name over a plant or an animal someone sent: nothing but a name. On an animal it is a rider. Over a plant, {@code TrainStaticContentsCarrier} carries it with the
 * carriage. It goes with its plant, and is never sent to a player with the Political Filter or Kid mode on. One
 * without a name only keeps a sapling or mushroom from growing ({@link PlantTags}).
 */
public final class PlantTagEntity extends Entity {

    private static final int CHECK_TICKS = 20;
    private static final double GAP = 0.35;
    private static final double LOWEST = 0.5;
    private static final double POTTED_HEIGHT = 1.2;
    private static final double SEEN_FROM = 32.0;

    private BlockPos plant = BlockPos.ZERO;
    private Block block = Blocks.AIR;

    public PlantTagEntity(EntityType<? extends PlantTagEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    static PlantTagEntity over(ServerLevel level, ManagedShip ship, BlockPos plant, Block block, String name, double lift) {
        PlantTagEntity tag = of(level, name);
        tag.plant = plant;
        tag.block = block;
        Vector3d plot = new Vector3d(plant.getX() + 0.5, plant.getY() + height(level, plant) + lift, plant.getZ() + 0.5);
        CompoundTag persistent = tag.getPersistentData();
        persistent.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_X, plot.x);
        persistent.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Y, plot.y);
        persistent.putDouble(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Z, plot.z);
        Vector3d world = ship.shipToWorld(new Vector3d(plot));
        tag.setPos(world.x, world.y, world.z);
        return tag;
    }

    /** One to ride an animal; {@code name} is empty for none. */
    static PlantTagEntity of(ServerLevel level, String name) {
        PlantTagEntity tag = new PlantTagEntity(ModEntities.PLANT_TAG.get(), level);
        if (!name.isBlank()) {
            tag.setCustomName(Component.literal(name));
            tag.setCustomNameVisible(true);
        }
        return tag;
    }

    /** Just over what stands at {@code pos}, the second block of a tall one included. */
    private static double height(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof FlowerPotBlock) return POTTED_HEIGHT;
        double top = Math.max(LOWEST, state.getShape(level, pos).max(Direction.Axis.Y));
        return top + GAP + (level.getBlockState(pos.above()).is(state.getBlock()) ? 1.0 : 0.0);
    }

    /** Deliberately not {@code super.tick()}: the carrier alone moves this. */
    @Override
    public void tick() {
        if (isPassenger()) return;
        if (!level().isClientSide && block == Blocks.AIR) {
            discard(); // the animal it rode is gone
            return;
        }
        if (!(level() instanceof ServerLevel level) || (tickCount > 1 && (tickCount + getId()) % CHECK_TICKS != 0)) return;
        ManagedShip ship = Shipyards.of(level).findAt(plant);
        boolean there = ship != null && ship.isResident();
        // Its carriage is put away: no name hanging in the air where it last was.
        if (hasCustomName() && isCustomNameVisible() != there) setCustomNameVisible(there);
        if (!there) return;
        if (level.getBlockState(plant).is(block)) {
            if (PlantBlocks.grows(block)) PlantTags.hold(level, plant);
            return;
        }
        PlantTags.release(level, plant);
        discard();
    }

    @Override
    public boolean broadcastToPlayer(ServerPlayer player) {
        return hasCustomName() && !PoliticalFilterMirror.isEnabled(player) && !ContentModeMirror.isKid(player);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < SEEN_FROM * SEEN_FROM;
    }

    @Override
    public PushReaction getPistonPushReaction() {
        return PushReaction.IGNORE;
    }

    @Override
    public boolean isIgnoringBlockTriggers() {
        return true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        plant = BlockPos.of(tag.getLong("Plant"));
        ResourceLocation id = ResourceLocation.tryParse(tag.getString("Block"));
        block = id == null ? Blocks.AIR : BuiltInRegistries.BLOCK.get(id);
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putLong("Plant", plant.asLong());
        tag.putString("Block", BuiltInRegistries.BLOCK.getKey(block).toString());
    }
}
