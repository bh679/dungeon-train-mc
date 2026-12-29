package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Client-side HUD overlay: when the server tells us the crosshair is on a
 * variant-flagged block (via {@link games.brennan.dungeontrain.net.VariantHoverPacket}),
 * render a small row of item icons just above the hotbar showing every
 * candidate block the position can roll into.
 *
 * <p>No font text, no coordinates — just the icons. The icons tell you
 * *what* the flagged block varies between when your crosshair lands on it.</p>
 *
 * <p>The hover list is cached in a plain static field. Server updates fire
 * on {@code ctx.enqueueWork()} which lands on the client main thread, same
 * thread the overlay runs on — no synchronisation needed.</p>
 */
@EventBusSubscriber(
    modid = DungeonTrain.MOD_ID,
    value = Dist.CLIENT
)
public final class VariantHoverHudOverlay {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Mutated on the main client thread from packet handling. */
    private static List<ItemStack> hoverStacks = Collections.emptyList();

    /** False while the author has the variant overlay off — the hover still arms middle-click copy, but draws nothing. */
    private static boolean showIcons = true;

    /** Icon width and spacing in GUI pixels. */
    private static final int ICON_SIZE = 16;
    private static final int ICON_GAP = 2;

    /** Distance above the hotbar in GUI pixels. */
    private static final int OFFSET_ABOVE_HOTBAR = 24;

    private VariantHoverHudOverlay() {}

    /**
     * Called from {@code VariantHoverPacket.handle} on the client main
     * thread. Replaces the hover set atomically.
     */
    public static void setHover(List<ResourceLocation> blockIds, boolean icons) {
        showIcons = icons;
        if (blockIds.isEmpty()) {
            hoverStacks = Collections.emptyList();
            return;
        }
        List<ItemStack> out = new ArrayList<>(blockIds.size());
        for (ResourceLocation id : blockIds) {
            Item item = BuiltInRegistries.ITEM.get(id);
            if (item == null || item == Items.AIR) {
                // Water, lava and fire have no item of their own: their bucket, or flint and steel.
                item = games.brennan.dungeontrain.editor.VariantLiquids.bucketIcon(
                    BuiltInRegistries.BLOCK.get(id).defaultBlockState());
            }
            if (item == null || item == Items.AIR) {
                // Blocks without a matching item (rare) — use a barrier
                // placeholder so the slot still reads as "some block" to
                // the player rather than being dropped silently.
                out.add(new ItemStack(Items.BARRIER));
            } else {
                out.add(new ItemStack(item));
            }
        }
        hoverStacks = List.copyOf(out);
    }

    public static void clear() {
        hoverStacks = Collections.emptyList();
        showIcons = true;
    }

    /**
     * Leaving a world drops the hover row. Only the server ever clears it otherwise, and a
     * server that stops while the crosshair is on a variant cell sends nothing: the row then
     * stayed drawn above the hotbar in the next world (e.g. Test Mode after the editor), and
     * {@link #hasHover()} kept middle-click on variant copy there.
     */
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    /**
     * True when the crosshair is on a cell the server has pushed variants for.
     * The hover push is editor- and builder-plot-only, and is sent whether or not the icon
     * row is showing, so this doubles as the client-side
     * "this block is a variant cell" test used by {@link VariantCopyPickClient}
     * to decide whether middle-click copies variants or falls through to
     * vanilla pick-block.
     */
    public static boolean hasHover() {
        return !hoverStacks.isEmpty();
    }

    @SubscribeEvent
    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        LayeredDraw.Layer overlay = (graphics, deltaTracker) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.options.hideGui || !showIcons) return;
            List<ItemStack> stacks = hoverStacks;
            if (stacks.isEmpty()) return;
            drawIconRow(graphics, stacks, graphics.guiWidth(), graphics.guiHeight());
        };
        event.registerAboveAll(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "variant_hover"), overlay);
        LOGGER.info("Variant hover HUD overlay registered");
    }

    private static void drawIconRow(GuiGraphics graphics, List<ItemStack> stacks, int screenWidth, int screenHeight) {
        int totalWidth = stacks.size() * ICON_SIZE + (stacks.size() - 1) * ICON_GAP;
        int x = (screenWidth - totalWidth) / 2;
        int y = screenHeight - OFFSET_ABOVE_HOTBAR - ICON_SIZE;

        // Dark translucent backdrop behind the row so the icons read cleanly
        // against bright terrain (e.g. glass ceiling + end-rod particles).
        int pad = 2;
        graphics.fill(x - pad, y - pad, x + totalWidth + pad, y + ICON_SIZE + pad, 0x80000000);

        int cursor = x;
        for (ItemStack stack : stacks) {
            graphics.renderItem(stack, cursor, y);
            // No count decoration — the number in the stack isn't meaningful
            // for variants (we always pass a stack of 1).
            cursor += ICON_SIZE + ICON_GAP;
        }
    }
}
