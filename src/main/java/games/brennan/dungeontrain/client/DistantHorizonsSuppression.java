package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import com.seibel.distanthorizons.api.methods.events.DhApiEventRegister;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeDeferredRenderEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeGenericObjectRenderEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * Stops <b>Distant Horizons</b> drawing wherever its own copy of the world would contradict the one
 * Dungeon Train is showing. These places do that, each independently switchable.
 *
 * <p><b>The upside-down band.</b> The band is not a world-data flip: the blocks stay the way they
 * generated and DT inverts them at mesh time, in both chunk-meshing pipelines
 * ({@code ModelBlockRendererUpsideDownMixin} for vanilla, {@code mixin.client.sodium.BlockRendererUpsideDownMixin}
 * for Sodium), through {@link UpsideDownRenderFlip}. DH renders neither: it draws its own LODs from
 * its own database, so in-band its horizon stands the right way up underneath an inverted sky and
 * inverted near terrain — two contradictory views of the same world, which is worse than no distant
 * terrain at all.</p>
 *
 * <p><b>Dimensional carriages.</b> A portal room is not a dimension either. It is stamped into twin
 * space — the sealed basement under the world's bedrock, or the attic over the band's lid — in the
 * chunk columns of the carriage it stands in for, and everything that sells it as somewhere else is
 * a local trick: the fog ({@link ClientPortalRoomFog}), the room sky ({@link ClientPortalRoomSky}),
 * the skybox punch, the faked debug-screen Y ({@link ClientPortalRoomDepth}). DH sees through all of
 * it, because it draws the overworld's LODs at the real coordinates the room occupies — so the
 * room's sky arrives with the surface world's horizon behind it. A {@code CHUNK_DIMENSION} room is
 * the worst of it: the room <em>is</em> a sampled slice of terrain, and DH draws the unrelated
 * surface behind that slice. The same goes for the space around the room: anywhere under the bedrock
 * row the {@link ClientPortalSeal} hides the real world overhead, so DH's copy of it is hidden too.</p>
 *
 * <p><b>The void bands.</b> The chuncks (scattered floating chunks), the spheres (floating spheres of
 * terrain) and the stacks (towers in the void): DT carves each out of normal overworld chunks, so DH's
 * horizon there does not match the void the player is riding through. DH is hidden across each band's
 * fades and core, plus an approach margin ({@link ClientVoidBand#isChuncksZoneWithin} and siblings).</p>
 *
 * <p><b>Its clouds, in the Nether and End bands.</b> DH switches vanilla's clouds off and draws its own,
 * so hiding vanilla's there is not enough: DH's white overworld clouds showed through every gap where
 * chunks had not loaded. Only the clouds are cancelled ({@link BandClouds}); DH's terrain stays. DH draws
 * no clouds on macOS, so this cannot be seen, broken or fixed, on a Mac.</p>
 *
 * <p><b>What a cancelled frame still needs.</b> Under a shader pack, Iris keeps reading DH's frame
 * textures on frames DH never drew, so {@link DistantHorizonsFrameClear} empties them whenever a
 * frame is cancelled — otherwise the last-drawn horizon lingers as fog silhouettes in the room.</p>
 *
 * <p><b>What this does not do.</b> Only DH's <em>rendering</em> of a frame is cancelled, per frame.
 * DH's config file is never written, its LOD generation and stored data are untouched, and nothing
 * persists — a crash or a disconnect inside a room or mid-band cannot leave a player's DH switched
 * off, which is exactly the failure mode of flipping DH's own "enable rendering" setting instead.</p>
 *
 * <p><b>Loading.</b> DH is an optional companion, compiled against but never shipped or required, so
 * this class is the only one in DT that names DH types and it is reached solely behind the
 * {@code ModList} check in {@link DungeonTrainClient} — without DH installed it is never loaded and
 * its DH imports are never resolved. Same soft-dependency contract as the Iris/DH probes in
 * {@link GraphicsCapabilities}.</p>
 */
public final class DistantHorizonsSuppression {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * The Distant Horizons performance setting has stopped distant drawing ({@code client.dhperf}).
     * Done here, a frame at a time, and not through DH's own rendering switch: DH 3.3.3 copies an API
     * override of that switch into the player's settings file (its quick-toggle listener sets the real
     * value), so the override would outlive the session.
     */
    private static volatile boolean performanceHidden;

    private DistantHorizonsSuppression() {}

    /** Stop, or resume, all distant drawing for the performance setting. Nothing is saved anywhere. */
    public static void setPerformanceHidden(boolean hidden) {
        performanceHidden = hidden;
    }

    /**
     * Bind the suppression to DH's before-render event. Call once, on the client, only when DH is
     * loaded. Any failure (an older DH whose API differs, DH not initialised) degrades to "DH keeps
     * rendering" and is logged once — never an exception into client setup.
     */
    public static void register() {
        try {
            DhApiEventRegister.on(DhApiBeforeRenderEvent.class, new RenderSuppressor());
            // The deferred (transparent) pass is its own event — a subclass DH dispatches by its own
            // class, so the binding above never sees it. Under Iris every frame defers water/glass
            // LODs to it, and without this they kept drawing inside rooms under a pack.
            DhApiEventRegister.on(DhApiBeforeDeferredRenderEvent.class, new DeferredRenderSuppressor());
            LOGGER.info("[DungeonTrain] Distant Horizons will stop drawing in the upside-down band, "
                    + "the chuncks/spheres/stacks bands and inside dimensional carriages");
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not bind the Distant Horizons render hook; "
                    + "distant terrain may render through the upside-down band, the void bands and portal rooms: {}",
                    t.toString());
        }
        registerClouds();
    }

    /** Bound on its own, so a DH without this event still gets the hooks above. */
    private static void registerClouds() {
        try {
            DhApiEventRegister.on(DhApiBeforeGenericObjectRenderEvent.class, new CloudSuppressor());
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not bind the Distant Horizons cloud hook; "
                    + "its clouds may show in the Nether and End bands: {}", t.toString());
        }
    }

    /**
     * Whether DH is hidden because of where the camera is (a band or a room), whatever the performance
     * setting says. For code that measures what DH costs: a frame in such a place says nothing about it.
     */
    public static boolean hidingForPlace() {
        try {
            return hiddenByPlace();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Whether DH should skip this frame. Falls back to the config defaults before the client config
     * has loaded, and to "draw" when there is no camera yet.
     */
    private static boolean hideThisFrame() {
        return performanceHidden || hiddenByPlace();
    }

    private static boolean hiddenByPlace() {
        if (!ClientDisplayConfig.isLoaded()) return false;

        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        if (camera == null) return false;
        Vec3 pos = camera.getPosition();

        // The structure box is a real box, so this needs the camera's Y as well — unlike the band,
        // which is a slab of world X and asks about that alone. The box stops at the room's roof, so a
        // camera that climbed out on top is asked of the seal instead: under the bedrock row, the
        // ordinary chunks overhead are already hidden, and DH's copy of them has to go with them.
        if (ClientDisplayConfig.PORTAL_ROOM_HIDE_DISTANT_HORIZONS.get()
                && (ClientPortalRoomDepth.isInsideStructure(pos.x, pos.y, pos.z)
                    || ClientPortalSeal.cut().hidesWorldAbove())) {
            return true;
        }

        int x = (int) Math.floor(pos.x);
        if (inHiddenVoidBand(x)) return true;

        return ClientDisplayConfig.UPSIDE_DOWN_HIDE_DISTANT_HORIZONS.get()
                && ClientUpsideDownBand.isFlipZoneWithin(x,
                        ClientDisplayConfig.UPSIDE_DOWN_DISTANT_HORIZONS_MARGIN.get());
    }

    /** Whether the camera is within the shared margin of a void band whose DH toggle is on. */
    private static boolean inHiddenVoidBand(int x) {
        int margin = ClientDisplayConfig.VOID_BANDS_DISTANT_HORIZONS_MARGIN.get();
        return (ClientDisplayConfig.CHUNCKS_HIDE_DISTANT_HORIZONS.get() && ClientVoidBand.isChuncksZoneWithin(x, margin))
                || (ClientDisplayConfig.SPHERES_HIDE_DISTANT_HORIZONS.get() && ClientVoidBand.isSpheresZoneWithin(x, margin))
                || (ClientDisplayConfig.STACKS_HIDE_DISTANT_HORIZONS.get() && ClientVoidBand.isStacksZoneWithin(x, margin));
    }

    /**
     * DH's cancellable before-render event: cancelling it skips DH's LOD pass for that frame.
     *
     * <p>The cancel also skips DH's own clear of its frame textures, which a shader pack goes on
     * reading — so the skipped clear is done here instead. See {@link DistantHorizonsFrameClear}
     * for the ghost-terrain failure that is avoiding.</p>
     */
    private static final class RenderSuppressor extends DhApiBeforeRenderEvent {
        @Override
        public void beforeRender(DhApiCancelableEventParam<DhApiRenderParam> event) {
            if (hideThisFrame()) {
                event.cancelEvent();
                DistantHorizonsFrameClear.clearSuppressedFrame();
            }
        }
    }

    /** The deferred transparent pass, same rule; the opaque pass already cleared this frame. */
    private static final class DeferredRenderSuppressor extends DhApiBeforeDeferredRenderEvent {
        @Override
        public void beforeRender(DhApiCancelableEventParam<DhApiRenderParam> event) {
            if (hideThisFrame()) {
                event.cancelEvent();
            }
        }
    }

    /** Hides DH's clouds where vanilla's are hidden. Beacon beams and other mods' objects are left alone. */
    private static final class CloudSuppressor extends DhApiBeforeGenericObjectRenderEvent {
        @Override
        public void beforeRender(DhApiCancelableEventParam<DhApiBeforeGenericObjectRenderEvent.EventParam> event) {
            if (BandClouds.isDistantHorizonsClouds(event.value.resourceLocationNamespace, event.value.resourceLocationPath)
                    && BandClouds.hiddenAt(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().x)) {
                event.cancelEvent();
            }
        }
    }
}
