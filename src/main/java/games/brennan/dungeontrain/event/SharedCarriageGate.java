package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.cheat.OffRecordWorld;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.narrative.WorldLanguage;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Feature gate for shared carriages, mirroring {@link SharedBookGate}.
 *
 * <ul>
 *   <li>{@link #canContribute(ServerPlayer)} — may this player's build be UPLOADED to the relay? Needs
 *       both the server master ({@code sharedCarriagesEnabled}) AND the player's client network consent
 *       ({@link NetworkConsentMirror}), fail-closed — same posture as book contribution.</li>
 *   <li>{@link #canDiscover()} — may this world LEASE carriages from the pool? Server-wide master only;
 *       leased builds are already approved/public, so no per-player consent (mirrors book discovery).</li>
 * </ul>
 */
public final class SharedCarriageGate {

    private SharedCarriageGate() {}

    /** Whether {@code player}'s carriage edits may be uploaded to the relay (master + network consent). */
    public static boolean canContribute(ServerPlayer player) {
        if (player == null) return false;
        return DungeonTrainConfig.isSharedCarriagesEnabled() && NetworkConsentMirror.isGranted(player);
    }

    /**
     * Whether this world may lease shared carriages from the relay pool (server master only).
     *
     * <p>Kid mode does NOT switch leasing off — it narrows it. The relay now carries a kid-safe verdict
     * per carriage, so a Kid world leases from that subset instead of getting nothing; see
     * {@link #leasesKidSafeOnly()}, which is what the lease request actually sends. Contribution is
     * deliberately ungated either way: Kid mode restricts what a child is SHOWN, not what they may
     * make, and uploads already require network consent.</p>
     */
    public static boolean canDiscover() {
        return DungeonTrainConfig.isSharedCarriagesEnabled();
    }

    /**
     * Whether this world may LEASE relay carriages onto its trains — the placing half of the feature.
     *
     * <p>Narrower than {@link #canDiscover()} on purpose, and it held the lease sites shut for a while:
     * uploading costs a world's players nothing, while placing someone else's build puts geometry
     * nobody here has seen into a run. It ships ON now that the pool being served is the community one
     * — the relay leases only rows it recorded as {@code source='play'}, carriages captured off a
     * running train and screened to {@code approved}. Train Builder builds are a separate system the relay
     * withholds from every lease until an operator flips {@code LEASE_BUILDER_BUILDS} there — a switch
     * kept on the relay precisely so it reaches every mod version already in players' hands.</p>
     *
     * <p>A server that wants its trains built only from its own carriages still turns this off, and
     * keeps contributing.</p>
     *
     * <p>ANDed with the master switch rather than read alone, so a world that opted out of the feature
     * entirely can never be brought back in by the leasing switch.</p>
     */
    /**
     * Whether a carriage, Group carriage or dimensional room may BECOME drifting right now — leased from
     * the pool or registered fresh, or converted by a Drifting Engine Block. Off until a player online has
     * first reached Diff-Level 2 (in any run, {@link games.brennan.dungeontrain.difficulty.ProgressionUnlocks}).
     * Builds already drifting are not affected: this is asked only where one is made.
     */
    public static boolean canDriftNow() {
        return games.brennan.dungeontrain.difficulty.ProgressionUnlocks.isUnlocked(
            games.brennan.dungeontrain.difficulty.ProgressionUnlocks.Unlock.DRIFTING);
    }

    public static boolean canLease() {
        return DungeonTrainConfig.isSharedCarriagesEnabled()
                && DungeonTrainConfig.isSharedCarriageLeasingEnabled();
    }

    /**
     * Whether what happens to a drifting build here goes back to the relay. Not in a world that plays apart
     * ({@link OffRecordWorld}: every server while servers are being tested, and perks test worlds): it is shown
     * other players' builds as they are, and keeps its changes to itself ({@link SharedUploadFlow#keepHere}).
     */
    public static boolean sendsBack() {
        return !OffRecordWorld.isApart();
    }

    /**
     * Whether carriage leases must be restricted to builds the relay flagged kid-safe.
     *
     * <p>HOST-scoped, unlike the per-player book filter: the train is world geometry with one shared
     * appearance, so there is no per-player view to filter. On a multiplayer world the host's mode
     * governs — the same limitation the language filter has.</p>
     *
     * <p>⚠️ The relay's verdict reads a build's TEXT only. A carriage with no writing in it is passed
     * without review at all (most of the pool), and one shaped or coloured badly passes either way —
     * nothing in that pipeline can look at geometry. This is a real filter, not a guarantee.</p>
     */
    public static boolean leasesKidSafeOnly() {
        return WorldLanguage.hostBlocksSharedContent(ServerLifecycleHooks.getCurrentServer());
    }
}
