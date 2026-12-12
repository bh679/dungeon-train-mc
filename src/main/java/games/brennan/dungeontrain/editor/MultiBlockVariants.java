package games.brennan.dungeontrain.editor;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Turns one rolled variant cell into the block writes it needs when the cell
 * holds a two-space block (door, bed, tall plant — {@link MultiBlockFootprint}).
 *
 * <p>Every placer used to write exactly one block per cell. They now loop over
 * {@link #expand}: a cell with no multi-space entry still yields that single
 * write, so behaviour there is unchanged. A cell with one yields up to two:</p>
 * <ul>
 *   <li><b>Multi-space pick</b> — the rolled half plus its partner half, the
 *       partner offset read off the <em>rotated</em> state so a randomly
 *       turned bed puts its head where its facing points. If that lands
 *       somewhere other than the cell's footprint space, the footprint space
 *       is cleared so a template half left there doesn't float.</li>
 *   <li><b>Single-space pick</b> — the two footprint spaces filled per the
 *       cell's {@link VariantSpan} (one setting for the whole cell). A tall-plant
 *       cell ignores the span: the block always takes the bottom space, since the
 *       top one would leave it floating.</li>
 *   <li><b>Empty placeholder / mob</b> — both spaces cleared.</li>
 * </ul>
 *
 * <p>Writes are in the cell's <b>local</b> frame, before any placement mirror
 * or flip — callers push each through their own local → world transform, the
 * same one the single write used, so mirrored stamps stay consistent.</p>
 */
public final class MultiBlockVariants {

    /** Salt so the "position R" coin never correlates with the cell's own pick. */
    private static final long POSITION_SALT = 0x5DEECE66DL;
    /** Separate salt for the "How many R" coin, so it is independent of the position coin. */
    private static final long COUNT_SALT = 0x2545F4914F6CDD1DL;

    private MultiBlockVariants() {}

    /** Rolls an entry's final state (rotation / half / redstone toggle) at the cell. */
    @FunctionalInterface
    public interface Rotator {
        BlockState rotate(VariantState entry);
    }

    /**
     * One block write. {@code entry} is the variant it came from (its NBT and
     * loot link travel with it); {@code null} means "clear to air".
     */
    public record Write(BlockPos localPos, @Nullable VariantState entry, BlockState state) {
        public boolean isAir() {
            return entry == null;
        }

        static Write air(BlockPos localPos) {
            return new Write(localPos, null, Blocks.AIR.defaultBlockState());
        }
    }

    /**
     * The writes for a cell whose roll landed on {@code picked}.
     *
     * @param cell    the cell's full candidate list (for the footprint, the
     *                first-entry default and the {@code 2 / Random} re-roll)
     * @param span    the cell's span setting ({@code AUTO} resolves against {@code cell})
     * @param picked  the resolved pick; {@code null} yields no writes
     * @param rotator rolls a concrete entry's final state — the placer's own
     *                {@code RotationApplier} call
     */
    public static List<Write> expand(List<VariantState> cell, VariantSpan span, @Nullable VariantState picked,
                                     BlockPos localPos, long worldSeed, int index, Rotator rotator) {
        if (picked == null) return List.of();
        // A cell captured from a hung painting owns the whole painting: clear its other blocks
        // first, so whatever was rolled replaces the painting rather than one square of it (a
        // painting pick is hung afresh into the cleared space by PaintingPass).
        List<BlockPos> painting = PaintingPass.capturedFootprint(cell, localPos);
        if (painting.isEmpty()) return expandCell(cell, span, picked, localPos, worldSeed, index, rotator);
        List<Write> out = new ArrayList<>(painting.size() + 2);
        for (BlockPos pos : painting) out.add(Write.air(pos));
        out.addAll(expandCell(cell, span, picked, localPos, worldSeed, index, rotator));
        return out;
    }

    private static List<Write> expandCell(List<VariantState> cell, VariantSpan span, VariantState picked,
                                          BlockPos localPos, long worldSeed, int index, Rotator rotator) {
        if (cellHasObelisk(cell)) return expandObeliskCell(picked, localPos, rotator);
        BlockPos footprint = MultiBlockFootprint.cellFootprint(cell);
        boolean empty = picked.isMob() || CarriageVariantBlocks.isEmptyPlaceholder(picked.state());

        if (empty) {
            return footprint == null
                ? List.of(Write.air(localPos))
                : List.of(Write.air(localPos), Write.air(localPos.offset(footprint)));
        }

        BlockState rotated = rotator.rotate(picked);
        BlockPos partner = MultiBlockFootprint.partnerOffset(rotated);
        if (partner != null) {
            List<Write> out = new ArrayList<>(4);
            // Clear the partner space first. The stamp already put the template's own two halves
            // here, and a silent write still runs shape updates: writing a different bed (another
            // colour) or door over one half makes the template's other half see a stranger, drop to
            // air, and take the new half with it, leaving half a bed. With the partner space empty,
            // the new half sees nothing to react to and the new partner lands beside it.
            out.add(Write.air(localPos.offset(partner)));
            out.add(new Write(localPos, picked, rotated));
            if (footprint != null && !footprint.equals(partner)) {
                out.add(Write.air(localPos.offset(footprint)));
            }
            out.add(new Write(localPos.offset(partner), picked, MultiBlockFootprint.partnerState(rotated)));
            return out;
        }

        Write here = new Write(localPos, picked, rotated);
        if (footprint == null) return List.of(here);

        BlockPos second = localPos.offset(footprint);
        if (MultiBlockFootprint.cellIsTallPlant(cell)) {
            // A tall plant's top space stands on nothing but its bottom one, so a single block goes
            // in the bottom space whatever the span says; anything put on top would float.
            return footprint.getY() > 0
                ? List.of(here, Write.air(second))
                : List.of(Write.air(localPos), new Write(second, picked, rotated));
        }
        VariantSpan s =(span == null ? VariantSpan.NONE : span)
            .resolve(MultiBlockFootprint.firstEntryIsMulti(cell));
        boolean both = switch (s.count()) {
            case ONE -> false;
            case TWO -> true;
            case RANDOM -> coin(localPos, worldSeed, index, COUNT_SALT);
        };
        if (both) {
            return s.fill() == VariantSpan.Fill.SAME
                ? List.of(here, new Write(second, picked, rotated))
                : List.of(here, reroll(cell, picked, second, worldSeed, index, rotator));
        }
        boolean secondSpace = switch (s.position()) {
            case FIRST -> false;
            case SECOND -> true;
            case RANDOM -> coin(localPos, worldSeed, index, POSITION_SALT);
        };
        return secondSpace
            ? List.of(Write.air(localPos), new Write(second, picked, rotated))
            : List.of(here, Write.air(second));
    }

    /** Matches a Respawn Obelisk part; swapped only by tests, which can't register BetterEnd's block. */
    static java.util.function.Predicate<BlockState> obelisk =
        games.brennan.dungeontrain.nap.RespawnObelisks::isObelisk;
    /** Sets an obelisk state's part (0 bottom, 1 middle, 2 top); swapped only by tests. */
    static java.util.function.BiFunction<BlockState, Integer, BlockState> obeliskPart =
        games.brennan.dungeontrain.nap.RespawnObelisks::withPart;

    /** True when any concrete entry of {@code cell} is a Respawn Obelisk (any of its parts). */
    public static boolean cellHasObelisk(List<VariantState> cell) {
        for (VariantState v : cell) {
            if (v == null || v.isMob() || v.isGroupRef()) continue;
            if (obelisk.test(v.state())) return true;
        }
        return false;
    }

    /**
     * A cell holding a Respawn Obelisk, three blocks tall: an obelisk pick stands bottom, middle and top
     * up from the cell, whichever part was authored (the two spaces above cleared first, so a silent
     * write's shape update never meets a stranger part). Any other pick fills the cell as a single block
     * would and clears the two spaces above, so a saved obelisk's upper parts never float.
     */
    private static List<Write> expandObeliskCell(VariantState picked, BlockPos localPos, Rotator rotator) {
        int height = games.brennan.dungeontrain.nap.RespawnObelisks.height();
        List<Write> out = new ArrayList<>(2 * height);
        for (int i = 1; i < height; i++) out.add(Write.air(localPos.above(i)));
        if (picked.isMob() || CarriageVariantBlocks.isEmptyPlaceholder(picked.state())) {
            out.add(0, Write.air(localPos));
            return out;
        }
        BlockState rotated = rotator.rotate(picked);
        if (!obelisk.test(rotated)) {
            out.add(0, new Write(localPos, picked, rotated));
            return out;
        }
        for (int i = 0; i < height; i++) {
            out.add(new Write(localPos.above(i), picked, obeliskPart.apply(rotated, i)));
        }
        return out;
    }

    /**
     * {@code 2 / Random}: an independent weighted roll among the cell's
     * single-space entries, seeded at the second space so it never mirrors the
     * cell's own draw. May land on {@code picked} again.
     */
    private static Write reroll(List<VariantState> cell, VariantState picked, BlockPos second,
                                long worldSeed, int index, Rotator rotator) {
        List<VariantState> singles = singles(cell);
        if (singles.isEmpty()) return new Write(second, picked, rotator.rotate(picked));
        VariantState roll = singles.get(
            CarriageVariantBlocks.pickIndexWeighted(second, worldSeed, index, singles));
        if (CarriageVariantBlocks.isEmptyPlaceholder(roll.state())) return Write.air(second);
        return new Write(second, roll, rotator.rotate(roll));
    }

    /** The cell's single-space candidates: concrete blocks (and the empty placeholder), no mobs, refs or multis. */
    static List<VariantState> singles(List<VariantState> cell) {
        List<VariantState> out = new ArrayList<>(cell.size());
        for (VariantState v : cell) {
            if (v.isMob() || v.isGroupRef() || MultiBlockFootprint.isMultiSpace(v.state())) continue;
            out.add(v);
        }
        return out;
    }

    /** Seeded per-cell coin for the span's R options; {@code salt} keeps the two coins independent. */
    static boolean coin(BlockPos localPos, long worldSeed, int index, long salt) {
        long posHash = (((long) localPos.getX() * 31L + localPos.getY()) * 31L + localPos.getZ());
        long seed = worldSeed
            ^ ((long) index * 0x9E3779B97F4A7C15L)
            ^ (posHash * 0xBF58476D1CE4E5B9L)
            ^ salt;
        return new Random(seed).nextBoolean();
    }
}
