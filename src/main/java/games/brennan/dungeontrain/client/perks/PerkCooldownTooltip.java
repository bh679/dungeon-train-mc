package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.effect.PerkCooldownEffect;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.GatherEffectScreenTooltipsEvent;

/**
 * Hover tooltip for a perk cooldown effect (compact effect layout; vanilla shows none in the wide one):
 * keeps vanilla's name and time left, and adds the effect's {@code .description} line saying what the
 * end of the cooldown brings back.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PerkCooldownTooltip {

    private PerkCooldownTooltip() {}

    @SubscribeEvent
    public static void onGatherEffectTooltips(GatherEffectScreenTooltipsEvent event) {
        if (!(event.getEffectInstance().getEffect().value() instanceof PerkCooldownEffect)) return;
        event.getTooltip().add(
            Component.translatable(event.getEffectInstance().getDescriptionId() + ".description")
                .withStyle(ChatFormatting.GRAY));
    }
}
