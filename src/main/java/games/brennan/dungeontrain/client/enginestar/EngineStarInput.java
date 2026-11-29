package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.perks.PerkMenuSnapshot;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.PerkSpendPacket;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import net.minecraft.ChatFormatting;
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
 * by the server again). Only while a star is under the crosshair, no screen is open and the player has a
 * point to spend; otherwise the click is the game's, so a fight inside the cluster still swings. A held
 * button repeats the event: only a fresh press (both buttons up since the last one) is taken.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class EngineStarInput {

    /** Both buttons have been up since the last click we took. */
    private static boolean released = true;

    private EngineStarInput() {}

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (event.isPickBlock()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null) return;
        EngineStarClient.Target hovered = EngineStarClient.hovered();
        if (hovered == null || !PerkMenuSnapshot.current().canAffordRank()) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (!released) return; // the same press, held
        released = false;
        if (!hovered.equals(EngineStarClient.selected())) {
            EngineStarClient.select(hovered);
            mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.6F, 1.4F);
            return;
        }
        spend(mc, hovered);
    }

    @SubscribeEvent
    public static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.options.keyAttack.isDown() && !mc.options.keyUse.isDown()) released = true;
    }

    /**
     * The server turned a point down with no Perks menu open to show it: say why on the action bar, when an
     * Engine Star is about (the only other place a point goes in from).
     */
    public static void onServerRefused(String reasonKey) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || EngineStarIndex.isEmpty()) return;
        mc.player.displayClientMessage(Component.translatable(reasonKey).withStyle(ChatFormatting.GRAY), true);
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
