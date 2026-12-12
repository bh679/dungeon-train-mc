package games.brennan.dungeontrain.archivebot;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;

/**
 * The Archive Bot: a small robot that walks its carriage cataloguing bookshelves, lecterns, chests and
 * dropped items, and is the in-world door to the shared book archive. Never hostile, never despawns,
 * and only appears where an editor placed one.
 */
public class ArchiveBotEntity extends PathfinderMob {

    private static final EntityDataAccessor<Byte> DATA_STATE =
        SynchedEntityData.defineId(ArchiveBotEntity.class, EntityDataSerializers.BYTE);

    public ArchiveBotEntity(EntityType<? extends ArchiveBotEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
            .add(Attributes.MAX_HEALTH, 20.0)
            .add(Attributes.MOVEMENT_SPEED, 0.2);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_STATE, ArchiveBotState.IDLE.id());
    }

    /** What the bot is doing now, on either side. */
    public ArchiveBotState state() {
        return ArchiveBotState.byId(entityData.get(DATA_STATE));
    }

    /** Server: set the synced state. */
    public void setState(ArchiveBotState state) {
        if (state() != state) entityData.set(DATA_STATE, state.id());
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }
}
