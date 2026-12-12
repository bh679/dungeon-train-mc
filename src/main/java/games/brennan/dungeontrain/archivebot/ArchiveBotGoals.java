package games.brennan.dungeontrain.archivebot;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * The Archive Bot's own goals. Every walk target is a world point recomputed from the bot's frame
 * ({@link ArchiveBotFrame}) and re-pathed every second, so the bot keeps up with a moving carriage.
 */
final class ArchiveBotGoals {

    /** Ticks between re-paths toward a moving point. */
    static final int REPATH_TICKS = 20;

    private ArchiveBotGoals() {}

    /** Run from whoever last hit the bot, error face on, for {@link ArchiveBotEntity#FLEE_TICKS}. */
    static final class Flee extends Goal {
        private static final double SPEED = 1.4;
        private static final double DISTANCE = 6.0;
        private final ArchiveBotEntity bot;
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
        public void start() {
            repath = 0;
        }

        @Override
        public void tick() {
            if (--repath > 0) return;
            repath = REPATH_TICKS;
            LivingEntity from = bot.fleeFrom();
            Vec3 away = from != null ? bot.position().subtract(from.position()) : Vec3.ZERO;
            if (away.horizontalDistanceSqr() < 1.0e-4) {
                double angle = bot.getRandom().nextDouble() * Math.PI * 2;
                away = new Vec3(Math.cos(angle), 0, Math.sin(angle));
            }
            Vec3 dir = new Vec3(away.x, 0, away.z).normalize().scale(DISTANCE);
            Vec3 goal = bot.position().add(dir);
            bot.getNavigation().moveTo(goal.x, goal.y, goal.z, SPEED);
        }

        @Override
        public void stop() {
            bot.getNavigation().stop();
        }
    }

    /** While a player has the bot's archive open: stand still and face them. */
    static final class StayWithReader extends Goal {
        private final ArchiveBotEntity bot;

        StayWithReader(ArchiveBotEntity bot) {
            this.bot = bot;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return bot.reader() != null;
        }

        @Override
        public void start() {
            bot.getNavigation().stop();
        }

        @Override
        public void tick() {
            Player reader = bot.reader();
            if (reader != null) bot.getLookControl().setLookAt(reader, 30f, 30f);
        }
    }

    /** Walk to a bookshelf, lectern, chest, barrel or dropped item and scan it, then move on. */
    static final class Scan extends Goal {
        /** Ticks spent scanning one target. */
        static final int SCAN_TICKS = 70;
        /** Ticks the bot may walk toward one target before giving up on it. */
        private static final int WALK_LIMIT = 200;
        /** Ticks between looks for a new target. */
        private static final int MIN_GAP = 60;
        private static final int GAP_SPREAD = 60;
        /** Close enough to scan (squared): a block's centre stands half a block off its face. */
        private static final double SCAN_RANGE_SQR = 2.0 * 2.0;
        private static final double SPEED = 1.0;

        private final ArchiveBotEntity bot;
        @Nullable
        private ArchiveBotScan.Target target;
        private int nextLook;
        private int walked;
        private int scanned;
        private int repath;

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
            return target != null;
        }

        @Override
        public boolean canContinueToUse() {
            return target != null && !bot.isBusy() && target.point() != null
                && walked < WALK_LIMIT && scanned < SCAN_TICKS;
        }

        @Override
        public void start() {
            walked = 0;
            scanned = 0;
            repath = 0;
        }

        @Override
        public void tick() {
            Vec3 point = target.point();
            if (point == null) return;
            bot.getLookControl().setLookAt(point.x, point.y, point.z);
            if (bot.distanceToSqr(point) <= SCAN_RANGE_SQR) {
                if (scanned == 0) bot.getNavigation().stop();
                scanned++;
                bot.setScanning(true);
                return;
            }
            walked++;
            if (--repath <= 0) {
                repath = REPATH_TICKS;
                bot.getNavigation().moveTo(point.x, point.y - 0.5, point.z, SPEED);
            }
        }

        @Override
        public void stop() {
            if (target != null) bot.memory().remember(target.key(), bot.level().getGameTime());
            target = null;
            bot.setScanning(false);
            bot.getNavigation().stop();
        }
    }

    /** Stroll to a free spot in the bot's own frame now and then. */
    static final class Wander extends Goal {
        private static final int RADIUS = 6;
        private static final double SPEED = 0.8;
        private static final int CHANCE = 80;
        private static final int LIMIT = 160;
        private final ArchiveBotEntity bot;
        private int walked;

        Wander(ArchiveBotEntity bot) {
            this.bot = bot;
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            if (bot.isBusy() || bot.getRandom().nextInt(CHANCE) != 0) return false;
            if (!(bot.level() instanceof ServerLevel level)) return false;
            Vec3 spot = ArchiveBotScan.wanderSpot(bot, level, ArchiveBotFrame.of(bot), RADIUS);
            if (spot == null) return false;
            walked = 0;
            return bot.getNavigation().moveTo(spot.x, spot.y, spot.z, SPEED);
        }

        @Override
        public boolean canContinueToUse() {
            return !bot.isBusy() && !bot.getNavigation().isDone() && ++walked < LIMIT;
        }

        @Override
        public void stop() {
            bot.getNavigation().stop();
        }
    }
}
