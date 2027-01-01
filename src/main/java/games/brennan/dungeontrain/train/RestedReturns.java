package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;

/**
 * Gives back to the world what a player left on a carriage group that rested, when the group's
 * snapshot is dropped without ever being restored.
 *
 * <p>A resting group takes the boats, minecarts (and what is in them), armour stands and stray mobs
 * aboard into its snapshot ({@link ContentsEntitySnapshot#captureForRest}). The snapshot is dropped
 * unrestored in two cases: the train is wiped (every server start rebuilds it, so this is also what
 * a crash leaves) and the group is torn down for good. Before groups rested, those entities were
 * ordinary world entities and outlived both. So each one is put back where it stood when its group
 * was released ({@link ContentsEntitySnapshot#KEY_REST_WORLD_POS}), which is where the group itself
 * rested.</p>
 *
 * <p>They keep their UUID. After a crash an older copy can still be in a saved chunk (the snapshot
 * file lands at once, the world only at its next autosave); the level refuses a second entity with a
 * UUID it has loaded, so the two cannot both be picked up.</p>
 */
final class RestedReturns {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** NeoForge's persistent-data compound inside an entity's saved NBT. */
    private static final String NEOFORGE_DATA = "NeoForgeData";

    private RestedReturns() {}

    /**
     * The world position recorded on a rested entity's tag, or null when it has none (a carriage
     * contents mob, a pet, or a file from before the key existed). Pure.
     */
    @Nullable
    static Vec3 worldPos(CompoundTag stored) {
        if (!stored.contains(ContentsEntitySnapshot.KEY_REST_WORLD_POS, Tag.TAG_LIST)) return null;
        ListTag pos = stored.getList(ContentsEntitySnapshot.KEY_REST_WORLD_POS, Tag.TAG_DOUBLE);
        if (pos.size() != 3) return null;
        double x = pos.getDouble(0);
        double y = pos.getDouble(1);
        double z = pos.getDouble(2);
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return null;
        return new Vec3(x, y, z);
    }

    /**
     * The NBT to load a returned entity from: a copy of {@code stored} with the snapshot's own keys
     * removed, {@code Pos} set to {@code at}, and the carriage anchor an adopted armour stand
     * carries removed, so it stands in the world and is not pulled onto whichever carriage later
     * owns those shipyard coordinates ({@code TrainStaticContentsCarrier}). Pure.
     */
    static CompoundTag worldNbt(CompoundTag stored, Vec3 at) {
        CompoundTag nbt = stored.copy();
        nbt.remove(ContentsEntitySnapshot.KEY_REST_WORLD_POS);
        nbt.remove(ContentsEntitySnapshot.KEY_SHIP_POS);
        nbt.remove(ContentsEntitySnapshot.KEY_SHIP_YROT);
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(at.x));
        pos.add(DoubleTag.valueOf(at.y));
        pos.add(DoubleTag.valueOf(at.z));
        nbt.put("Pos", pos);
        if (nbt.contains(NEOFORGE_DATA, Tag.TAG_COMPOUND)) {
            CompoundTag data = nbt.getCompound(NEOFORGE_DATA);
            data.remove(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_X);
            data.remove(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Y);
            data.remove(CarriageContentsPlacer.NBT_SPAWN_SHIPYARD_Z);
        }
        return nbt;
    }

    /**
     * Put each of {@code stored} (the caller's own copies) back into {@code level}. One that cannot
     * be loaded or that the level refuses is logged and skipped; it never stops the rest.
     *
     * @return how many were put back
     */
    static int giveBack(ServerLevel level, List<CompoundTag> stored, String why) {
        int returned = 0;
        for (CompoundTag tag : stored) {
            String id = tag.getString("id");
            try {
                Vec3 at = worldPos(tag);
                if (at == null) continue;
                float yRot = tag.getFloat(ContentsEntitySnapshot.KEY_SHIP_YROT);
                Entity entity = EntityType.loadEntityRecursive(worldNbt(tag, at), level, e -> e);
                if (entity == null) {
                    LOGGER.warn("[DungeonTrain] Rested {} could not be loaded to give it back ({})", id, why);
                    continue;
                }
                entity.moveTo(at.x, at.y, at.z, yRot, 0.0f);
                entity.setDeltaMovement(Vec3.ZERO);
                if (!level.tryAddFreshEntityWithPassengers(entity)) {
                    // Its UUID is already loaded: a copy is in the world, which is the outcome wanted.
                    LOGGER.info("[DungeonTrain] Rested {} {} is already in the world; not adding a second ({})",
                        id, entity.getUUID(), why);
                    continue;
                }
                returned++;
            } catch (Throwable t) {
                LOGGER.warn("[DungeonTrain] Rested {} could not be given back ({}): {}", id, why, t.toString());
            }
        }
        if (returned > 0) {
            LOGGER.info("[DungeonTrain] Gave {} rested entit{} back to the world in {} ({})",
                returned, returned == 1 ? "y" : "ies", level.dimension().location(), why);
        }
        return returned;
    }
}
