package games.brennan.dungeontrain.compat.jade;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.mixin.ChiseledBookShelfBlockInvoker;
import games.brennan.dungeontrain.narrative.ShelfBookNames;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.ChiseledBookShelfBlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.JadeIds;
import snownee.jade.api.config.IWailaConfig;

import java.util.OptionalInt;

/**
 * Tells {@link ShelfBookNames} which books Jade just named on a chiseled bookshelf. Jade names the book
 * under the crosshair; with details shown (sneaking) it lists the whole shelf instead, with names while
 * there are no more than {@link #LISTED_WITH_NAMES} items. Sends nothing to the client.
 */
enum ShelfBookNameJadeProvider implements IServerDataProvider<BlockAccessor> {
    INSTANCE;

    /** Jade's default for its "show name amount" setting. */
    private static final int LISTED_WITH_NAMES = 5;

    private static final ResourceLocation UID =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "shelf_book_name");

    /** Asked on the client: with Jade's bookshelf label off, no name is shown. */
    @Override
    public boolean shouldRequestData(BlockAccessor accessor) {
        return accessor.showDetails() || IWailaConfig.get().getPlugin().get(JadeIds.MC_CHISELED_BOOKSHELF);
    }

    @Override
    public void appendServerData(CompoundTag data, BlockAccessor accessor) {
        if (!(accessor.getPlayer() instanceof ServerPlayer player)) return;
        if (!(accessor.getBlockEntity() instanceof ChiseledBookShelfBlockEntity shelf)) return;
        if (accessor.showDetails()) {
            if (shelf.count() > LISTED_WITH_NAMES) return;
            for (int slot = 0; slot < shelf.getContainerSize(); slot++) ShelfBookNames.shown(player, shelf.getItem(slot));
            return;
        }
        if (!(accessor.getBlock() instanceof ChiseledBookShelfBlockInvoker block)) return;
        OptionalInt slot = block.dungeontrain$hitSlot(accessor.getHitResult(), accessor.getBlockState());
        ItemStack book = slot.isPresent() ? shelf.getItem(slot.getAsInt()) : ItemStack.EMPTY;
        ShelfBookNames.shown(player, book);
    }

    @Override
    public ResourceLocation getUid() {
        return UID;
    }
}
