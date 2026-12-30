package games.brennan.dungeontrain.portal;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Whether a room is fit to be a live room, one two worlds share (see {@link PortalRoomLive}).
 *
 * <p>Each world stamps the room for itself and sees the other's player turned half a circle
 * ({@link PortalLiveTurn}). That only holds together when both stamps are the same blocks, the room
 * is the same room after the turn, and nothing in it has a life of its own that one world would run
 * and the other would not. So a live room:</p>
 * <ul>
 *   <li>is sealed: {@link PortalRoomMode#BEDROCK} walls with a shell that is not air;</li>
 *   <li>rolls nothing: no Contents, no Books, no shared copy off the relay, no variant cells (which
 *       is also where a room's mobs live);</li>
 *   <li>holds no block entity (so no chest, barrel or spawner), no saved entity, no fluid, no fire
 *       and no TNT;</li>
 *   <li>is point-symmetric: every block is the half-turned match of the block opposite it, and the
 *       entry doorway turns exactly onto the exit doorway.</li>
 * </ul>
 *
 * <p>Answers with the problems rather than a yes or no, so a refused room can say why.</p>
 */
public final class PortalLiveRoomCheck {

    /** Most symmetry problems listed for one room: past the first few they say nothing new. */
    private static final int MAX_CELL_PROBLEMS = 5;

    private PortalLiveRoomCheck() {}

    /**
     * Everything that stops this room being a live room. Empty when it is fit.
     *
     * @param settings        the room's settings
     * @param template        the room's template, as stored
     * @param hasVariantCells whether the room has a variants side file with any cell in it
     * @param stampedSize     the size the room is being stamped at in this world, or null to skip
     *                        the question (a world with wide carriages stretches a room)
     */
    public static List<String> problems(PortalRoomSettings settings, CompoundTag template,
                                        boolean hasVariantCells, Vec3i stampedSize) {
        List<String> problems = new ArrayList<>(settingsProblems(settings));
        if (hasVariantCells) problems.add("it has variant cells, which roll blocks and mobs per world");
        if (template == null) {
            problems.add("it has no template");
            return problems;
        }
        Vec3i size = sizeOf(template);
        if (size == null) {
            problems.add("its template has no size");
            return problems;
        }
        if (stampedSize != null && !stampedSize.equals(size)) {
            problems.add("this world stamps it at " + text(stampedSize) + ", not its own " + text(size));
        }
        problems.addAll(doorProblems(settings, size));
        problems.addAll(templateProblems(template, size));
        return problems;
    }

    /** What the settings alone rule out. */
    public static List<String> settingsProblems(PortalRoomSettings settings) {
        List<String> problems = new ArrayList<>();
        if (settings.mode() != PortalRoomMode.BEDROCK) {
            problems.add("its walls are " + settings.mode().displayName() + ", not Bedrock");
        } else if (settings.effectiveLock().isAir()) {
            problems.add("its shell is air, so it is not sealed");
        }
        if (settings.contents() != PortalRoomContents.OFF) problems.add("Contents is on");
        if (!PortalRoomBooks.DEFAULT.equals(settings.books())) problems.add("Books is on");
        if (settings.effectiveDrift() != PortalRoomDrift.OFF) {
            problems.add("it takes shared copies from the relay (Drift is on)");
        }
        return problems;
    }

    /** What the two doorways rule out: the entry must turn exactly onto the exit. */
    public static List<String> doorProblems(PortalRoomSettings settings, Vec3i size) {
        List<BlockPos> cells = PortalRoomDoorCells.forRoom(BlockPos.ZERO, size,
            settings.doorOffset().value(), settings.doorHeightOffset().value(),
            settings.exitDoorOffset().value(), settings.exitDoorHeightOffset().value());
        if (cells.size() != PortalRoomDoorCells.CELLS_PER_ROOM) return List.of("it is too small for doors");
        PortalLiveTurn turn = new PortalLiveTurn(size.getX(), size.getZ());
        for (int i = 0; i < PortalRoomDoorCells.CELLS_PER_DOOR; i++) {
            BlockPos entry = cells.get(i);
            BlockPos exit = cells.get(PortalRoomDoorCells.CELLS_PER_DOOR + i);
            PortalLiveTurn.Cell turned = turn.turnCell(entry.getX(), entry.getY(), entry.getZ());
            if (turned.x() != exit.getX() || turned.y() != exit.getY() || turned.z() != exit.getZ()) {
                return List.of("its entry door does not turn onto its exit door (width "
                    + size.getZ() + (size.getZ() % 2 == 0 ? ", which must be odd" : "") + ")");
            }
        }
        return List.of();
    }

    /** What the blocks rule out. */
    public static List<String> templateProblems(CompoundTag template, Vec3i size) {
        List<String> problems = new ArrayList<>();
        if (template.contains("palettes")) {
            problems.add("its template has several palettes, so it is not one fixed room");
            return problems;
        }
        if (!template.getList("entities", Tag.TAG_COMPOUND).isEmpty()) problems.add("it holds saved entities");

        ListTag paletteTag = template.getList("palette", Tag.TAG_COMPOUND);
        List<BlockState> palette = new ArrayList<>(paletteTag.size());
        for (int i = 0; i < paletteTag.size(); i++) {
            palette.add(NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), paletteTag.getCompound(i)));
        }

        Map<BlockPos, BlockState> cells = new HashMap<>();
        ListTag blocks = template.getList("blocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < blocks.size(); i++) {
            CompoundTag block = blocks.getCompound(i);
            ListTag pos = block.getList("pos", Tag.TAG_INT);
            int index = block.getInt("state");
            if (pos.size() != 3 || index < 0 || index >= palette.size()) {
                problems.add("its template has an unreadable block");
                return problems;
            }
            BlockPos at = new BlockPos(pos.getInt(0), pos.getInt(1), pos.getInt(2));
            BlockState state = palette.get(index);
            String banned = block.contains("nbt") || state.hasBlockEntity() ? "a block entity" : bannedKind(state);
            if (banned != null) problems.add("it holds " + banned + " (" + name(state) + " at " + text(at) + ")");
            // Structure void is never stamped, and air is what stands where nothing is stamped.
            if (!state.isAir() && !state.is(Blocks.STRUCTURE_VOID)) cells.put(at, state);
        }

        PortalLiveTurn turn = new PortalLiveTurn(size.getX(), size.getZ());
        int lopsided = 0;
        for (Map.Entry<BlockPos, BlockState> cell : cells.entrySet()) {
            BlockPos at = cell.getKey();
            PortalLiveTurn.Cell opposite = turn.turnCell(at.getX(), at.getY(), at.getZ());
            BlockState there = cells.get(new BlockPos(opposite.x(), opposite.y(), opposite.z()));
            if (PortalLiveFrame.turnState(cell.getValue()).equals(there)) continue;
            if (lopsided++ < MAX_CELL_PROBLEMS) {
                problems.add("it is not the same after a half turn: " + name(cell.getValue()) + " at "
                    + text(at) + " faces " + (there == null ? "nothing" : name(there)));
            }
        }
        if (lopsided > MAX_CELL_PROBLEMS) {
            problems.add("and " + (lopsided - MAX_CELL_PROBLEMS) + " more blocks like that");
        }
        return problems;
    }

    /** What kind of banned thing a state is, or null when it is allowed. */
    private static String bannedKind(BlockState state) {
        if (!state.getFluidState().isEmpty()) return "a fluid";
        if (state.getBlock() instanceof BaseFireBlock) return "fire";
        if (state.getBlock() instanceof TntBlock) return "TNT";
        return null;
    }

    /** The template's own size, or null when it does not say. */
    public static Vec3i sizeOf(CompoundTag template) {
        ListTag size = template.getList("size", Tag.TAG_INT);
        if (size.size() != 3) return null;
        return new Vec3i(size.getInt(0), size.getInt(1), size.getInt(2));
    }

    private static String name(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    private static String text(Vec3i v) {
        return v.getX() + " " + v.getY() + " " + v.getZ();
    }
}
