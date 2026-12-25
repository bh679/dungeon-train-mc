package games.brennan.dungeontrain.client;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinterface.entity.entities_stick_sublevels.EntityStickExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Lets a player ride a saddled horse, donkey, mule or other living mount on a moving carriage.
 *
 * <p><b>The bug (report HSHBW0FM):</b> on the client Sable keeps a stored on-carriage spot for every
 * entity but the local player, and its {@code Entity.tick} hook puts the entity back there each
 * tick. The spot is only moved by the server's position packets. Vanilla ignores those for a mount
 * this client steers, which a saddle makes it do, so the spot froze and the mount was pulled back to
 * where it was saddled up, every tick.</p>
 *
 * <p><b>The fix:</b> just before the steered mount ticks, its stored spot is set to where it is now.
 * Sable's reset then moves it nowhere, but still counts it as on that carriage, which is what makes
 * the carriage carry it. Off the train there is no spot to store.</p>
 *
 * <p>After the tick the packet baseline is set to the on-carriage position as well. Vanilla keeps it
 * at the mount's world position while steered, but Sable's server sends moves in the carriage's own
 * coordinates, so the first moves after dismounting would land in the wrong frame.</p>
 *
 * <p>Checked against {@code sable-2.0.6+mc1.21.1}. <b>Re-verify on any {@code sable_version}
 * bump</b>: this relies on Sable's reset running in {@code Entity.tick}, ahead of the mount's own
 * movement.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class RiddenMountOnTrain {

    private RiddenMountOnTrain() {}

    @SubscribeEvent
    public static void beforeTick(EntityTickEvent.Pre event) {
        Entity entity = event.getEntity();
        if (!isSteeredMount(entity)) return;
        ((EntityStickExtension) entity).sable$setPlotPosition(spotOnCarriage(entity.position(), carriagePose(entity)));
    }

    @SubscribeEvent
    public static void afterTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (!isSteeredMount(entity)) return;
        Vec3 spot = spotOnCarriage(entity.position(), carriagePose(entity));
        if (spot != null) entity.syncPacketPositionCodec(spot.x, spot.y, spot.z);
    }

    /** Where {@code position} is in the carriage's own coordinates; null when it is on no carriage. */
    @Nullable
    static Vec3 spotOnCarriage(Vec3 position, @Nullable Pose3dc carriage) {
        return carriage == null ? null : carriage.transformPositionInverse(position);
    }

    @Nullable
    private static Pose3dc carriagePose(Entity entity) {
        SubLevel carriage = Sable.HELPER.getTrackingSubLevel(entity);
        return carriage == null || carriage.isRemoved() ? null : carriage.logicalPose();
    }

    /** Living mounts only: Sable stores a spot for nothing else. */
    private static boolean isSteeredMount(Entity entity) {
        if (!(entity instanceof LivingEntity) || !entity.level().isClientSide) return false;
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && player.getControlledVehicle() == entity;
    }
}
