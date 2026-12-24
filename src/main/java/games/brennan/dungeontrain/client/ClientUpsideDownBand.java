package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.config.DungeonTrainCommonConfig;
import games.brennan.dungeontrain.portal.PortalTwinRegion;
import games.brennan.dungeontrain.portal.PortalTwinSpace;
import games.brennan.dungeontrain.worldgen.UpsideDownBand;
import games.brennan.dungeontrain.worldgen.WorldGenCycle;
import games.brennan.dungeontrain.worldgen.SunkZone;
import games.brennan.dungeontrain.worldgen.legacy.preset.AmplifiedDrop;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Client-side cache for the <b>upside-down band</b>'s atmosphere, mirroring {@link ClientNetherBand}.
 * The band start is a raw block count in COMMON config (not a carriage metric), so the only per-world
 * fact that must be synced is whether this world runs the train system — reused from the
 * {@code VoidBandSyncPacket} that the End band already sends on join (no new packet). The enabled flag
 * and spans are COMMON config, readable directly on the client, so config tuning takes effect without
 * a resync.
 *
 * <p>Pure-logic only (no rendering imports); the ramp math is shared with the server via
 * {@link WorldGenCycle#upsideDownRamp}, and the lid height with {@link UpsideDownBand#roofY} via the
 * same two pure helpers the server calls.</p>
 */
public final class ClientUpsideDownBand {

    /**
     * Sampling step for {@link #isFlipZoneWithin}. Every zone the flip covers — the core band, its entry
     * lead-in and the exit crossfade — is hundreds of blocks long at the smallest configured settings, so
     * a 64-block probe cannot step over one.
     */
    private static final int FLIP_ZONE_SAMPLE_STEP = 64;

    private static volatile boolean startsWithTrain = false;
    private static volatile int trainY = 0;
    private static volatile int bedrockY = Integer.MIN_VALUE;
    private static volatile long generationSeed = 0L;
    private static volatile int carriageWidth = 0;

    static {
        // GravityBody (common) asks the client side whether this world has bands and whether the local player is in a dimensional room
        games.brennan.dungeontrain.worldgen.GravityBody.setClientHooks(ClientUpsideDownBand::startsWithTrain,
                p -> p == net.minecraft.client.Minecraft.getInstance().player && GravityRoomClient.inRoom(),
                (p, raw) -> p == net.minecraft.client.Minecraft.getInstance().player ? GravityWalk.easedBodyTheta(raw) : raw);
    }

    private ClientUpsideDownBand() {}

    /**
     * Apply a server sync: whether this world has the train system, the carriage height, and the
     * world's terrain floor (which lives on the chunk generator, so the client cannot work it out), the
     * world's generation seed (the exit crossfade's island noise) and the carriage width (the track rows).
     */
    public static void update(boolean starts, int trainYIn, int bedrockYIn, long seed, int width) {
        startsWithTrain = starts;
        trainY = trainYIn;
        bedrockY = bedrockYIn;
        generationSeed = seed;
        carriageWidth = width;
    }

    /** Reset on disconnect so a band never leaks into the next world. */
    public static void reset() {
        startsWithTrain = false;
        trainY = 0;
        bedrockY = Integer.MIN_VALUE;
        generationSeed = 0L;
        carriageWidth = 0;
    }

    /** True once the server has said this world starts with a train (its bands exist). */
    public static boolean startsWithTrain() {
        return startsWithTrain;
    }

    /**
     * Upside-down atmosphere intensity {@code t} in {@code [0,1]} at a world-X: 0 outside the band
     * (or when the band is disabled / this world has no train), ramping to 1 across the mirrored core.
     * Drives the horizontally-rotating sky/fog crossfade and the bright side-lit lightmap. Repeats
     * every cycle along +X.
     */
    public static double upsideDownIntensityAt(double worldX) {
        if (!startsWithTrain) return 0.0;
        if (!DungeonTrainCommonConfig.isUpsideDownEnabled()) return 0.0;
        return WorldGenCycle.fromConfig().upsideDownRamp((int) Math.floor(worldX));
    }

    /**
     * Band membership at a world-X, <b>including the entry lead-in zone</b> — the client mirror of the
     * server {@link games.brennan.dungeontrain.worldgen.UpsideDownBand#isInBandOrEntryLead}. Gates the
     * block-render flip ({@code ModelBlockRendererUpsideDownMixin}): every block whose world-X is in the
     * band or its lead-in renders upside down, so the terrain the mirror reveals during the Y-window
     * fade is visually inverted too (not left upright). 0-cost when the band is off / no train.
     */
    public static boolean isInBand(int worldX) {
        if (!startsWithTrain) return false;
        if (!DungeonTrainCommonConfig.isUpsideDownEnabled()) return false;
        return WorldGenCycle.fromConfig().isInUpsideDownBandOrEntryLead(worldX);
    }

    /**
     * World-Y of the upside-down mirror plane ({@code trainY + mirrorPlaneOffset}) — the split line for
     * the exit-crossfade render flip. Blocks at/above it are the reflected ceiling (flip); below it is the
     * returning overworld / open gap (leave upright). The offset is COMMON config, readable on the client.
     */
    public static int plane() {
        return trainY + DungeonTrainCommonConfig.getUpsideDownMirrorPlaneOffset();
    }

    /**
     * World-Y of this world's terrain floor — the bedrock row, as synced on join.
     * {@link Integer#MIN_VALUE} before a sync has landed, which every caller reads as "not known
     * yet" rather than as a depth.
     */
    public static int bedrockY() {
        return bedrockY;
    }

    /**
     * World-Y of the in-band inverted bedrock lid — the client's copy of
     * {@code UpsideDownBand.roofY}, from the synced {@code trainY} and {@code bedrockY} plus COMMON
     * config. {@link Integer#MAX_VALUE} before a sync has landed, so nothing is treated as attic.
     */
    public static int roofY() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || bedrockY == Integer.MIN_VALUE) return Integer.MAX_VALUE;
        int mirror = plane();
        int ceilingGap = Math.max(0, DungeonTrainCommonConfig.getUpsideDownCeilingGap());
        int roofY = UpsideDownBand.bedrockRoofY(
            mirror, ceilingGap, bedrockY, level.getMaxBuildHeight());
        return UpsideDownBand.cappedRoofY(roofY, mirror, ceilingGap,
            DungeonTrainCommonConfig.getUpsideDownMaxCeilingHeight());
    }

    /**
     * True for a block in <b>twin space</b> — the sealed world outside the terrain that the portal
     * system stamps its twin corridors and rooms into: under the terrain floor, or over the band's
     * inverted bedrock lid.
     *
     * <p><b>Why the render flip must skip it.</b> A twin corridor is block-identical to the carriage
     * it stands in for, and that is the whole trick: a player crossing the midpoint is teleported
     * between the two and cannot tell. The band flips every world block but deliberately excludes the
     * train (Sable sub-levels, see {@code ModelBlockRendererUpsideDownMixin}) — so a flipped twin
     * against an upright carriage would make the swap plainly visible. The rooms are hidden inside a
     * sealed shell either way, so nothing is lost by leaving that space upright.</p>
     *
     * <p>Both ends are tested, not just the one the band would stamp into today: a twin stamped in
     * the basement outlives the train's crossing into the band, and would flip in the meantime.</p>
     */
    public static boolean isInTwinSpace(int y) {
        if (bedrockY == Integer.MIN_VALUE) return false;
        return y < bedrockY || y > roofY();
    }

    /**
     * The client's copy of the server's {@code PortalTwinSpace.isInside} — narrower than
     * {@link #isInTwinSpace}, which counts everything over the lid height whether or not the band is
     * there. This one counts the attic only inside the band's core, as the server does, because its
     * caller ({@code CropBlockCarriageSurviveMixin}) must answer identically on both sides: a crop the
     * server keeps and the client deletes flickers out and back in.
     */
    public static boolean isInPortalTwinSpace(int worldX, int y) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || bedrockY == Integer.MIN_VALUE) return false;
        AmplifiedDrop drop = isInSunkZone(worldX) ? amplifiedDrop() : null;
        if (drop != null) {
            return PortalTwinSpace.amplifiedTwinSpaceContains(y, drop, bedrockY,
                level.getMinBuildHeight(), level.getMaxBuildHeight());
        }
        PortalTwinRegion basement = PortalTwinRegion.basement(level.getMinBuildHeight(), bedrockY);
        if (basement.contains(y)) return true;
        boolean atticApplies = DungeonTrainCommonConfig.isUpsideDownBedrockRoof() && isInCoreBand(worldX);
        return atticApplies && PortalTwinRegion.twinSpaceContains(y, basement, true,
            PortalTwinRegion.attic(roofY(), level.getMaxBuildHeight(), PortalTwinSpace.CEILING_MARGIN));
    }

    /**
     * This world's sunk-Amplified geometry — the same pure {@link AmplifiedDrop#compute} the server
     * runs, from the synced terrain floor — or {@code null} before a sync, off the overworld, or in a
     * world with nothing to sink into.
     */
    public static AmplifiedDrop amplifiedDrop() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || bedrockY == Integer.MIN_VALUE || !startsWithTrain) return null;
        AmplifiedDrop drop = AmplifiedDrop.compute(bedrockY, level.getMinBuildHeight(),
            level.getMaxBuildHeight(), PortalTwinSpace.CEILING_MARGIN);
        return drop.active() ? drop : null;
    }

    /**
     * The sunk zone's attic over column {@code worldX} of {@code level}, or {@code null} — the client's answer
     * for {@code DistantHorizonsSunkAttic} when DH builds LODs from a client-side level. Called from DH's
     * worker threads: reads only the synced fields and the memoised cycle.
     */
    public static PortalTwinRegion sunkAtticFor(Object level, int worldX) {
        if (!(level instanceof ClientLevel client) || !client.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) {
            return null;
        }
        if (!isInSunkZone(worldX)) return null;
        AmplifiedDrop drop = amplifiedDrop();
        return drop == null ? null : PortalTwinSpace.amplifiedAttic(drop, client.getMaxBuildHeight());
    }

    /** Client mirror of {@code SunkZone.contains(level, x)}: the gap into Amplified, and Amplified's slot. */
    public static boolean isInSunkZone(int worldX) {
        return startsWithTrain && SunkZone.contains(WorldGenCycle.fromConfig(), worldX);
    }

    /**
     * Whether the sunk zone reaches anywhere in {@code [worldX - margin, worldX + margin]} — so a
     * camera on the approach, looking in, already sees the band's valleys. Same 64-block sampling as
     * {@link #isFlipZoneWithin}; the zone is hundreds of blocks long at least, so no step can skip it.
     */
    public static boolean isSunkZoneWithin(int worldX, int margin) {
        if (!startsWithTrain) return false;
        int span = Math.max(0, margin);
        for (int x = worldX - span; x < worldX + span; x += FLIP_ZONE_SAMPLE_STEP) {
            if (isInSunkZone(x)) return true;
        }
        return isInSunkZone(worldX + span);
    }

    /** Client mirror of {@code UpsideDownBand.isInBand}: the core band only, no lead-in or fade. */
    private static boolean isInCoreBand(int worldX) {
        if (!startsWithTrain) return false;
        if (!DungeonTrainCommonConfig.isUpsideDownEnabled()) return false;
        WorldGenCycle cycle = WorldGenCycle.fromConfig();
        if (cycle.period() <= 0L || cycle.upsideDownLen() <= 0L) return false;
        return cycle.isInUpsideDownBand(worldX);
    }

    /**
     * True if {@code worldX} lies in the upside-down → overworld exit crossfade, where the block render
     * flip is applied with a Y-split (only at/above {@link #plane()}) — so the dispersing mirror islands
     * stay visually upside-down while the returning overworld renders upright. Distinct from
     * {@link #isInBand} (the full flip zone). 0-cost when off / no train.
     */
    public static boolean isInExitFlip(int worldX) {
        if (!startsWithTrain) return false;
        if (!DungeonTrainCommonConfig.isUpsideDownEnabled()) return false;
        return WorldGenCycle.fromConfig().isInUpsideDownExitFade(worldX);
    }

    /**
     * True if any world-X within {@code margin} blocks of {@code worldX} renders flipped — the core band,
     * its entry lead-in ({@link #isInBand}) or the exit crossfade ({@link #isInExitFlip}).
     *
     * <p>Used to decide when Distant Horizons must stop drawing: DH renders its own LODs and never sees
     * the block-model flip, so its horizon shows the band the right way up while the loaded terrain in
     * front of the player hangs inverted. The margin covers the approach — band terrain sits inside DH's
     * draw distance well before the camera reaches the band itself.</p>
     *
     * <p>Cheap enough for a per-frame call: a handful of the same integer comparisons {@link #isInBand}
     * already does, and an immediate {@code false} when the band is off or this world has no train.</p>
     */
    public static boolean isFlipZoneWithin(int worldX, int margin) {
        if (!startsWithTrain) return false;
        if (!DungeonTrainCommonConfig.isUpsideDownEnabled()) return false;
        int span = Math.max(0, margin);
        for (int x = worldX - span; x < worldX + span; x += FLIP_ZONE_SAMPLE_STEP) {
            if (isInBand(x) || isInExitFlip(x)) return true;
        }
        // The step can overshoot the far end, so the last block of the window is always tested.
        int end = worldX + span;
        return isInBand(end) || isInExitFlip(end);
    }

    /**
     * True iff the block at {@code (x, y, z)} in the exit crossfade is a <b>mirrored</b> block, so it renders
     * upside down; false for the returning upright overworld. The server gives each exit cell to exactly
     * one of the two layers by a seeded noise ({@link UpsideDownBand#exitOverworldOwns(long, int, int, int,
     * double, int, double)}), and this repeats that choice. The track's bed and rail rows are laid after the
     * mirror, so they are neither: they stay upright, as they always have in the exit.
     */
    public static boolean isExitMirrorBlock(int x, int y, int z) {
        int bedY = trainY - 2;                                   // TrackGeometry.from: bedY = trainY − 2
        if ((y == bedY || y == bedY + 1) && z >= 0 && z < carriageWidth) return false;
        double reveal = WorldGenCycle.fromConfig().upsideDownExitOwRevealRamp(x);
        return !UpsideDownBand.exitOverworldOwns(generationSeed, x, y, z, reveal, bedY,
                DungeonTrainCommonConfig.getUpsideDownExitNoiseSkipEpsilon());
    }
}
