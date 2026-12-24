package games.brennan.dungeontrain.echo;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.net.relay.HackedEchoClaimClient;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.Iterator;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Flagged items a relay echo died with, held back until the relay says whether this is the item's one
 * release ({@link HackedEchoClaimClient}). A yes drops the item where the echo died; a no, no answer
 * within {@link #DEADLINE_MS}, or the server stopping first destroys it. Nothing is persisted: a
 * claim that outlives the session is lost, which is the fail-closed side.
 *
 * <p>The HTTP answer arrives off-thread and is only queued; the drop itself happens on the server
 * thread in {@link #tick}.</p>
 */
public final class HackedDropClaims {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How long a held item waits for the relay's yes before it is destroyed. */
    static final long DEADLINE_MS = 30_000L;
    /** Bound on held items, so a relay outage during a long fight cannot grow the map without limit. */
    static final int MAX_PENDING = 256;

    /** How close the killer must still be to the death spot for the item to land at their feet instead. */
    static final double KILLER_RADIUS = 48.0;

    private record Pending(ResourceKey<Level> dimension, Vec3 pos, UUID killer, ItemStack stack, long deadlineMs) {}

    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();
    private static final Queue<UUID> APPROVED = new ConcurrentLinkedQueue<>();

    private HackedDropClaims() {}

    /**
     * Hold {@code stack} (a flagged item {@code mob} died with) and ask the relay whether it may drop.
     * The stack is copied; the caller's stack is never dropped by PlayerMob.
     */
    public static void submit(Entity mob, ItemStack stack, String key, HackedEchoItems.RelayEcho echo) {
        if (mob == null || stack == null || stack.isEmpty() || key == null || echo == null) {
            return;
        }
        if (!(mob.level() instanceof ServerLevel level)) {
            return;
        }
        if (games.brennan.dungeontrain.cheat.RunIntegrity.isOffRecordWorld() || PENDING.size() >= MAX_PENDING) {
            return;   // test worlds never touch the relay; an overfull queue fails closed
        }
        UUID claimId = UUID.randomUUID();
        UUID killer = mob instanceof net.minecraft.world.entity.LivingEntity living
                && living.getKillCredit() instanceof net.minecraft.server.level.ServerPlayer p ? p.getUUID() : null;
        PENDING.put(claimId, new Pending(level.dimension(), mob.position(), killer, stack.copy(),
            System.currentTimeMillis() + DEADLINE_MS));
        HackedEchoClaimClient.claim(claimId, key, echo.leaseUuid(), echo.recordId(), () -> APPROVED.add(claimId));
    }

    /** Server thread: drop every approved item, destroy every expired one. */
    public static void tick(MinecraftServer server) {
        if (PENDING.isEmpty()) {
            APPROVED.clear();
            return;
        }
        for (UUID id = APPROVED.poll(); id != null; id = APPROVED.poll()) {
            Pending p = PENDING.remove(id);
            if (p != null && System.currentTimeMillis() <= p.deadlineMs()) {
                drop(server, p);
            }
        }
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<UUID, Pending>> it = PENDING.entrySet().iterator(); it.hasNext(); ) {
            if (now > it.next().getValue().deadlineMs()) {
                it.remove();
            }
        }
    }

    private static void drop(MinecraftServer server, Pending p) {
        ServerLevel level = server.getLevel(p.dimension());
        if (level == null) {
            return;
        }
        Vec3 at = landingSpot(level, p.killer(), p.pos());
        ItemEntity item = new ItemEntity(level, at.x, at.y + 0.25, at.z, p.stack());
        item.setDefaultPickUpDelay();
        level.addFreshEntity(item);
        LOGGER.info("[DungeonTrain] Echo released a held item at {}.", at);
    }

    /**
     * Where the released item lands. The answer comes back up to a few seconds after the death, and on a
     * moving train the carriage has moved on from that world position by then, so the item goes to the
     * killer's feet when they are still near; otherwise the death spot.
     */
    static Vec3 landingSpot(ServerLevel level, UUID killerId, Vec3 deathPos) {
        if (killerId != null
                && level.getPlayerByUUID(killerId) instanceof net.minecraft.server.level.ServerPlayer killer
                && killer.isAlive() && killer.position().distanceTo(deathPos) <= KILLER_RADIUS) {
            return killer.position();
        }
        return deathPos;
    }

    /** Server stopping: everything still held is destroyed. */
    public static void clearAll() {
        PENDING.clear();
        APPROVED.clear();
    }

    /** Test/inspection: how many items are held right now. */
    static int pendingCount() {
        return PENDING.size();
    }
}
