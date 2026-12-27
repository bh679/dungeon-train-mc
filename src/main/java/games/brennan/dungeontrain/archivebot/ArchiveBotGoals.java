package games.brennan.dungeontrain.archivebot;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * The Archive Bot's own goals. Every walk target is a world point recomputed from the bot's frame
 * ({@link ArchiveBotFrame}) and re-pathed every second, so the bot keeps up with a moving carriage.
 */
final class ArchiveBotGoals {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Ticks between re-paths toward a moving point. */
    static final int REPATH_TICKS = 20;

    private ArchiveBotGoals() {}

    /**
     * Run from whoever last hit the bot, error face on, for {@link ArchiveBotEntity#FLEE_TICKS}. Runs
     * to free cells of its own frame, so on a carriage it stays on the carriage.
     */
    static final class Flee extends Goal {
        private static final double SPEED = 1.4;
        private static final int RADIUS = 6;
        private final ArchiveBotEntity bot;
        @Nullable
        private ArchiveBotFrame frame;
        @Nullable
        private BlockPos spot;
        private int repath;

        Flee(ArchiveBotEntity bot) {
            this.bot = bot;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return bot.isFleeing();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            repath = 0;
            spot = null;
        }

        @Override
        public void tick() {
            if (!(bot.level() instanceof ServerLevel level)) return;
            if (--repath <= 0) {
                repath = REPATH_TICKS;
                pickSpot(level);
            }
            if (spot == null || frame == null) return;
            Vec3 goal = frame.toWorld(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
            if (goal != null) bot.walkTo(goal, SPEED);
        }

        private void pickSpot(ServerLevel level) {
            ArchiveBotFrame now = ArchiveBotFrame.of(bot);
            LivingEntity from = bot.fleeFrom();
            boolean arrived = spot != null && frame != null && frame.sameAs(now)
                && frame.blockAt(bot.getX(), bot.getY(), bot.getZ()).distSqr(spot) <= 1.0;
            if (spot == null || frame == null || !frame.sameAs(now) || arrived) {
                frame = now;
                Vec3 away = from != null ? from.position() : bot.position();
                spot = ArchiveBotScan.fleeSpot(bot, level, frame, away, RADIUS);
            }
        }

        @Override
        public void stop() {
            bot.stopWalking();
            spot = null;
        }
    }

    /** While a player has the bot's archive open, or just offered it an item: stand still and face them. */
    static final class StayWithReader extends Goal {
        private final ArchiveBotEntity bot;

        StayWithReader(ArchiveBotEntity bot) {
            this.bot = bot;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return bot.faceTarget() != null;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            bot.stopWalking();
        }

        @Override
        public void tick() {
            Player target = bot.faceTarget();
            if (target == null) return;
            bot.getLookControl().setLookAt(target, 30f, 30f);
            bot.turnToward(target);
        }
    }

    /**
     * Walk to a bookshelf, lectern, chest, barrel or dropped item it can see and scan it, then move on.
     * Sight is re-checked on the way and while scanning ({@link ArchiveBotScan#canSee}); a target that
     * stays hidden is dropped and remembered like a finished one.
     */
    static final class Scan extends Goal {
        /** Ticks spent scanning one target. */
        static final int SCAN_TICKS = 70;
        /** Ticks the bot may walk toward one target before giving up on it. */
        private static final int WALK_LIMIT = 200;
        /** Ticks between looks for a new target. */
        private static final int MIN_GAP = 60;
        private static final int GAP_SPREAD = 60;
        /** Close enough to scan: horizontal reach to the target's centre, and height either way. */
        private static final double SCAN_REACH_SQR = 2.5 * 2.5;
        private static final double SCAN_REACH_Y = 3.5;
        /** At the chosen free cell (squared, horizontal): scan from here whatever the reach says. */
        private static final double ARRIVED_SQR = 0.6 * 0.6;
        private static final double SPEED = 1.0;
        /** Ticks between line-of-sight checks while walking to the target and scanning it. */
        static final int SIGHT_CHECK_TICKS = 5;
        /** Checks in a row the target may be hidden before the bot gives up on it (a post passing by). */
        static final int HIDDEN_CHECKS_ALLOWED = 2;

        private final ArchiveBotEntity bot;
        @Nullable
        private ArchiveBotScan.Target target;
        private int nextLook;
        private int walked;
        private int scanned;
        private int repath;
        private int sightCheck;
        private int hiddenChecks;

        Scan(ArchiveBotEntity bot) {
            this.bot = bot;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (bot.isBusy() || --nextLook > 0) return false;
            nextLook = MIN_GAP + bot.getRandom().nextInt(GAP_SPREAD);
            if (!(bot.level() instanceof ServerLevel level)) return false;
            target = ArchiveBotScan.pick(bot, level, ArchiveBotFrame.of(bot), bot.memory()::recent);
            if (target != null) {
                LOGGER.debug("[DungeonTrain] ArchiveBot sight: bot {} picked {} face={} item={}", bot.getId(),
                    target.block(), target.face(), target.item() == null ? null : target.item().getId());
            }
            return target != null;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public boolean canContinueToUse() {
            return target != null && !bot.isBusy() && target.point() != null
                && walked < WALK_LIMIT && scanned < SCAN_TICKS && hiddenChecks < HIDDEN_CHECKS_ALLOWED;
        }

        @Override
        public void start() {
            walked = 0;
            scanned = 0;
            repath = 0;
            sightCheck = SIGHT_CHECK_TICKS;
            hiddenChecks = 0;
        }

        @Override
        public void tick() {
            Vec3 point = target.point();
            if (point == null) return;
            if (--sightCheck <= 0 && bot.level() instanceof ServerLevel level) {
                sightCheck = SIGHT_CHECK_TICKS;
                // Out of sight (a wall between, or round the back of a chiselled shelf): only a few
                // checks in a row, then canContinueToUse lets it go.
                hiddenChecks = ArchiveBotScan.canSee(bot, level, target) ? 0 : hiddenChecks + 1;
                if (hiddenChecks >= HIDDEN_CHECKS_ALLOWED) {
                    LOGGER.debug("[DungeonTrain] ArchiveBot sight: bot {} dropped {} (out of sight)", bot.getId(),
                        target.block());
                    bot.setScanning(false);
                    return;
                }
            }
            bot.getLookControl().setLookAt(point.x, point.y, point.z);
            double dx = point.x - bot.getX();
            double dz = point.z - bot.getZ();
            Vec3 walk = target.walkTo();
            boolean atStand = walk != null && bot.position().subtract(walk).horizontalDistanceSqr() < ARRIVED_SQR;
            boolean inReach = dx * dx + dz * dz <= SCAN_REACH_SQR && Math.abs(point.y - bot.getEyeY()) <= SCAN_REACH_Y;
            if (atStand || inReach) {
                if (scanned == 0) bot.stopWalking();
                scanned++;
                bot.setScanning(true);
                return;
            }
            walked++;
            if (walk != null) bot.walkTo(walk, SPEED);
        }

        @Override
        public void stop() {
            if (target != null) bot.memory().remember(target.key(), bot.level().getGameTime());
            boolean finished = target != null && scanned >= SCAN_TICKS;
            target = null;
            bot.setScanning(false);
            bot.stopWalking();
            // A whole scan read: think it over, until it next moves. A dropped scan has nothing to think about.
            if (finished) bot.startThinking();
        }
    }

    /** Stroll to a free cell of the bot's own frame now and then, re-pathing as the carriage moves. */
    static final class Wander extends Goal {
        private static final int RADIUS = 6;
        private static final double SPEED = 0.8;
        private static final int CHANCE = 120;
        private static final int LIMIT = 160;
        private final ArchiveBotEntity bot;
        @Nullable
        private ArchiveBotFrame frame;
        @Nullable
        private BlockPos spot;
        private int walked;
        private int repath;

        Wander(ArchiveBotEntity bot) {
            this.bot = bot;
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            if (bot.isBusy() || bot.getRandom().nextInt(CHANCE) != 0) return false;
            if (!(bot.level() instanceof ServerLevel level)) return false;
            frame = ArchiveBotFrame.of(bot);
            spot = ArchiveBotScan.wanderSpot(bot, level, frame, RADIUS);
            return spot != null;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            walked = 0;
            repath = 0;
        }

        @Override
        public boolean canContinueToUse() {
            if (bot.isBusy() || spot == null || frame == null || !frame.valid() || ++walked >= LIMIT) return false;
            return frame.blockAt(bot.getX(), bot.getY(), bot.getZ()).distSqr(spot) > 1.0;
        }

        @Override
        public void tick() {
            Vec3 goal = frame.toWorld(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
            if (goal != null) bot.walkTo(goal, SPEED);
        }

        @Override
        public void stop() {
            bot.stopWalking();
            spot = null;
        }
    }
}
