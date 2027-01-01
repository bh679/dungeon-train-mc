package games.brennan.dungeontrain.combat;

import com.mojang.datafixers.util.Pair;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Shows the block or pearl a mob is about to use in its main hand, from the moment it means to use it, so players
 * can see it coming. Only what players see changes: the mob keeps its real weapon, so nothing can be lost or
 * duplicated if it dies, converts or is saved meanwhile, and a skeleton doesn't rebuild its goals from inside one.
 *
 * <p>A goal calls {@link #show} again and again for as long as it means to use the item. Server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MobHand {

    /** What the item is out for. */
    enum Use { BLOCK_EXIT, BUILD, PEARL }

    /** How long an item is out before it is used. */
    static final int READY_TICKS = 10;
    /** Sent again this often, in case the mob's real equipment was sent meanwhile. */
    private static final int RESEND_TICKS = 10;
    /** A hold not renewed for this long is over: its goal is gone. */
    static final int STALE_TICKS = 40;

    /** One item out. {@code since}, {@code renewed} and {@code sent} are the mob's own ticks. */
    record Held(Use use, ItemStack stack, int since, int renewed, int sent) {

        boolean stale(int now) {
            return now - renewed > STALE_TICKS;
        }
    }

    private static final Map<Mob, Held> HELD = new WeakHashMap<>();

    private MobHand() {}

    /**
     * Put {@code stack} in {@code mob}'s hand for {@code use}, or keep it there. False if the hand is taken by
     * another use, unless {@code takeOver}.
     */
    static boolean show(Mob mob, Use use, ItemStack stack, boolean takeOver) {
        int now = mob.tickCount;
        Held before = HELD.get(mob);
        if (!free(before, use, now, takeOver)) return false;
        boolean same = before != null && before.use() == use && !before.stale(now)
                && ItemStack.isSameItem(before.stack(), stack);
        boolean send = !same || now - before.sent() >= RESEND_TICKS;
        HELD.put(mob, new Held(use, stack, same ? before.since() : now, now, send ? now : before.sent()));
        if (send) broadcast(mob, stack);
        return true;
    }

    /** Whether {@code use} may have a hand that holds {@code held} (null = nothing). */
    static boolean free(Held held, Use use, int now, boolean takeOver) {
        return held == null || takeOver || held.use() == use || held.stale(now);
    }

    /** Whether {@code mob} has had the item for {@code use} out long enough to use it. */
    static boolean ready(Mob mob, Use use) {
        return ready(HELD.get(mob), use, mob.tickCount);
    }

    static boolean ready(Held held, Use use, int now) {
        return held != null && held.use() == use && now - held.since() >= READY_TICKS;
    }

    /** Done with {@code use}: show the mob's own weapon again. Nothing happens if the hand holds something else. */
    static void hide(Mob mob, Use use) {
        Held held = HELD.get(mob);
        if (held == null || held.use() != use) return;
        HELD.remove(mob);
        broadcast(mob, mob.getMainHandItem());
    }

    private static void broadcast(Mob mob, ItemStack stack) {
        if (mob.level() instanceof ServerLevel level) level.getChunkSource().broadcast(mob, packet(mob, stack));
    }

    private static ClientboundSetEquipmentPacket packet(Mob mob, ItemStack stack) {
        return new ClientboundSetEquipmentPacket(mob.getId(), List.of(Pair.of(EquipmentSlot.MAINHAND, stack.copy())));
    }

    /** A player who comes into range meanwhile was just sent the real weapon. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getTarget() instanceof Mob mob) || !(event.getEntity() instanceof ServerPlayer player)) return;
        Held held = HELD.get(mob);
        if (held != null && !held.stale(mob.tickCount)) player.connection.send(packet(mob, held.stack()));
    }
}
