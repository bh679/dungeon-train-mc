package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.GatherEffectScreenTooltipsEvent;

/**
 * Adds what {@link games.brennan.dungeontrain.registry.effect.DegenerationEffect} does to its inventory
 * tooltip, below the name and duration.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class DegenerationTooltip {

    private DegenerationTooltip() {}

    @SubscribeEvent
    public static void onGatherEffectTooltips(GatherEffectScreenTooltipsEvent event) {
        if (!event.getEffectInstance().is(ModMobEffects.DEGENERATION)) return;
        event.getTooltip().add(
            Component.translatable("effect.dungeontrain.degeneration.description")
                .withStyle(ChatFormatting.GRAY));
    }
}
