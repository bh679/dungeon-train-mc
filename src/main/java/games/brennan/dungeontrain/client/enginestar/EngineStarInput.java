package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.perks.PerkMenuSnapshot;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.PerkSpendPacket;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * Clicks on an Engine Star's stars, either button: the first picks the star under the crosshair (its name
 * and points show beside it), a second on the same star puts a point in ({@link PerkSpendPacket}, judged
 * by the server again). Only while a star is under the crosshair and no screen is open; otherwise the
 * click is the game's. A held button repeats the event, so a click within {@link #REPEAT_MS} of the last is
 * swallowed rather than taken again.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class EngineStarInput {

    static final long REPEAT_MS = 300;

    private static long lastClick;

    private EngineStarInput() {}

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (event.isPickBlock()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null) return;
        EngineStarClient.Target hovered = EngineStarClient.hovered();
        if (hovered == null) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        long now = Util.getMillis();
        boolean repeat = now - lastClick < REPEAT_MS;
        lastClick = now;
        if (repeat) return;
        if (!hovered.equals(EngineStarClient.selected())) {
            EngineStarClient.select(hovered);
            mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.6F, 1.4F);
            return;
        }
        spend(mc, hovered);
    }

    private static void spend(Minecraft mc, EngineStarClient.Target t) {
        PerkTree tree = PerkTreeLoader.get();
        PerkTree.Perk p = tree.perk(t.perkId()).orElse(null);
        if (p == null || p.isRoot()) return;
        String refusal = EngineStarSpendCheck.refusal(tree, PerkMenuSnapshot.current(), p);
        if (refusal != null) {
            mc.player.displayClientMessage(Component.translatable(refusal).withStyle(ChatFormatting.GRAY), true);
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.5F, 0.6F);
            return;
        }
        DungeonTrainNet.sendToServer(new PerkSpendPacket(p.id()));
        mc.player.playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, 0.8F, 1.2F);
        EngineStarClient.select(null);
    }
}
