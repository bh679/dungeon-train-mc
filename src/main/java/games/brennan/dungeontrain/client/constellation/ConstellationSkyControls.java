package games.brennan.dungeontrain.client.constellation;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.perks.PerksScreen;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * Spending from the sky. Looking into the open patch (or standing in a constellation block), the perk star under
 * the crosshair is the menu's hovered star: a click (either button) selects it, keeping it in the
 * details bar, and a second click on the selected star puts a point into it, which sits over the hotbar while a star is hovered or kept.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ConstellationSkyControls {

    private static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "constellation_details_bar");
    /** How long the bar takes to fade in or out. */
    static final long FADE_MS = 180;

    /** Has each button been let go since the last click that counted? */
    private static boolean attackReleased = true, useReleased = true;

    @SubscribeEvent
    public static void onTick(net.neoforged.neoforge.client.event.ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.options.keyAttack.isDown()) attackReleased = true;
        if (!mc.options.keyUse.isDown()) useReleased = true;
    }

    private static double barFade;
    private static long lastMs = -1;

    private ConstellationSkyControls() {}

    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) return;
        if (!event.isUseItem() && !event.isAttack()) return;
        if (clickedAway(mc, event)) return;
        if (!usable()) return;
        PerksScreen sky = ConstellationSky.screen();
        if (sky == null) return;
        // Holding a button repeats the click every few ticks: only a fresh press counts, the repeats
        // are swallowed so a held button never selects and then activates.
        boolean fresh = event.isAttack() ? attackReleased : useReleased;
        String star = sky.hoveredPerk();
        if (star != null && !fresh) {
            event.setSwingHand(false);
            event.setCanceled(true);
            return;
        }
        if (event.isAttack()) attackReleased = false;
        else useReleased = false;
        if (star == null) {
            // empty sky (nothing in the world under the crosshair) lets the kept star go
            if (event.isAttack() && (mc.hitResult == null || mc.hitResult.getType() == HitResult.Type.MISS)) sky.skySelect();
            return;
        }
        // Either button: the first click on a star selects it, a second click on it activates it.
        if (star.equals(sky.selectedPerk())) sky.skySpend();
        else sky.skySelect();
        event.setSwingHand(false);
        event.setCanceled(true);
    }

    /**
     * A fresh press of either button while looking away from the open sky closes it for good; the click
     * still does what it would (mine, place, hit). The press that starts a cosmic apple never counts, and
     * neither does that button until it is let go: held on past the last bite, it repeats the click (with
     * the apple gone), which must not close the sky the apple just opened.
     */
    private static boolean clickedAway(Minecraft mc, InputEvent.InteractionKeyMappingTriggered event) {
        boolean fresh = event.isAttack() ? attackReleased : useReleased;
        if (!fresh || mc.player == null) return false;
        boolean apple = event.isUseItem()
            && games.brennan.dungeontrain.perks.item.CosmicAppleItem.isCosmicApple(mc.player.getItemInHand(event.getHand()));
        if (apple) {
            useReleased = false; // held through the eat: not fresh again until let go
            return false;
        }
        // a player's first point stays in front of them until it goes into a perk
        if (games.brennan.dungeontrain.client.perks.FirstPerkLock.holds()) return false;
        if (!ConstellationClient.GAZE.click(false)) return false;
        if (event.isAttack()) attackReleased = false;
        else useReleased = false;
        PerksScreen sky = ConstellationSky.screen();
        if (sky != null) sky.skyDeselect();
        return true;
    }

    /**
     * Starting to eat a cosmic apple turns the patch to hang over the horizon the player is facing, as
     * high as they are looking ({@link ConstellationGeometry#elevationFor}), so
     * the crack the eating opens ({@link ConstellationEating}) is in front of them. A patch already open
     * somewhere else (eating on the carpet, turned away) closes, and the eating opens a fresh crack in
     * front of them; one already in front stays open.
     */
    @SubscribeEvent
    public static void onStartApple(net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Start event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getEntity() != mc.player || !event.getEntity().level().isClientSide()) return;
        if (!games.brennan.dungeontrain.perks.item.CosmicAppleItem.isCosmicApple(event.getItem())) return;
        float yaw = mc.player.getYRot(), pitch = mc.player.getXRot();
        if (ConstellationClient.patchOpen() && ConstellationGeometry.movesFrom(yaw, pitch)) {
            ConstellationClient.OPENING.reset(); // a fresh crack, where they are looking
        }
        ConstellationGeometry.aimAt(yaw, pitch);
    }

    /** Finishing one turns it too, unless the eating already opened it (it stays where it opened). */
    @SubscribeEvent
    public static void onAteApple(net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Finish event) {
        if (event.getEntity() == Minecraft.getInstance().player && event.getEntity().level().isClientSide()
            && games.brennan.dungeontrain.perks.item.CosmicAppleItem.isCosmicApple(event.getItem())) {
            ConstellationClient.EATING.finished(); // hold the crack open while the carpet arrives
        }
        faceApple(event.getEntity(), event.getItem(), !ConstellationClient.patchOpen());
    }

    private static void faceApple(net.minecraft.world.entity.LivingEntity entity, net.minecraft.world.item.ItemStack item,
                                  boolean turn) {
        Minecraft mc = Minecraft.getInstance();
        if (!turn || entity != mc.player || !entity.level().isClientSide()) return;
        if (!games.brennan.dungeontrain.perks.item.CosmicAppleItem.isCosmicApple(item)) return;
        ConstellationGeometry.aimAt(mc.player.getYRot(), mc.player.getXRot());
    }

    @SubscribeEvent
    public static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.EXPERIENCE_LEVEL, LAYER, ConstellationSkyControls::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        PerksScreen sky = ConstellationSky.screen();
        boolean open = usable();
        // closing lets the kept star go; looking away only hides the bar, the star stays kept
        if (!ConstellationClient.patchOpen() && sky != null) sky.skyDeselect();
        boolean show = open && mc.screen == null && sky != null && sky.skyBarHasPerk();
        long now = net.minecraft.Util.getMillis();
        long dt = lastMs < 0 ? 0 : Math.min(250, now - lastMs);
        lastMs = now;
        barFade = step(barFade, show, dt);
        if (barFade <= 0.0 || sky == null || mc.options.hideGui) return;
        sky.renderSkyBar(g, g.guiWidth(), g.guiHeight(), barFade, delta.getGameTimeDeltaPartialTick(false));
    }

    /**
     * Can stars be picked, and the details bar show? While the patch is open and the player looks into
     * it at full size ({@link ConstellationGaze#usable}), or stands in a constellation block (test worlds).
     */
    static boolean usable() {
        return ConstellationClient.patchOpen() && (ConstellationClient.inside() || ConstellationClient.GAZE.usable());
    }

    /** The bar's fade, one frame on: toward 1 while shown, toward 0 after. */
    static double step(double fade, boolean show, long dtMs) {
        double d = dtMs / (double) FADE_MS;
        return show ? Math.min(1.0, fade + d) : Math.max(0.0, fade - d);
    }
}
