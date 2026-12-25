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
 * The {@code Server Test} effect's inventory hover tooltip: what the mode is. Folds the infinite
 * duration onto the title row as {@link FreePlayTooltip} does, then two lines on what it means.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ServerTestTooltip {

    private ServerTestTooltip() {}

    @SubscribeEvent
    public static void onGatherEffectTooltips(GatherEffectScreenTooltipsEvent event) {
        if (!event.getEffectInstance().getEffect().is(ModMobEffects.SERVER_TEST.getId())) return;
        FreePlayTooltip.foldDurationIntoTitle(event.getTooltip());
        event.getTooltip().add(Component.translatable("effect.dungeontrain.server_test.desc.1")
            .withStyle(ChatFormatting.WHITE));
        event.getTooltip().add(Component.translatable("effect.dungeontrain.server_test.desc.2")
            .withStyle(ChatFormatting.GRAY));
    }
}
