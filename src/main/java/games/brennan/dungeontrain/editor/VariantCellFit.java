package games.brennan.dungeontrain.editor;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.track.variant.TrackVariantBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Map;

/**
 * Which block-variant cells still belong on a build whose blocks have been swapped for an older version.
 *
 * <p>The relay records a build's blocks per version but its variants only as they are now, and a variant
 * cell overwrites whatever block the template holds. A cell authored after the version being loaded would
 * therefore put today's block into yesterday's room. So a cell is kept only where the old block is one of
 * its own options.</p>
 *
 * <p>"One of its options" rather than "the same block as the newest version": a saved template holds
 * whichever option the editor's preview was showing at the moment of the save, so two versions of an
 * unchanged cell routinely hold different blocks.</p>
 */
public final class VariantCellFit {

    private static final String K_VARIANTS = "variants";
    /** A sidecar with nothing in it. Written rather than deleting the file, which would uncover a bundled one. */
    public static final String EMPTY_DOCUMENT = "{\"schemaVersion\":" + TrackVariantBlocks.CURRENT_SCHEMA_VERSION
        + ",\"variants\":{}}";

    private VariantCellFit() {}

    /** The pruned sidecar text, and how many cells were left out of it. */
    public record Fitted(String text, int dropped) {}

    /**
     * {@code json} without the cells that do not fit {@code cells} (non-air blocks by local position).
     * Everything else in the document is kept as written, so its mirror settings survive.
     *
     * @throws RuntimeException when the text is not a readable sidecar
     */
    public static Fitted fit(String json, Map<BlockPos, BlockState> cells) {
        if (json == null || json.isBlank()) return new Fitted(EMPTY_DOCUMENT, 0);
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (!root.has(K_VARIANTS) || !root.get(K_VARIANTS).isJsonObject()) return new Fitted(json, 0);
        VariantDoc doc = TrackVariantBlocks.fromJsonText(json, null, "reload", null);
        JsonObject kept = new JsonObject();
        int dropped = 0;
        for (Map.Entry<String, JsonElement> field : root.getAsJsonObject(K_VARIANTS).entrySet()) {
            BlockPos pos = VariantDoc.parsePos(field.getKey());
            if (pos != null && fits(doc, pos, cells.getOrDefault(pos, Blocks.AIR.defaultBlockState()))) {
                kept.add(field.getKey(), field.getValue());
            } else {
                dropped++;
            }
        }
        if (dropped == 0) return new Fitted(json, 0);
        JsonObject out = root.deepCopy();
        out.add(K_VARIANTS, kept);
        return new Fitted(out.toString(), dropped);
    }

    private static boolean fits(VariantDoc doc, BlockPos pos, BlockState old) {
        List<VariantState> states = doc.statesAt(pos);
        if (states == null) return false;
        for (VariantState option : states) {
            if (!option.isGroupRef()) {
                if (matches(option, old)) return true;
                continue;
            }
            // A reference shows whatever its lock group rolled, so the group's options are its own.
            for (BlockPos member : doc.positionsWithLockId(option.groupRef())) {
                List<VariantState> group = doc.statesAt(member);
                if (group != null && group.stream().anyMatch(s -> !s.isGroupRef() && matches(s, old))) return true;
            }
        }
        return false;
    }

    /** By block, not state: a rolled facing or half is the same option. */
    private static boolean matches(VariantState option, BlockState old) {
        boolean oldEmpty = old.isAir() || CarriageVariantBlocks.isEmptyPlaceholder(old);
        if (option.isMob() || option.state().isAir() || CarriageVariantBlocks.isEmptyPlaceholder(option.state())) {
            return oldEmpty;
        }
        return option.state().is(old.getBlock());
    }
}
