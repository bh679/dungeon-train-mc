package games.brennan.dungeontrain.client.enginestar;

import net.neoforged.neoforge.network.PacketDistributor;
import games.brennan.dungeontrain.perks.PerksMod;
import games.brennan.dungeontrain.client.perks.EngineStarDetails;
import games.brennan.dungeontrain.client.perks.PathDenial;
import games.brennan.dungeontrain.client.perks.PerkMenuSnapshot;
import games.brennan.dungeontrain.perks.net.PerkSpendPacket;
import games.brennan.dungeontrain.perks.PerkTree;
import games.brennan.dungeontrain.perks.PerkTreeLoader;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * Clicks on an Engine Star's stars, as the constellation carpet takes them: with a star under the
 * crosshair, either button's first click selects it (it stays in the details bar), and a second click on
 * the selected star puts a point in ({@link PerkSpendPacket}, judged by the server again). Why a point
 * can't go in shows in the bar. A click on a class's name selects the whole class (lit, and shown in the
 * bar), a second lets it go. A left click on empty sky lets the kept star or class go; walking more than 4
 * blocks away or looking away only hides its bar ({@link EngineStarKeep}, judged by the renderer). Holding a button repeats
 * the click every few ticks: only a fresh press counts, and the repeats are swallowed.
 */
@EventBusSubscriber(modid = PerksMod.MOD_ID, value = Dist.CLIENT)
public final class EngineStarInput {

    /** Has each button been let go since the last click that counted? */
    private static boolean attackReleased = true, useReleased = true;

    private EngineStarInput() {}

    @SubscribeEvent
    public static void onTick(net.neoforged.neoforge.client.event.ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.options.keyAttack.isDown()) attackReleased = true;
        if (!mc.options.keyUse.isDown()) useReleased = true;
    }

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || EngineStarIndex.isEmpty()) return;
        if (!event.isUseItem() && !event.isAttack()) return;
        boolean fresh = event.isAttack() ? attackReleased : useReleased;
        EngineStarClient.Target star = EngineStarClient.hovered();
        EngineStarClient.ClassTarget cls = star == null ? EngineStarClient.hoveredClass() : null;
        if ((star != null || cls != null) && !fresh) {
            event.setSwingHand(false);
            event.setCanceled(true);
            return;
        }
        if (event.isAttack()) attackReleased = false;
        else useReleased = false;
        if (star == null && cls == null) {
            // empty sky (nothing in the world under the crosshair) lets the kept star or class go
            if (event.isAttack() && (mc.hitResult == null || mc.hitResult.getType() == HitResult.Type.MISS)) {
                EngineStarClient.select(null);
                EngineStarClient.selectClass(null);
            }
            return;
        }
        event.setSwingHand(false);
        event.setCanceled(true);
        if (cls != null) {
            EngineStarClient.selectClass(cls.equals(EngineStarClient.selectedClass()) ? null : cls);
            EngineStarClient.select(null);
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.25F, 1.3F);
            return;
        }
        if (star.equals(EngineStarClient.selected())) spend(mc, star);
        else {
            EngineStarClient.select(star);
            EngineStarClient.selectClass(null);
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.25F, 1.6F);
        }
    }

    /** The server turned a point down with no Perks menu open: say why in the bar. */
    public static void onServerRefused(String perkId, String reasonKey) {
        if (EngineStarIndex.isEmpty()) return;
        EngineStarDetails.refused(perkId, reasonKey);
        if (PathDenial.isPathKey(reasonKey)) {
            PathDenial.deny(PerkTreeLoader.get(), PerkMenuSnapshot.current(), perkId, PathDenial.isActiveKey(reasonKey),
                Util.getMillis());
        }
    }

    private static void spend(Minecraft mc, EngineStarClient.Target t) {
        PerkTree tree = PerkTreeLoader.get();
        PerkTree.Perk p = tree.perk(t.perkId()).orElse(null);
        if (p == null || p.isRoot()) return;
        String refusal = EngineStarSpendCheck.refusal(tree, PerkMenuSnapshot.current(), p);
        if (refusal != null) {
            EngineStarDetails.refused(p.id(), refusal);
            // a shut path: the stars it still needs flash, the way back goes red, and a "no"
            if (PathDenial.isPathKey(refusal)) PathDenial.deny(tree, PerkMenuSnapshot.current(), p.id(), true, Util.getMillis());
            else mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.5F, 0.6F);
            return;
        }
        PacketDistributor.sendToServer(new PerkSpendPacket(p.id()));
        mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.8F, 1.2F);
    }
}
