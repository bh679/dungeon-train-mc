package games.brennan.dungeontrain.client.perks.feature;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.effects.warlock.LightningPath;
import games.brennan.dungeontrain.perks.effects.warlock.SummonLightningPacket;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * Sacrificial Lightning's trigger ({@link WarlockPerks#SUMMON_LIGHTNING}): attack pressed with an empty hand while looking at a living entity within
 * {@link WarlockPerks#LIGHTNING_RANGE}, with no block in the way. Torches, plants and blocks with gaps
 * (bars, grates, leaves) aren't in the way ({@link LightningPath}), even within reach. The press becomes
 * the cast (no punch) and goes to the server, which checks it again. A press at nothing living, or at an
 * armour stand, is left to vanilla, and so is any press while the cast would cost more health than the
 * player has.
 *
 * <p>With a block under the crosshair vanilla repeats the attack event every tick the button is held. Only
 * the first of those may cast, or holding on would pay for strike after strike; the rest of a press that
 * cast does nothing (no mining), and the rest of one that didn't keeps mining.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class SummonLightningInput {

    /** Attack was already down when the last tick ended, so an event now is a held button, not a press. */
    private static boolean held;
    /** The press now under way was a cast. */
    private static boolean pressCast;

    private SummonLightningInput() {}

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        held = Minecraft.getInstance().options.keyAttack.isDown();
        if (!held) pressCast = false;
    }

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || player.isSpectator() || !player.getMainHandItem().isEmpty()) return;
        boolean atBlock = mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK;
        if (atBlock && pressCast) {
            event.setSwingHand(false);
            event.setCanceled(true);
            return;
        }
        if (atBlock && held) return;
        int rank = Perks.rank(player, WarlockPerks.SUMMON_LIGHTNING);
        if (rank <= 0) return;
        // too weak to pay for it: just a punch, no message
        if (!player.getAbilities().instabuild && WarlockPerks.tooWeakToCast(rank, player.getHealth())) return;
        Entity target = lookedAt(player);
        if (target == null) return;
        pressCast = true;
        DungeonTrainNet.sendToServer(new SummonLightningPacket(target.getId()));
        event.setSwingHand(true);
        event.setCanceled(true);
    }

    /** The living entity under the crosshair within range, if nothing that stops lightning is before it. */
    private static Entity lookedAt(LocalPlayer player) {
        double range = WarlockPerks.LIGHTNING_RANGE;
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1.0f).scale(range));
        AABB sweep = player.getBoundingBox().expandTowards(end.subtract(eye)).inflate(1.0);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, eye, end, sweep,
            e -> e instanceof LivingEntity && !(e instanceof ArmorStand) && e.isAlive() && !e.isSpectator() && e.isPickable(),
            range * range);
        if (hit == null) return null;
        return LightningPath.clear(player.level(), eye, hit.getLocation()) ? hit.getEntity() : null;
    }
}
