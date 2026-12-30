package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.train.CarriageContents;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.train.CarriageContentsRegistry;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageStampGuard;
import games.brennan.dungeontrain.train.ContentsSize;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Adding a top-level contents template to a row whose plots are standing.
 *
 * <p>Customs sort by name after the built-ins, so a new name takes a slot in the middle of its
 * size's row and every later top-level template slides one slot along, its column of sub-variants
 * with it. Their blocks do not slide: left alone, each of those plots is then looked up one slot
 * past where it was stamped. The unsaved check compares it against its neighbour's blocks (bug
 * report TTT1169M: one new interior, 46 others read unsaved) and a save would write the
 * neighbour's blocks into it. So everything that moves is cleared where it stands, the new
 * template is made, and everything is stamped again at its new slot.</p>
 *
 * <p>Restamping reads the saved templates, so unsaved edits in a moved plot are lost: callers ask
 * {@link EditorSaveAsGuard} first and refuse.</p>
 */
public final class ContentsRowInsert {

    private ContentsRowInsert() {}

    /** Registers the new template, stamps its plot and answers the plot's origin. */
    @FunctionalInterface
    public interface Creator {
        BlockPos create() throws IOException;
    }

    /**
     * The templates a new top-level {@code name} of {@code size} pushes one slot along: every
     * top-level custom of that size sorting after it, each followed by its sub-variants. Reads the
     * registry as it is, so it answers the same before and after {@code name} is registered.
     */
    public static List<CarriageContents> movedBy(String name, ContentsSize size) {
        List<CarriageContents> out = new ArrayList<>();
        Set<String> children = CarriageContentsGroupStore.allChildIds();
        for (CarriageContents c : CarriageContentsRegistry.allContents()) {
            if (!(c instanceof CarriageContents.Custom) || c.id().compareTo(name) <= 0) continue;
            if (children.contains(c.id()) || CarriageContentsPlacer.sizeOf(c) != size) continue;
            out.add(c);
            CarriageContentsGroupStore.get(c.id()).ifPresent(group -> {
                for (var member : group.members()) {
                    CarriageContentsRegistry.find(member.id()).ifPresent(out::add);
                }
            });
        }
        return List.copyOf(out);
    }

    /** True when {@code size}'s row is the one stamped in the world, so its plots hold blocks. */
    public static boolean rowStanding(ContentsSize size) {
        return EditorStampedCategoryState.isActive(EditorCategory.CONTENTS)
            && size == ContentsResidentSize.current();
    }

    /**
     * Make {@code target} through {@code creator} and leave every plot of its row where its slot now
     * is. When the creator fails the moved plots are stamped back, so nothing is left cleared.
     */
    public static BlockPos run(ServerLevel level, CarriageContents.Custom target, ContentsSize size,
                               CarriageDims dims, Creator creator) throws IOException {
        List<CarriageContents> moving = rowStanding(size) ? movedBy(target.id(), size) : List.of();
        // Every clear and stamp here is a system write: held under the stamp guard, like the
        // delete path's restamp, so crops and paintings in a rebuilt plot survive being rewritten.
        CarriageStampGuard.run(() -> {
            for (CarriageContents c : moving) CarriageContentsEditor.clearPlot(level, c, dims);
        });
        BlockPos origin;
        try {
            origin = creator.create();
        } catch (IOException | RuntimeException e) {
            CarriageStampGuard.run(() -> {
                for (CarriageContents c : moving) CarriageContentsEditor.stampPlot(level, c, dims);
            });
            throw e;
        }
        CarriageStampGuard.run(() -> {
            // Through the ordinary stamp, so the new plot's cage and unsaved baseline match the rest.
            CarriageContentsEditor.stampPlot(level, target, dims);
            for (CarriageContents c : moving) CarriageContentsEditor.stampPlot(level, c, dims);
        });
        return origin;
    }
}
