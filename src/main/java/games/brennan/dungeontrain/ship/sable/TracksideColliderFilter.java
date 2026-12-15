package games.brennan.dungeontrain.ship.sable;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import games.brennan.dungeontrain.mixin.PhysicsChunkTicketManagerAccessor;
import games.brennan.dungeontrain.track.TrackGeometry;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

/**
 * Keeps the world blocks that touch the train's sides out of Sable's native physics scene.
 *
 * <p><b>Why.</b> Worldgen clears the corridor exactly as wide as the train, so leaves, logs and stone
 * stand flush against the carriages. Rapier rebuilds a contact for every touching pair of blocks on
 * every step, and then throws the result away: a carriage has zero inverse mass
 * ({@link ImmovableMassData}), so no contact can move it. Through a dark oak forest that tripled
 * {@code [mspt] physMs=} (15 → 45 ms, same parked train with and without those blocks).</p>
 *
 * <p><b>What.</b> {@code RapierPipelineTracksideFilterMixin} uploads {@link #EMPTY_CELL} for every world
 * cell inside {@link Box}: the train's cross-section grown by one block on each side and above, along
 * the whole track. Only the native scene is told. The blocks stay in the world, so vanilla collision,
 * the footprint sweep that breaks terrain (and breaks player-built blocks off the train), and Sable's
 * Java-side entity-vs-carriage collision all still see them. Rails and bed are below the box and stay
 * in the scene. Carriage blocks live in plots millions of blocks away, outside the box.</p>
 *
 * <p>The one visible cost: another Sable body falls through that strip. A ragdoll left on the edge of a
 * hillside beside the track drops to the bottom of the box instead of resting on top.</p>
 */
public final class TracksideColliderFilter {

    /** The packed native value of a cell with no collider: neighbourhood state EMPTY, collider id 0. */
    public static final int EMPTY_CELL = 0;

    private static final int SECTION_SIZE = 16;

    /** Runtime toggle, {@code /dungeontrain debug trackside on|off}; see {@link #reupload}. */
    public static volatile boolean ENABLED = true;

    private TracksideColliderFilter() {}

    /** The filtered cells: inclusive Y and Z ranges, every X. */
    record Box(int minY, int maxY, int minZ, int maxZ) {

        static Box of(CarriageDims dims, int trainY) {
            TrackGeometry track = TrackGeometry.from(dims, trainY);
            return new Box(trainY, trainY + dims.height(), track.trackZMin() - 1, track.trackZMax() + 1);
        }

        boolean contains(int y, int z) {
            return y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }

        /** Whether the 16³ section at section coordinates {@code sectionY}/{@code sectionZ} holds any of the box. */
        boolean touchesSection(int sectionY, int sectionZ) {
            int y = SectionPos.sectionToBlockCoord(sectionY);
            int z = SectionPos.sectionToBlockCoord(sectionZ);
            return y <= maxY && y + SECTION_SIZE > minY && z <= maxZ && z + SECTION_SIZE > minZ;
        }
    }

    /** The box to filter in {@code level}, or null when nothing is filtered there. */
    @Nullable
    private static Box activeBox(ServerLevel level) {
        return ENABLED ? boxFor(level) : null;
    }

    @Nullable
    private static Box boxFor(ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD) return null;
        DungeonTrainWorldData data = DungeonTrainWorldData.get(level);
        return Box.of(data.dims(), data.getTrainY());
    }

    /** The cells to upload for a whole world section: {@code cells} itself, or a copy with the box emptied. */
    public static int[] filterSection(ServerLevel level, int sectionY, int sectionZ, int[] cells) {
        Box box = activeBox(level);
        return box == null ? cells : filterSection(box, sectionY, sectionZ, cells);
    }

    /** Pure form of the above. {@code cells} is indexed {@code x + (z << 4) + (y << 8)}, as Sable packs it. */
    static int[] filterSection(Box box, int sectionY, int sectionZ, int[] cells) {
        if (!box.touchesSection(sectionY, sectionZ)) return cells;
        int baseY = SectionPos.sectionToBlockCoord(sectionY);
        int baseZ = SectionPos.sectionToBlockCoord(sectionZ);
        int[] filtered = cells.clone();
        for (int y = 0; y < SECTION_SIZE; y++) {
            for (int z = 0; z < SECTION_SIZE; z++) {
                if (!box.contains(baseY + y, baseZ + z)) continue;
                int row = (z << 4) + (y << 8);
                Arrays.fill(filtered, row, row + SECTION_SIZE, EMPTY_CELL);
            }
        }
        return filtered;
    }

    /**
     * The value to upload for one changed cell. Sable sends plot cells through the same call; the box
     * runs along the track at Z near 0, and plots sit at Z in the millions, so they pass untouched.
     */
    public static int filterCell(ServerLevel level, int y, int z, int packed) {
        if (packed == EMPTY_CELL) return packed;
        Box box = activeBox(level);
        return box != null && box.contains(y, z) ? EMPTY_CELL : packed;
    }

    /**
     * Upload every tracked world section the box reaches again, so a change of {@link #ENABLED} applies
     * to terrain already in the scene. Returns how many were uploaded.
     */
    public static int reupload(ServerLevel level) {
        Box box = boxFor(level);
        SubLevelPhysicsSystem system = SubLevelPhysicsSystem.get(level);
        if (box == null || system == null) return 0;
        PhysicsPipeline pipeline = system.getPipeline();
        List<SectionPos> touched = ((PhysicsChunkTicketManagerAccessor) system.getTicketManager())
            .dungeontrain$physicsChunks().keySet().stream()
            .filter(pos -> box.touchesSection(pos.y(), pos.z()))
            .toList();
        int uploaded = 0;
        for (SectionPos pos : touched) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x(), pos.z());
            if (chunk == null) continue;
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(pos.y()));
            pipeline.handleChunkSectionRemoval(pos.x(), pos.y(), pos.z());
            pipeline.handleChunkSectionAddition(section, pos.x(), pos.y(), pos.z(), false);
            uploaded++;
        }
        return uploaded;
    }
}
