package games.brennan.dungeontrain.client;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.snapshot.CarriageOcclusion;
import games.brennan.dungeontrain.net.DeathScenePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The death moment's camera. In order: the player's own view (red wash, death tilt), an orbit of
 * where they died, an orbit of who killed them, an orbit of the other mob they fought, a dolly out
 * from the carriage they died on, a world-locked shot of the carriage leaving, then a tilt up to the
 * sky that fades into the perks menu. (The world-locked shots of the train passing, looping until
 * Space, are on hold behind {@link #LOOP_ON}.) Shots whose
 * subject does not exist are skipped ({@link #buildSequence}). Every cut fades through black, except
 * to and from the mobs (spot, killer, mob, then into the body shot), which the lens flies ({@link DeathCameraFly});
 * Left/Right step through the shots.
 *
 * <p>Train-locked lenses are offsets from the body in carriage space, re-projected through the
 * carriage's frame-interpolated render pose so they glide. World-locked lenses are fixed where
 * their shot starts. Orbits sweep the longest arc with a clear view of the subject, tested against
 * world blocks and carriage walls ({@link #clearArc}). Every lens is pulled to open air once when
 * its shot starts, against world blocks ({@link ShotPath#terrainBetween}) and carriage
 * blocks ({@link CarriageOcclusion#insideBlock}). HUD, hand and death tilt are off while a camera
 * shot is up. Client main thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class DeathCameraCycle {

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /** Ticks of black on each side of a cut. */
    static final int FADE_TICKS = 8;
    /** The carriage shot zooms out for this long (3 s), then holds in the world and tracks the body. */
    static final int DOLLY_TICKS = 60;
    /** After the zoom, the lens blends from riding the carriage into its world-locked hold over this long. */
    static final int DOLLY_BLEND_TICKS = 20;
    /** The killer orbit holds this long after the lens has flown to it (half the other orbits). */
    static final int KILLER_HOLD_TICKS = 30;
    /** The orbit hold the sweep cap is set for: a shorter orbit turns less, at the same pace. */
    static final int ORBIT_PACE_HOLD_TICKS = 60;
    /** Candidate angles tested around an orbit subject. */
    static final int ORBIT_SAMPLES = 24;
    /** The ragdoll's sub-level origin sits in its torso; look a little above it, where a lying body's chest is. */
    static final double BODY_RAGDOLL_LIFT = 0.3;
    /** An orbit needs at least this much clear arc (degrees) at a radius before it falls back to a tighter one. */
    static final double MIN_ARC_DEGREES = 60.0;
    /** An orbit never sweeps more than half a turn. */
    static final double MAX_SWEEP_DEGREES = 180.0;
    /** Radii an orbit tries, widest first. */
    static final double[] ORBIT_RADII = {6.0, 4.0, 2.5, 1.6, 1.0};
    /** Re-test a moving subject's view this often; the arc is recomputed only when the lens is blocked. */
    private static final int ORBIT_RECHECK_TICKS = 20;
    /** Aim a little above the feet so the body sits in the lower middle of the frame. */
    private static final double LOOK_Y_OFFSET = 1.0;
    private static final double CARRIAGE_SCAN_RADIUS = 40.0;
    private static final double CLIP_MARGIN = 0.6;

    /** The world-locked shots of the train, looped until Space. */
    static final List<DeathShot> TRAIN_SHOTS = List.of(
        DeathShot.worldArc(0.0, 24.0, 14.0, 50.0, 120, "W-5"),                                     // high overhead, slow arc
        DeathShot.worldDolly(new Vec3(-14.0, 3.0, 26.0), new Vec3(14.0, 3.0, 26.0), 120, "W-6"),   // low side, slide along
        DeathShot.worldDolly(new Vec3(-55.0, 18.0, -28.0), new Vec3(-42.0, 15.0, -22.0), 120, "W-7"), // far behind high, push in
        DeathShot.worldArc(45.0, 4.0, -24.0, -25.0, 120, "W-8"),                                   // far ahead low, slow arc
        DeathShot.worldArc(0.0, 36.0, 44.0, 35.0, 120, "W-9"),                                     // very high and wide, slow arc
        DeathShot.worldDolly(new Vec3(-26.0, 5.0, -20.0), new Vec3(-18.0, 4.0, -15.0), 120, "W-10") // behind low, push in
    );

    /** Played instead of the open-air train shots while none of those has a clear path (a tunnel). */
    static final List<DeathShot> TUNNEL_SHOTS = List.of(
        DeathShot.tunnel(DeathShot.Kind.TUNNEL_RISE, 120, "side-rise"),
        DeathShot.tunnel(DeathShot.Kind.TUNNEL_ABOVE_BACK, 120, "above-back"),
        DeathShot.tunnel(DeathShot.Kind.TUNNEL_ROOF, 100, "roof-skim"),
        DeathShot.tunnel(DeathShot.Kind.TUNNEL_WINDOW_OUT, 100, "window-out")
    );
    /** Plays only when a whole loop pass found nothing else: never with an empty screen. */
    static final DeathShot LAST_RESORT = DeathShot.tunnel(DeathShot.Kind.TUNNEL_EYES, 100, "eyes-forward");
    /** The window shot is a filler: it plays only when fewer than this many other loop shots did this pass. */
    static final int WINDOW_OUT_MAX_OTHERS = 5;
    /** Where the body-out shot tries to pull out from, in order: above, either side, behind, ahead (carriage space). */
    static final List<Vec3[]> BODY_OUT_PULLS = List.of(
        new Vec3[] {new Vec3(0.5, 2.0, 0.0), new Vec3(1.5, 12.0, 0.0)},
        new Vec3[] {new Vec3(0.0, 1.5, 4.0), new Vec3(-4.0, 6.0, 14.0)},
        new Vec3[] {new Vec3(0.0, 1.5, -4.0), new Vec3(-4.0, 6.0, -14.0)},
        new Vec3[] {new Vec3(-4.0, 1.5, 0.0), new Vec3(-14.0, 5.0, 0.0)},
        new Vec3[] {new Vec3(4.0, 1.5, 0.0), new Vec3(14.0, 5.0, 0.0)}
    );
    /** Close-up body-out: how far out the short pull reaches, tried longest first (blocks). */
    static final double[] CLOSE_UP_REACH = {2.5, 1.8, 1.2};
    /** Close-up body-out directions (unit vectors, carriage space): up, the diagonals up, then level all round. */
    static final List<Vec3> CLOSE_UP_DIRECTIONS = closeUpDirections();
    /** The close-up lens rides this far above the body's feet before the pull is added. */
    static final double CLOSE_UP_LIFT = 0.9;
    /** The pull of the unchecked last resort: just over the head, barely moving. Never skipped. */
    static final Vec3 LAST_RESORT_FROM = new Vec3(0.4, 1.6, 0.4);
    static final Vec3 LAST_RESORT_TO = new Vec3(0.7, 1.9, 0.7);
    /** Close-up and last-resort aim: the body itself (a ragdoll lies low), not the point a block above it. */
    static final double CLOSE_UP_LOOK_LIFT = 0.4;
    /** Subject shots at the end of every loop pass, in the open and in a tunnel alike. */
    static final List<DeathShot> LOOP_TAIL = List.of(
        DeathShot.feature(80, "feature"),
        DeathShot.orbitLoop(DeathShot.Target.RANDOM_MOB, 3.0, 2.0, 100, "mob-arc")
    );
    /**
     * The looping second phase is on hold: phase one now ends on {@link DeathShot.Kind#SKY_TILT},
     * which fades into the perks menu. The loop shots above and all their code are kept for later;
     * set this true to bring them back in place of the sky.
     */
    static final boolean LOOP_ON = false;
    /**
     * {@code /dt cinematic <shot>}: the phase-one shots that still work on a living player. The
     * killer and mob orbits need a killer, the leaving shot a body left behind, and the sky ends the
     * scene, so those are left out.
     */
    static final List<DeathShot> SHOW_BODY_SHOTS = List.of(
        DeathShot.orbit(DeathShot.Target.BODY, 6.0, 3.0, 60, "spot"),
        DeathShot.dolly(new Vec3(3.0, 2.0, 5.0), new Vec3(CarriageWindow.END_AHEAD, 8.0, 14.0), DOLLY_TICKS + 60, "carriage"),
        DeathShot.bodyOut(DOLLY_TICKS + 60, "body-out")
    );
    /** The sky shot tilts the lens up over this long (3 s); the menu opens as it reaches the top. */
    static final int SKY_TILT_TICKS = 60;
    /** The last this-long of the tilt also fades to the perks menu's night blue (2 s). */
    static final int SKY_FADE_TICKS = 40;
    /** Where the tilt ends: looking almost straight up (Minecraft pitch, negative is up). */
    static final float SKY_PITCH = -80.0f;
    /** Every shot is re-tested this often for a lens that has run into a block. */
    private static final int TRAIN_LOCKED_RECHECK_TICKS = 1;
    private static final double RANDOM_MOB_RANGE = 64.0;

    private static List<DeathShot> sequence = List.of();
    private static List<DeathShot> reviewSequence;
    private static boolean reviewLabels = DungeonTrain.isDevBuild();

    private static boolean active;
    /** A {@code /dt cinematic} show on the living player, not a death: the player is the body. */
    private static boolean showMode;
    /** The show plays one named shot on repeat: the loop's gates stand aside so it always plays. */
    private static boolean showSingle;
    /** A show whose shot has no clear view here: it holds on black and tries again. */
    private static boolean noView;
    /** How often a show with no clear view tries its shot again. */
    private static final int NO_VIEW_RETRY_TICKS = 20;
    private static int index;
    private static int shotTicks;
    private static SubLevel carriage;
    /** Body position in carriage (plot) space, or world space when {@link #carriage} is null. */
    private static Vector3d bodyLocal;
    /** Where the body was when the scene started, in world space. */
    private static Vector3d deathSpot;
    /** The ragdoll body left where they died (server {@code DeathBodyRagdoll}), by root sub-level id; null when none. */
    private static UUID bodyId;
    /** That ragdoll once this client has it; the body shots follow it instead of the pinned player. */
    private static ClientSubLevel bodySub;
    private static Entity killer;
    private static Entity contact;
    private static Entity randomMob;
    /** The block that killed the player, in carriage space when pinned, else world space. */
    private static Vector3d hazardLocal;
    /** The feature shot's subject: a point on a sub-level, in that sub-level's plot space. */
    private static ClientSubLevel featureSub;
    private static Vector3d featureLocal;
    private static DeathScenePacket.Target.Kind featureKind;
    /** Tunnel shots: where the train-locked lens looks, carriage space. */
    private static Vector3d aimLocal;
    /** Tunnel dollies: the aim rides with the lens at this carriage-space offset. */
    private static Vector3d aimOffset;
    /** Open-air loop shots that played since the loop last started; tunnel shots play only when it is 0. */
    private static int playedInLoop;
    /** Loop shots of any kind that played since the loop last started (the window and last-resort gates). */
    private static int passCount;
    /** Loop passes begun so far; the tail's turn alternates on it (even: feature, odd: mob arc). */
    private static int passNumber;
    /** A tail shot played this pass: the other stands down until the next pass. */
    private static boolean tailPlayed;
    /** The tail shot the turn passed over this pass, retried if the one whose turn it was cannot play. */
    private static int tailDeferred = -1;
    /** Phase one showed the body (spot, carriage or leaving shot): the body-out safety net stands down. */
    private static boolean bodyShotPlayed;
    /** The current lens was placed without a path check (the last resort): never cut it for a block. */
    private static boolean uncheckedLens;
    /** How far above the body's feet this shot aims; {@link #LOOK_Y_OFFSET} unless a close-up lowered it. */
    private static double lookLift = LOOK_Y_OFFSET;
    /** The current shot's lens: carriage space for train-locked shots, world space otherwise. */
    private static Vector3d lens;
    /** Dolly end, carriage space. */
    private static Vector3d lensEnd;
    /** Where the dolly ended, in the world, once it has: the lens holds there and tracks the body. */
    private static Vector3d dollyHold;
    /** Fixed world aim for {@link DeathShot.Kind#WORLD} shots. */
    private static Vector3d aimWorld;
    /** Orbit: start angle (radians), sweep (radians), radius and height in use. */
    private static double orbitStart;
    private static double orbitSweep;
    private static double orbitRadius;
    private static double orbitHeight;
    /** The last camera pose drawn; the sky shot starts its tilt from it. */
    private static CinematicCameraController.Pose lastPose;
    /** The sky shot's fixed lens and start angles, taken from {@link #lastPose} when it is shown. */
    private static CinematicCameraController.Pose skyFrom;
    /** Where the last drawn frame looked, and the partial tick it was drawn at; a flight between shots starts from it. */
    private static Vector3d lastAim;
    private static float lastPartial;
    /**
     * A shot flown into from the one before ({@link DeathCameraFly}: to and from the mobs): the lens and aim it
     * leaves from, in carriage space when a carriage is pinned (so the flight rides the train), else
     * world space; null for a cut. Set for the whole flown-in shot.
     */
    private static Vector3d flyFromLens;
    private static Vector3d flyFromAim;
    /** Where the lens left the spot shot for the killer (same space as {@link #flyFromLens}); the flight back lands near it. */
    private static Vector3d spotLeftLens;
    /** Black drawn on the last frame; a shot that follows a flight that could not happen fades in from it, not from full black. */
    private static float lastBlack;
    private static float fadeInFrom = 1.0f;
    private static boolean savedHideGui;
    private static int waitTicks;
    private static final int PIN_WAIT_TICKS = 3;

    private DeathCameraCycle() {}

    public static boolean isActive() {
        return active;
    }

    /** The shot now showing, or null when inactive. */
    public static DeathShot current() {
        return active && index < sequence.size() ? sequence.get(index) : null;
    }

    /** True while the player's own view is up (the red wash and the death tilt belong to it alone). */
    public static boolean isPov() {
        DeathShot shot = current();
        return shot != null && shot.kind() == DeathShot.Kind.POV;
    }

    /** The current shot's label when the review overlay is on, else null. */
    public static String reviewLabel() {
        DeathShot shot = current();
        // Shot names are a dev-build aid only, for the death scene and a show alike.
        if (noView && showMode && index < sequence.size()) {
            return reviewLabels ? sequence.get(index).label() + " (no clear view here)" : "No clear view here";
        }
        return reviewLabels && shot != null ? shot.label() : null;
    }

    /** Ticks into the current shot. */
    public static int shotTicks() {
        return shotTicks;
    }

    /** Dev review: play this list instead of the built one (null = built), and show each shot's label. */
    static void review(List<DeathShot> shots, boolean labels) {
        reviewSequence = shots == null || shots.isEmpty() ? null : List.copyOf(shots);
        reviewLabels = labels;
    }

    /**
     * Pure: the sequence for this death. Shots whose subject is missing are left out; the
     * train shots are always there, so the loop always has something to show.
     */
    static List<DeathShot> buildSequence(boolean voidDeath, boolean hasKiller, boolean hasContact, boolean onTrain) {
        return buildSequence(voidDeath, hasKiller, hasContact, onTrain, false);
    }

    static List<DeathShot> buildSequence(boolean voidDeath, boolean hasKiller, boolean hasContact, boolean onTrain,
                                         boolean hasFeature) {
        return buildSequence(voidDeath, hasKiller, hasContact, onTrain, hasFeature, false);
    }

    static List<DeathShot> buildSequence(boolean voidDeath, boolean hasKiller, boolean hasContact, boolean onTrain,
                                         boolean hasFeature, boolean hasHazard) {
        return buildSequence(voidDeath, hasKiller, hasContact, onTrain, hasFeature, hasHazard, true);
    }

    /** {@code withLoop} false (the loop on hold, {@link #LOOP_ON}): phase one, then the sky, and nothing after. */
    static List<DeathShot> buildSequence(boolean voidDeath, boolean hasKiller, boolean hasContact, boolean onTrain,
                                         boolean hasFeature, boolean hasHazard, boolean withLoop) {
        List<DeathShot> shots = new ArrayList<>();
        // No opening in the player's own view (the red wash and death tilt, DeathShot.pov): the scene
        // opens straight on the body, so a body thrown by an arrow or a blast is seen in flight.
        // Where you died, riding with the carriage (the body stays on it): on the block that killed
        // you when one did, else on the body as the lead-in to who killed you, or, off the train, in
        // place of the carriage shot. Never for a void death. A blocked arc is answered by a tighter
        // one, never by dropping the shot.
        DeathShot spot = null;
        if (!voidDeath && hasHazard) spot = DeathShot.orbit(DeathShot.Target.HAZARD, 5.0, 2.5, 60, "spot");
        else if (!voidDeath && (hasKiller || !onTrain)) spot = DeathShot.orbit(DeathShot.Target.BODY, 6.0, 3.0, 60, "spot");
        if (spot != null) shots.add(spot);
        if (hasKiller) shots.add(DeathShot.orbit(DeathShot.Target.KILLER, 5.0, 2.5, KILLER_HOLD_TICKS, "killer"));
        if (hasContact) shots.add(DeathShot.orbit(DeathShot.Target.CONTACT, 5.0, 2.5, 60, "mob"));
        // One shot: zoom out from beside the body for DOLLY_TICKS, then the lens stays where it
        // reached, in the world, and tracks the body as the carriage rolls away.
        if (onTrain) shots.add(DeathShot.dolly(new Vec3(3.0, 2.0, 5.0), new Vec3(CarriageWindow.END_AHEAD, 8.0, 14.0), DOLLY_TICKS + 60, "carriage"));
        else shots.add(DeathShot.transition(-3.0, 2.5, 8.0, 60, "leaving"));
        // Safety net: phase one always has one moving shot of the body. Plays only when neither the
        // spot nor the carriage shot did (gated in select), pulling out whichever way is clear.
        shots.add(DeathShot.bodyOut(DOLLY_TICKS + 60, "body-out"));
        if (!withLoop) {
            shots.add(DeathShot.skyTilt(SKY_TILT_TICKS));
            return List.copyOf(shots);
        }
        shots.addAll(TRAIN_SHOTS);
        shots.addAll(TUNNEL_SHOTS);
        // The feature and the mob arc close every pass, tunnel or not (the feature only when the
        // server listed one); they are not "open-air shots" for the tunnel gate.
        for (DeathShot tail : LOOP_TAIL) {
            if (tail.kind() == DeathShot.Kind.FEATURE_TRACK && !hasFeature) continue;
            shots.add(tail);
        }
        shots.add(LAST_RESORT);
        return List.copyOf(shots);
    }

    /** Pure: the old post-death loop on its own (train shots, tunnel shots, the tail, the last resort). */
    static List<DeathShot> loopSequence(boolean hasFeature) {
        List<DeathShot> shots = new ArrayList<>(TRAIN_SHOTS);
        shots.addAll(TUNNEL_SHOTS);
        for (DeathShot tail : LOOP_TAIL) {
            if (tail.kind() == DeathShot.Kind.FEATURE_TRACK && !hasFeature) continue;
            shots.add(tail);
        }
        shots.add(LAST_RESORT);
        return List.copyOf(shots);
    }

    /** Pure: every shot {@code /dt cinematic <shot>} can play, body shots first, then the loop's. */
    static List<DeathShot> showShots() {
        List<DeathShot> shots = new ArrayList<>(SHOW_BODY_SHOTS);
        shots.addAll(loopSequence(true));
        return List.copyOf(shots);
    }

    /** Pure: the shot of that label (any case), or null. */
    static DeathShot showShot(String name) {
        for (DeathShot shot : showShots()) {
            if (shot.label().equalsIgnoreCase(name)) return shot;
        }
        return null;
    }

    /** True while a {@code /dt cinematic} show is running. */
    public static boolean isShowing() {
        return active && showMode;
    }

    /**
     * {@code /dt cinematic loop} or {@code /dt cinematic <shot>} on the living player: the old loop, or
     * one shot on repeat, framing the player where they ride. False when it cannot start (dead, no
     * level, an unknown shot).
     */
    public static boolean startShow(String name) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || player.isDeadOrDying()) return false;
        boolean loop = "loop".equalsIgnoreCase(name);
        DeathShot single = loop ? null : showShot(name);
        if (!loop && single == null) return false;
        if (active) stop();
        SubLevel sub = Sable.HELPER.getTrackingSubLevel(player);
        carriage = sub == null || sub.isRemoved() ? null : sub;
        bodyLocal = toLocal(new Vector3d(player.getX(), player.getY(), player.getZ()));
        deathSpot = bodyWorld();
        DeathScenePacket hints = DeathSceneHints.latest();
        killer = null;
        contact = null;
        bodyId = null;
        bodySub = null;
        hazardLocal = null;
        resolveFeature(mc, hints.targets());
        DeathSceneHints.clear();
        showMode = true;
        showSingle = !loop;
        noView = false;
        LOGGER.info("[DungeonTrain] Cinematic show starts: {} onTrain={} feature={}", loop ? "loop" : single.label(),
            carriage != null, featureSub != null);
        begin(mc, loop ? loopSequence(featureSub != null) : List.of(single));
        return true;
    }

    /**
     * Start once the player is actually dead on the client: the death screen opens from the
     * combat-kill packet a tick before the health update, and {@link DeadRiderCarry} pins the body
     * on its first dead tick (after the screen's tick). So the screen calls this every tick.
     */
    public static void ensureStarted(LocalPlayer player) {
        if (active || player == null || !player.isDeadOrDying()) return;
        waitTicks++;
        if (DeadRiderCarry.pinned() != null || waitTicks >= PIN_WAIT_TICKS) start(player);
    }

    private static void start(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        DeadRiderCarry.Pin pin = DeadRiderCarry.pinned();
        if (pin != null) {
            carriage = pin.carriage();
            bodyLocal = new Vector3d(pin.local());
        } else {
            carriage = null;
            bodyLocal = new Vector3d(player.getX(), player.getY(), player.getZ());
        }
        deathSpot = bodyWorld();
        DeathScenePacket hints = DeathSceneHints.latest();
        killer = livingOnClient(mc, hints.killerId());
        contact = livingOnClient(mc, hints.contactId());
        bodyId = hints.bodyId();
        bodySub = null;
        resolveBody(mc);
        resolveFeature(mc, hints.targets());
        hazardLocal = hints.hazard() == null ? null
            : toLocal(new Vector3d(hints.hazard().x, hints.hazard().y, hints.hazard().z));
        DeathSceneHints.clear();
        LOGGER.info("[DungeonTrain] Death scene starts: hints={} killer={} contact={} onTrain={} body={}", hints,
            killer == null ? "none" : killer.getType().toShortString(), contact == null ? "none" : contact.getType().toShortString(),
            carriage != null, bodySub != null ? "here" : bodyId != null ? "awaited" : "none");
        showMode = false;
        showSingle = false;
        noView = false;
        begin(mc, reviewSequence != null
            ? reviewSequence
            : buildSequence(hints.voidDeath(), killer != null, contact != null, carriage != null, featureSub != null,
                hazardLocal != null, LOOP_ON));
    }

    /** Reset the per-scene state and show the first shot of {@code shots}. */
    private static void begin(Minecraft mc, List<DeathShot> shots) {
        sequence = shots;
        lastPose = null;
        lastAim = null;
        lastBlack = 0.0f;
        fadeInFrom = 1.0f;
        flyFromLens = null;
        flyFromAim = null;
        spotLeftLens = null;
        skyFrom = null;
        savedHideGui = mc.options.hideGui;
        active = true;
        playedInLoop = 0;
        passCount = 0;
        passNumber = 0;
        tailPlayed = false;
        tailDeferred = -1;
        bodyShotPlayed = false;
        select(0);
    }

    /** The first server-listed feature whose sub-level is on this client (contents first, nearest first). */
    private static void resolveFeature(Minecraft mc, List<DeathScenePacket.Target> targets) {
        featureSub = null;
        featureLocal = null;
        featureKind = null;
        if (mc.level == null || targets == null) return;
        ClientSubLevelContainer container = SubLevelContainer.getContainer(mc.level);
        if (container == null) return;
        int known = 0;
        for (ClientSubLevel ignored : container.getAllSubLevels()) known++;
        LOGGER.info("[DungeonTrain] Death scene feature targets: {} listed, {} sub-levels on the client", targets.size(), known);
        for (DeathScenePacket.Target t : targets) {
            for (ClientSubLevel sub : container.getAllSubLevels()) {
                if (!sub.isRemoved() && sub.getUniqueId().equals(t.subLevelId())) {
                    featureSub = sub;
                    featureLocal = new Vector3d(t.x(), t.y(), t.z());
                    featureKind = t.kind();
                    return;
                }
            }
        }
    }

    /**
     * Find the ragdoll body on this client. Sable can sync a new sub-level a tick or two after the
     * death scene packet, so {@link #tick} keeps asking until it shows up; once it is gone it stays gone.
     */
    private static void resolveBody(Minecraft mc) {
        if (bodyId == null || mc.level == null) return;
        if (bodySub != null) {
            if (bodySub.isRemoved()) {
                bodySub = null;
                bodyId = null;
            }
            return;
        }
        ClientSubLevelContainer container = SubLevelContainer.getContainer(mc.level);
        if (container == null) return;
        for (ClientSubLevel sub : container.getAllSubLevels()) {
            if (!sub.isRemoved() && sub.getUniqueId().equals(bodyId)) {
                bodySub = sub;
                LOGGER.info("[DungeonTrain] Death scene body {} is on the client", bodyId);
                return;
            }
        }
    }

    /** True while the ragdoll body is on this client, so the player's own model should not draw. */
    public static boolean bodyRagdollLive() {
        return active && bodySub != null && !bodySub.isRemoved();
    }

    /** The ragdoll body's world position this frame, or null when there is none to follow. */
    private static Vector3d bodyRagdollWorld(float partialTick) {
        if (bodySub == null || bodySub.isRemoved()) return null;
        Pose3dc pose = bodySub.renderPose(partialTick);
        if (pose == null) pose = bodySub.logicalPose();
        org.joml.Vector3dc p = pose.position();
        return new Vector3d(p.x(), p.y() + BODY_RAGDOLL_LIFT, p.z());
    }

    /** Where "the body" is this frame: the ragdoll when this client has it, else the pinned player. */
    private static Vector3d bodyRender(float partialTick) {
        Vector3d ragdoll = bodyRagdollWorld(partialTick);
        return ragdoll != null ? ragdoll : toWorldRender(bodyLocal, partialTick);
    }

    private static Vector3d featureWorld(float partialTick) {
        if (featureSub == null || featureSub.isRemoved() || featureLocal == null) return null;
        Pose3dc pose = featureSub.renderPose(partialTick);
        if (pose == null) pose = featureSub.logicalPose();
        return pose.transformPosition(new Vector3d(featureLocal), new Vector3d());
    }

    private static Entity livingOnClient(Minecraft mc, int id) {
        if (id == DeathScenePacket.NONE || mc.level == null) return null;
        Entity entity = mc.level.getEntity(id);
        return entity instanceof LivingEntity living && living.isAlive() && living != mc.player ? entity : null;
    }

    /** End the sequence and give the HUD back. Safe to call when not active. */
    public static void stop() {
        if (!active) return;
        active = false;
        showMode = false;
        showSingle = false;
        noView = false;
        carriage = null;
        bodyLocal = null;
        deathSpot = null;
        bodyId = null;
        bodySub = null;
        killer = null;
        contact = null;
        randomMob = null;
        hazardLocal = null;
        featureSub = null;
        featureLocal = null;
        aimLocal = null;
        lens = null;
        lensEnd = null;
        dollyHold = null;
        aimWorld = null;
        lastPose = null;
        lastAim = null;
        lastBlack = 0.0f;
        fadeInFrom = 1.0f;
        flyFromLens = null;
        flyFromAim = null;
        spotLeftLens = null;
        skyFrom = null;
        waitTicks = 0;
        Minecraft.getInstance().options.hideGui = savedHideGui;
    }

    /** Once per client tick while the death moment screen is up. */
    public static void tick() {
        if (!active) return;
        LocalPlayer player = Minecraft.getInstance().player;
        // A death needs a dead player; a show a living one (dying ends it, the death scene takes over).
        if (player == null || player.isDeadOrDying() != !showMode) {
            stop();
            return;
        }
        // A show's body is the player, who rides on: re-pin it to the carriage each tick.
        if (showMode) bodyLocal = toLocal(new Vector3d(player.getX(), player.getY(), player.getZ()));
        resolveBody(Minecraft.getInstance());
        if (carriage != null && carriage.isRemoved()) {
            // The carriage under the body is gone: carry on from where the body is, in world space.
            Vector3d world = bodyWorld();
            // The flight's start was in that carriage's space: it is a plain cut from here.
            flyFromLens = null;
            spotLeftLens = null;
            flyFromAim = null;
            carriage = null;
            bodyLocal = world;
            select(index);
        }
        shotTicks++;
        if (noView) {
            if (shotTicks % NO_VIEW_RETRY_TICKS == 0) select(index);
            return;
        }
        DeathShot shot = sequence.get(index);
        // The sky is the end: it holds on the night blue until the screen hands over to the menu.
        if (shot.kind() == DeathShot.Kind.SKY_TILT) return;
        if ((shot.kind() == DeathShot.Kind.ORBIT || shot.kind() == DeathShot.Kind.ORBIT_LOOP) && shotTicks % ORBIT_RECHECK_TICKS == 0) recheckOrbit(shot);
        if (shotTicks % TRAIN_LOCKED_RECHECK_TICKS == 0 && lensRanIntoBlock(shot)) {
            select(nextIndex(sequence, index));
            return;
        }
        if (shotTicks >= shotHold(shot)) select(nextIndex(sequence, index));
    }

    /** Right arrow. */
    public static void next() {
        if (active) changeView(nextIndex(sequence, index));
    }

    /** Left arrow. */
    public static void previous() {
        if (active) changeView(previousIndex(sequence, index));
    }

    private static void changeView(int target) {
        if (isViewChange(sequence, index, target)) select(target);
    }

    /**
     * Pure: whether stepping from {@code current} to {@code target} is a change of view. Stepping to
     * the shot already showing would only replay it, and stepping into the sky ends the scene, which
     * is a skip, not a view; both are ignored.
     */
    static boolean isViewChange(List<DeathShot> shots, int current, int target) {
        if (target == current || target < 0 || target >= shots.size()) return false;
        return shots.get(target).kind() != DeathShot.Kind.SKY_TILT;
    }

    /** Pure: the shot after {@code current}; past the end, the looping train shots start over. */
    static int nextIndex(List<DeathShot> shots, int current) {
        if (current + 1 < shots.size()) return current + 1;
        int loop = loopStart(shots);
        return loop >= 0 ? loop : current;
    }

    /** Pure: the shot before {@code current}; never back into the POV. */
    static int previousIndex(List<DeathShot> shots, int current) {
        int floor = shots.size() > 1 && shots.get(0).kind() == DeathShot.Kind.POV ? 1 : 0;
        if (current - 1 >= floor) return current - 1;
        int loop = loopStart(shots);
        return current == floor && loop >= 0 ? shots.size() - 1 : current;
    }

    /** Pure: index of the first world-locked shot, the start of the loop, or -1. */
    static int loopStart(List<DeathShot> shots) {
        for (int i = 0; i < shots.size(); i++) {
            if (shots.get(i).kind().isLoop()) return i;
        }
        return -1;
    }

    /** Pure: black overlay alpha for a shot of {@code hold} ticks at {@code t} ticks in. */
    static float blackAlpha(double t, int hold, boolean fadeIn) {
        return blackAlpha(t, hold, fadeIn, true);
    }

    /** Pure: as above; {@code fadeOut} false when the next shot is flown into rather than cut to. */
    static float blackAlpha(double t, int hold, boolean fadeIn, boolean fadeOut) {
        float in = fadeIn ? 1.0f - (float) Mth.clamp(t / FADE_TICKS, 0.0, 1.0) : 0.0f;
        float out = fadeOut ? (float) Mth.clamp((t - (hold - FADE_TICKS)) / FADE_TICKS, 0.0, 1.0) : 0.0f;
        return Math.max(in, out);
    }

    /** Black overlay alpha for this frame, 0 when inactive. No black into or out of the tilt to the sky. */
    public static float blackAlpha(float partialTick) {
        if (active && noView) return 1.0f;
        DeathShot shot = current();
        if (shot == null || shot.kind() == DeathShot.Kind.SKY_TILT) return 0.0f;
        double t = shotTicks + partialTick;
        // The opening shot never fades in from black: a thrown body's flight is over in a second.
        // Shots the lens flies between (DeathCameraFly) have no black on either side of the flight.
        boolean fadeIn = shot.kind() != DeathShot.Kind.POV && (index > 0 || showMode) && flyFromLens == null;
        boolean intoSky = leadsIntoSky(shot, sequence);
        float alpha = blackAlpha(t, intoSky ? Integer.MAX_VALUE / 2 : shotHold(shot), false, !intoSky && !fliesOnFromHere(shot));
        if (fadeIn) alpha = Math.max(alpha, fadeInFrom * (1.0f - (float) Mth.clamp(t / FADE_TICKS, 0.0, 1.0)));
        lastBlack = alpha;
        return alpha;
    }

    /** How long the current shot holds: a flown-in shot gets the flight's ticks on top of its own. */
    private static int shotHold(DeathShot shot) {
        return shot.holdTicks() + (flyFromLens != null ? DeathCameraFly.FLY_TICKS : 0);
    }

    /** The shot after this one will be flown into, and its subject is still there to fly to. */
    private static boolean fliesOnFromHere(DeathShot shot) {
        int next = nextIndex(sequence, index);
        if (next == index || !DeathCameraFly.fliesInto(shot, sequence.get(next))) return false;
        // Flying to a mob needs it still there; the body to fly back to always is.
        DeathShot to = sequence.get(next);
        if (DeathCameraFly.isMobOrbit(to)) {
            Entity mob = to.target() == DeathShot.Target.KILLER ? killer : contact;
            return mob != null && mob.isAlive();
        }
        return true;
    }

    /**
     * Pure: {@code shot} is phase one's last body shot and the sequence ends on the sky, so the sky
     * follows it with no cut (the body-out gate stands down once the carriage or leaving shot played).
     */
    static boolean leadsIntoSky(DeathShot shot, List<DeathShot> shots) {
        boolean endsOnSky = !shots.isEmpty() && shots.get(shots.size() - 1).kind() == DeathShot.Kind.SKY_TILT;
        return endsOnSky && switch (shot.kind()) {
            case DOLLY, TRANSITION, BODY_OUT -> true;
            default -> false;
        };
    }

    /** Pure: the sky shot's pitch {@code t} ticks in, eased from {@code from} up to {@link #SKY_PITCH}. */
    static float skyPitch(float from, double t) {
        double f = Mth.clamp(t / SKY_TILT_TICKS, 0.0, 1.0);
        double s = f * f * (3.0 - 2.0 * f);
        return (float) (from + (SKY_PITCH - from) * s);
    }

    /** Pure: the night-blue overlay {@code t} ticks into the sky shot; it rises over the end of the tilt. */
    static float skyFadeAt(double t) {
        return (float) Mth.clamp((t - (SKY_TILT_TICKS - SKY_FADE_TICKS)) / SKY_FADE_TICKS, 0.0, 1.0);
    }

    /** The night-blue overlay for this frame, 0 unless the sky shot is fading out. */
    public static float skyAlpha(float partialTick) {
        DeathShot shot = current();
        return shot != null && shot.kind() == DeathShot.Kind.SKY_TILT ? skyFadeAt(shotTicks + (double) partialTick) : 0.0f;
    }

    /** The sky shot has faded all the way to the menu's blue: time to open it. */
    public static boolean skyDone() {
        DeathShot shot = current();
        return shot != null && shot.kind() == DeathShot.Kind.SKY_TILT && skyFadeAt(shotTicks) >= 1.0f;
    }

    /**
     * Show shot {@code i}, or the next one that can be shown: a shot whose subject is missing or
     * whose lens path is not clear is skipped. Tunnel shots play only in a loop pass in which no
     * open-air train shot could. {@code TUNNEL_EYES} always can, so this always lands somewhere.
     */
    private static void select(int i) {
        int loop = loopStart(sequence);
        DeathShot from = lastPose != null && lastAim != null && index < sequence.size() ? sequence.get(index) : null;
        for (int hops = 0; hops <= sequence.size() + TUNNEL_SHOTS.size(); hops++) {
            if (i == loop && hops > 0) {
                // A show rides on with the player: each pass's world-locked shots are set up where they are now.
                if (showMode) deathSpot = bodyWorld();
                playedInLoop = 0;
                passCount = 0;
                passNumber++;
                tailPlayed = false;
                tailDeferred = -1;
            }
            DeathShot shot = sequence.get(i);
            boolean tail = isTail(shot);
            boolean gated = !showSingle && switch (shot.kind()) {
                case TUNNEL_WINDOW_OUT -> passCount >= WINDOW_OUT_MAX_OTHERS;
                case BODY_OUT -> bodyShotPlayed;
                case TUNNEL_EYES -> passCount > 0;
                case TUNNEL_RISE, TUNNEL_ABOVE_BACK, TUNNEL_ROOF, TUNNEL_COUPLING -> playedInLoop > 0;
                default -> false;
            };
            // One tail shot per pass, feature and mob arc taking turns; the other is only the
            // stand-in when the one whose turn it is cannot play.
            if (tail && !gated && !showSingle) {
                if (tailPlayed) gated = true;
                else if (!tailTurn(shot, passNumber) && tailDeferred < 0) {
                    tailDeferred = i;
                    gated = true;
                }
            }
            if (gated) {
                i = nextIndex(sequence, i);
                continue;
            }
            boolean fly = DeathCameraFly.fliesInto(from, shot);
            flyFromLens = fly ? toLocalRender(new Vector3d(lastPose.pos().x, lastPose.pos().y, lastPose.pos().z), lastPartial) : null;
            flyFromAim = fly ? toLocalRender(lastAim, lastPartial) : null;
            if (fly && DeathCameraFly.isSpot(from)) spotLeftLens = new Vector3d(flyFromLens);
            if (prepare(shot)) {
                // Leaving the spot shot without its flight (the killer could not be shown): the
                // spot never faded out, so fade in from whatever black was on screen, not from full.
                fadeInFrom = (DeathCameraFly.isSpot(from) || DeathCameraFly.isMobOrbit(from)) && !fly ? lastBlack : 1.0f;
                if (showsTheBody(shot)) bodyShotPlayed = true;
                if (tail) tailPlayed = true;
                if (shot.kind().isOpenAir()) playedInLoop++;
                if (shot.kind().isLoop()) passCount++;
                index = i;
                shotTicks = 0;
                noView = false;
                Minecraft.getInstance().options.hideGui = shot.kind() != DeathShot.Kind.POV;
                return;
            }
            flyFromLens = null;
            flyFromAim = null;
            LOGGER.info("[DungeonTrain] Death scene shot {} skipped: no clear lens", shot.label());
            if (tail && tailDeferred >= 0) {
                // Its turn, but it cannot play: the other tail shot stands in.
                i = tailDeferred;
                tailDeferred = -1;
                continue;
            }
            int next = nextIndex(sequence, i);
            if (next == i) break;
            i = next;
        }
        // Nothing at all could be shown (no carriage, no level): hold the player's own view. A show
        // holds on black instead (the player's view with its HUD would look like it had ended).
        index = 0;
        shotTicks = 0;
        if (showMode) {
            noView = true;
            Minecraft.getInstance().options.hideGui = true;
        }
    }

    /** Pure: one of the two subject shots that close a loop pass. */
    static boolean isTail(DeathShot shot) {
        return shot.kind() == DeathShot.Kind.FEATURE_TRACK || shot.kind() == DeathShot.Kind.ORBIT_LOOP;
    }

    /** Pure: whose turn the pass is. The feature on even passes, the mob arc on odd ones. */
    static boolean tailTurn(DeathShot shot, int passNumber) {
        boolean featureTurn = passNumber % 2 == 0;
        return (shot.kind() == DeathShot.Kind.FEATURE_TRACK) == featureTurn;
    }

    /** Pure: a phase-one shot that frames the body or where it died (the spot, carriage and leaving shots). */
    static boolean showsTheBody(DeathShot shot) {
        if (shot.kind().isLoop()) return false;
        return switch (shot.kind()) {
            case ORBIT -> shot.target() == DeathShot.Target.BODY || shot.target() == DeathShot.Target.HAZARD;
            case DOLLY, TRANSITION, BODY_OUT -> true;
            default -> false;
        };
    }

    /** Resolve a shot's lens, aim and path; false when it cannot be shown now. */
    private static boolean prepare(DeathShot shot) {
        lens = null;
        lensEnd = null;
        dollyHold = null;
        aimWorld = null;
        aimLocal = null;
        aimOffset = null;
        uncheckedLens = false;
        lookLift = LOOK_Y_OFFSET;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null) return shot.kind() == DeathShot.Kind.POV;
        Vector3d bodyW = bodyWorld();
        Vec3 bodyVec = new Vec3(bodyW.x, bodyW.y, bodyW.z);
        List<CarriageOcclusion.Carriage> carriages = CarriageOcclusion.gatherNearby(level, bodyVec, CARRIAGE_SCAN_RADIUS, 1.0f);
        Vector3d aimBody = new Vector3d(bodyW.x, bodyW.y + LOOK_Y_OFFSET, bodyW.z);
        switch (shot.kind()) {
            case POV, TUNNEL_EYES -> {
                if (shot.kind() == DeathShot.Kind.TUNNEL_EYES) {
                    if (carriage == null) return false;
                    lens = lensFor(bodyLocal, new Vec3(0.0, 1.6, 0.0));
                    aimLocal = lensFor(lens, new Vec3(12.0, 0.0, 0.0));
                }
                return true;
            }
            case TRAIN_LOCKED -> {
                lens = resolveLens(shot.offset(), true, null);
                if (lens == null) return false;
                return ShotPath.clear(level, player, carriages, List.of(toWorld(lens)), aimBody);
            }
            case DOLLY -> {
                // Start just outside the carriage wall, looking in (through a window when there
                // is one), then pull out a little more into the hold.
                CarriageWindow window = windowForBody();
                Vec3 from = window != null ? toVec(window.start()) : shot.offset();
                Vec3 to = window != null ? toVec(window.end()) : shot.offsetEnd();
                lens = resolveLens(from, true, null);
                lensEnd = resolveLens(to, true, null);
                if (lens == null || lensEnd == null) return false;
                Vector3d a = lens;
                Vector3d b = lensEnd;
                return ShotPath.clear(level, player, carriages, ShotPath.samples(f -> toWorld(dollyAt(a, b, f))), aimBody);
            }
            case BODY_OUT -> {
                for (Vec3[] pull : BODY_OUT_PULLS) {
                    Vector3d a = resolveLens(pull[0], true, null);
                    Vector3d b = resolveLens(pull[1], true, null);
                    if (a == null || b == null) continue;
                    if (ShotPath.clear(level, player, carriages, ShotPath.samples(f -> toWorld(dollyAt(a, b, f))), aimBody)) {
                        lens = a;
                        lensEnd = b;
                        return true;
                    }
                }
                // Nowhere to pull out to (a closed carriage, a tunnel): a close-up instead, the
                // longest short pull with the body in view, in any direction.
                lookLift = CLOSE_UP_LOOK_LIFT;
                Vector3d aimClose = new Vector3d(bodyW.x, bodyW.y + CLOSE_UP_LOOK_LIFT, bodyW.z);
                for (double reach : CLOSE_UP_REACH) {
                    for (Vec3 dir : CLOSE_UP_DIRECTIONS) {
                        Vector3d a = lensFor(bodyLocal, dir.scale(reach * 0.55).add(0.0, CLOSE_UP_LIFT, 0.0));
                        Vector3d b = lensFor(bodyLocal, dir.scale(reach).add(0.0, CLOSE_UP_LIFT, 0.0));
                        if (ShotPath.clear(level, player, carriages, ShotPath.samples(f -> toWorld(dollyAt(a, b, f))), aimClose)) {
                            lens = a;
                            lensEnd = b;
                            LOGGER.info("[DungeonTrain] Death scene body-out: close-up, reach {} along ({}, {}, {})",
                                reach, dir.x, dir.y, dir.z);
                            return true;
                        }
                    }
                }
                // Not even that: a lens just over the head, unchecked. This shot is never skipped.
                lens = lensFor(bodyLocal, LAST_RESORT_FROM);
                lensEnd = lensFor(bodyLocal, LAST_RESORT_TO);
                uncheckedLens = true;
                LOGGER.info("[DungeonTrain] Death scene body-out: no clear pull at all, holding just over the head");
                return true;
            }
            case ORBIT, ORBIT_LOOP -> {
                return setUpOrbit(shot, true);
            }
            case SKY_TILT -> {
                // The lens stays where the last shot left it and only turns, so it needs no path
                // check. Nothing drawn yet (an early skip): start from the player's own eyes.
                skyFrom = lastPose != null ? lastPose
                    : new CinematicCameraController.Pose(player.getEyePosition(), player.getYRot(), player.getXRot());
                uncheckedLens = true;
                return true;
            }
            case TUNNEL_RISE -> {
                CarriageWindow window = windowForBody();
                Double roof = roofAboveBody();
                if (window == null || carriage == null) return false;
                double side = window.side();
                double across = side * (window.wallAcross() + 1.2);
                double top = roof != null ? roof + 1.0 : bodyLocal.y + 5.0;
                lens = new Vector3d(bodyLocal.x, bodyLocal.y + 0.4, bodyLocal.z + across);
                lensEnd = new Vector3d(bodyLocal.x, top, bodyLocal.z + across);
                aimOffset = new Vector3d(16.0, 0.0, -side * 2.5);
                Vector3d a = lens;
                Vector3d b = lensEnd;
                return ShotPath.clear(level, player, carriages, ShotPath.samples(f -> toWorld(new Vector3d(a).lerp(b, f))),
                    toWorld(lensFor(b, new Vec3(3.0, 0.0, -side * 0.6))));
            }
            case TUNNEL_ABOVE_BACK -> {
                Double roof = roofAboveBody();
                if (roof == null || carriage == null) return false;
                lens = new Vector3d(bodyLocal.x + 2.0, roof + 2.0, bodyLocal.z);
                lensEnd = new Vector3d(bodyLocal.x - 8.0, roof + 2.0, bodyLocal.z);
                aimOffset = new Vector3d(18.0, -1.5, 0.0);
                Vector3d a = lens;
                Vector3d b = lensEnd;
                return ShotPath.clear(level, player, carriages, ShotPath.samples(f -> toWorld(new Vector3d(a).lerp(b, f))),
                    toWorld(lensFor(b, new Vec3(3.0, -0.2, 0.0))));
            }
            case TRANSITION -> {
                lens = resolveLens(shot.offset(), false, null);
                if (lens == null) return false;
                return ShotPath.clear(level, player, carriages, List.of(lens), aimBody);
            }
            case FEATURE_TRACK -> {
                Vector3d feature = featureWorld(1.0f);
                if (feature == null) return false;
                double up = featureKind == DeathScenePacket.Target.Kind.GROUP ? 9.0 : 4.0;
                double across = featureKind == DeathScenePacket.Target.Kind.GROUP ? 26.0 : 14.0;
                aimWorld = new Vector3d(feature.x, feature.y + LOOK_Y_OFFSET, feature.z);
                for (double side : new double[] {1.0, -1.0}) {
                    Vector3d candidate = lensFor(feature, new Vec3(0.0, up, side * across));
                    if (ShotPath.clear(level, player, carriages, List.of(candidate), aimWorld, true)) {
                        lens = candidate;
                        return true;
                    }
                }
                LOGGER.info("[DungeonTrain] Death scene feature shot skipped: no clear lens beside {} at ({}, {}, {})",
                    featureKind, (int) feature.x, (int) feature.y, (int) feature.z);
                return false;
            }
            case WORLD -> {
                // Phase 2 is about the place: lens and aim hang off where the player died, in the
                // world, not off the body the carriage has since carried on.
                lens = resolveLens(shot.offset(), false, deathSpot);
                if (lens == null) return false;
                aimWorld = new Vector3d(deathSpot.x, deathSpot.y + LOOK_Y_OFFSET, deathSpot.z);
                return ShotPath.clear(level, player, carriages, List.of(lens), aimWorld, true);
            }
            case WORLD_DOLLY -> {
                lens = resolveLens(shot.offset(), false, deathSpot);
                lensEnd = resolveLens(shot.offsetEnd(), false, deathSpot);
                if (lens == null || lensEnd == null) return false;
                aimWorld = new Vector3d(deathSpot.x, deathSpot.y + LOOK_Y_OFFSET, deathSpot.z);
                Vector3d a = lens;
                Vector3d b = lensEnd;
                return ShotPath.clear(level, player, carriages, ShotPath.samples(f -> new Vector3d(a).lerp(b, f)), aimWorld, true);
            }
            case WORLD_ARC -> {
                lens = resolveLens(shot.offset(), false, deathSpot);
                if (lens == null) return false;
                aimWorld = new Vector3d(deathSpot.x, deathSpot.y + LOOK_Y_OFFSET, deathSpot.z);
                Vector3d a = lens;
                Vector3d c = deathSpot;
                return ShotPath.clear(level, player, carriages, ShotPath.samples(f -> arcAt(c, a, shot.sweepDegrees(), f)), aimWorld, true);
            }
            case TUNNEL_WINDOW_OUT -> {
                // From the far side of the carriage: the lens stands just inside the opposite
                // wall and looks across the whole interior and out through the window.
                CarriageWindow window = windowForBody();
                if (window == null || carriage == null) return false;
                double side = window.side();
                lens = lensFor(bodyLocal, toVec(window.farInside()));
                aimLocal = lensFor(lens, new Vec3(0.0, 0.0, side * 14.0));
                Vector3d atWindow = lensFor(bodyLocal, new Vec3(0.0, 1.2, side * Math.max(0.5, window.wallAcross() - 1.5)));
                return ShotPath.clear(level, player, carriages, List.of(toWorld(lens)), toWorld(atWindow));
            }
            case TUNNEL_ROOF -> {
                Double roof = roofAboveBody();
                if (roof == null || carriage == null) return false;
                lens = new Vector3d(bodyLocal.x, roof + 1.2, bodyLocal.z);
                aimLocal = lensFor(lens, new Vec3(14.0, -2.0, 0.0));
                return ShotPath.clear(level, player, carriages, List.of(toWorld(lens)), toWorld(lensFor(lens, new Vec3(3.0, -0.3, 0.0))));
            }
            case TUNNEL_COUPLING -> {
                if (carriage == null) return false;
                lens = lensFor(bodyLocal, new Vec3(-7.0, 1.5, 0.0));
                aimLocal = lensFor(lens, new Vec3(-14.0, -0.5, 0.0));
                return ShotPath.clear(level, player, carriages, List.of(toWorld(lens)), toWorld(lensFor(lens, new Vec3(-3.0, -0.1, 0.0))));
            }
        }
        return false;
    }

    /**
     * The lens has ended up inside a block: a train-locked lens carried into a hillside, a
     * world-locked lens a carriage rolled through, an orbit swept past a wall. Cut away from it.
     */
    private static boolean lensRanIntoBlock(DeathShot shot) {
        if (shot.kind() == DeathShot.Kind.POV || uncheckedLens) return false;
        // Mid-flight the lens may graze a wall for a frame or two; cutting away there would be worse.
        if (flyFromLens != null && shotTicks < DeathCameraFly.FLY_TICKS) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        CinematicCameraController.Pose now = shotPose(shot, 1.0f);
        if (now == null) return false;
        Vec3 l = now.pos();
        List<CarriageOcclusion.Carriage> carriages = CarriageOcclusion.gatherNearby(mc.level, l, CARRIAGE_SCAN_RADIUS, 1.0f);
        return ShotPath.insideBlock(mc.level, carriages, new Vector3d(l.x, l.y, l.z));
    }

    /** The top of the carriage roof above the body, in carriage-space Y, or null with no roof within 10 blocks. */
    private static Double roofAboveBody() {
        CarriageOcclusion.Carriage own = ownCarriage();
        if (own == null) return null;
        Vector3d bodyW = bodyWorld();
        Vec3 local = own.pose().transformPositionInverse(new Vec3(bodyW.x, bodyW.y, bodyW.z));
        int bx = (int) Math.floor(local.x);
        int bz = (int) Math.floor(local.z);
        for (int dy = 2; dy <= 10; dy++) {
            int y = (int) Math.floor(local.y) + dy;
            if (CarriageOcclusion.solidAt(own, new net.minecraft.core.BlockPos(bx, y, bz))) return bodyLocal.y + dy + 1.0;
        }
        return null;
    }

    private static CarriageOcclusion.Carriage ownCarriage() {
        Minecraft mc = Minecraft.getInstance();
        if (carriage == null || bodyLocal == null || mc.level == null) return null;
        Vector3d bodyW = bodyWorld();
        Vec3 bodyVec = new Vec3(bodyW.x, bodyW.y, bodyW.z);
        return CarriageOcclusion.carriageAt(CarriageOcclusion.gatherNearby(mc.level, bodyVec, 16.0, 1.0f), bodyVec);
    }

    // ── orbits ───────────────────────────────────────────────────────────

    /** The orbit subject's world position now (null if it is gone). */
    private static Vector3d subjectWorld(DeathShot shot, float partialTick) {
        return switch (shot.target()) {
            case DEATH_SPOT -> deathSpot == null ? null : new Vector3d(deathSpot);
            case KILLER -> entityWorld(killer, partialTick);
            case CONTACT -> entityWorld(contact, partialTick);
            case RANDOM_MOB -> entityWorld(randomMob, partialTick);
            case FEATURE -> featureWorld(partialTick);
            case HAZARD -> hazardLocal == null ? null : toWorldRender(hazardLocal, partialTick);
            case BODY -> bodyRender(partialTick);
        };
    }

    private static Vector3d entityWorld(Entity entity, float partialTick) {
        if (entity == null || !entity.isAlive()) return null;
        Vec3 p = entity.getPosition(partialTick);
        return new Vector3d(p.x, p.y, p.z);
    }

    /** Pick the orbit's clear arc at the widest radius that has one. False when no angle at all is clear. */
    private static boolean setUpOrbit(DeathShot shot, boolean atStart) {
        if (shot.target() == DeathShot.Target.RANDOM_MOB) randomMob = pickRandomMob();
        Vector3d subject = subjectWorld(shot, 1.0f);
        if (subject == null) return false;
        double height = shot.offset().y;
        for (double radius : ORBIT_RADII) {
            for (double h : new double[] {height, height * 0.5, 0.8, height * 1.6, 0.3}) {
                boolean[] clear = clearAngles(subject, radius, h);
                int[] run = longestClearRun(clear);
                LOGGER.debug("[DungeonTrain] Death scene orbit {}: radius={} height={} clearRun={} of {} subject=({}, {}, {})",
                    shot.label(), radius, h, run[1], ORBIT_SAMPLES, (int) subject.x, (int) subject.y, (int) subject.z);
                if (run[1] == 0) continue;
                double arc = run[1] * 360.0 / ORBIT_SAMPLES;
                if (arc < MIN_ARC_DEGREES && radius != ORBIT_RADII[ORBIT_RADII.length - 1]) continue;
                double sweep = Math.min(arc, maxSweepDegrees(shot.holdTicks()));
                double step = 2.0 * Math.PI / ORBIT_SAMPLES;
                double centre = run[0] * step + (run[1] - 1) * step / 2.0;
                orbitSweep = Math.toRadians(sweep);
                orbitStart = centre - orbitSweep / 2.0;
                orbitRadius = radius;
                orbitHeight = h;
                // Flown in: start from the end of the arc nearer the lens, for the shorter flight;
                // flown back to the spot, from the end nearer where the lens left it.
                Vector3d ref = DeathCameraFly.isSpot(shot) && spotLeftLens != null ? spotLeftLens : flyFromLens;
                if (atStart && flyFromLens != null
                    && DeathCameraFly.reverseSweep(subject, radius, h, orbitStart, orbitSweep, toWorld(ref))) {
                    orbitStart += orbitSweep;
                    orbitSweep = -orbitSweep;
                }
                return true;
            }
        }
        if (shot.target() == DeathShot.Target.BODY || shot.target() == DeathShot.Target.HAZARD) {
            // The body stands in air, so a lens just above its head looking down at it is always
            // clear: the shot of where you died is never dropped for want of an angle.
            orbitSweep = Math.toRadians(90.0);
            orbitStart = -orbitSweep / 2.0;
            orbitRadius = 0.6;
            orbitHeight = 1.9;
            return true;
        }
        return false;
    }

    /** Any living creature (not a player) riding a carriage within range of the death spot, at random. */
    private static Entity pickRandomMob() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || deathSpot == null) return null;
        List<Entity> riders = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity living) || e == mc.player || !living.isAlive()) continue;
            if (e.distanceToSqr(deathSpot.x, deathSpot.y, deathSpot.z) > RANDOM_MOB_RANGE * RANDOM_MOB_RANGE) continue;
            if (Sable.HELPER.getTrackingSubLevel(e) == null) continue;
            riders.add(e);
        }
        if (riders.isEmpty()) return null;
        return riders.get(mc.level.random.nextInt(riders.size()));
    }

    /** Pure: the most an orbit of {@code hold} ticks turns, so a short orbit keeps the long ones' pace. */
    static double maxSweepDegrees(int hold) {
        return MAX_SWEEP_DEGREES * Math.min(1.0, hold / (double) ORBIT_PACE_HOLD_TICKS);
    }

    /** A moving subject may have walked behind something: re-pick the arc only when the lens is blocked now. */
    private static void recheckOrbit(DeathShot shot) {
        if (shot.target() == DeathShot.Target.DEATH_SPOT) return;
        Vector3d subject = subjectWorld(shot, 1.0f);
        if (subject == null) return;
        double angle = orbitAngle(shotTicks, orbitSpan(shot));
        Vector3d lensNow = orbitLens(subject, orbitRadius, orbitHeight, angle);
        if (!clearView(subject, lensNow)) setUpOrbit(shot, false);
    }

    /** Ticks an orbit turns over: up to its fade-out, or right to the end when it flies on into the next shot (no fade to hide a stop). */
    private static int orbitSpan(DeathShot shot) {
        int hold = shotHold(shot);
        return fliesOnFromHere(shot) ? hold : hold - FADE_TICKS;
    }

    private static double orbitAngle(double t, int span) {
        double f = Mth.clamp(t / Math.max(1.0, span), 0.0, 1.0);
        return orbitStart + orbitSweep * f;
    }

    /** Pure: lens position on the orbit circle. */
    static Vector3d orbitLens(Vector3d subject, double radius, double height, double angle) {
        return new Vector3d(subject.x + radius * Math.cos(angle), subject.y + height, subject.z + radius * Math.sin(angle));
    }

    private static boolean[] clearAngles(Vector3d subject, double radius, double height) {
        boolean[] clear = new boolean[ORBIT_SAMPLES];
        Minecraft mc = Minecraft.getInstance();
        List<CarriageOcclusion.Carriage> carriages = mc.level == null ? List.of()
            : CarriageOcclusion.gatherNearby(mc.level, new Vec3(subject.x, subject.y, subject.z), CARRIAGE_SCAN_RADIUS, 1.0f);
        for (int i = 0; i < ORBIT_SAMPLES; i++) {
            double angle = i * 2.0 * Math.PI / ORBIT_SAMPLES;
            Vector3d lensAt = orbitLens(subject, radius, height, angle);
            boolean open = mc.level == null || !ShotPath.insideBlock(mc.level, carriages, lensAt);
            clear[i] = open && clearView(subject, lensAt);
        }
        return clear;
    }

    /** Can a lens at {@code lensW} see the subject's chest, past world blocks and carriage walls? */
    private static boolean clearView(Vector3d subject, Vector3d lensW) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null) return true;
        Vec3 from = new Vec3(subject.x, subject.y + 1.2, subject.z);
        List<CarriageOcclusion.Carriage> carriages = CarriageOcclusion.gatherNearby(level, from, CARRIAGE_SCAN_RADIUS, 1.0f);
        return ShotPath.clearView(level, player, carriages, subject, lensW);
    }

    /**
     * Pure: {start index, length} of the longest run of true values, wrapping around the end.
     * Length 0 when nothing is clear; length {@code clear.length} when everything is.
     */
    static int[] longestClearRun(boolean[] clear) {
        int n = clear.length;
        int bestStart = 0;
        int bestLen = 0;
        int start = -1;
        for (int i = 0; i < 2 * n; i++) {
            if (clear[i % n]) {
                if (start < 0) start = i;
                int len = Math.min(i - start + 1, n);
                if (len > bestLen) {
                    bestLen = len;
                    bestStart = start % n;
                }
            } else {
                start = -1;
            }
        }
        return new int[] {bestStart, bestLen};
    }

    // ── lenses ───────────────────────────────────────────────────────────

    /**
     * A lens at {@code offset} from the body (or from {@code worldAnchor} when given), nudged out of
     * any carriage block it sits in; null when terrain stands between the subject and it (that shot
     * cannot be had). Carriage space when {@code carriageSpace} and a carriage is pinned, else world.
     */
    private static Vector3d resolveLens(Vec3 offset, boolean carriageSpace, Vector3d worldAnchor) {
        boolean local = carriageSpace && carriage != null;
        Vector3d body = local ? bodyLocal : (worldAnchor != null ? new Vector3d(worldAnchor) : bodyWorld());
        Vector3d want = lensFor(body, offset);
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null) return want;
        Vector3d bodyW = local || worldAnchor == null ? bodyWorld() : new Vector3d(worldAnchor);
        Vector3d wantW = local ? toWorld(want) : want;
        Vec3 from = new Vec3(bodyW.x, bodyW.y + player.getBbHeight() * 0.6, bodyW.z);
        Vec3 wantVec = new Vec3(wantW.x, wantW.y, wantW.z);
        // Terrain between the subject and the lens: the shot cannot be had from there. Never pull
        // the lens back to the subject's side of a hillside, that is how a camera ends up inside a
        // mountain; the caller skips the shot and the tunnel set takes over.
        if (ShotPath.terrainBetween(level, from, wantVec)) return null;
        Vec3 clipped = wantVec;
        // A lens that lands inside a carriage block (the body is usually inside one, so a ray
        // from the body always crosses its own wall first) steps back toward the body until it
        // is in open air. The body's own wall is never a reason to pull the lens inside.
        List<CarriageOcclusion.Carriage> carriages = CarriageOcclusion.gatherNearby(level, from, CARRIAGE_SCAN_RADIUS, 1.0f);
        Vec3 dir = from.subtract(clipped);
        double len = dir.length();
        for (int i = 0; i < 40 && len > 1.0e-6 && CarriageOcclusion.insideBlock(carriages, clipped); i++) {
            clipped = clipped.add(dir.scale(CLIP_MARGIN / len));
            dir = from.subtract(clipped);
            len = dir.length();
        }
        Vector3d clippedW = new Vector3d(clipped.x, clipped.y, clipped.z);
        return local ? toLocal(clippedW) : clippedW;
    }

    /** The wall-and-window read for the body's own carriage, or null when it is not on one. */
    private static CarriageWindow windowForBody() {
        if (carriage == null || bodyLocal == null) return null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        Vector3d bodyW = bodyWorld();
        Vec3 bodyVec = new Vec3(bodyW.x, bodyW.y, bodyW.z);
        List<CarriageOcclusion.Carriage> carriages = CarriageOcclusion.gatherNearby(mc.level, bodyVec, 16.0, 1.0f);
        CarriageOcclusion.Carriage own = CarriageOcclusion.carriageAt(carriages, bodyVec);
        if (own == null) return null;
        Vec3 local = own.pose().transformPositionInverse(bodyVec);
        return CarriageWindow.find(CarriageWindow.of(own), new Vector3d(local.x, local.y, local.z));
    }

    private static Vec3 toVec(Vector3d v) {
        return new Vec3(v.x, v.y, v.z);
    }

    /** Pure: the lens position for a body position and an offset in the same space. */
    /** Pure: the close-up search order. Up first (a roof is the common block), then up-diagonals, then level. */
    static List<Vec3> closeUpDirections() {
        List<Vec3> out = new ArrayList<>();
        out.add(new Vec3(0.0, 1.0, 0.0));
        double[][] ring = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        for (double[] d : ring) out.add(new Vec3(d[0], 1.0, d[1]).normalize());
        for (double[] d : ring) out.add(new Vec3(d[0], 0.25, d[1]).normalize());
        return List.copyOf(out);
    }

    static Vector3d lensFor(Vector3d body, Vec3 offset) {
        return new Vector3d(body.x + offset.x, body.y + offset.y, body.z + offset.z);
    }

    /** Pure: constant speed, easing out over the last part of the move. */
    static double easeOut(double f) {
        double c = Mth.clamp(f, 0.0, 1.0);
        return 1.0 - (1.0 - c) * (1.0 - c);
    }

    /** Pure: lens between two positions at {@code f} of the way, constant speed then slowing into the end. */
    static Vector3d dollyAt(Vector3d from, Vector3d to, double f) {
        return new Vector3d(from).lerp(to, easeOut(f));
    }

    /**
     * Pure: lens on an arc around {@code centre}, starting at {@code start} and turning
     * {@code sweepDegrees} over the move at constant speed. Height and radius are those of
     * {@code start}. (The train shots run at constant speed end to end; only the carriage zoom
     * eases into its end.)
     */
    static Vector3d arcAt(Vector3d centre, Vector3d start, double sweepDegrees, double f) {
        double dx = start.x - centre.x;
        double dz = start.z - centre.z;
        double radius = Math.sqrt(dx * dx + dz * dz);
        double angle = Math.atan2(dz, dx) + Math.toRadians(sweepDegrees) * Mth.clamp(f, 0.0, 1.0);
        return new Vector3d(centre.x + radius * Math.cos(angle), start.y, centre.z + radius * Math.sin(angle));
    }

    /** The camera pose for this render frame, or null when the player's own view should show. */
    public static CinematicCameraController.Pose pose(float partialTick) {
        DeathShot shot = current();
        if (shot == null) return null;
        if (shot.kind() == DeathShot.Kind.SKY_TILT) {
            if (skyFrom == null) return null;
            return new CinematicCameraController.Pose(skyFrom.pos(), skyFrom.yaw(),
                skyPitch(skyFrom.pitch(), shotTicks + partialTick));
        }
        CinematicCameraController.Pose pose = shotPose(shot, partialTick);
        if (pose != null) {
            lastPose = pose;
            lastAim = poseAim;
            lastPartial = partialTick;
        }
        return pose;
    }

    /** The aim of the pose {@link #shotPose} last worked out. */
    private static Vector3d poseAim;

    private static CinematicCameraController.Pose shotPose(DeathShot shot, float partialTick) {
        if (shot.kind() == DeathShot.Kind.POV) return povPose(partialTick);
        double t = shotTicks + partialTick;
        Vector3d bodyW = bodyRender(partialTick);
        Vector3d aimBody = new Vector3d(bodyW.x, bodyW.y + lookLift, bodyW.z);
        Vector3d lensW;
        Vector3d aim = aimBody;
        switch (shot.kind()) {
            case ORBIT, ORBIT_LOOP -> {
                Vector3d subject = subjectWorld(shot, partialTick);
                if (subject == null) return null;
                lensW = orbitLens(subject, orbitRadius, orbitHeight, orbitAngle(t, orbitSpan(shot)));
                aim = new Vector3d(subject.x, subject.y + LOOK_Y_OFFSET, subject.z);
            }
            case DOLLY, BODY_OUT -> {
                if (lens == null || lensEnd == null) return null;
                if (t < DOLLY_TICKS) {
                    lensW = toWorldRender(dollyAt(lens, lensEnd, t / DOLLY_TICKS), partialTick);
                } else {
                    // The lens was riding the carriage; let it go gently: blend from where the
                    // ride would still carry it into the spot it holds in the world.
                    if (dollyHold == null) dollyHold = toWorldRender(lensEnd, partialTick);
                    Vector3d riding = toWorldRender(lensEnd, partialTick);
                    double f = Mth.clamp((t - DOLLY_TICKS) / DOLLY_BLEND_TICKS, 0.0, 1.0);
                    lensW = new Vector3d(riding).lerp(dollyHold, easeOut(f));
                }
            }
            case WORLD_DOLLY -> {
                if (lens == null || lensEnd == null) return null;
                lensW = new Vector3d(lens).lerp(lensEnd, Mth.clamp(t / Math.max(1.0, shot.holdTicks()), 0.0, 1.0));
                if (aimWorld != null) aim = aimWorld;
            }
            case WORLD_ARC -> {
                if (lens == null || deathSpot == null) return null;
                lensW = arcAt(deathSpot, lens, shot.sweepDegrees(), t / Math.max(1.0, shot.holdTicks()));
                if (aimWorld != null) aim = aimWorld;
            }
            case TRAIN_LOCKED -> {
                if (lens == null) return null;
                lensW = toWorldRender(lens, partialTick);
            }
            case FEATURE_TRACK -> {
                if (lens == null) return null;
                lensW = lens;
                Vector3d feature = featureWorld(partialTick);
                if (feature != null) aim = new Vector3d(feature.x, feature.y + LOOK_Y_OFFSET, feature.z);
                else if (aimWorld != null) aim = aimWorld;
            }
            case TUNNEL_WINDOW_OUT, TUNNEL_ROOF, TUNNEL_COUPLING, TUNNEL_EYES -> {
                if (lens == null || aimLocal == null) return null;
                lensW = toWorldRender(lens, partialTick);
                aim = toWorldRender(aimLocal, partialTick);
            }
            case TUNNEL_RISE, TUNNEL_ABOVE_BACK -> {
                if (lens == null || lensEnd == null || aimOffset == null) return null;
                Vector3d local = new Vector3d(lens).lerp(lensEnd, Mth.clamp(t / Math.max(1.0, shot.holdTicks()), 0.0, 1.0));
                lensW = toWorldRender(local, partialTick);
                aim = toWorldRender(new Vector3d(local).add(aimOffset), partialTick);
            }
            case WORLD -> {
                if (lens == null) return null;
                lensW = lens;
                if (aimWorld != null) aim = aimWorld;
            }
            default -> {
                if (lens == null) return null;
                lensW = lens;
            }
        }
        if (flyFromLens != null && t < DeathCameraFly.FLY_TICKS) {
            // Flown in from the last shot: glide onto this one as it already moves.
            double f = DeathCameraFly.progress(t);
            lensW = DeathCameraFly.lens(toWorldRender(flyFromLens, partialTick), lensW, f);
            aim = DeathCameraFly.aim(toWorldRender(flyFromAim, partialTick), aim, f);
        }
        poseAim = new Vector3d(aim);
        return poseFor(new Vec3(lensW.x, lensW.y, lensW.z), new Vec3(aim.x, aim.y, aim.z));
    }

    /**
     * The player's own view, but placed through the carriage's frame-interpolated render pose.
     * The body itself is re-pinned to the carriage once per tick from the server-synced pose,
     * which lands in uneven bursts, so the vanilla eye camera jitters; this follows the carriage
     * the way it is drawn. Look angles stay the player's own, and the death roll still applies
     * (it is added after the camera is placed). Null off the train: vanilla does fine there.
     */
    private static CinematicCameraController.Pose povPose(float partialTick) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || carriage == null || bodyLocal == null) return null;
        Vector3d eye = toWorldRender(bodyLocal, partialTick);
        return new CinematicCameraController.Pose(
            new Vec3(eye.x, eye.y + player.getEyeHeight(), eye.z),
            player.getViewYRot(partialTick), player.getViewXRot(partialTick));
    }

    /** Pure: a pose at {@code lens} looking at {@code target}. */
    static CinematicCameraController.Pose poseFor(Vec3 lens, Vec3 target) {
        float[] yp = CinematicCameraController.lookAt(lens, target);
        return new CinematicCameraController.Pose(lens, yp[0], yp[1]);
    }

    private static Vector3d bodyWorld() {
        return toWorld(bodyLocal);
    }

    private static Vector3d toWorld(Vector3d local) {
        if (carriage == null) return new Vector3d(local);
        return carriage.logicalPose().transformPosition(new Vector3d(local));
    }

    private static Vector3d toLocal(Vector3d world) {
        if (carriage == null) return new Vector3d(world);
        return carriage.logicalPose().transformPositionInverse(new Vector3d(world));
    }

    /** Render time: through the carriage's frame-interpolated pose, the one it is drawn with. */
    private static Vector3d toWorldRender(Vector3d local, float partialTick) {
        if (carriage instanceof ClientSubLevel client) {
            Pose3dc pose = client.renderPose(partialTick);
            if (pose != null) return pose.transformPosition(new Vector3d(local), new Vector3d());
        }
        return toWorld(local);
    }

    /** Render time, the other way: world to carriage space through the pose the carriage is drawn with. */
    private static Vector3d toLocalRender(Vector3d world, float partialTick) {
        if (carriage instanceof ClientSubLevel client) {
            Pose3dc pose = client.renderPose(partialTick);
            if (pose != null) return pose.transformPositionInverse(new Vector3d(world));
        }
        return toLocal(world);
    }

    /** The camera is detached: no first-person hand floating in the shot. */
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (active && !isPov()) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        stop();
    }
}
