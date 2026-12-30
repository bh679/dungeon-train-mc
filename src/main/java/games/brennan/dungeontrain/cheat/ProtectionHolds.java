package games.brennan.dungeontrain.cheat;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Keeps a player from harm for a few seconds while DT moves them: the intro cinematic,
 * {@code /dtp} and its relatives, and the rescues that land a player on a deck the client has not
 * received yet.
 *
 * <p><b>Why not the vanilla flag.</b> {@code Entity.setInvulnerable} is saved in the player's NBT.
 * Every window that set it had to clear it again on every way out, and two did not on logout, so a
 * quit, crash or autosave inside one saved a character no mob would target and nothing but the void
 * could hurt, for the rest of that life and outside Free Play. These holds live in memory only, run
 * out on the server tick, and are capped per reason ({@link HoldBook.Reason}), so none can reach a
 * save or outlast its purpose. DT must never set the vanilla flag on a player
 * ({@code ProtectionFlagSourceScanTest}); {@link ProtectionFlagWatch} clears it on a live run.</p>
 *
 * <p>While held, a player is immune to what the vanilla flag blocks (the void and {@code /kill}
 * still get through) and no mob picks them as a target.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ProtectionHolds {

    /** Why a hold was taken; each has its own cap. */
    public enum Reason {
        INTRO(HoldBook.Reason.INTRO),
        PLACEMENT(HoldBook.Reason.PLACEMENT),
        RESCUE(HoldBook.Reason.RESCUE);

        private final HoldBook.Reason book;

        Reason(HoldBook.Reason book) {
            this.book = book;
        }

        /** The longest this reason may ever hold a player, in ticks. */
        public int maxTicks() {
            return book.maxTicks;
        }
    }

    private static final HoldBook BOOK = new HoldBook();

    private ProtectionHolds() {}

    /** Keep {@code player} from harm for {@code ticks} (capped by the reason), replacing that reason's previous hold. */
    public static void hold(ServerPlayer player, Reason reason, int ticks) {
        player.resetFallDistance();
        BOOK.hold(player.getUUID(), reason.book, ticks, now(player.server));
    }

    /** End {@code reason}'s hold on {@code player}. Holds taken for other reasons stay. */
    public static void release(ServerPlayer player, Reason reason) {
        BOOK.release(player.getUUID(), reason.book);
    }

    /** End every hold on {@code player}, whatever it was taken for. */
    public static void releaseAll(ServerPlayer player) {
        BOOK.forget(player.getUUID());
    }

    public static boolean isHeld(ServerPlayer player) {
        return BOOK.isHeld(player.getUUID(), now(player.server));
    }

    private static long now(MinecraftServer server) {
        return server.getTickCount();
    }

    @SubscribeEvent
    public static void onInvulnerabilityCheck(EntityInvulnerabilityCheckEvent event) {
        if (event.isInvulnerable()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (blocksDamage(event.getSource()) && isHeld(player)) {
            event.setInvulnerable(true);
        }
    }

    /** What the vanilla flag let through still gets through: the void, {@code /kill}, a creative player's hit. */
    private static boolean blocksDamage(DamageSource source) {
        return !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) && !source.isCreativePlayer();
    }

    @SubscribeEvent
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        LivingEntity target = event.getNewAboutToBeSetTarget();
        if (target instanceof ServerPlayer player && isHeld(player)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (BOOK.isEmpty()) return;
        BOOK.expire(now(event.getServer()));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        BOOK.forget(event.getEntity().getUUID());
    }

    /**
     * Lowest priority and never for a cancelled death, so a totem that saves the player keeps its rescue hold.
     * Every save runs ahead of this ({@code ArchiveResetDeathEvents} lists them; its test holds the order).
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) BOOK.forget(player.getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        BOOK.clear();
    }
}
