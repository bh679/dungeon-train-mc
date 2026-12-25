package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.TrainCrawlEntryPacket;
import games.brennan.dungeontrain.ship.sable.SubLevelPoseFit;
import games.brennan.dungeontrain.ship.sable.TrainCrawlEntry;
import games.brennan.dungeontrain.ship.sable.TrainCrawlMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.joml.Vector3dc;
import org.slf4j.Logger;

/**
 * Watches the local player for the moment {@link TrainCrawlEntry} describes: a sprint begun right
 * beside a one-block hole on the train. Keeps {@link SubLevelPoseFit} and the server told.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class TrainCrawlEntryClient {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Vanilla's deflation of a pose box. */
    private static final double DEFLATE = 1.0E-7;

    private static long tick = 0;
    private static long lastSprintTick = Long.MIN_VALUE / 2;
    private static long sprintBeganTick = -1;
    /** Where the player stood, measured from the train, when the sprint began. */
    private static Vec3 sprintBeganOffset = null;
    private static boolean active = false;
    private static int ticksActive = 0;
    /** What the server was last told: crawling on a train, until the player is upright again. */
    private static boolean reported = false;

    private TrainCrawlEntryClient() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            reset();
            return;
        }
        if (mc.isPaused()) return;
        if (ClientDisplayConfig.getTrainCrawlMode() != TrainCrawlMode.FIXED) {
            // ON and OFF behave as they always did: no entry, nothing reported.
            report(false);
            reset();
            return;
        }
        tick++;
        try {
            step(player);
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] train crawl entry check failed: {}", e.toString());
            setActive(false);
        }
        // Any crawl on a train is reported, the jump kind too: the server cannot judge it itself.
        boolean crawling = player.getPose() == Pose.SWIMMING && !player.isSwimming();
        boolean onTrain = Sable.HELPER.getTrackingSubLevel(player) != null;
        report(active || (crawling && (onTrain || reported)));
    }

    private static void step(LocalPlayer player) {
        SubLevel train = Sable.HELPER.getTrackingSubLevel(player);
        noteSprint(player, train);
        if (!active && (train == null || !player.horizontalCollision)) return;

        TrainCrawlEntry.Facts facts = facts(player, train);
        if (active) {
            ticksActive++;
            if (!TrainCrawlEntry.holds(facts, ticksActive)) setActive(false);
        } else if (TrainCrawlEntry.starts(facts)) {
            ticksActive = 0;
            sprintBeganTick = -1;
            setActive(true);
        }
    }

    private static void noteSprint(LocalPlayer player, SubLevel train) {
        if (!player.isSprinting() && !wantsToSprint(player)) return;
        if (TrainCrawlEntry.isNewSprint(tick, lastSprintTick)) {
            sprintBeganTick = train == null ? -1 : tick;
            sprintBeganOffset = train == null ? null : offsetFrom(train, player);
        }
        lastSprintTick = tick;
    }

    /**
     * Holding sprint and forward. A player touching the block never gets to sprint, the game
     * stops a sprint the tick it runs into something, so the keys count as well as the sprint.
     */
    private static boolean wantsToSprint(LocalPlayer player) {
        boolean fed = player.getFoodData().getFoodLevel() > 6 || player.getAbilities().mayfly;
        return fed && player.input.hasForwardImpulse() && Minecraft.getInstance().options.keySprint.isDown();
    }

    private static Vec3 offsetFrom(SubLevel train, LocalPlayer player) {
        Vector3dc at = train.logicalPose().position();
        return new Vec3(player.getX() - at.x(), 0.0, player.getZ() - at.z());
    }

    private static TrainCrawlEntry.Facts facts(LocalPlayer player, SubLevel train) {
        boolean able = player.onGround() && !player.getAbilities().flying && !player.isPassenger()
                && !player.isInWater() && !player.isFallFlying() && !player.isSleeping() && !player.isSpectator();
        int sinceSprint = sprintBeganTick < 0 ? -1 : (int) Math.min(Integer.MAX_VALUE, tick - sprintBeganTick);
        double moved = Double.MAX_VALUE;
        if (train != null && sprintBeganOffset != null && sinceSprint >= 0) {
            moved = offsetFrom(train, player).distanceTo(sprintBeganOffset);
        }
        Vec3 ahead = Vec3.directionFromRotation(0f, player.getYRot());
        AABB standing = box(player, Pose.STANDING);
        AABB crawlAhead = box(player, Pose.SWIMMING).move(ahead.scale(TrainCrawlEntry.CRAWL_PROBE));
        double margin = TrainCrawlEntry.INSIDE_MARGIN;
        boolean standingBlockedAhead = SubLevelPoseFit.overlapsTrain(
                player.level(), standing.move(ahead.scale(TrainCrawlEntry.STANDING_PROBE)), margin);
        boolean crawlFitsAhead = player.level().noCollision(player, crawlAhead)
                && !SubLevelPoseFit.overlapsTrain(player.level(), crawlAhead, margin);
        boolean standingInside = SubLevelPoseFit.overlapsTrain(player.level(), standing, margin);
        return new TrainCrawlEntry.Facts(ClientDisplayConfig.getTrainCrawlMode() == TrainCrawlMode.FIXED, able,
                player.input.hasForwardImpulse(), player.horizontalCollision, sinceSprint, moved,
                standingBlockedAhead, crawlFitsAhead, standingInside);
    }

    private static AABB box(LocalPlayer player, Pose pose) {
        return player.getDimensions(pose).makeBoundingBox(player.position()).deflate(DEFLATE);
    }

    private static void reset() {
        setActive(false);
        reported = false;
        sprintBeganTick = -1;
        sprintBeganOffset = null;
    }

    private static void setActive(boolean value) {
        if (active == value) return;
        active = value;
        SubLevelPoseFit.setLocalCrawlEntry(value);
    }

    private static void report(boolean crawling) {
        if (reported == crawling) return;
        reported = crawling;
        try {
            if (Minecraft.getInstance().getConnection() == null) return;
            DungeonTrainNet.sendToServer(new TrainCrawlEntryPacket(crawling));
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] train crawl entry sync to server failed: {}", e.toString());
        }
    }
}
