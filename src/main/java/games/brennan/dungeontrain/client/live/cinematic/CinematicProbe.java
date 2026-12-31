package games.brennan.dungeontrain.client.live.cinematic;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.CinematicCameraController;
import games.brennan.dungeontrain.client.ClientOptionsTab;
import games.brennan.dungeontrain.client.DungeonTrainClientOptionsScreen;
import games.brennan.dungeontrain.client.VersionHudOverlay;
import games.brennan.dungeontrain.client.live.LiveStreamController;
import games.brennan.dungeontrain.config.LiveFeedClientConfig;
import games.brennan.dungeontrain.config.LiveFeedClientConfig.CinematicShots;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.slf4j.Logger;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Runs the stream's outside shots end to end with no hands on the keyboard, for Gate 2 and for
 * re-checking after a Sable or Sodium bump.
 *
 * <pre>
 *   python3 -I scripts/live/stub-relay.py --port 8791 --out &lt;dir&gt;
 *   ./gradlew runClient -PquickWorld="&lt;save&gt;" -PrelayBaseUrl=http://127.0.0.1:8791/dev -PcinematicProbe
 * </pre>
 *
 * <p>Lands on a flatbed ({@code /dtp}), puts the Live Eye on so a real stream starts against the
 * stub relay, then walks the cases in {@link #script()}: a shot on Auto, its end on time, a shot on
 * High, a mob, a menu, Off, a walk down the train to a closed carriage and its roof, and the
 * settings row in each state. Every step logs {@code CINEMATIC PROBE <step> ok|TIMEOUT} with the
 * wall-clock time, so the stub's stored segments can be matched to steps; pictures of the player's
 * own screen go to {@code run/cinematic-probe/}. Off unless the property is set; dev builds only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class CinematicProbe {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String PROPERTY = "dungeontrain.cinematicProbe";
    public static final String DONE_MARKER = "[DungeonTrain] CINEMATIC PROBE COMPLETE";
    /** World X of open, raised track (the shader sweep's preview spot). */
    private static final int OPEN_TRACK_X = 672;
    private static final int STRIDE = 3;
    private static final int MAX_STRIDES = 40;

    /** One case: do {@code start}, then wait for {@code done} for at most {@code timeout} ticks. */
    private record Step(String name, Runnable start, BooleanSupplier done, int timeout) {}

    private static final boolean ON = System.getProperty(PROPERTY) != null;
    private static final List<Step> STEPS = new ArrayList<>();
    private static boolean inWorld;
    private static int index = -1;
    private static int timer;
    private static int settle;
    private static int mobClock;
    private static volatile boolean aliveOnServer;
    private static int walkDir = -1;
    private static double walkStartY = 80;
    private static boolean keepMobs;
    /** Only a walk along the roof during a shot, then a shot left to run its full length. */
    private static final boolean WALK_ONLY = "walk".equals(System.getProperty(PROPERTY));
    /** Only Auto, standing still, for three minutes: logs the share of the time viewers saw an outside shot. */
    private static final boolean RHYTHM = "rhythm".equals(System.getProperty(PROPERTY));
    private static final int RHYTHM_TICKS = 3600;
    /** Only shots that start early: walk out of a closed carriage, stop short, stop short again, open a menu, mobs ahead. */
    private static final boolean APPROACH = "approach".equals(System.getProperty(PROPERTY));
    /** Only one shot, standing still and then pacing: logs what tilts or moves the outside picture. */
    private static final boolean SHAKE = "shake".equals(System.getProperty(PROPERTY));
    /** The shake case climbs to the roof itself, so it need not wait for an open landing spot. */
    private static final int LANDING_TIMEOUT = SHAKE ? 1600 : 14000;
    private static final CinematicShakeMeter SHAKE_METER = new CinematicShakeMeter();
    /** Only how soon shots end: a menu and a step inside after the minimum, a teleport, a mob and a slowdown at once. */
    private static final boolean MINIMUM = "minimum".equals(System.getProperty(PROPERTY));
    private static ClientSubLevel insideCarriage;
    private static org.joml.Vector3d insideLocal;
    private static float outYaw = 90f;
    private static boolean walkingOut;
    private static final String PROBE_MOB = "dt_cinematic_probe";
    private static final boolean VARIETY = "variety".equals(System.getProperty(PROPERTY));
    private static final double[] VARIETY_DISTANCES = {11, 22, 33, 44, 60};
    private static final boolean FIRST_BOOT_WEAK = System.getProperty("dungeontrain.cinematicPretendWeak") != null;
    private static String wantShot;
    private static int strides;
    private static final double WALK_KEEPS = 12.0;
    private static ClientSubLevel walkCarriage;
    private static double walkFromX;
    private static int closedAt = -1;
    private static int firstCarriage = Integer.MIN_VALUE;

    private CinematicProbe() {}

    private static boolean on() {
        return ON && DungeonTrain.isDevBuild();
    }

    private static List<Step> script() {
        Minecraft mc = Minecraft.getInstance();
        LiveStreamController live = LiveStreamController.get();
        List<Step> s = new ArrayList<>();
        if (VARIETY) {
            // One wide shot at each distance, on the pad and then on the roof, for comparing pictures.
            s.add(new Step("live", () -> {
                LiveFeedClientConfig.setCinematicShots(CinematicShots.OFF);
                command("item replace entity @s armor.head with dungeontrain:live_headpiece");
            }, live::broadcastingLive, 2400));
            for (String where : new String[] {"pad", "roof"}) {
                if (where.equals("roof")) s.add(new Step("to-roof", () -> command("tp @s ~ ~6 ~"), () -> true, 20));
                for (double distance : VARIETY_DISTANCES) {
                    String name = where + "-" + Math.round(distance);
                    // Off for a moment first: the director only cuts a running shot when it sees Off on a tick.
                    s.add(new Step(name + "-off", () -> LiveFeedClientConfig.setCinematicShots(CinematicShots.OFF),
                        () -> !CinematicShotDirector.shooting(), 40));
                    s.add(wait(name + "-gap", 10));
                    s.add(new Step(name + "-starts", () -> {
                        CinematicShotFinder.probeWideDistance = distance;
                        LiveFeedClientConfig.setCinematicShots(CinematicShots.HIGH);
                    }, CinematicShotDirector::shooting, 500));
                    s.add(wait(name + "-mid", 80));
                }
            }
            return s;
        }
        if (RHYTHM) {
            s.add(new Step("live", () -> {
                LiveFeedClientConfig.setCinematicShots(CinematicShots.AUTO);
                command("item replace entity @s armor.head with dungeontrain:live_headpiece");
            }, live::broadcastingLive, 2400));
            int[] seen = {0, 0};
            s.add(new Step("rhythm", () -> { }, () -> {
                if (CinematicShotDirector.shooting()) seen[1]++;
                if (seen[0] % 100 == 0) {
                    LOGGER.info("[DungeonTrain] CINEMATIC PROBE rhythm at {} s: {} fps, {}", seen[0] / 20,
                        mc.getFps(), CinematicShotDirector.status());
                }
                if (++seen[0] < RHYTHM_TICKS) return false;
                LOGGER.info("[DungeonTrain] CINEMATIC PROBE rhythm: outside shots {}% of {} s",
                    Math.round(100.0 * seen[1] / seen[0]), seen[0] / 20);
                return true;
            }, RHYTHM_TICKS + 20));
            return s;
        }
        if (SHAKE) {
            addShake(s);
            return s;
        }
        if (APPROACH) {
            addApproach(s);
            return s;
        }
        if (MINIMUM) {
            addMinimum(s);
            return s;
        }
        if (WALK_ONLY) {
            s.add(new Step("live", () -> {
                LiveFeedClientConfig.setCinematicShots(CinematicShots.HIGH);
                command("item replace entity @s armor.head with dungeontrain:live_headpiece");
            }, live::broadcastingLive, 2400));
            addRoofWalk(s);
            s.add(new Step("full-length", () -> LiveFeedClientConfig.setCinematicShots(CinematicShots.AUTO),
                () -> CinematicShotDirector.status().equals("waiting: after TIME"), 3600));
            return s;
        }
        if (FIRST_BOOT_WEAK) {
            // A launch that pretends the computer is weak: only the row the first boot left behind.
            s.add(new Step("first-boot-weak-row", () -> {
                LOGGER.info("[DungeonTrain] CINEMATIC PROBE first boot left: shots={} offForHardware={}",
                    LiveFeedClientConfig.cinematicShots(), LiveFeedClientConfig.cinematicOffForHardware());
                row(CinematicShots.OFF, true, "row-off-hardware");
            }, () -> wantShot == null, 100));
            s.add(new Step("first-boot-weak-after-choice", () -> row(CinematicShots.OFF, false, "row-off-after-choice"),
                () -> wantShot == null, 100));
            return s;
        }
        s.add(new Step("live", () -> {
            LiveFeedClientConfig.setCinematicShots(CinematicShots.AUTO);
            command("item replace entity @s armor.head with dungeontrain:live_headpiece");
        }, live::broadcastingLive, 2400));
        s.add(new Step("auto-shot-starts", () -> { }, CinematicShotDirector::shooting, 2400));
        s.add(wait("auto-shot-mid", 60));
        s.add(new Step("auto-shot-ends-on-time", () -> wantShot = "screen-during-auto-shot",
            () -> !CinematicShotDirector.shooting(), 900));
        addRoofWalk(s);
        s.add(new Step("high-shot-starts", () -> LiveFeedClientConfig.setCinematicShots(CinematicShots.HIGH),
            CinematicShotDirector::shooting, 2400));
        s.add(wait("high-shot-mid", 100));
        s.add(new Step("before-mob-starts", () -> { }, CinematicShotDirector::shooting, 2400));
        s.add(new Step("mob-cuts", () -> {
                keepMobs = true;
                command("summon minecraft:zombie ~4 ~ ~ {NoAI:1b,PersistenceRequired:1b}");
            },
            () -> !CinematicShotDirector.shooting(), 100));
        s.add(new Step("after-mob-starts", () -> {
                keepMobs = false;
            },
            CinematicShotDirector::shooting, 2400));
        s.add(wait("after-mob-mid", 40));
        s.add(new Step("before-menu-starts", () -> { }, CinematicShotDirector::shooting, 2400));
        s.add(new Step("menu-cuts", () -> mc.setScreen(new InventoryScreen(mc.player)),
            () -> !CinematicShotDirector.shooting(), CinematicShotRules.MIN_SHOT + 20));
        s.add(new Step("after-menu-starts", () -> mc.setScreen(null), CinematicShotDirector::shooting, 2400));
        s.add(new Step("off-cuts", () -> LiveFeedClientConfig.setCinematicShots(CinematicShots.OFF),
            () -> !CinematicShotDirector.shooting(), 40));
        s.add(new Step("walk-to-closed-carriage", () -> {
            LiveFeedClientConfig.setCinematicShots(CinematicShots.HIGH);
            strides = 0;
        }, CinematicProbe::walk, MAX_STRIDES * 20 + 100));
        s.add(new Step("closed-carriage-no-shot", () -> { }, CinematicShotDirector::shooting, 300));
        s.add(new Step("ui-auto", () -> row(CinematicShots.AUTO, false, "row-auto"), () -> wantShot == null, 100));
        s.add(new Step("ui-high", () -> row(CinematicShots.HIGH, false, "row-high"), () -> wantShot == null, 100));
        s.add(new Step("ui-off", () -> row(CinematicShots.OFF, false, "row-off"), () -> wantShot == null, 100));
        return s;
    }

    private static void addShake(List<Step> s) {
        Minecraft mc = Minecraft.getInstance();
        s.add(new Step("live", () -> {
            LiveFeedClientConfig.setCinematicShots(CinematicShots.HIGH);
            command("item replace entity @s armor.head with dungeontrain:live_headpiece");
            CinematicShotDirector.probeSkipsLoad = true;
        }, LiveStreamController.get()::broadcastingLive, 2400));
        s.add(new Step("shake-to-roof", () -> command("tp @s ~-5 ~6 ~"), () -> timer > 30, 60));
        s.add(new Step("shake-shot-starts", CinematicProbe::logPlace, CinematicShotDirector::shooting, 600));
        s.add(wait("shake-settle", 20));
        s.add(new Step("shake-still", SHAKE_METER::take, () -> timer >= 60, 80));
        // Half a second each way keeps the pacing on the pad.
        s.add(new Step("shake-pacing", () -> {
            LOGGER.info("[DungeonTrain] CINEMATIC PROBE shake standing: {}", SHAKE_METER.take());
            mc.options.keyUp.setDown(true);
        }, () -> {
            if (mc.player != null) mc.player.setYRot(timer / 10 % 2 == 0 ? 90f : -90f);
            return timer >= 100;
        }, 120));
        s.add(new Step("shake-done", () -> {
            LOGGER.info("[DungeonTrain] CINEMATIC PROBE shake pacing: {}", SHAKE_METER.take());
            mc.options.keyUp.setDown(false);
        }, () -> timer > 20, 40));
    }

    /** Each case disturbs a one-second-old shot; the director logs how long the shot ran. */
    private static void addMinimum(List<Step> s) {
        Minecraft mc = Minecraft.getInstance();
        s.add(new Step("live", () -> {
            LiveFeedClientConfig.setCinematicShots(CinematicShots.OFF);
            command("item replace entity @s armor.head with dungeontrain:live_headpiece");
            command("dungeontrain speed 0.3");
            CinematicShotDirector.probeSkipsLoad = true;
        }, LiveStreamController.get()::broadcastingLive, 2400));
        s.add(new Step("walk-to-closed-carriage", () -> strides = 0, CinematicProbe::walk, MAX_STRIDES * 20 + 100));
        s.add(new Step("up-to-the-roof", () -> {
            insideCarriage = CinematicShotFinder.carriageUnder(mc.level, mc.player);
            if (insideCarriage != null) insideLocal = CinematicShotFinder.feetLocal(insideCarriage, mc.player);
            command("tp @s ~ ~6 ~");
            LiveFeedClientConfig.setCinematicShots(CinematicShots.HIGH);
        }, () -> timer > 30, 60));
        int whole = CinematicShotRules.MIN_SHOT + 20;
        addMinimumCase(s, "menu", () -> mc.setScreen(new InventoryScreen(mc.player)), whole);
        addMinimumCase(s, "inside", CinematicProbe::backInside, whole);
        s.add(new Step("roof-again", () -> command("tp @s ~ ~6 ~"), () -> timer > 30, 60));
        addMinimumCase(s, "teleport", () -> command("tp @s ~ ~20 ~"), 40);
        s.add(new Step("landed-again", CinematicProbe::backInside, () -> timer > 30, 60));
        s.add(new Step("roof-for-mob", () -> command("tp @s ~ ~6 ~"), () -> timer > 30, 60));
        addMinimumCase(s, "mob", () -> {
            keepMobs = true;
            command("summon minecraft:zombie ~3 ~ ~ {NoAI:1b,PersistenceRequired:1b}");
        }, 40);
        s.add(new Step("mob-gone", () -> keepMobs = false, () -> timer > 40, 60));
        addMinimumCase(s, "slowdown", () -> {
            CinematicShotDirector.probeSkipsLoad = false;
            LiveFeedClientConfig.setCinematicShots(CinematicShots.AUTO);
            mc.options.framerateLimit().set(30);
        }, 100);
        s.add(new Step("done", () -> mc.options.framerateLimit().set(120), () -> true, 20));
    }

    private static void addMinimumCase(List<Step> s, String name, Runnable disturb, int timeout) {
        s.add(new Step(name + "-shot-starts", CinematicProbe::logPlace, CinematicShotDirector::shooting, 1200));
        s.add(wait(name + "-one-second-in", 20));
        s.add(new Step(name + "-ends-it", disturb, () -> !CinematicShotDirector.shooting(), timeout));
    }

    private static void addApproach(List<Step> s) {
        Minecraft mc = Minecraft.getInstance();
        s.add(new Step("live", () -> {
            LiveFeedClientConfig.setCinematicShots(CinematicShots.OFF);
            // A sneaking player with something in hand can't open doors.
            command("clear @s");
            command("item replace entity @s armor.head with dungeontrain:live_headpiece");
            // Barely moving, or tunnels reach the train before the last case.
            command("dungeontrain speed 0.3");
            CinematicShotDirector.probeSkipsLoad = true;
        }, LiveStreamController.get()::broadcastingLive, 2400));
        s.add(new Step("walk-to-closed-carriage", () -> strides = 0, CinematicProbe::walk, MAX_STRIDES * 20 + 100));
        // To the far wall of the closed carriage: the walk out starts there.
        s.add(new Step("deep-inside", () -> {
            outYaw = 90f;
            walkOut();
        }, () -> timer > 60 && Math.abs(CinematicApproach.speed()) < 0.2, 300));
        s.add(new Step("inside", () -> {
            walkingOut = false;
            mc.options.keyUp.setDown(false);
            mc.options.keyJump.setDown(false);
            insideCarriage = CinematicShotFinder.carriageUnder(mc.level, mc.player);
            if (insideCarriage != null) insideLocal = CinematicShotFinder.feetLocal(insideCarriage, mc.player);
            outYaw = -90f;
            // The room is short: sneaking gives the walk out a couple of seconds.
            mc.options.keyShift.setDown(true);
            logPlace();
            LiveFeedClientConfig.setCinematicShots(CinematicShots.HIGH);
        }, () -> timer > 60, 80));
        s.add(new Step("early-starts-on-the-way-out", CinematicProbe::walkOut,
            () -> CinematicShotDirector.status().startsWith("early shot"), 150));
        s.add(new Step("player-arrives-same-shot", CinematicProbe::logPlace,
            () -> CinematicShotDirector.status().startsWith("shot:"), 150));
        s.add(new Step("stop-outside", () -> {
            walkingOut = false;
            mc.options.keyUp.setDown(false);
            mc.options.keyJump.setDown(false);
        }, () -> timer > 60, 80));
        s.add(new Step("back-inside", CinematicProbe::backInside, () -> timer > 200, 220));
        s.add(new Step("early-starts-then-stop-short", CinematicProbe::walkOut,
            () -> CinematicShotDirector.status().startsWith("early shot"), 150));
        s.add(new Step("no-show-ends-at-7s", CinematicProbe::backInside,
            () -> CinematicShotDirector.status().equals("waiting: after NO_SHOW"), 160));
        // Past the ordinary gap but inside the 15 s pause: only the ordinary shot, once outside.
        s.add(wait("ordinary-gap", 110));
        s.add(new Step("pause-means-no-early-shot", CinematicProbe::walkOut, CinematicShotDirector::shooting, 200));
        s.add(new Step("back-inside-again", CinematicProbe::backInside, () -> timer > 330, 350));
        s.add(new Step("early-starts-before-menu", CinematicProbe::walkOut,
            () -> CinematicShotDirector.status().startsWith("early shot"), 150));
        s.add(new Step("menu-cuts-the-wait", () -> {
            backInside();
            mc.setScreen(new InventoryScreen(mc.player));
        }, () -> !CinematicShotDirector.shooting(), CinematicShotRules.MIN_SHOT + 20));
        addBlockedApproach(s);
        s.add(new Step("done", () -> {
            mc.options.keyShift.setDown(false);
            mc.setScreen(null);
        }, () -> true, 20));
    }

    /** The same walk out with something ahead: villagers across the way, a hostile mob, and one that turns up late. */
    private static void addBlockedApproach(List<Step> s) {
        Minecraft mc = Minecraft.getInstance();
        s.add(new Step("villagers-stand-across", () -> {
            mc.setScreen(null);
            // Opening the menu let go of every key.
            mc.options.keyShift.setDown(true);
            keepMobs = true;
            backInside();
        }, () -> timer > 330, 350));
        // Mobs that stand still are left behind by the train, so they only appear as the walk starts.
        addNoEarlyShot(s, "villagers-no-early-shot", () -> {
            for (int across = -3; across <= 3; across++) summonAhead("villager", 4, across);
        });
        s.add(new Step("hostile-stands-ahead", () -> {
            backInside();
            command("kill @e[tag=" + PROBE_MOB + "]");
        }, () -> timer > 120, 140));
        addNoEarlyShot(s, "hostile-no-early-shot", () -> summonAhead("husk", 14, 0));
        s.add(new Step("clear-again", () -> {
            backInside();
            command("kill @e[tag=" + PROBE_MOB + "]");
        }, () -> timer > 330, 350));
        s.add(new Step("early-starts-before-hostile", CinematicProbe::walkOut,
            () -> CinematicShotDirector.status().startsWith("early shot"), 150));
        s.add(new Step("hostile-cuts-the-wait", () -> {
            backInside();
            summonAhead("husk", 12, 0);
        }, () -> CinematicShotDirector.status().equals("waiting: after COMBAT"), 60));
        s.add(new Step("hostile-gone", () -> command("kill @e[tag=" + PROBE_MOB + "]"), () -> true, 20));
    }

    /** Walk out for as long as the clear walk needs to start one: no early shot may start, and the log says why. */
    private static void addNoEarlyShot(List<Step> s, String name, Runnable obstacle) {
        boolean[] early = {false};
        CinematicApproach.Route[] before = {null};
        java.util.Set<CinematicApproach.End> ends = new java.util.TreeSet<>();
        s.add(new Step(name, () -> {
            early[0] = false;
            ends.clear();
            before[0] = CinematicApproach.lastRoute();
            obstacle.run();
            walkOut();
        }, () -> {
            early[0] |= CinematicShotDirector.status().startsWith("early shot");
            CinematicApproach.Route route = CinematicApproach.lastRoute();
            if (route != null && route != before[0]) ends.add(route.end());
            // Up to the mobs, not past them: a sneaking player covers 2 blocks in this time.
            if (timer < 40) return false;
            if (timer == 40) LOGGER.info("[DungeonTrain] CINEMATIC PROBE {}: early={} way ended by {}", name, early[0], ends);
            return !early[0] && !ends.isEmpty();
        }, 42));
    }

    /** A mob that stands still, so many blocks from the inside spot towards the way out. */
    private static void summonAhead(String mob, double ahead, double across) {
        if (insideCarriage == null || insideLocal == null || insideCarriage.isRemoved()) return;
        net.minecraft.world.phys.Vec3 at = CinematicShotFinder.toWorld(insideCarriage,
            new org.joml.Vector3d(insideLocal.x + ahead, insideLocal.y, insideLocal.z + across));
        command("summon minecraft:" + mob + " " + at.x + " " + (at.y + 0.1) + " " + at.z
            + " {NoAI:1b,Invulnerable:1b,PersistenceRequired:1b,Tags:[\"" + PROBE_MOB + "\"]}");
    }

    private static void walkOut() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        logPlace();
        walkingOut = true;
    }

    /** Head along the train, sidestepping to the next gap and hopping over whatever is one block high. */
    private static void steer() {
        Minecraft mc = Minecraft.getInstance();
        if (!walkingOut || mc.player == null || mc.level == null) return;
        if (CinematicShotFinder.carriageUnder(mc.level, mc.player) == null) return;
        int dir = outYaw > 0 ? -1 : 1;
        int across = CinematicApproach.laneNow(mc.level, mc.player, dir).orElse(0);
        // Yaw 90 faces -X, -90 faces +X, 0 faces +Z.
        mc.player.setYRot(across == 0 ? outYaw : across > 0 ? 0f : 180f);
        mc.options.keyUp.setDown(true);
        mc.options.keyJump.setDown(mc.player.horizontalCollision);
        if (mc.player.horizontalCollision && timer % 10 == 0) openDoorAhead(dir);
        if (timer % 5 == 0) {
            LOGGER.info("[DungeonTrain] CINEMATIC PROBE steer dir={} across={} speed={} place={} bumped={} local={} way={}", dir, across,
                Math.round(CinematicApproach.speed() * 10) / 10.0,
                CinematicShotFinder.scan(CinematicShotFinder.carriageUnder(mc.level, mc.player), mc.player).place(),
                mc.player.horizontalCollision,
                insideCarriage == null || insideLocal == null ? null
                    : Math.round((CinematicShotFinder.feetLocal(insideCarriage, mc.player).x - insideLocal.x) * 10) / 10.0,
                CinematicApproach.lastRoute());
        }
    }

    /** A closed door in the way: use it, as the player would. */
    private static void openDoorAhead(int dir) {
        Minecraft mc = Minecraft.getInstance();
        ClientSubLevel carriage = CinematicShotFinder.carriageUnder(mc.level, mc.player);
        if (carriage == null || carriage.getPlot() == null || mc.gameMode == null) return;
        org.joml.Vector3d feet = CinematicShotFinder.feetLocal(carriage, mc.player);
        net.minecraft.core.BlockPos pos = net.minecraft.core.BlockPos.containing(feet.x + dir * 0.8, feet.y + 1, feet.z);
        net.minecraft.world.level.block.state.BlockState s =
            games.brennan.dungeontrain.ship.CarriageDeck.blockInPlot(carriage.getPlot(), pos);
        LOGGER.info("[DungeonTrain] CINEMATIC PROBE bumped into {} over {}", s,
            games.brennan.dungeontrain.ship.CarriageDeck.blockInPlot(carriage.getPlot(), pos.below()));
        if (!(s.getBlock() instanceof net.minecraft.world.level.block.DoorBlock)
            || s.getValue(net.minecraft.world.level.block.DoorBlock.OPEN)) return;
        mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
            new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),
                dir > 0 ? net.minecraft.core.Direction.WEST : net.minecraft.core.Direction.EAST, pos, false));
    }

    /** Stand still where the walk began: the same spot in the closed carriage, wherever the train is by now. */
    private static void backInside() {
        Minecraft mc = Minecraft.getInstance();
        walkingOut = false;
        mc.options.keyUp.setDown(false);
        mc.options.keyJump.setDown(false);
        logPlace();
        if (insideCarriage == null || insideLocal == null || insideCarriage.isRemoved()) return;
        net.minecraft.world.phys.Vec3 at = CinematicShotFinder.toWorld(insideCarriage, insideLocal);
        command("tp @s " + at.x + " " + (at.y + 0.1) + " " + at.z);
    }

    private static void addRoofWalk(List<Step> s) {
        Minecraft mc = Minecraft.getInstance();
        s.add(new Step("to-roof", () -> {
            LiveFeedClientConfig.setCinematicShots(CinematicShots.HIGH);
            command("tp @s ~-5 ~6 ~");
        }, () -> timer > 30, 60));
        s.add(new Step("roof-shot-starts", CinematicProbe::logPlace, CinematicShotDirector::shooting, 2400));
        s.add(wait("roof-shot-mid", 60));
        // Walking on, past the 7 blocks that used to end a shot, must keep the same shot running...
        s.add(new Step("walk-keeps-shot", CinematicProbe::startWalking,
            () -> CinematicShotDirector.shooting() && walked() >= WALK_KEEPS, 160));
        // ...until the player is too far from where it was framed.
        s.add(new Step("walk-far-cuts", () -> { }, () -> !CinematicShotDirector.shooting(), 160));
        s.add(new Step("stop-walking", () -> {
            mc.options.keyUp.setDown(false);
            mc.options.keyJump.setDown(false);
            logPlace();
        }, () -> true, 20));
    }

    private static Step wait(String name, int ticks) {
        int[] left = {ticks};
        return new Step(name, () -> { }, () -> --left[0] <= 0, ticks + 20);
    }

    /** What the finder says about where the player stands, to explain a shot that never starts. */
    private static void logPlace() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        ClientSubLevel carriage = CinematicShotFinder.carriageUnder(mc.level, mc.player);
        LOGGER.info("[DungeonTrain] CINEMATIC PROBE place at {} onTrain={} scan={} underTerrain={}",
            mc.player.position(), carriage != null,
            carriage == null ? null : CinematicShotFinder.scan(carriage, mc.player),
            games.brennan.dungeontrain.wind.TrainExposure.underTerrain(mc.player));
    }

    /** Hold forward, facing the back of the train, and remember where on the carriage that began. */
    private static void startWalking() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        walkCarriage = CinematicShotFinder.carriageUnder(mc.level, mc.player);
        if (walkCarriage == null) return;
        walkFromX = CinematicShotFinder.feetLocal(walkCarriage, mc.player).x;
        mc.player.setYRot(90f);
        // Jumping gets over whatever stands on the roof, and a jump must not end the shot either.
        mc.options.keyUp.setDown(true);
        mc.options.keyJump.setDown(true);
    }

    /** Blocks walked along the train since {@link #startWalking}, the train's own movement left out. */
    private static double walked() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || walkCarriage == null || walkCarriage.isRemoved()) return 0;
        return Math.abs(CinematicShotFinder.feetLocal(walkCarriage, mc.player).x - walkFromX);
    }

    /** One stride a second down the train until the player is inside a closed carriage. */
    private static boolean walk() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || timer % 20 != 0) return false;
        ClientSubLevel carriage = CinematicShotFinder.carriageUnder(mc.level, mc.player);
        CinematicShotFinder.Scan scan = carriage == null ? CinematicShotFinder.Scan.NONE
            : CinematicShotFinder.scan(carriage, mc.player);
        boolean covered = carriage != null
            && games.brennan.dungeontrain.wind.TrainExposure.classifyCover(carriage, mc.player)
                == games.brennan.dungeontrain.wind.TrainExposure.Result.UNDER_COVER;
        LOGGER.info("[DungeonTrain] CINEMATIC PROBE walk stride={} carriage={} onTrain={} covered={} place={} left={} right={}",
            strides, VersionHudOverlay.carriageIndex(), carriage != null, covered, scan.place(), scan.leftOpen(),
            scan.rightOpen());
        if (covered && scan.place() == CinematicShotFinder.Place.NONE) {
            closedAt = strides;
            return true;
        }
        if (strides++ >= MAX_STRIDES) return true;
        if (carriage == null && walkDir < 0) {
            // Walked off the back: jump to where the walk began and try towards the front.
            walkDir = 1;
            command("tp @s ~" + (strides * STRIDE + 2 * STRIDE) + " " + walkStartY + " ~");
            return false;
        }
        if (carriage != null && strides == 1) walkStartY = mc.player.getY() + 0.2;
        // The train carries the player 2 blocks a second, so a stride is that much longer going back.
        command("tp @s ~" + (walkDir < 0 ? -(STRIDE + 2) : STRIDE + 2) + " ~ ~");
        return false;
    }

    /** Open the settings on the Cinematic shots row in one state, and ask for a picture of it. */
    private static void row(CinematicShots value, boolean hardwareOff, String shot) {
        Minecraft mc = Minecraft.getInstance();
        // The first-boot verdict cannot be set from here: that case opens the row as the boot left it.
        if (!hardwareOff) LiveFeedClientConfig.setCinematicShots(value);
        ClientOptionsTab.select(ClientOptionsTab.STREAM);
        mc.setScreen(new DungeonTrainClientOptionsScreen(null, ClientOptionsTab.Row.STREAM_CINEMATIC));
        settle = 15;
        wantShot = shot;
    }

    @SubscribeEvent
    public static void onLevelStage(RenderLevelStageEvent event) {
        if (SHAKE && on()) SHAKE_METER.sample(event);
    }

    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Post event) {
        if (!on() || wantShot == null || settle > 0) return;
        String name = wantShot;
        wantShot = null;
        Minecraft mc = Minecraft.getInstance();
        try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            File dir = new File(mc.gameDirectory, "cinematic-probe");
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            image.writeToFile(new File(dir, name + ".png"));
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] cinematic probe: could not save {}", name, e);
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (!on()) return;
        Minecraft mc = Minecraft.getInstance();
        if (settle > 0) settle--;
        if (!inWorld) {
            if (mc.player == null || mc.level == null) return;
            mc.options.pauseOnLostFocus = false;
            if (++timer % 200 == 0) {
                LOGGER.info("[DungeonTrain] CINEMATIC PROBE waiting to join: {} ticks, screen={}, intro camera={}",
                        timer, mc.screen == null ? "none" : mc.screen.getClass().getSimpleName(),
                        CinematicCameraController.isActive());
            }
            if (mc.screen != null) {
                // The loading card waits for Space; anything else is a popup in the way.
                mc.screen.keyPressed(32, 0, 0);
                if (mc.screen != null && timer > 100) {
                    if (!mc.player.isAlive()) mc.player.respawn();
                    mc.setScreen(null);
                }
                return;
            }
            if (CinematicCameraController.isActive()) {
                // The intro fly-up can hold for good on an unattended client: skip, then stop it.
                if (timer > 300) CinematicCameraController.skip();
                if (timer > 600) CinematicCameraController.forceStop();
                return;
            }
            // A save left with a dead player: /dtp refuses until the server has them alive again.
            if (!aliveOnServer) {
                if (timer % 40 == 0) reviveOnServer();
                return;
            }
            if (!mc.player.isAlive() || mc.player.getHealth() <= 0) return;
            // The train's speed is saved, and the early-shot run leaves it crawling.
            if (APPROACH || MINIMUM) command("dungeontrain speed 2");
            if (!FIRST_BOOT_WEAK) command("dtp " + OPEN_TRACK_X);
            command("time set 1000");
            command("gamemode creative");
            // Carriage mobs near the spot would hold every shot off as a fight.
            command("gamerule doMobSpawning false");
            inWorld = true;
            timer = 0;
            settle = 100;
            STEPS.addAll(script());
            LOGGER.info("[DungeonTrain] CINEMATIC PROBE on the train, settling");
            return;
        }
        if (index >= STEPS.size()) return;
        if (index < 0) {
            // Popups that land after the join (perks, welcome) would hold every shot off.
            if (mc.screen != null) mc.setScreen(null);
            clearMobs();
            // /dtp builds a train at the spot and lands the player minutes later on this machine.
            if (!FIRST_BOOT_WEAK && ++timer < LANDING_TIMEOUT && !landed(mc)) {
                settle = 100;
                return;
            }
            if (settle > 0) return;
            LOGGER.info("[DungeonTrain] CINEMATIC PROBE landed after {} ticks, on flatbed={}", timer, onFlatbed(mc));
            next();
            return;
        }
        if (!keepMobs) clearMobs();
        steer();
        Step step = STEPS.get(index);
        timer++;
        // A stray popup would hold a shot off for the whole wait.
        if (step.name().endsWith("-starts") && mc.screen != null) mc.setScreen(null);
        boolean done = step.done().getAsBoolean();
        if (!done && timer < step.timeout()) return;
        LOGGER.info("[DungeonTrain] CINEMATIC PROBE {} {} after {} ticks at {} status='{}' carriage={} closedAt={} walked={}",
            step.name(), done ? "ok" : "TIMEOUT", timer, System.currentTimeMillis(), CinematicShotDirector.status(),
            VersionHudOverlay.carriageIndex(), closedAt, Math.round(walked()));
        if (!done && step.name().equals("live")) {
            LOGGER.warn("[DungeonTrain] CINEMATIC PROBE stopped: the stream never started (is networkConsent GRANTED?)");
            index = STEPS.size() - 1;
        }
        next();
    }

    private static void next() {
        index++;
        timer = 0;
        if (index >= STEPS.size()) {
            LOGGER.info(DONE_MARKER);
            quit(Minecraft.getInstance());
            return;
        }
        STEPS.get(index).start().run();
    }

    private static void reviveOnServer() {
        Minecraft mc = Minecraft.getInstance();
        IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        java.util.UUID id = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayer(id);
            if (sp == null) return;
            if (sp.isDeadOrDying()) {
                LOGGER.info("[DungeonTrain] CINEMATIC PROBE reviving a dead player");
                sp.connection.player = server.getPlayerList().respawn(sp, false,
                    net.minecraft.world.entity.Entity.RemovalReason.KILLED);
            } else {
                aliveOnServer = true;
            }
        });
    }

    /** /dtp's landing spot is a coupling pad: on the train with open sky is landed. */
    private static boolean landed(Minecraft mc) {
        if (mc.player == null || mc.level == null) return false;
        ClientSubLevel carriage = CinematicShotFinder.carriageUnder(mc.level, mc.player);
        return carriage != null && timer > 400
            && CinematicShotFinder.scan(carriage, mc.player).place() != CinematicShotFinder.Place.NONE;
    }

    private static boolean onFlatbed(Minecraft mc) {
        if (mc.player == null || mc.level == null) return false;
        ClientSubLevel carriage = CinematicShotFinder.carriageUnder(mc.level, mc.player);
        return carriage != null
            && CinematicShotFinder.scan(carriage, mc.player).place() == CinematicShotFinder.Place.FLATBED;
    }

    /** Carriage mobs near the player would hold every shot off as a fight: remove them once a second. */
    private static void clearMobs() {
        Minecraft mc = Minecraft.getInstance();
        IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mobClock++ % 20 != 0) return;
        java.util.UUID id = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayer(id);
            if (sp == null) return;
            sp.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.Mob.class, sp.getBoundingBox().inflate(48),
                mob -> mob instanceof net.minecraft.world.entity.monster.Enemy).forEach(net.minecraft.world.entity.Entity::discard);
        });
    }

    private static void command(String command) {
        Minecraft mc = Minecraft.getInstance();
        IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayer(mc.player.getUUID());
            if (sp == null) return;
            server.getCommands().performPrefixedCommand(sp.createCommandSourceStack().withPermission(4), command);
        });
    }

    /** Vanilla's Save and Quit order: start the server stopping, wait for it, then close the game. */
    private static void quit(Minecraft mc) {
        try {
            if (mc.level != null) {
                mc.level.disconnect();
                mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
            }
            mc.stop();
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] cinematic probe: quit failed, leaving the client up", t);
        }
    }
}
