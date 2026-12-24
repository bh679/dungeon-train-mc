package games.brennan.dungeontrain.client.snapshot;

import games.brennan.dungeontrain.client.crash.CrashRunTracker;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.CinematicCameraController;
import games.brennan.dungeontrain.client.FramerateThrottle;
import games.brennan.dungeontrain.client.DeathMomentScreen;
import games.brennan.dungeontrain.client.NarrativeDeathScreen;
import games.brennan.dungeontrain.client.VersionHudOverlay;
import games.brennan.dungeontrain.client.VrCompat;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.LecternScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DecoratedPotBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Decides <em>when</em> a ride snapshot is taken (it does not build the pose —
 * that happens at render time in {@link RideSnapshotCapture}, so the camera lands
 * in the right coordinate space for a player riding a Sable ship). Runs each
 * client tick while the player is aboard / near the train.
 *
 * <p>Triggers: trading / player-mob (gift, crouch-greet, proximity)
 * ({@link SnapshotTag#SOCIAL}); first strike on a mob ({@link SnapshotTag#COMBAT});
 * opening a chest, breaking a decorated pot, or equipping armour
 * ({@link SnapshotTag#GEAR}); reading a narrative book ({@link SnapshotTag#LORE});
 * and a periodic baseline ({@link SnapshotTag#SCENIC}).</p>
 *
 * <p>Two more arrive from the server as cues ({@code net.SnapshotCuePacket} → {@link #cue}),
 * because only the server can see them: changing a drifting carriage
 * ({@link SnapshotTag#BUILDING}) and arriving inside a Train Dimension
 * ({@link SnapshotTag#THRESHOLD}). A cue is handled before the aboard/near-a-carriage gate — a
 * Train Dimension's room body sits in the world basement, nowhere near a carriage — but is
 * otherwise held to the same cooldowns and performance gate as everything else. A flower planted for
 * someone in the Live chat ({@link SnapshotTag#TRIBUTE}) is cued the same way from the client: its name
 * is clicked with chat open, so the shot has to wait for chat to close.</p>
 *
 * <p><b>Arrival shot:</b> the very first capture of a run is guaranteed — once the player is aboard
 * and back in control (after the intro cinematic, which this director sits out, or immediately when
 * the cinematic is off) one {@link SnapshotTag#SCENIC} shot is taken. It first waits for the
 * carriages around the player to load ({@link NearestCarriage#countLoadedCarriages}) and a short
 * settle for their meshes to build (with a timeout fallback) so the photo shows the train rather
 * than an empty deck. It owns the run's
 * first capture and <em>bypasses the performance gate</em>, so the arrival-time spawn lag can't leave
 * a quick death with an empty death screen. It still honours the render-time framing/lighting/clip
 * checks, so a blocked angle is retried rather than captured badly.</p>
 *
 * <p>The FIRST shot of each category fires as soon as its trigger occurs (no
 * wait); taking it starts that category's cooldown ({@link SnapshotCooldowns}).
 * Every later shot is a per-tag <b>dual gate</b>: it fires only once BOTH an
 * escalating wall-clock cooldown (1 unit, 2 units, … — 1 min for context tags,
 * the scenic interval for SCENIC) AND an escalating carriage-progress cooldown
 * (1 carriage, then ×1.5 + 2) have elapsed since that tag's last shot. So each
 * run captures early, then shots spread out and taper as it progresses.</p>
 *
 * <p>Captures are also gated on performance ({@link SnapshotPerformanceGate}): a shot is
 * taken only when client FPS — and, in single-player, server TPS — clear the configured
 * thresholds. A shot blocked this way holds its tag off for 20s
 * ({@link SnapshotCooldowns#onSkipped}) rather than burning the normal cooldown; after 5
 * skips in a row, the next open menu (inventory / chat / chest) gets one shot anyway,
 * resetting the streak — so a sustained-lag run still collects some photos.</p>
 *
 * <p>Lighting + framing are enforced at render time; a request that can't find a
 * lit, clip-free, player-in-view angle is silently skipped and retried.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class RideSnapshotDirector {

    private static final double RIDE_RANGE = 24.0;
    private static final double SOCIAL_RANGE = 7.0;   // "close enough" to a player-mob
    private static final long COOLDOWN_GLOBAL = 40;   // min ticks between requests / retry back-off
    /** Context tags (everything but SCENIC) use a 1-minute cooldown unit (1 min, 2 min, …). */
    private static final long CONTEXT_UNIT_TICKS = SnapshotCooldowns.ONE_MINUTE_TICKS;
    /** Consecutive perf-skips required before the low-perf menu fallback may fire. */
    private static final int SKIP_FALLBACK_THRESHOLD = 5;
    /** Clamp for {@link #skipsInARow} — no need to keep counting past the threshold. */
    private static final int SKIP_CAP = 5;
    /**
     * How long a server cue stays armed (~15 s). Long enough to outlast several
     * {@link #COOLDOWN_GLOBAL} retries while the player walks around the room and a clean angle
     * opens up; short enough that a cue can't surface as a photo of somewhere else entirely.
     */
    private static final long CUE_LIFETIME_TICKS = 300L;
    /** Loaded carriages the arrival shot waits for (the player's own + the next one back). */
    private static final int ARRIVAL_MIN_CARRIAGES = 2;
    /** Diagnostic cap when counting loaded carriages — no need to scan past a handful. */
    private static final int ARRIVAL_CARRIAGE_COUNT_CAP = 8;
    /**
     * After the carriages' block data is loaded, hold this long before shooting so their render
     * meshes have time to build — block data syncs almost instantly but the visible geometry lags,
     * and Sable exposes no "mesh built" query, so a short settle is the pragmatic readiness signal (~1.5 s).
     */
    private static final long ARRIVAL_MESH_SETTLE_TICKS = 30L;
    /** Take the arrival shot anyway after this long if the train still hasn't streamed in (~7 s). */
    private static final long ARRIVAL_READY_TIMEOUT_TICKS = 140L;

    private static final EquipmentSlot[] ARMOR =
            { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };

    /** Per-category dual-gate cadence (time + carriage progress), both escalating. */
    private static final SnapshotCooldowns COOLDOWNS = new SnapshotCooldowns();

    private static long lastAny = Long.MIN_VALUE;
    private static int countTotal;
    /** Consecutive shots blocked by the perf gate; resets on any committed capture (and run reset). */
    private static int skipsInARow;
    /** Has the guaranteed arrival shot been committed this run yet? Re-armed on every run reset. */
    private static boolean arrivalCaptured;
    /** Tick the arrival wait began (first eligible aboard tick); {@code MIN_VALUE} until then / after reset. */
    private static long arrivalAboardSince = Long.MIN_VALUE;

    private static final ItemStack[] lastArmor = { ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY };
    private static volatile boolean socialPending; // gift / interaction with a player-mob
    private static volatile boolean combatPending; // first strike on a mob
    private static volatile boolean potPending;    // hit a decorated pot
    /** Tag cued by the server ({@code net.SnapshotCuePacket}) or the Live chat, or null when nothing is outstanding. */
    private static volatile SnapshotTag cuedTag;
    /** Reason text that came with {@link #cuedTag} — chat-log only. */
    private static volatile String cuedReason = "";
    /** Where {@link #cuedTag}'s camera may stand — see {@link SnapshotFraming}. */
    private static volatile SnapshotFraming cuedFraming = SnapshotFraming.NONE;
    /** Game tick after which an unhonoured cue is given up on; {@code MIN_VALUE} when none is pending. */
    private static volatile long cuedUntil = Long.MIN_VALUE;
    private static String pendingReason = "";

    private RideSnapshotDirector() {}

    private record Choice(SnapshotTag tag, String reason) {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ClientDisplayConfig.isRideSnapshotsEnabled()) return;

        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null) return;
        // Dead → the death screen is drawing this run's photos (the gallery is frozen). Never
        // capture or flush here: releasing a texture mid-blit would blank the backdrop.
        if (mc.screen instanceof NarrativeDeathScreen || mc.screen instanceof DeathMomentScreen) return;
        if (CinematicCameraController.isActive()) return;
        if (RideSnapshotCapture.hasPending()) return;
        // Idle (unfocused/minimised) → sit out entirely. Client ticks keep running while the window
        // is unfocused, but FramerateThrottle has capped rendering, so mc.getFps() now reports the
        // CAP rather than real headroom: it would sit exactly on the default minFps (30) and make
        // capture flap, and would never clear flushMinFps (50), silently disabling disk offload for
        // as long as the player is alt-tabbed. A photo taken while they can't see the game is
        // worthless anyway, and skipping avoids spending a GPU read-back hitch on it.
        // (Paused needs no check here — ClientTickEvent doesn't fire while paused.)
        if (FramerateThrottle.shouldThrottle(
                mc.isPaused(), mc.isWindowActive(),
                ClientDisplayConfig.isFramerateThrottleEnabled(), VrCompat.isVivecraftPresent())) {
            return;
        }

        Screen screen = mc.screen;
        boolean book = screen instanceof BookViewScreen || screen instanceof LecternScreen;
        boolean merchant = screen instanceof MerchantScreen;
        boolean container = screen instanceof ContainerScreen;
        // Contexts that capture during normal (healthy-perf) play: in-world, or one of these screens.
        boolean normalScreenOk = screen == null || book || merchant || container;
        // Any "menu open" moment the low-perf fallback may piggy-back on — adds the e-menu + chat.
        boolean fallbackMenuOpen = book || merchant || container
                || screen instanceof InventoryScreen
                || screen instanceof ChatScreen;

        // Opportunistic disk offload: when a menu is open AND the game has headroom (high FPS/TPS),
        // drain in-memory photos to disk, one write at a time. The PNG encode runs on a worker (it took
        // over a second on the render thread on some machines); this tick only copies the pixels.
        // Frees VRAM/RAM during the run; the death screen reloads from disk. Independent of the aboard gate: opening a menu anywhere drains the backlog.
        // A photo whose write has landed releases its texture only here, behind one of these menus,
        // as the old inline flush did: never under a screen that draws photos (the gallery, the death
        // pages), which would then have to reload that photo from disk mid-frame.
        if (fallbackMenuOpen && !RideSnapshotGallery.isFrozen()) {
            RideSnapshotGallery.completeWrites();
            if (ClientDisplayConfig.isRideSnapshotDiskOffloadEnabled() && performanceHighEnoughToFlush(mc)) {
                RideSnapshotGallery.flushSomeToDisk(1);
            }
        }

        // Server-cued shot (a drifting carriage changed, a Train Dimension entered). Taken BEFORE
        // the aboard/near gate below: a Train Dimension's room body is stamped into the world
        // basement, far under the carriages, so a player standing in one is nowhere near a carriage
        // AABB and that gate would swallow every THRESHOLD cue. Everything else still applies — the
        // arrival shot keeps the run's first capture, and the global back-off, the per-tag cooldown
        // and the perf gate all get their say. A cue that isn't due is dropped, not queued.
        SnapshotTag cued = cuedTag;
        if (cued != null) {
            if (level.getGameTime() > cuedUntil) {
                clearCue();
            } else if (takeCuedShot(mc, level, cued, normalScreenOk)) {
                return;
            }
        }

        Vec3 ppos = player.position();
        if (!NearestCarriage.playerAboardOrNear(level, ppos, RIDE_RANGE)) return;

        long now = level.getGameTime();
        if (!dueSince(lastAny, now, COOLDOWN_GLOBAL)) return;

        // Arrival shot: guarantee the run's first photo. We only reach here once the player is
        // aboard and the intro cinematic is over (the director sits out the cinematic above), so
        // this is the moment they arrive in control. Grab one SCENIC shot regardless of the perf
        // gate — the arrival-time spawn lag must not leave a quick death with an empty gallery.
        // In-world only (a clean shot of the player on the deck); if a menu is briefly open we
        // wait. Owns the run's first capture: until it commits, no other tag is requested. The
        // render-time framing/lighting/clip checks still apply, so a blocked angle just retries
        // on the global back-off below.
        if (!arrivalCaptured) {
            if (screen == null) {
                // Hold until the carriages around the player are actually VISIBLE, so the photo isn't
                // of an empty deck in the void. Two parts: (1) their block data is loaded (≥2 carriages),
                // and (2) a short settle has elapsed so the render meshes have built — block data syncs
                // almost instantly but the visible geometry lags a beat, and Sable exposes no "mesh
                // built" query. A longer timeout shoots anyway so a fast death still gets a photo if
                // streaming stalls. While waiting we don't touch lastAny, so this re-polls every tick.
                if (arrivalAboardSince == Long.MIN_VALUE) arrivalAboardSince = now;
                long waited = now - arrivalAboardSince;
                int carriages = NearestCarriage.countLoadedCarriages(level, ARRIVAL_CARRIAGE_COUNT_CAP);
                boolean ready = carriages >= ARRIVAL_MIN_CARRIAGES && waited >= ARRIVAL_MESH_SETTLE_TICKS;
                boolean timedOut = waited >= ARRIVAL_READY_TIMEOUT_TICKS;
                if (ready || timedOut) {
                    RideSnapshotCapture.request(SnapshotTag.SCENIC);
                    lastAny = now;
                    pendingReason = "arrived on the train (" + carriages + " carriages, " + waited + "t"
                            + (ready ? "" : ", timeout") + ")";
                }
            }
            return;
        }

        boolean perfOk = performanceOk(mc);

        // Low-perf fallback: once several shots in a row have been skipped for poor performance,
        // grab one the next time a menu is open — a quiet moment where the capture hitch is least
        // noticeable — then let the streak reset on commit. Bypasses both the perf and due gates.
        if (!perfOk && fallbackMenuOpen && skipsInARow >= SKIP_FALLBACK_THRESHOLD) {
            RideSnapshotCapture.request(SnapshotTag.SCENIC);
            lastAny = now;
            pendingReason = "low-perf menu fallback";
            return;
        }

        if (!normalScreenOk) return; // e-menu / chat alone are not normal-capture contexts

        int progress = VersionHudOverlay.travelledCarriageIndex();
        Choice choice = chooseTag(level, player, ppos, now, progress, book, merchant, container);
        if (choice == null) return;

        if (perfOk) {
            // Pose + lighting are decided at render time; just queue the tag.
            RideSnapshotCapture.request(choice.tag());
            lastAny = now;
            pendingReason = choice.reason();
        } else {
            // Game is struggling — skip this shot, hold the tag off for 20s, and count the skip
            // toward the menu fallback. The escalating cooldown is untouched (no commit happened).
            COOLDOWNS.onSkipped(choice.tag(), now);
            skipsInARow = Math.min(skipsInARow + 1, SKIP_CAP);
            lastAny = now;
        }
    }

    /**
     * Queue a shot of a one-off moment, usually one the <em>server</em> has asked for — see
     * {@code net.SnapshotCuePacket}. Called off the network thread's {@code enqueueWork}, so the fields are volatile and the work itself waits
     * for the next client tick.
     *
     * <p>Last cue wins: these moments are seconds apart at the closest, and a stale one is worth
     * less than the one that just happened.</p>
     */
    public static void cue(SnapshotTag tag, String reason, SnapshotFraming framing) {
        if (tag == null) return;
        Minecraft mc = Minecraft.getInstance();
        long now = mc.level != null ? mc.level.getGameTime() : 0L;
        cuedReason = reason == null ? "" : reason;
        cuedFraming = framing == null ? SnapshotFraming.NONE : framing;
        cuedUntil = now + CUE_LIFETIME_TICKS;
        cuedTag = tag;
    }

    /** Drop the outstanding cue — honoured, expired, or the run ended. */
    private static void clearCue() {
        cuedTag = null;
        cuedFraming = SnapshotFraming.NONE;
        cuedReason = "";
        cuedUntil = Long.MIN_VALUE;
    }

    /**
     * Act on a server cue: capture it, spend it on the perf gate, or leave it be. Returns true when
     * the tick's work is done (a request was made or the shot was skipped for performance) and false
     * when the cue wasn't due, in which case the caller carries on with the normal decision path.
     */
    private static boolean takeCuedShot(Minecraft mc, ClientLevel level, SnapshotTag cued, boolean normalScreenOk) {
        // The arrival shot owns the run's first capture; a cue must not jump ahead of it.
        if (!arrivalCaptured || !normalScreenOk) return false;
        long now = level.getGameTime();
        if (!dueSince(lastAny, now, COOLDOWN_GLOBAL)) return false;
        if (!due(cued, now, VersionHudOverlay.travelledCarriageIndex())) return false;

        lastAny = now;
        if (performanceOk(mc)) {
            // The cue stays armed: the render-time pass can still reject every angle (too dark, boxed
            // in, or — for THRESHOLD — every clear angle standing in a corridor or the copy next
            // door), and that silently drops the request. A one-shot moment can't be asked for again,
            // so it is retried on the global back-off until it commits or CUE_LIFETIME_TICKS is up.
            RideSnapshotCapture.request(cued, cuedFraming);
            pendingReason = cuedReason;
        } else {
            COOLDOWNS.onSkipped(cued, now);
            skipsInARow = Math.min(skipsInARow + 1, SKIP_CAP);
        }
        return true;
    }

    /** Is the client (and, in single-player, the integrated server) running well enough to spend a capture? */
    private static boolean performanceOk(Minecraft mc) {
        IntegratedServer server = mc.getSingleplayerServer(); // null on a multiplayer/dedicated server
        boolean tpsKnown = server != null;
        double tps = tpsKnown
                ? SnapshotPerformanceGate.tpsFromTickNanos(server.getAverageTickTimeNanos())
                : SnapshotPerformanceGate.MAX_TPS;
        return SnapshotPerformanceGate.ok(
                mc.getFps(), ClientDisplayConfig.getRideSnapshotMinFps(),
                tps, ClientDisplayConfig.getRideSnapshotMinTps(), tpsKnown);
    }

    /**
     * Does the client (and, in single-player, the integrated server) have HEADROOM to spend a disk
     * flush right now? Reuses {@link SnapshotPerformanceGate} with the higher flush thresholds — the
     * PNG encode is a brief main-thread cost, so it is only spent when the game is running well.
     */
    private static boolean performanceHighEnoughToFlush(Minecraft mc) {
        IntegratedServer server = mc.getSingleplayerServer(); // null on a multiplayer/dedicated server
        boolean tpsKnown = server != null;
        double tps = tpsKnown
                ? SnapshotPerformanceGate.tpsFromTickNanos(server.getAverageTickTimeNanos())
                : SnapshotPerformanceGate.MAX_TPS;
        return SnapshotPerformanceGate.ok(
                mc.getFps(), ClientDisplayConfig.getRideSnapshotFlushMinFps(),
                tps, ClientDisplayConfig.getRideSnapshotFlushMinTps(), tpsKnown);
    }

    private static Choice chooseTag(ClientLevel level, LocalPlayer player, Vec3 ppos, long now, int progress,
                                    boolean book, boolean merchant, boolean container) {
        if (merchant) {
            return due(SnapshotTag.SOCIAL, now, progress) ? new Choice(SnapshotTag.SOCIAL, "trading") : null;
        }
        if (book) {
            return due(SnapshotTag.LORE, now, progress) ? new Choice(SnapshotTag.LORE, "reading") : null;
        }
        if (container) {
            return due(SnapshotTag.GEAR, now, progress) ? new Choice(SnapshotTag.GEAR, "opened a chest") : null;
        }
        // No blocking screen open below here.
        if (socialPending) {
            socialPending = false;
            if (due(SnapshotTag.SOCIAL, now, progress)) return new Choice(SnapshotTag.SOCIAL, "gave a gift");
        }
        if (due(SnapshotTag.SOCIAL, now, progress)) {
            String reason = playerMobReason(level, player, ppos);
            if (reason != null) return new Choice(SnapshotTag.SOCIAL, reason);
        }
        if (combatPending) {
            combatPending = false;
            if (due(SnapshotTag.COMBAT, now, progress)) return new Choice(SnapshotTag.COMBAT, "struck a foe");
        }
        if (potPending) {
            potPending = false;
            if (due(SnapshotTag.GEAR, now, progress)) return new Choice(SnapshotTag.GEAR, "broke a pot");
        }
        if (due(SnapshotTag.GEAR, now, progress) && armorChanged(player)) {
            return new Choice(SnapshotTag.GEAR, "geared up");
        }
        if (due(SnapshotTag.SCENIC, now, progress)) {
            return new Choice(SnapshotTag.SCENIC, "periodic");
        }
        return null;
    }

    /** Called by {@link RideSnapshotCapture} once a shot is actually taken (render-time success). */
    public static void onCaptureCommitted(SnapshotTag tag) {
        Minecraft mc = Minecraft.getInstance();
        long now = mc.level != null ? mc.level.getGameTime() : 0L;
        int progress = VersionHudOverlay.travelledCarriageIndex();
        countTotal++;
        skipsInARow = 0; // a committed shot breaks the perf-skip streak (resets the menu fallback)
        if (tag == cuedTag) clearCue(); // the cue got its photo

        arrivalCaptured = true; // the run's first committed shot is the arrival shot (the only requester until now)
        COOLDOWNS.onCommitted(tag, now, progress);
        if (tag == SnapshotTag.GEAR) snapshotArmor(mc.player);
        chatLog(tag, pendingReason);
    }

    private static void chatLog(SnapshotTag tag, String reason) {
        if (!ClientDisplayConfig.isRideSnapshotChatLogEnabled()) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        String name = tag.name().toLowerCase();
        Component msg = Component.literal("[Ride Snapshot] ").withStyle(ChatFormatting.DARK_AQUA)
                .append(Component.literal(tag.name()).withStyle(ChatFormatting.AQUA))
                .append(Component.literal(" — " + reason).withStyle(ChatFormatting.GRAY))
                .append(Component.literal("  (" + COOLDOWNS.count(tag) + " " + name + ", " + countTotal + " total)")
                        .withStyle(ChatFormatting.DARK_GRAY));
        player.displayClientMessage(msg, false);
    }

    // ── Event-driven triggers (robust to the Sable tick/render coordinate split) ──

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (!event.getLevel().isClientSide() || !ClientDisplayConfig.isRideSnapshotsEnabled()) return;
        if (event.getTarget() instanceof PlayerMobEntity) socialPending = true; // gift / interaction
    }

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        if (!event.getEntity().level().isClientSide() || !ClientDisplayConfig.isRideSnapshotsEnabled()) return;
        if (event.getTarget() instanceof Mob) combatPending = true; // first strike
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!event.getLevel().isClientSide() || !ClientDisplayConfig.isRideSnapshotsEnabled()) return;
        BlockState broken = event.getLevel().getBlockState(event.getPos());
        if (broken.getBlock() instanceof DecoratedPotBlock
            || games.brennan.dungeontrain.editor.ContainerContentsRoller.isGloomslatePot(broken)) potPending = true;
    }

    /** First, so the crash record is read before {@link CrashRunTracker} writes this run's own. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        // Fresh run: clear any stale in-memory shots and wipe an orphan disk dir left behind by a
        // prior run that didn't log out cleanly (a hard crash). clear() also deletes the run dir.
        RideSnapshotGallery.clear();
        RideSnapshotCapture.disposeTarget();
        reset();
        // The same run reopened after a crash gets its photos back; the title screen set them aside.
        String levelId = CrashRunTracker.currentLevelId();
        RideSnapshotGallery.beginRun(levelId);
        if (CrashRunTracker.isCrashedRun(levelId)) NapRideSnapshots.adopt(levelId);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        // A crash disconnects too, and its photos are wanted if the run is reopened.
        if (CrashRunTracker.isCrashing()) RideSnapshotGallery.releaseKeepingFiles();
        else RideSnapshotGallery.clear();
        RideSnapshotCapture.disposeTarget();
        reset();
    }

    // ── helpers ──────────────────────────────────────────────────────────

    /** Per-category due check (first shot immediate, then escalating time + carriage) via {@link SnapshotCooldowns}. */
    private static boolean due(SnapshotTag tag, long now, int progress) {
        return COOLDOWNS.due(tag, now, progress, unitTicks(tag));
    }

    /** Per-shot cooldown unit: SCENIC uses the configurable interval; context tags use 1 min. */
    private static long unitTicks(SnapshotTag tag) {
        return tag == SnapshotTag.SCENIC
                ? (long) ClientDisplayConfig.getRideSnapshotIntervalSeconds() * 20L
                : CONTEXT_UNIT_TICKS;
    }

    /** Simple elapsed-ticks gate, used for the global one-request/retry back-off. */
    private static boolean dueSince(long last, long now, long cooldown) {
        return last == Long.MIN_VALUE || now - last >= cooldown;
    }

    /** "greeting a traveler" (crouching) / "near a traveler" if a player-mob is close, else null. */
    private static String playerMobReason(ClientLevel level, LocalPlayer player, Vec3 ppos) {
        AABB area = player.getBoundingBox().inflate(SOCIAL_RANGE);
        double rangeSq = SOCIAL_RANGE * SOCIAL_RANGE;
        for (PlayerMobEntity pm : level.getEntitiesOfClass(PlayerMobEntity.class, area)) {
            if (pm.isAlive() && pm.distanceToSqr(ppos) <= rangeSq) {
                return player.isCrouching() ? "greeting a traveler" : "near a traveler";
            }
        }
        return null;
    }

    private static boolean armorChanged(LocalPlayer player) {
        for (int i = 0; i < ARMOR.length; i++) {
            ItemStack cur = player.getItemBySlot(ARMOR[i]);
            if (!cur.isEmpty() && !ItemStack.isSameItem(cur, lastArmor[i])) return true;
        }
        return false;
    }

    private static void snapshotArmor(LocalPlayer player) {
        if (player == null) return;
        for (int i = 0; i < ARMOR.length; i++) {
            lastArmor[i] = player.getItemBySlot(ARMOR[i]).copy();
        }
    }

    private static void reset() {
        lastAny = Long.MIN_VALUE;
        countTotal = 0;
        skipsInARow = 0;
        arrivalCaptured = false; // re-arm the guaranteed arrival shot for the new run
        arrivalAboardSince = Long.MIN_VALUE;
        COOLDOWNS.reset();
        for (int i = 0; i < lastArmor.length; i++) lastArmor[i] = ItemStack.EMPTY;
        socialPending = combatPending = potPending = false;
        clearCue();
        pendingReason = "";
    }
}
