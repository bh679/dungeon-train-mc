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
 * Hover tooltip for a perk cooldown effect (compact effect layout; vanilla shows none in the wide one).
 * While the perk recharges: vanilla's name and time left, plus the {@code .description} line saying what
 * the end of the cooldown brings back. Once ready: "Totem Ready" and the {@code .ready.description} line.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PerkCooldownTooltip {

    private PerkCooldownTooltip() {}

    @SubscribeEvent
    public static void onGatherEffectTooltips(GatherEffectScreenTooltipsEvent event) {
        var instance = event.getEffectInstance();
        if (!(instance.getEffect().value() instanceof PerkCooldownEffect)) return;
        var tooltip = event.getTooltip();
        if (PerkCooldownIcons.isReady(instance)) {
            // a ready perk: its own name, no "∞" duration line, and what it's ready to do
            tooltip.clear();
            tooltip.add(PerkCooldownIcons.readyName(instance));
            tooltip.add(Component.translatable(instance.getDescriptionId() + ".ready.description").withStyle(ChatFormatting.GRAY));
            return;
        }
        tooltip.add(Component.translatable(instance.getDescriptionId() + ".description").withStyle(ChatFormatting.GRAY));
    }
}
