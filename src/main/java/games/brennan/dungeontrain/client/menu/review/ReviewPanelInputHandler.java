package games.brennan.dungeontrain.client.menu.review;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.menu.CommandMenuState;
import games.brennan.dungeontrain.client.menu.WorldPanelInput;
import games.brennan.dungeontrain.client.menu.blockvariant.BlockVariantMenu;
import games.brennan.dungeontrain.client.review.ReviewActions;
import games.brennan.dungeontrain.client.review.ReviewClientState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Mouse wiring for the review panels: a left click on a button presses it, and no click reaches a block behind. */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ReviewPanelInputHandler {

    private static final WorldPanelInput<ReviewPanels.Hover> INPUT = WorldPanelInput.leftOnly(
        ReviewPanels::hovered, hover -> !hover.hit().onPanel(),
        ReviewPanelInputHandler::shouldHandle, hover -> hover.hit().action().ifPresent(ReviewActions::press));

    private ReviewPanelInputHandler() {}

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        INPUT.onInteraction(event);
    }

    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        INPUT.onMouseButton(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        INPUT.onLeftClickBlock(event);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        ReviewPanels.tick();
    }

    private static boolean shouldHandle() {
        return ReviewClientState.active() && !CommandMenuState.isOpen() && !BlockVariantMenu.isActive();
    }
}
