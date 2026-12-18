package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.builder.BuilderWorldLayout;
import games.brennan.dungeontrain.editor.EditorWorldLayout;
import games.brennan.dungeontrain.perf.PerfTestMode;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;
import java.util.function.Predicate;

/**
 * A world running with a setting that makes Dungeon Train <b>easier</b> than it is balanced for puts
 * the whole world into <b>Free Play</b> (see {@link RunIntegrity}), for good.
 *
 * <p>The sibling of {@link KeepInventoryIntegrity}, which already does this for {@code keepInventory}.
 * Like it, this reads the settings' <em>live values</em> rather than the commands that change them,
 * so it covers every route: the world-creation screen, a datapack, another mod, {@code server.properties},
 * and the console ({@link ServerCommandIntegrity} catches the {@code /gamerule} itself too).</p>
 *
 * <p><b>What counts</b> ({@link #EASIER_RULES}, {@link #easierServerSetting}) is deliberately short:
 * the taint is permanent, so only settings that clearly take danger or loss out of a run are listed.
 * Cosmetic rules (daylight, weather, random ticks), chat/log rules, and rules DT sets itself
 * ({@code doImmediateRespawn}) are left alone. {@code allow-flight} stays clean: a dedicated server
 * needs it on, or players riding the train are kicked for flying.</p>
 *
 * <p>Editor worlds, builder worlds and perf-test runs are skipped: DT turns mob spawning off in those
 * on purpose ({@code EditorQuietRules}, {@code BuilderQuietRules}, {@link PerfTestMode}). Editor and
 * builder worlds are told by dimension type only, never by name ({@link #isQuietWorld(boolean, Predicate)}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class WorldSettingsIntegrity {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** About one second between checks: cheap, and a setting changed mid-run is caught within it. */
    private static final int CHECK_INTERVAL_TICKS = 20;

    /**
     * A boolean game rule, and which value is the easier one.
     *
     * @param key    the rule
     * @param easier the value that makes a run easier (most are {@code false}: the danger switched off)
     */
    record EasierRule(GameRules.Key<GameRules.BooleanValue> key, boolean easier) {
        String id() {
            return key.getId();
        }
    }

    /** The watched game rules. Each line says what the easier value takes out of a run. */
    static final List<EasierRule> EASIER_RULES = List.of(
        new EasierRule(GameRules.RULE_DOMOBSPAWNING, false),       // no hostile mobs in the world
        new EasierRule(GameRules.RULE_DO_PATROL_SPAWNING, false),  // no pillager patrols
        new EasierRule(GameRules.RULE_DO_WARDEN_SPAWNING, false),  // no warden from sculk shriekers
        new EasierRule(GameRules.RULE_DOINSOMNIA, false),          // no phantoms
        new EasierRule(GameRules.RULE_FALL_DAMAGE, false),         // falls can't hurt
        new EasierRule(GameRules.RULE_FIRE_DAMAGE, false),         // fire and lava can't hurt
        new EasierRule(GameRules.RULE_DROWNING_DAMAGE, false),     // water can't hurt
        new EasierRule(GameRules.RULE_FREEZE_DAMAGE, false),       // powder snow can't hurt
        new EasierRule(GameRules.RULE_MOBGRIEFING, false),         // creepers can't break the train
        new EasierRule(GameRules.RULE_DISABLE_RAIDS, true));       // no raids

    /** Mirror of the loaded world's first easier setting; empty when clean. */
    private static volatile String label = "";

    private static int tickCounter = 0;

    private WorldSettingsIntegrity() {}

    /** True once this world has been seen running with an easier setting. */
    public static boolean isWorldFreePlay() {
        return !label.isEmpty();
    }

    /** The first easier setting seen, e.g. {@code "fallDamage"} or {@code "spawn-monsters"}. */
    public static String label() {
        return label;
    }

    /** The Free Play cause line naming that setting. */
    public static Component cause() {
        return Component.translatable("chat.dungeontrain.free_play.cause.world_setting", label);
    }

    /**
     * The first watched rule set to its easier value, or {@code null}. Pure over a rule reader, so the
     * decision table is unit-testable without a server.
     */
    @Nullable
    static String firstEasierRule(Predicate<GameRules.Key<GameRules.BooleanValue>> ruleValue) {
        for (EasierRule rule : EASIER_RULES) {
            if (ruleValue.test(rule.key()) == rule.easier()) return rule.id();
        }
        return null;
    }

    /**
     * The first easier {@code server.properties} field, or {@code null}. Pure, for unit tests.
     *
     * @param spawnMonsters {@code spawn-monsters}
     * @param defaultMode   {@code gamemode}, the mode new players start in
     */
    @Nullable
    static String easierServerSetting(boolean spawnMonsters, GameType defaultMode) {
        if (!spawnMonsters) return "spawn-monsters";
        if (WorldSettingGate.isTaintingMode(defaultMode)) return "gamemode";
        return null;
    }

    /** Check the live settings until one trips; after that this returns on its first line. */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (isWorldFreePlay()) return;
        if (++tickCounter < CHECK_INTERVAL_TICKS) return;
        tickCounter = 0;
        check(event.getServer());
    }

    /**
     * Check once as the server finishes starting, too: the first ticks of a fresh world are slow while
     * the train is built (20 ticks took ~10 s on a dev server), and a setting already in
     * {@code server.properties} should be answered before anyone can join.
     */
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        if (!isWorldFreePlay()) check(event.getServer());
    }

    private static void check(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        if (overworld == null || isQuietWorld(overworld)) return;
        String found = currentEasierSetting(server);
        if (found != null) markWorld(server, overworld, found);
    }

    @Nullable
    private static String currentEasierSetting(MinecraftServer server) {
        GameRules rules = server.getGameRules();
        String rule = firstEasierRule(rules::getBoolean);
        if (rule != null) return rule;
        if (server instanceof DedicatedServer dedicated) {
            DedicatedServerProperties props = dedicated.getProperties();
            return easierServerSetting(props.spawnMonsters, props.gamemode);
        }
        return null;
    }

    /** Editor, builder and perf-test worlds switch mob spawning off on purpose. */
    private static boolean isQuietWorld(ServerLevel overworld) {
        return isQuietWorld(PerfTestMode.ENABLED, overworld.dimensionTypeRegistration()::is);
    }

    /**
     * The exemption, pure for unit tests. Editor and builder worlds are recognised by their own
     * dimension <b>type</b> only, which no world-creation screen offers. Never by the world's name:
     * {@code EditorQuietRuleEvents} also quiets a legacy world just for being named
     * {@code "train editor …"}, and a name is something any player can type, so such a world keeps
     * its quiet rules but is judged like any other (a real legacy editor world is creative, so Free
     * Play either way).
     *
     * @param perfTest  {@link PerfTestMode#ENABLED}
     * @param typeIs    does the overworld's dimension type match this key
     */
    static boolean isQuietWorld(boolean perfTest, Predicate<ResourceKey<DimensionType>> typeIs) {
        return perfTest
            || typeIs.test(EditorWorldLayout.EDITOR_DIMENSION_TYPE)
            || typeIs.test(BuilderWorldLayout.BUILDER_DIMENSION_TYPE);
    }

    /**
     * Put the world in Free Play for an easier setting that lives outside vanilla, e.g. a minimap's
     * entity radar ({@link JourneyMapRadarIntegrity}). Does nothing if the world already has a label:
     * it is Free Play already, and the first label is the one kept.
     */
    public static void markEasierModSetting(MinecraftServer server, String setting) {
        if (isWorldFreePlay()) return;
        ServerLevel overworld = server.overworld();
        if (overworld == null) return;
        markWorld(server, overworld, setting);
    }

    private static void markWorld(MinecraftServer server, ServerLevel overworld, String setting) {
        boolean wasVisible = RunIntegrity.isVisiblySessionFreePlay();
        DungeonTrainWorldData.get(overworld).markWorldSettingFreePlay(setting);
        label = setting;
        LOGGER.info("[DungeonTrain] {} is set easier than normal — this world is now Free Play.", setting);
        RunIntegrity.announceWorldFreePlay(server, cause(), wasVisible);
    }

    /** Mirror the saved label at overworld load, before anything can ask. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onOverworldLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel overworld)) return;
        if (!overworld.dimension().equals(Level.OVERWORLD)) return;
        label = DungeonTrainWorldData.get(overworld).worldSettingFreePlay();
        tickCounter = 0;
        if (!label.isEmpty()) {
            LOGGER.info("[DungeonTrain] This world has run with {} set easier — Free Play.", label);
        }
    }

    /** A second world in the same game session must not inherit the first world's answer. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        label = "";
    }
}
