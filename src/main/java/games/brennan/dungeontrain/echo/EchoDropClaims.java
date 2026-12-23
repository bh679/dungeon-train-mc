package games.brennan.dungeontrain.echo;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.loot.VaultFindSerials;
import games.brennan.dungeontrain.loot.VaultFindStamper;
import games.brennan.dungeontrain.net.relay.EchoDropClaimClient;
import games.brennan.dungeontrain.net.relay.EchoDropClaimClient.Answer;
import games.brennan.dungeontrain.net.relay.EchoDropClaimClient.Mending;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Settles what an echo drops. Everything it lets go of in one tick shares one claim on the relay, which
 * answers two things:
 * <ul>
 *   <li><b>its own Mending gear</b> ({@link EchoMending}), let go at its death, is held until the answer:
 *       a first death drops it as it is, anything else drops it without Mending. It always drops: on no
 *       answer within {@link #DEADLINE_MS}, and when the server stops, it lands without Mending;</li>
 *   <li><b>the drop's number</b> ({@link EchoDropNumber}), written on its gear. Other gear drops at once
 *       and is numbered where it lies, or in whichever inventory it turns up.</li>
 * </ul>
 *
 * <p>Server thread only, apart from the relay's answers, which are queued for {@link #tick}.</p>
 */
public final class EchoDropClaims {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Longest wait for the relay; both of the client's tries fit inside it. */
    static final long DEADLINE_MS = 10_000L;

    private record Held(ItemStack stack, Map<String, Integer> own) {}

    /** {@code asker} is null when nobody here uses internet features. */
    private record Pending(UUID claimId, String key, ResourceKey<Level> dimension, Vec3 pos, UUID killer,
                           UUID asker, long deadlineMs, List<Held> held, List<UUID> waiting) {
        Pending holding(Held more) {
            return new Pending(claimId, key, dimension, pos, killer, asker, deadlineMs, plus(held, more), waiting);
        }

        Pending numbering(UUID more) {
            return new Pending(claimId, key, dimension, pos, killer, asker, deadlineMs, held, plus(waiting, more));
        }

        private static <T> List<T> plus(List<T> list, T more) {
            List<T> out = new ArrayList<>(list);
            out.add(more);
            return List.copyOf(out);
        }
    }

    private record Settled(UUID request, Answer answer) {}

    /** What each echo has let go of this tick, by its entity id; asked about at the end of the tick. */
    private static final Map<UUID, Pending> OPEN = new HashMap<>();
    /** Asked and waiting, by request. */
    private static final Map<UUID, Pending> ASKED = new HashMap<>();
    private static final Queue<Settled> ANSWERS = new ConcurrentLinkedQueue<>();
    private static MendingDropLedger ledger;

    private EchoDropClaims() {}

    // ---------------- what an echo lets go of ----------------

    /** The dying {@code mob} lets go of {@code stack}, which holds Mending items of its own. Takes the stack over. */
    public static void onDeathDrop(LivingEntity mob, ItemStack stack) {
        String key = EchoMending.keyOf(mob).orElse(null);
        if (key == null || !(mob.level() instanceof ServerLevel level)) return;
        Held held = new Held(stack.copy(), EchoMending.take(mob, stack));
        Pending open = open(level, mob, key);
        // Lost to the void: the gear is gone either way, so it must not use up the echo's one drop.
        // Nobody here uses the internet: this install decides for its own echoes. One the relay sent needs the relay.
        if (isInVoid(level, mob) || ledger().isUsed(key)
                || open.asker() == null && HackedEchoItems.relayEcho(mob).isPresent()) {
            dropPlain(mob, held);
            return;
        }
        OPEN.put(mob.getUUID(), open.holding(held));
    }

    /** Drops {@code stack} at a living echo's feet without its Mending: its pack has no room to keep it. */
    public static void dropPlain(LivingEntity mob, ItemStack stack) {
        dropPlain(mob, new Held(stack.copy(), EchoMending.take(mob, stack)));
    }

    /** Straight to vanilla's drop, past PlayerMob's release gate, which has already asked. */
    private static void dropPlain(LivingEntity mob, Held held) {
        mob.spawnAtLocation(EchoMending.strip(held.stack(), held.own()));
    }

    /**
     * {@code mob} is dropping {@code stack} into the world right now ({@code Entity.spawnAtLocation}).
     * Gear an echo drops waits for this drop's number. No-throw: the item drops either way.
     */
    public static void onDrop(LivingEntity mob, ItemStack stack) {
        try {
            String key = EchoMending.keyOf(mob).orElse(null);
            if (key == null || !(mob.level() instanceof ServerLevel level)) return;
            EchoDropNumber.clear(stack);
            if (!EchoDropNumber.eligible(stack) || RunIntegrity.isOffRecordWorld() || isInVoid(level, mob)) return;
            Pending open = open(level, mob, key);
            if (open.asker() == null) return;
            UUID waiting = UUID.randomUUID();
            EchoDropNumber.await(stack, waiting);
            OPEN.put(mob.getUUID(), open.numbering(waiting));
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] echo drop number failed: {}", t.toString());
        }
    }

    private static boolean isInVoid(ServerLevel level, Entity mob) {
        return mob.getY() < level.getMinBuildHeight();
    }

    /** This tick's claim for {@code mob}, new when it has let go of nothing yet. */
    private static Pending open(ServerLevel level, LivingEntity mob, String key) {
        Pending open = OPEN.get(mob.getUUID());
        if (open != null) return open;
        UUID killer = mob.getKillCredit() instanceof ServerPlayer p ? p.getUUID() : null;
        return new Pending(EchoMending.claimId(mob), key, level.dimension(), mob.position(), killer,
            asker(level, mob, killer).orElse(null), System.currentTimeMillis() + DEADLINE_MS, List.of(), List.of());
    }

    /** The player the claim is made for: the killer, else the nearest, among those who allow internet features. */
    private static Optional<UUID> asker(ServerLevel level, LivingEntity mob, UUID killer) {
        if (NetworkConsentMirror.isGranted(killer)) return Optional.of(killer);
        Comparator<ServerPlayer> nearest = Comparator.comparingDouble(p ->
            p.level() == level ? p.distanceToSqr(mob) : Double.MAX_VALUE);
        return level.getServer().getPlayerList().getPlayers().stream()
            .filter(NetworkConsentMirror::isGranted).min(nearest).map(ServerPlayer::getUUID);
    }

    // ---------------- asking and settling ----------------

    /** Asks about this tick's drops and settles everything answered or out of time. */
    public static void tick(MinecraftServer server) {
        if (!OPEN.isEmpty()) {
            List<Pending> now = List.copyOf(OPEN.values());
            OPEN.clear();
            now.forEach(EchoDropClaims::ask);
        }
        for (Settled s = ANSWERS.poll(); s != null; s = ANSWERS.poll()) {
            Pending p = ASKED.remove(s.request());
            if (p != null) settle(server, p, s.answer());   // null: came after the deadline
        }
        if (ASKED.isEmpty()) return;
        long now = System.currentTimeMillis();
        List<UUID> late = ASKED.entrySet().stream()
            .filter(e -> now > e.getValue().deadlineMs()).map(Map.Entry::getKey).toList();
        late.forEach(id -> settle(server, ASKED.remove(id), Answer.NONE));
    }

    private static void ask(Pending p) {
        UUID request = UUID.randomUUID();
        ASKED.put(request, p);
        if (p.asker() == null) {
            ANSWERS.add(new Settled(request, new Answer(Mending.FIRST, OptionalInt.empty())));
        } else {
            EchoDropClaimClient.claim(p.claimId(), p.key(), p.asker(), !p.held().isEmpty(),
                answer -> ANSWERS.add(new Settled(request, answer)));
        }
    }

    private static void settle(MinecraftServer server, Pending p, Answer answer) {
        if (!p.held().isEmpty()) {
            if (answer.mending() != Mending.UNANSWERED) ledger().markUsed(p.key());
            drop(server, p, answer.mending() == Mending.FIRST, answer.serial());
        }
        if (answer.serial().isPresent()) number(server, p, answer.serial().getAsInt());
    }

    /** Server stopping, before the last save: everything held lands without Mending. */
    public static void settleAll(MinecraftServer server) {
        tick(server);
        List<Pending> rest = List.copyOf(ASKED.values());
        ASKED.clear();
        ANSWERS.clear();
        rest.forEach(p -> settle(server, p, Answer.NONE));
        ledger = null;
    }

    private static void drop(MinecraftServer server, Pending p, boolean keepMending, OptionalInt serial) {
        ServerLevel level = server.getLevel(p.dimension());
        if (level == null) return;
        Vec3 at = HackedDropClaims.landingSpot(level, p.killer(), p.pos());
        for (Held held : p.held()) {
            ItemStack stack = keepMending ? held.stack() : EchoMending.strip(held.stack(), held.own());
            EchoDropNumber.clear(stack);
            if (serial.isPresent() && EchoDropNumber.eligible(stack)) EchoDropNumber.stamp(stack, serial.getAsInt());
            ItemEntity item = new ItemEntity(level, at.x, at.y + 0.25, at.z, stack);
            item.setDefaultPickUpDelay();
            level.addFreshEntity(item);
        }
        LOGGER.info("[DungeonTrain] Echo let go of {} held stack(s) at {} (first death: {}).",
            p.held().size(), at, keepMending);
    }

    /** Numbers the gear that dropped at once: on the ground, else when it next turns up in an inventory. */
    private static void number(MinecraftServer server, Pending p, int serial) {
        if (p.waiting().isEmpty()) return;
        Set<UUID> left = new HashSet<>(p.waiting());
        ServerLevel level = server.getLevel(p.dimension());
        if (level != null) {
            for (Entity entity : level.getAllEntities()) {
                if (!(entity instanceof ItemEntity item)) continue;
                Optional<UUID> claim = EchoDropNumber.pendingClaim(item.getItem());
                if (claim.isEmpty() || !left.remove(claim.get())) continue;
                ItemStack numbered = item.getItem().copy();
                EchoDropNumber.stamp(numbered, serial);
                item.setItem(numbered);
            }
        }
        if (left.isEmpty()) return;
        VaultFindSerials serials = VaultFindSerials.get(server);
        left.forEach(claim -> serials.put(claim, serial));
        VaultFindStamper.sweep(server);
    }

    private static MendingDropLedger ledger() {
        if (ledger == null) ledger = MendingDropLedger.ofInstall();
        return ledger;
    }
}
