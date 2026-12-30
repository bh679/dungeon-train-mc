package games.brennan.dungeontrain.combat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.train.NearbyCarriages;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.slf4j.Logger;

/**
 * How a hostile mob breaks a cobweb, shared by {@link MobBreakWebGoal} (its own) and
 * {@link MobFreeWebbedAllyGoal} (a friend's): from which level, which web, and how long it takes. Webs go the
 * way boats do ({@link BoatBreaking}), only much later in a run.
 */
final class WebBreaking {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The Diff-Level mobs start freeing each other at. Below it a web holds any mob. */
    static final int ALLY_LEVEL = 21;
    /** The Diff-Level they start breaking their own webs at. */
    static final int OWN_LEVEL = 81;
    /** The longest a web takes. A fist would need 20 seconds, and a mob crawls out of one sooner. */
    static final int MAX_TICKS = 100;

    private static final int SWING_EVERY_TICKS = 5;
    /** Padding around a carriage's box when looking for the carriages a mob is in. */
    private static final double CARRIAGE_PAD = 2.0;
    /** A mob only brushing a web's face is not in it. */
    private static final double TOUCH_INSET = 1.0e-3;
    private static final int LAST_CRACK_STAGE = 9;

    private WebBreaking() {}

    static boolean freesAllies(int diffLevel) {
        return diffLevel >= ALLY_LEVEL;
    }

    static boolean freesItself(int diffLevel) {
        return diffLevel >= OWN_LEVEL;
    }

    /** How long a web takes a mob: a player's time with the same item, but never over {@link #MAX_TICKS}. */
    static int breakTicks(int playerTicks) {
        return Math.min(playerTicks, MAX_TICKS);
    }

    /** One cobweb, in the frame of the carriage it is on or the world's. */
    record Web(BuildFrame frame, BlockPos cell) {

        BlockState state() {
            return frame.state(cell);
        }

        Vec3 worldCentre() {
            return frame.toWorld(Vec3.atCenterOf(cell));
        }

        /** Still there, with {@code mob} still in it. */
        boolean holds(Mob mob) {
            return !frame.gone() && isWeb(state()) && boxIn(frame, mob.getRootVehicle()).intersects(new AABB(cell));
        }
    }

    /**
     * The web {@code mob} is stuck in, the nearest to its middle, or null. A rider is stuck when its mount is.
     * Spiders never are: webs don't slow them.
     */
    static Web touching(ServerLevel level, Mob mob) {
        Entity body = mob.getRootVehicle();
        if (body instanceof Spider) return null;
        Web best = nearestIn(new BuildFrame(level, null), body);
        if (best != null) return best;
        for (ManagedShip ship : NearbyCarriages.nearestTwo(level, body.getX(), body.getY(), body.getZ(), CARRIAGE_PAD)) {
            if (!(ship instanceof SableManagedShip sable)) continue;
            BuildFrame frame = new BuildFrame(level, sable);
            best = frame.gone() ? null : nearestIn(frame, body);
            if (best != null) return best;
        }
        return null;
    }

    private static Web nearestIn(BuildFrame frame, Entity body) {
        AABB box = boxIn(frame, body);
        Vec3 middle = box.getCenter();
        BlockPos best = null;
        for (BlockPos cell : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (!frame.onCarriage() && !frame.level().isLoaded(cell)) continue;
            if (!isWeb(frame.state(cell))) continue;
            if (best == null || cell.distToCenterSqr(middle) < best.distToCenterSqr(middle)) best = cell.immutable();
        }
        return best == null ? null : new Web(frame, best);
    }

    private static boolean isWeb(BlockState state) {
        return state.getBlock() instanceof WebBlock;
    }

    /** {@code body}'s box in {@code frame}: a carriage may sit turned against the world. */
    private static AABB boxIn(BuildFrame frame, Entity body) {
        AABB world = body.getBoundingBox().deflate(TOUCH_INSET);
        if (!frame.onCarriage()) return world;
        return new AABB(frame.toFrame(world.getMinPosition()), frame.toFrame(world.getMaxPosition()));
    }

    /** One mob's work on the webs holding a mob (itself or a friend), web after web. */
    static final class Work {

        private final Mob worker;
        private Web web;
        private InteractionHand hand = InteractionHand.MAIN_HAND;
        private int ticks;
        private int needed;
        private int lastStage;

        Work(Mob worker) {
            this.worker = worker;
        }

        /** Work a tick on whatever web holds {@code stuck}. False when none does, or it may not be broken. */
        boolean tick(ServerLevel level, Mob stuck) {
            if (web == null || !web.holds(stuck)) {
                stop();
                Web next = touching(level, stuck);
                if (next == null || !EventHooks.onEntityDestroyBlock(worker, next.cell(), next.state())) return false;
                begin(level, next);
            }
            if (ticks++ % SWING_EVERY_TICKS == 0) worker.swing(hand);
            int stage = Math.min(LAST_CRACK_STAGE, ticks * (LAST_CRACK_STAGE + 1) / needed);
            if (stage != lastStage) {
                MobBlockBreaking.sendCrack(level, worker, web.worldCentre(), web.cell(), stage);
                lastStage = stage;
            }
            return ticks < needed || finish(level);
        }

        private void begin(ServerLevel level, Web next) {
            web = next;
            ticks = 0;
            lastStage = -1;
            BlockState state = next.state();
            hand = worker.getOffhandItem().getDestroySpeed(state) > worker.getMainHandItem().getDestroySpeed(state)
                    ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            float hardness = state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            needed = Math.max(1, breakTicks(
                    MobBlockBreaking.ticks(level, worker, worker.getItemInHand(hand), state, hardness)));
        }

        private boolean finish(ServerLevel level) {
            Web done = web;
            stop();
            ItemStack tool = worker.getItemInHand(hand);
            BlockPos worldPos = BlockPos.containing(done.worldCentre());
            SableManagedShip ship = done.frame().ship();
            boolean broke = MobBlockBreaking.breakBlock(level, worker, tool, ship, ship == null ? null : ship.subLevel(),
                    done.cell(), worldPos);
            // Remembered like a player's change, or the room's next copy would bring the web back.
            if (broke && ship == null && level.dimension().equals(Level.OVERWORLD)) {
                PortalCarriageEvents.markTouchedAt(level, worldPos);
            }
            LOGGER.debug("[DungeonTrain] {} broke a cobweb at {} carriage={} broke={}",
                    worker.getUUID(), worldPos, ship != null, broke);
            return broke;
        }

        /** Drop the web being worked on and clear its crack. */
        void stop() {
            if (web != null && lastStage >= 0 && !web.frame().gone()) {
                MobBlockBreaking.sendCrack(web.frame().level(), worker, web.worldCentre(), web.cell(), -1);
            }
            web = null;
            lastStage = -1;
        }
    }
}
