package games.brennan.dungeontrain.item;

import net.minecraft.world.item.Item;

/**
 * A Stage Cushion: an editor item that adds a cushion row to a block-variant cell, in one of the
 * stage's two accent colours (the colours stage glass takes). A cushion is an entity, so unlike the
 * stage placeholder blocks this is never placed in a build: {@code editor.VariantBlockInteractions}
 * reads it when a cell is right-clicked, and the cushion's colour is picked when the carriage is built
 * ({@code editor.VariantCushions}). Used anywhere else it does nothing.
 */
public final class StageCushionItem extends Item {

    /** Registry names by accent index: the accent, then the second accent. */
    public static final java.util.List<String> NAMES = java.util.List.of(
        "stage_cushion_primary", "stage_cushion_secondary");

    private final int accentIndex;

    public StageCushionItem(Properties properties, int accentIndex) {
        super(properties);
        this.accentIndex = accentIndex;
    }

    /** 0 for the stage's accent colour, 1 for its second accent. */
    public int accentIndex() {
        return accentIndex;
    }
}
