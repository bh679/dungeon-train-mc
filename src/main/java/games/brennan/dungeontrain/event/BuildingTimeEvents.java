package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.GlobalPlayerStats;
import games.brennan.dungeontrain.builder.BuilderWorldLayout;
import games.brennan.dungeontrain.discord.BuilderTimeReporter;
import games.brennan.dungeontrain.editor.EditorWorldLayout;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Time spent AUTHORING content, counted the way {@link BoardingProgressEvents} counts time aboard.
 *
 * <p>Nothing measured this before. Every counter DT keeps is about riding the train, so a player
 * who spends an evening in the Train Builder has, as far as the game is concerned, not played —
 * and the seconds behind the public "Longest Building" board had no source.</p>
 *
 * <p>Three things count, and nothing else in those worlds does:</p>
 * <ul>
 *   <li>being at a <b>building frame</b>: inside it, or close enough to build its outside;</li>
 *   <li><b>testing</b> a carriage, a piece of track or a dimensional carriage;</li>
 *   <li>the <b>X menu</b>, anywhere in a Train Builder or editor world.</li>
 * </ul>
 * <p>Where those are is {@link BuildingFrames}'s question. A paused or AFK player is not building
 * ({@link PlayerActivityTracker#countsBuilding}). Height alone never counts: a player high up in an
 * ordinary world is only climbing.</p>
 *
 * <p>A second goes to one counter whichever of the three earned it: the Train Builder's in a Train
 * Builder world, the editor's anywhere else (see {@link GlobalPlayerStats.Building}).</p>
 *
 * <h2>Cadence</h2>
 * <p>Accrual is a scan every {@link #SCAN_PERIOD_TICKS} that credits the whole period, the same
 * trade {@code BoardingProgressEvents} makes — a per-tick handler for a number nobody reads at
 * per-tick resolution is not worth the tick. The relay hears about it every
 * {@link #REPORT_PERIOD_TICKS} of accrued time and again at logout, so a session that ends in a
 * crash loses at most a few minutes off the board and none off the stat file.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class BuildingTimeEvents {

    /** Accrual cadence. One second of ticks, credited in one go. */
    static final int SCAN_PERIOD_TICKS = 20;

    /** Accrued building time between relay reports — five minutes. */
    static final int REPORT_PERIOD_TICKS = 20 * 60 * 5;

    /** Ticks accrued per player since their last relay report. Cleared on report and on logout. */
    private static final Map<UUID, Long> PENDING = new ConcurrentHashMap<>();

    /** Players whose client says the X menu is open. Cleared on logout. */
    private static final Set<UUID> MENU_OPEN = ConcurrentHashMap.newKeySet();

    private BuildingTimeEvents() {}

    /** Which counter, if any, a player's seconds feed right now. */
    public enum Target { BUILDER, EDITOR, NONE }

    /**
     * Everything the decision reads, as plain data.
     *
     * @param builderWorld a Train Builder world
     * @param editorWorld  the train editor's own world
     * @param nearFrame    at a building frame, reach included
     * @param testing      in a test copy they stood up
     * @param menuOpen     the X menu is open
     * @param present      neither paused nor AFK
     */
    record Situation(boolean builderWorld, boolean editorWorld, boolean nearFrame, boolean testing,
                     boolean menuOpen, boolean present) {}

    /** The decision itself, testable without a level. */
    static Target targetFor(Situation s) {
        if (!s.present()) return Target.NONE;
        boolean inMenu = s.menuOpen() && (s.builderWorld() || s.editorWorld());
        if (!s.nearFrame() && !s.testing() && !inMenu) return Target.NONE;
        return s.builderWorld() ? Target.BUILDER : Target.EDITOR;
    }

    /** What the player's client last said about its X menu ({@code EditorMenuOpenPacket}). */
    public static void setMenuOpen(UUID player, boolean open) {
        if (open) MENU_OPEN.add(player);
        else MENU_OPEN.remove(player);
    }

    static boolean isMenuOpen(UUID player) {
        return MENU_OPEN.contains(player);
    }

    private static Situation situationOf(ServerLevel level, ServerPlayer player, boolean builderWorld,
                                         boolean editorWorld) {
        return new Situation(builderWorld, editorWorld,
            BuildingFrames.nearFrame(level, player.blockPosition(), builderWorld),
            BuildingFrames.inTest(level, player),
            isMenuOpen(player.getUUID()),
            PlayerActivityTracker.countsBuilding(PlayerActivityTracker.reason(player)));
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.getGameTime() % SCAN_PERIOD_TICKS != 0L) return;
        var players = level.players();
        if (players.isEmpty()) return;

        boolean builderWorld = isBuilderWorld(level);
        boolean editorWorld = EditorWorldLayout.isEditorWorld(level);
        for (ServerPlayer player : players) {
            Target target = targetFor(situationOf(level, player, builderWorld, editorWorld));
            if (target == Target.NONE) continue;
            UUID id = player.getUUID();
            if (target == Target.BUILDER) {
                GlobalPlayerStats.addBuilderTicks(id, SCAN_PERIOD_TICKS);
            } else {
                GlobalPlayerStats.addEditorTicks(id, SCAN_PERIOD_TICKS);
            }
            long pending = PENDING.merge(id, (long) SCAN_PERIOD_TICKS, Long::sum);
            if (pending >= REPORT_PERIOD_TICKS) {
                PENDING.remove(id);
                BuilderTimeReporter.report(player, GlobalPlayerStats.buildingTicks(id));
            }
        }
    }

    /**
     * Report whatever hasn't been reported yet on the way out. A builder session usually ends by
     * quitting to the menu rather than by dying, so without this the last stretch of a session
     * would only reach the board on the player's next five-minute mark, in some later session.
     */
    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        UUID id = player.getUUID();
        setMenuOpen(id, false);
        Long pending = PENDING.remove(id);
        if (pending == null || pending <= 0L) return;
        BuilderTimeReporter.report(player, GlobalPlayerStats.buildingTicks(id));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        BuildingFrames.clear();
    }

    /**
     * Whether this level is a Train Builder world — the dimension TYPE, not the key, because a
     * builder world's only dimension is {@code minecraft:overworld} (the same check every
     * {@code builder/} entry point makes). A level that can't resolve its dimension type is not a
     * builder world for our purposes rather than a crash on a tick.
     */
    private static boolean isBuilderWorld(ServerLevel level) {
        try {
            return level.dimensionTypeRegistration().is(BuilderWorldLayout.BUILDER_DIMENSION_TYPE);
        } catch (Throwable t) {
            return false;
        }
    }
}
