package games.brennan.dungeontrain.building;

import games.brennan.dungeontrain.template.TemplateDecor;
import games.brennan.dungeontrain.worldgen.UpsideDownSpawnerStructures;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * The mobs, armor stands and pictures of a building, as world generation puts them into the world.
 *
 * <p>Vanilla would place them itself, but not as their author made them: it re-rolls every mob's gear (a
 * player mob's skin with it), leaves an editor-frozen mob a statue, and lets them all despawn. So a
 * building's template is {@link #mark marked} as it loads and {@code StructureTemplateBuildingEntitiesMixin}
 * hands its entities to {@link TemplateDecor#spawn}, which every other template stamp uses.</p>
 */
public final class BuildingResidents {

    /** Mixed into {@link StructureTemplate}: whether it holds a building. */
    public interface Marked {
        boolean dungeontrain$isBuilding();

        void dungeontrain$markBuilding();
    }

    private BuildingResidents() {}

    public static void mark(StructureTemplate template) {
        ((Marked) template).dungeontrain$markBuilding();
    }

    public static boolean isBuilding(StructureTemplate template) {
        return ((Marked) template).dungeontrain$isBuilding();
    }

    /** Place {@code template}'s entities, clipped to the chunk being generated as its blocks were. */
    public static void place(ServerLevelAccessor level, BlockPos origin, StructureTemplate template,
                             StructurePlaceSettings settings) {
        TemplateDecor.spawn(level, origin, template, settings, null, TemplateDecor.Rule.CARRIAGE,
            entity -> !leftOutOfBand(level, entity) && fits(level, entity, settings.getBoundingBox()));
    }

    private static boolean leftOutOfBand(ServerLevelAccessor level, Entity entity) {
        return level instanceof WorldGenRegion region
            && UpsideDownSpawnerStructures.dropsTemplateEntity(region.getLevel(), entity);
    }

    /**
     * Whether {@code entity} still suits the blocks round it. A shipped building is placed taller, wider
     * or part-ruined, and its entities do not move with the walls.
     *
     * <p>Reads only through {@code level}: the entity's own checks ask the server level, which deadlocks
     * on a world generation thread. A block outside {@code clip} may not be placed yet, so it is not
     * held against the entity.</p>
     */
    static boolean fits(BlockGetter level, Entity entity, @Nullable BoundingBox clip) {
        if (entity instanceof HangingEntity hanging) {
            if (isBuiltOver(level, hanging.getBoundingBox(), clip)) return false;
            BlockPos wall = hanging.getPos().relative(hanging.getDirection().getOpposite());
            if (clip != null && !clip.isInside(wall)) return true;
            BlockState state = level.getBlockState(wall);
            return state.isSolid() || (entity instanceof ItemFrame && DiodeBlock.isDiode(state));
        }
        if (!(entity instanceof Mob)) return true;
        BlockPos feet = entity.blockPosition();
        if (clip != null && !clip.isInside(feet)) return true;
        return !level.getBlockState(feet).isCollisionShapeFullBlock(level, feet);
    }

    /** Whether any block inside {@code clip} takes up part of {@code box}. */
    private static boolean isBuiltOver(BlockGetter level, AABB box, @Nullable BoundingBox clip) {
        VoxelShape space = Shapes.create(box);
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (clip != null && !clip.isInside(pos)) continue;
            VoxelShape block = level.getBlockState(pos).getCollisionShape(level, pos);
            if (!block.isEmpty() && Shapes.joinIsNotEmpty(
                    block.move(pos.getX(), pos.getY(), pos.getZ()), space, BooleanOp.AND)) return true;
        }
        return false;
    }
}
