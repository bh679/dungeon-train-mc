package games.brennan.dungeontrain.portal;

import net.minecraft.core.Direction;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;

/**
 * A room's snapshot turned half a circle about the middle of its box: the room as the other of two
 * worlds sharing it stands it.
 *
 * <p>Works on the snapshot's own data ({@code CarriageBlockSnapshot}'s tag), with no world, and never
 * changes what it is handed. Cells move through {@link PortalLiveTurn#turnCell} and block states
 * through {@link PortalLiveFrame#turnState}, the same two calls a live block edit crosses with, so a
 * copy stamped from this and an edit received later agree on every cell.</p>
 *
 * <h2>What vanilla does, and what it does not</h2>
 * <p>{@code BlockState.rotate} is vanilla's and turns every block that has a facing. Vanilla never
 * turns block-entity data, and turns an entity only once it is alive ({@code Entity.rotate} as a
 * structure is placed), so the rest is done here by the rules vanilla applies there:</p>
 * <ul>
 *   <li>a block entity moves with its cell; the one that holds a direction of its own, a piston
 *       mid-push, has it turned;</li>
 *   <li>block paintings (Fast Paintings, and DT's photo frames) do not turn themselves, so they are
 *       given the facing of the wall they now stand beside here;</li>
 *   <li>entities are turned by {@link PortalRoomTurnEntities}.</li>
 * </ul>
 *
 * <h2>Turning twice</h2>
 * <p>Gives the room back: exactly for blocks, block entities and facings. An entity's position and
 * yaw come back to within rounding, and a yaw outside {@code [-180, 180)} comes back wrapped.</p>
 */
public final class PortalRoomTurn {

    /** Blocks that keep a picture on a wall across several cells and do not turn themselves. */
    static final Set<String> PAINTING_BLOCKS = Set.of("fastpaintings:painting", "dungeontrain:photograph_frame");

    private static final String FACING = "facing";

    private PortalRoomTurn() {}

    /**
     * {@code snapshot} turned half a circle about its box's middle, as a new tag.
     *
     * @param blocks the block lookup states are read with; a block it does not hold keeps its state
     */
    public static CompoundTag turn(CompoundTag snapshot, HolderGetter<Block> blocks) {
        int length = snapshot.getInt("l");
        int width = snapshot.getInt("w");
        CompoundTag out = snapshot.copy();
        if (length <= 0 || width <= 0) return out; // nothing a turn could be about
        PortalLiveTurn turn = new PortalLiveTurn(length, width);

        ListTag cells = snapshot.getList("cells", Tag.TAG_COMPOUND);
        ListTag turned = new ListTag();
        for (int i = 0; i < cells.size(); i++) {
            CompoundTag cell = cells.getCompound(i).copy();
            int[] p = cell.getIntArray("p");
            if (p.length == 3) {
                PortalLiveTurn.Cell to = turn.turnCell(p[0], p[1], p[2]);
                cell.put("p", new IntArrayTag(new int[]{to.x(), to.y(), to.z()}));
            }
            if (cell.contains("s", Tag.TAG_COMPOUND)) {
                CompoundTag state = cell.getCompound("s");
                cell.put("s", PAINTING_BLOCKS.contains(state.getString("Name"))
                    ? turnPaintingTag(state) : turnStateTag(state, blocks));
            }
            if (cell.contains("b", Tag.TAG_COMPOUND)) {
                cell.put("b", turnBlockEntity(cell.getCompound("b"), blocks));
            }
            turned.add(cell);
        }
        out.put("cells", turned);

        if (snapshot.contains("ents", Tag.TAG_LIST)) {
            out.put("ents", PortalRoomTurnEntities.turn(snapshot.getList("ents", Tag.TAG_COMPOUND), turn));
        }
        return out;
    }

    /** {@code blob} with its snapshot turned; everything else about it is kept. */
    public static PortalRoomBlob turn(PortalRoomBlob blob, HolderGetter<Block> blocks) {
        return new PortalRoomBlob(turn(blob.snapshot(), blocks), blob.relayId(), blob.token(), blob.owner(),
            blob.credits(), blob.deaths(), blob.seqSeed(), blob.authoredHere(), blob.fuel(), blob.nameId(),
            blob.visits());
    }

    /**
     * A saved block state, turned. The tag is handed back untouched when the block is not one this
     * game holds, or when turning does not change the state: a tag written by an older version can
     * lack a property, and rewriting it would change data the turn has no business changing.
     */
    static CompoundTag turnStateTag(CompoundTag state, HolderGetter<Block> blocks) {
        ResourceLocation name = ResourceLocation.tryParse(state.getString("Name"));
        if (name == null || blocks.get(ResourceKey.create(Registries.BLOCK, name)).isEmpty()) return state.copy();
        BlockState read = NbtUtils.readBlockState(blocks, state);
        BlockState turned = PortalLiveFrame.turnState(read);
        return turned == read ? state.copy() : NbtUtils.writeBlockState(turned);
    }

    /** A block entity's saved data, with the direction a piston mid-push holds turned. */
    private static CompoundTag turnBlockEntity(CompoundTag data, HolderGetter<Block> blocks) {
        CompoundTag out = data.copy();
        // minecraft:piston (the moving block): the block it carries, and the way it is being pushed.
        if (out.contains("blockState", Tag.TAG_COMPOUND) && out.contains(FACING, Tag.TAG_ANY_NUMERIC)
                && out.contains("extending")) {
            out.put("blockState", turnStateTag(out.getCompound("blockState"), blocks));
            out.putInt(FACING, turnDirection3d(out.getInt(FACING)));
        }
        return out;
    }

    /** A direction saved as {@code Direction.get3DDataValue}: a horizontal one reversed, up and down kept. */
    static int turnDirection3d(int value) {
        Direction direction = Direction.from3DDataValue(value);
        return direction.getAxis().isVertical() ? value : direction.getOpposite().get3DDataValue();
    }

    /**
     * A block painting's state, hung on the wall now behind it: its facing reversed.
     *
     * <p>A cell's place in its picture ({@code x_offset}, {@code y_offset}) is counted from the
     * picture's own top corner as it is looked at, and a turn leaves a picture the same way up and
     * the same way round, so those stay and the picture's data stays on the cell that holds it.
     * (A mirrored stamp is the case that has to count them again: {@code PaintingBlockLayout}.)</p>
     */
    static CompoundTag turnPaintingTag(CompoundTag state) {
        CompoundTag out = state.copy();
        Direction facing = Direction.byName(state.getCompound("Properties").getString(FACING));
        if (facing == null || facing.getAxis().isVertical()) return out;
        out.getCompound("Properties").putString(FACING, facing.getOpposite().getSerializedName());
        return out;
    }
}
