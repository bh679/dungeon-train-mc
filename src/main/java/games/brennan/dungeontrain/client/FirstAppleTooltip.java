package games.brennan.dungeontrain.client;

import games.brennan.dungeonperks.perks.item.CosmicAppleItem;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.List;

/**
 * Until a player has ever eaten a Cosmic Apple, its hover text says what eating one is for; from then
 * on it is the item's own line, which counts perk points. Having put a point into a perk counts too,
 * for players who ate theirs before this was kept. Any of the three apples ends it, but only the
 * Cosmic Apple ever shows it.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class FirstAppleTooltip {

    /** The line {@link CosmicAppleItem} writes for the smallest apple. */
    static final String USUAL_KEY = "item.dungeontrain.cosmic_apple.tooltip";
    static final String FIRST_KEY = "item.dungeontrain.cosmic_apple.tooltip.first";

    private FirstAppleTooltip() {}

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        if (CosmicAppleItem.isCosmicApple(event.getItemStack()) && neverEaten()) {
            explain(event.getToolTip());
        }
    }

    /** The client's own copy of the bite: the server's, in a singleplayer game, is another player object. */
    @SubscribeEvent
    public static void onFinishEating(LivingEntityUseItemEvent.Finish event) {
        if (event.getEntity() == Minecraft.getInstance().player && CosmicAppleItem.isCosmicApple(event.getItem())) {
            SeenOnceMarker.firstAppleEaten().markSeen();
        }
    }

    private static boolean neverEaten() {
        return SeenOnceMarker.firstAppleEaten().isFirstEver() && SeenOnceMarker.firstPerkActivation().isFirstEver();
    }

    /** Put the first-time line where the usual one is, in its style; every other line stays. */
    static void explain(List<Component> tooltip) {
        tooltip.replaceAll(line -> isUsualLine(line)
            ? Component.translatable(FIRST_KEY).withStyle(line.getStyle()) : line);
    }

    private static boolean isUsualLine(Component line) {
        return line.getContents() instanceof TranslatableContents tc && tc.getKey().equals(USUAL_KEY);
    }
}
