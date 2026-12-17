package games.brennan.dungeontrain.compat.vista;

import games.brennan.dungeontrain.item.LiveCassetteItem;
import games.brennan.dungeontrain.registry.ModItems;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Recognises a Vista Television by block id, without touching a Vista class, so code outside the
 * Vista mixin set can ask safely.
 *
 * <p>A TV's block entity is Moonlight's {@code ItemDisplayTile}, a {@code RandomizableContainerBlockEntity}
 * with one slot. That slot is the TV's tuner (it holds the Live Feed Cassette), never storage: DT's loot
 * roller and break spill both skip a TV on this test.</p>
 */
public final class TvBlocks {

    public static final ResourceLocation TV_ID = ResourceLocation.fromNamespaceAndPath("vista", "television");

    private TvBlocks() {}

    /** Id-level rule, split out so it is testable without a bootstrapped registry. */
    static boolean isTelevision(ResourceLocation id) {
        return TV_ID.equals(id);
    }

    public static boolean isTelevision(BlockState state) {
        return state != null && isTelevision(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    /** Either Live Feed Cassette: the first stream's or the second stream's (Two Streams). */
    public static boolean isLiveCassette(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof LiveCassetteItem;
    }

    /** The second stream's cassette specifically. */
    public static boolean isSecondCassette(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof LiveCassetteItem c && c.isSecond();
    }

    /** The Tribute Cassette: the one a tribute room's TV is tuned with ({@code TributeTvBroadcast}). */
    public static boolean isTributeCassette(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof games.brennan.dungeontrain.item.TributeTvCassetteItem;
    }

    /** A fresh Tribute Cassette. */
    public static ItemStack tributeCassette() {
        return new ItemStack(ModItems.TRIBUTE_CASSETTE.get());
    }

    /**
     * Tune the tribute room in {@code box}: its own TV ({@code TributeMainScreen}) to the Tribute Cassette,
     * whatever its slot holds, and any TV the owner put up as a TV anywhere else is, on the Live Feed. The
     * room's own TV is the one thing in it that is never the owner's to retune: a room saved with the slot empty was
     * once handed a Live Feed Cassette by the load backstop ({@code TVBlockEntityMixin}) and kept it,
     * and the visit then opened on the stream instead of the owner's own story. Returns how many blocks of it were retuned.
     */
    public static int tuneTributeTvs(net.minecraft.server.level.ServerLevel level, net.minecraft.world.level.levelgen.structure.BoundingBox box) {
        java.util.Set<net.minecraft.core.BlockPos> main = games.brennan.dungeontrain.portal.tribute.TributeMainScreen.find(level, box)
            .map(screen -> java.util.Set.copyOf(screen.blocks())).orElse(java.util.Set.of());
        java.util.List<net.minecraft.core.BlockPos> others = new java.util.ArrayList<>();
        int tuned = 0;
        for (net.minecraft.core.BlockPos pos : net.minecraft.core.BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
            if (!isTelevision(level.getBlockState(pos))) continue;
            if (!(level.getBlockEntity(pos) instanceof net.mehvahdjukaar.vista.common.tv.TVBlockEntity tv)) continue;
            if (!main.contains(pos)) {
                others.add(pos.immutable());
                // Tuned as the room's own TV by an older version, which tuned every TV in the room.
                if (isTributeCassette(tv.getItem(0))) retune(level, tv, ItemStack.EMPTY);
                continue;
            }
            if (isTributeCassette(tv.getItem(0))) continue;
            retune(level, tv, tributeCassette());
            tuned++;
        }
        others.forEach(pos -> tuneLive(level, pos));
        return tuned;
    }

    /** A TV that is on with nothing in its tuner gets the first stream, as one that is switched on does. */
    private static void tuneLive(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.getValue(net.mehvahdjukaar.vista.common.tv.TVBlock.POWER_STATE).isOn()) return;
        if (state.getBlock() instanceof net.mehvahdjukaar.vista.common.connection.IConnectedBlock joined
                && joined.findMasterBlockEntity(level, pos, state) instanceof net.mehvahdjukaar.vista.common.tv.TVBlockEntity tv
                && tv.getItem(0).isEmpty()) {
            retune(level, tv, liveCassette(false));
        }
    }

    private static void retune(net.minecraft.server.level.ServerLevel level, net.mehvahdjukaar.vista.common.tv.TVBlockEntity tv, ItemStack cassette) {
        tv.setItem(0, cassette);
        tv.setChanged();
        level.sendBlockUpdated(tv.getBlockPos(), tv.getBlockState(), tv.getBlockState(), 3);
    }

    /** A fresh cassette for the first stream ({@code second} false) or the second. */
    public static ItemStack liveCassette(boolean second) {
        return new ItemStack(second ? ModItems.LIVE_CASSETTE_2.get() : ModItems.LIVE_CASSETTE.get());
    }

}
