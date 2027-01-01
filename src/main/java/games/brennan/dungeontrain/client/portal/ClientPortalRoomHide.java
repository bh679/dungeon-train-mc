package games.brennan.dungeontrain.client.portal;

import games.brennan.dungeontrain.client.ClientPortalRoomDepth;
import games.brennan.dungeontrain.net.PortalRoomDepthPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.FluidState;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the land beside a dimensional room in the room's place, for the rooms the seal cannot reach: the ones
 * across the sunk band's edge ({@link games.brennan.dungeontrain.portal.PortalEdgeRooms}).
 *
 * <p><b>Why not just skip the blocks.</b> The room stands <i>in</i> the sunk sea. Left out, it is a
 * room-shaped hole in the water. So the chunk mesher is told each of its cells holds what stands beside the
 * room at the same X and height (or stands on it, for a track pillar): the sea, the rock, or the open air. Both renderers read blocks through one
 * method while meshing, so their faces, light and block entities all follow from that.</p>
 *
 * <p><b>Nothing but the mesh is fooled.</b> The client's level keeps the real blocks, so collision, clicks and
 * anything else that reads the world are untouched.</p>
 *
 * <p><b>When a room is drawn after all.</b> While the camera is in it, and from the moment the server names it
 * as where this player would land ({@link ClientPortalPrewarm}): that is a second or two ahead of the swap, and
 * the prewarm then builds its sections as it builds any other destination.</p>
 */
public final class ClientPortalRoomHide {

    private static final BoundingBox[] NONE = new BoundingBox[0];

    /** How many neighbouring rooms a cell looks past for open land. Rooms in one lane never overlap. */
    private static final int MAX_LOOKS = 4;

    /** Every room the server named. Client thread only. */
    private static List<BoundingBox> rooms = List.of();

    /** This frame's answer. Read from chunk-build threads for every block meshed. */
    private static volatile View view = View.ALL_DRAWN;

    private ClientPortalRoomHide() {}

    /**
     * The rooms hidden, and the ones open to the camera. Both, because a room can be stamped over one an
     * earlier session left standing: the cells they share belong to the open one.
     */
    private record View(BoundingBox[] hidden, BoundingBox[] open) {

        static final View ALL_DRAWN = new View(NONE, NONE);

        /** The hidden room holding the cell, or {@code null} for a cell drawn as it is. */
        BoundingBox roomAt(int x, int y, int z) {
            BoundingBox room = holding(hidden, x, y, z);
            return room == null || open.length > 0 && holding(open, x, y, z) != null ? null : room;
        }

        private static BoundingBox holding(BoundingBox[] rooms, int x, int y, int z) {
            for (BoundingBox room : rooms) {
                if (room.isInside(x, y, z)) return room;
            }
            return null;
        }
    }

    /** Apply a server update. What it changes is re-meshed on the next frame. */
    public static void update(List<BoundingBox> named) {
        rooms = List.copyOf(named);
    }

    /** Forget everything. Wired to logging out. */
    public static void reset() {
        rooms = List.of();
        view = View.ALL_DRAWN;
    }

    /** Decide which rooms are hidden this frame, and re-mesh any whose answer changed. */
    public static void beginFrame(boolean enabled, double cameraX, double cameraY, double cameraZ) {
        List<BoundingBox> was = List.of(view.hidden());
        if (rooms.isEmpty() && was.isEmpty()) return;
        List<BoundingBox> next = new ArrayList<>();
        List<BoundingBox> open = new ArrayList<>();
        if (enabled) {
            PortalRoomDepthPacket around = ClientPortalRoomDepth.structureAt(cameraX, cameraY, cameraZ);
            for (BoundingBox room : rooms) {
                (isOpenTo(room, around, cameraX, cameraY, cameraZ) ? open : next).add(room);
            }
        }
        if (next.equals(was)) return;
        view = new View(next.toArray(NONE), open.toArray(NONE));
        for (BoundingBox room : was) if (!next.contains(room)) remesh(room);
        for (BoundingBox room : next) if (!was.contains(room)) remesh(room);
    }

    private static boolean isOpenTo(BoundingBox room, PortalRoomDepthPacket around,
                                    double cameraX, double cameraY, double cameraZ) {
        if (room.isInside(Mth.floor(cameraX), Mth.floor(cameraY), Mth.floor(cameraZ))) return true;
        if (around != null && room.intersects(new BoundingBox(around.minX(), around.minY(), around.minZ(),
                around.maxX(), around.maxY(), around.maxZ()))) return true;
        long[] destination = ClientPortalPrewarm.span(); // nearest first, so its own section leads
        if (destination.length == 0) return false;
        int x = SectionPos.sectionToBlockCoord(ClientPortalPrewarm.sectionX(destination[0]));
        int y = SectionPos.sectionToBlockCoord(ClientPortalPrewarm.sectionY(destination[0]));
        int z = SectionPos.sectionToBlockCoord(ClientPortalPrewarm.sectionZ(destination[0]));
        return room.intersects(new BoundingBox(x, y, z, x + 15, y + 15, z + 15));
    }

    /** Mark the room's sections, and the ones its walls touch, to be built again. */
    private static void remesh(BoundingBox room) {
        LevelRenderer renderer = Minecraft.getInstance().levelRenderer;
        ClientLevel level = Minecraft.getInstance().level;
        if (renderer == null || level == null) return;
        for (int sx = (room.minX() - 1) >> 4; sx <= (room.maxX() + 1) >> 4; sx++) {
            for (int sz = (room.minZ() - 1) >> 4; sz <= (room.maxZ() + 1) >> 4; sz++) {
                if (!level.getChunkSource().hasChunk(sx, sz)) continue;
                for (int sy = (room.minY() - 1) >> 4; sy <= (room.maxY() + 1) >> 4; sy++) {
                    renderer.setSectionDirty(sx, sy, sz);
                }
            }
        }
    }

    /** Whether the cell is in a room hidden this frame. Any thread. */
    public static boolean hides(int x, int y, int z) {
        return view.roomAt(x, y, z) != null;
    }

    /** What to draw at a cell holding {@code actual}: itself, or the land beside the hidden room it is in. */
    public static BlockState stateFor(BlockState actual, int x, int y, int z) {
        View now = view;
        BoundingBox room = now.roomAt(x, y, z);
        if (room == null) return actual;
        // A track pillar stands in the room's own columns, so nothing beside the room can tell of it.
        BlockState pillar = rockOver(now, room, x, z);
        if (pillar != null) return pillar;
        BlockPos beside = beside(now, room, x, y, z);
        LevelChunk chunk = beside == null ? null : chunkAt(beside);
        if (chunk == null) return Blocks.AIR.defaultBlockState();
        BlockState land = chunk.getBlockState(beside);
        FluidState fluid = land.getFluidState();
        if (!fluid.isEmpty()) return fluid.createLegacyBlock();
        return land.isSolidRender(chunk, beside) ? land : Blocks.AIR.defaultBlockState();
    }

    /** The light to draw that cell in: the land's own, since the room's walls keep its cells dark. */
    public static int lightFor(int actual, LightLayer layer, int x, int y, int z) {
        View now = view;
        BoundingBox room = now.roomAt(x, y, z);
        if (room == null) return actual;
        BlockPos beside = beside(now, room, x, y, z);
        ClientLevel level = Minecraft.getInstance().level;
        return beside == null || level == null ? actual : level.getBrightness(layer, beside);
    }

    /** The solid block standing on the room's box in this column, or {@code null} for open water or air. */
    private static BlockState rockOver(View now, BoundingBox room, int x, int z) {
        BlockPos over = new BlockPos(x, room.maxY() + 1, z);
        if (now.roomAt(x, over.getY(), z) != null) return null;
        LevelChunk chunk = chunkAt(over);
        if (chunk == null) return null;
        BlockState state = chunk.getBlockState(over);
        return state.isSolidRender(chunk, over) ? state : null;
    }

    /** The nearest cell beside the room at the same X and height, past any other hidden room there. */
    private static BlockPos beside(View now, BoundingBox room, int x, int y, int z) {
        boolean low = z - room.minZ() <= room.maxZ() - z;
        BoundingBox in = room;
        int at = z;
        for (int look = 0; look < MAX_LOOKS; look++) {
            at = low ? in.minZ() - 1 : in.maxZ() + 1;
            in = now.roomAt(x, y, at);
            if (in == null) return new BlockPos(x, y, at);
        }
        return null;
    }

    private static LevelChunk chunkAt(BlockPos pos) {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? null : level.getChunkSource().getChunk(
            SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()),
            ChunkStatus.FULL, false);
    }
}
