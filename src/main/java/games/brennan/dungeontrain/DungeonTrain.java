package games.brennan.dungeontrain;

import com.mojang.logging.LogUtils;
import games.brennan.adventureitemnames.api.NamingConfig;
import games.brennan.discordpresence.config.ConsentBullet;
import games.brennan.discordpresence.config.ConsentChoice;
import games.brennan.discordpresence.config.DiscordCredentials;
import games.brennan.discordpresence.config.DiscordCredentialsProvider;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import games.brennan.dungeontrain.advancement.SurveyAdvancement;
import games.brennan.dungeontrain.compat.DiscordAdvancementSuffix;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.compat.TradeEverythingBridge;
import games.brennan.dungeontrain.compat.PlayerMobCameraBridge;
import games.brennan.dungeontrain.compat.DungeonTotemsBridge;
import games.brennan.dungeontrain.compat.RagdollBridge;
import games.brennan.dungeontrain.compat.RagdollMobCorpseBlocker;
import games.brennan.dungeontrain.compat.PlayerMobTotemBridge;
import games.brennan.dungeontrain.compat.PlayerMobSocialBridge;
import games.brennan.dungeontrain.compat.DiscordInboundBridge;
import games.brennan.dungeontrain.compat.PlayerMobSpawnBridge;
import games.brennan.dungeontrain.compat.FreePlayBridge;
import games.brennan.dungeontrain.compat.PlayerMobCarriageLocatorBridge;
import games.brennan.dungeontrain.compat.PlayerMobNaturalGearBridge;
import games.brennan.dungeontrain.compat.PlayerMobRigSurfaceBridge;
import games.brennan.dungeontrain.compat.ZombifiedBackpackLockBridge;
import games.brennan.dungeontrain.client.ContentModeSyncClient;
import games.brennan.dungeontrain.client.social.PublicPostsRelay;
import games.brennan.dungeontrain.client.DevMessageConsentClient;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.ConsentDraft;
import games.brennan.dungeontrain.config.ContentMode;
import games.brennan.dungeontrain.config.LiveFeedClientConfig;
import games.brennan.dungeontrain.config.DungeonTrainCommonConfig;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.discord.SurveyTag;
import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.discord.WorldJoinReport;
import games.brennan.dungeontrain.net.relay.LatestReleaseCache;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.logging.SableAabbLogFilter;
import games.brennan.dungeontrain.registry.ModBlockEntities;
import games.brennan.dungeontrain.registry.ModBlocks;
import games.brennan.dungeontrain.registry.ModCreativeTabs;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.registry.ModDataComponents;
import games.brennan.dungeontrain.registry.ModItems;
import games.brennan.dungeontrain.registry.ModMobEffects;
import games.brennan.dungeontrain.registry.ModPotions;
import games.brennan.dungeontrain.registry.ModSounds;
import games.brennan.dungeontrain.registry.ModMenuTypes;
import games.brennan.dungeontrain.worldgen.GenProfiler;
import games.brennan.dungeontrain.client.VersionInfo;
import games.brennan.dungeontrain.client.analytics.UiAnalytics;
import games.brennan.dungeontrain.train.TrainMembership;
import games.brennan.dungeontrain.util.DtLogging;
import games.brennan.dungeontrain.worldgen.feature.ModFeatures;
import games.brennan.dungeontrain.worldgen.structure.ModStructureTypes;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configurator;
import org.slf4j.Logger;

/**
 * Dungeon Train — Minecraft port of the itch.io game.
 * Entry point for the NeoForge mod.
 */
@Mod(DungeonTrain.MOD_ID)
public class DungeonTrain {
    public static final String MOD_ID = "dungeontrain";
    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Brennan's Discord user id. Single source of truth for both the chat-tag ping triggers
     * ({@code gameRelayMentions}) and the editor-welcome presence line ({@code presenceTrackUserIds}
     * + {@code EditorWelcome}).
     */
    public static final String BRENNAN_DISCORD_ID = "342110421114945537";

    /**
     * Chat-tag tokens that reach Brennan. Single source of truth for both the DP relay rewrite
     * ({@code gameRelayMentions} maps each to {@code @token=<@id>}, pinging Brennan in the community feed)
     * and the in-game presence reply ({@link games.brennan.dungeontrain.event.MentionPresenceEvents}). DP
     * matches each token as a case-insensitive substring, so the in-game detector mirrors that to fire in
     * lock-step with the real ping.
     *
     * <p>{@code @开发者} is the zh_cn display alias DP's chat box shows/autocompletes for {@code @dev}
     * (DP's {@code discordpresence.chattag.dev} lang key, per-locale as of DP 0.49.0) — DP only
     * localizes the client-side <em>display</em>, so the bundling mod (us) must separately accept the
     * localized alias as a real trigger here, or a Chinese player typing it gets highlighting but no
     * ping. Add one entry per locale DP ships a {@code chattag.dev} translation for.</p>
     */
    public static final List<String> MENTION_TOKENS = List.of("@dev", "@brennanhatton", "@开发者");

    /**
     * Discord relay capability URLs. Release builds (the {@code main} branch) report to the live
     * community feed; every other build (feature branches, worktrees, detached HEAD) reports to a
     * separate dev channel via a distinct capability, so dev/test runs never post to the live feed by
     * accident. Both caps are non-secret + revocable (they ship in the jar like the prod cap always
     * has); the actual dev-channel webhook lives only on the relay (its {@code DEV_WEBHOOK_URL}), never
     * in the jar. The same relay bot serves both channels, so the dev feed has full message parity
     * (threads / chat / presence) — only the destination differs.
     */
    private static final String RELAY_LIVE_BASE_URL =
            "https://brennan.games/api/dp-relay/adc3dc432f437e9401092c143dec86767dd06c2a5d94f48f";
    private static final String RELAY_DEV_BASE_URL =
            "https://brennan.games/api/dp-relay/0e908e2d067e81eb3e31e43e6c4e337182db24232994dc25";
    /**
     * Public death-feed capability. The redesigned "manifest" death report routes here on RELEASE
     * ({@code main}) builds so legit production deaths land in a read-only PUBLIC channel, separate from
     * the live community feed (which keeps the threaded report). Non-secret + revocable like the others;
     * the real public-channel webhook lives only on the relay ({@code PUBLIC_WEBHOOK_URL}).
     */
    private static final String RELAY_PUBLIC_BASE_URL =
            "https://brennan.games/api/dp-relay/55800db451a785a14030978edf0e352179a160287da24981";
    /**
     * Survey-results channel capability. Each feedback-survey answer ALSO posts a copy (the same
     * embed plus a jump-link back to the threaded original) into a dedicated, flat survey-results
     * channel — so all feedback is browsable in one place instead of buried in per-player threads.
     * Routes here on RELEASE ({@code main}) builds; dev/test builds fall through to the build's
     * default cap (the dev channel), keeping the dev preview intact. Non-secret + revocable like the
     * others; the real survey-results webhook lives only on the relay (its {@code SURVEY_WEBHOOK_URL},
     * mapped to this cap in the relay's {@code .env} / {@code CAPS} registry, never in the jar).
     */
    private static final String RELAY_SURVEY_RESULTS_BASE_URL =
            "https://brennan.games/api/dp-relay/425a859527bbab2b6defc48e483abd3b32b277c448e11ddf";
    /**
     * Build-submissions channel capability. Every Train Editor build submitted for review from a
     * RELEASE ({@code main}) build posts an announcement (with the client's rendering of it) here, so
     * submissions are visible the moment they arrive; dev/test builds fall through to the build's
     * default cap (the dev channel). Non-secret + revocable like the others; the real channel webhook
     * lives only on the relay (its {@code BUILDS_WEBHOOK_URL}, mapped to this cap in the relay's
     * {@code .env} / {@code CAPS} registry, never in the jar).
     */
    private static final String RELAY_BUILDS_BASE_URL =
            "https://brennan.games/api/dp-relay/aaca6153252ea44856c8243b99fc382327afd6cb3853550e";
    /**
     * Tribute-photos channel capability. Every photo a player pays Tribute to on a RELEASE
     * ({@code main}) build posts here, in its own channel rather than the public passenger log;
     * dev/test builds fall through to the build's default cap (the dev channel). Non-secret +
     * revocable like the others; the real channel webhook lives only on the relay (its
     * {@code TRIBUTES_WEBHOOK_URL}, mapped to this cap in the relay's {@code .env}, never in the jar).
     */
    private static final String RELAY_TRIBUTES_BASE_URL =
            "https://brennan.games/api/dp-relay/efb485a811a645b33514aea829d8ce2f2d27ed0fe43dab9e";

    /**
     * Discord guild (server) ids used to build the survey copy's jump-link back to the threaded
     * original ({@code https://discord.com/channels/{guild}/{thread}/{message}}). DP cannot learn the
     * guild id at runtime in relay-mode, so DT supplies it: the original answer posts into the build's
     * default channel (live community feed on {@code main}, dev channel otherwise), so the link's
     * guild must match that channel's server. Non-secret. Blank → the copy posts without a link.
     *
     * <p>The live community feed and the dev channel both live in the "Dungeon Train MC" server, so
     * both ids are the same value.</p>
     */
    static final String LIVE_GUILD_ID = "680177367381049356";
    static final String DEV_GUILD_ID = "680177367381049356";

    /**
     * True for any non-release build — the same branch-ref dev signal the title screen + version HUD
     * use ({@code !"main".equals(branch)}). Drives dev-vs-live Discord relay routing, and (server-side)
     * lets dev/test builds report Free Play death runs to the dev channel — see
     * {@link games.brennan.dungeontrain.event.RunStatsEvents}. Public so that single dev signal has one
     * source of truth rather than a duplicated branch check.
     */
    public static boolean isDevBuild() {
        return !"main".equals(VersionInfo.BRANCH);
    }

    /**
     * The LIVE relay capability, whatever branch this is.
     *
     * <p>Everything routed by branch goes through {@link #relayBaseUrl()} instead — this exists for the
     * one dev-build affordance that deliberately looks at production data (My Builds\' live toggle),
     * and is a read of the cap that every release jar already carries, not a way around any gate.</p>
     */
    public static String liveRelayBaseUrl() {
        // Dev/test override, the live-pool twin of DUNGEONTRAIN_RELAY_BASE_URL: a local relay run
        // with both a dev and a live cap can then stand in for both pools at once.
        String override = System.getenv("DUNGEONTRAIN_RELAY_LIVE_BASE_URL");
        if (override != null && !override.isBlank()) {
            return override;
        }
        return RELAY_LIVE_BASE_URL;
    }

    /**
     * The DEV relay capability, whatever branch this is — the dev twin of {@link #liveRelayBaseUrl()}.
     * Free Play TVs watch the dev Live Feed channel on every build (see {@code LiveStatusPoller}).
     * Honours the same {@code DUNGEONTRAIN_RELAY_BASE_URL} override as {@link #relayBaseUrl()}.
     */
    public static String devRelayBaseUrl() {
        String override = System.getenv("DUNGEONTRAIN_RELAY_BASE_URL");
        if (override != null && !override.isBlank()) {
            return override;
        }
        return RELAY_DEV_BASE_URL;
    }

    /** The relay capability this build reports through: the dev channel for dev builds, live on main. */
    private static String discordRelayBaseUrl() {
        return relayBaseUrlForBranch(VersionInfo.BRANCH);
    }

    /**
     * The relay capability base URL this build talks to (dev channel for dev/test builds, live on
     * {@code main}). Public so client-side features with no Minecraft-server connection — e.g. the
     * title-screen chat panel — can reach the relay directly with the same dev/live routing the
     * in-game Discord relay uses.
     */
    public static String relayBaseUrl() {
        // Dev/test override (self-hosting or a local mock relay) — mirrors the relay's own
        // DISCORD_API_BASE test seam. Unset in normal use → the branch-routed dev/live cap.
        String override = System.getenv("DUNGEONTRAIN_RELAY_BASE_URL");
        if (override != null && !override.isBlank()) {
            return override;
        }
        return discordRelayBaseUrl();
    }

    /**
     * Where the redesigned "manifest" public death report should post. On a RELEASE ({@code main}) build
     * it routes to the dedicated PUBLIC channel cap; on a dev/test build it returns {@code null} so the
     * report falls through to the build's default cap (the dev channel) — keeping the dev preview intact.
     * The threaded community-feed report is unaffected either way.
     */
    public static String manifestWebhookOverride() {
        return manifestWebhookOverrideForBranch(VersionInfo.BRANCH);
    }

    /**
     * Pure branch-&gt;manifest-destination mapping (package-private for unit testing). Only a {@code main}
     * build routes the public manifest report to the dedicated public cap; every other branch returns
     * {@code null} → the report posts to the build's default cap (the dev channel).
     */
    static String manifestWebhookOverrideForBranch(String branch) {
        return "main".equals(branch) ? RELAY_PUBLIC_BASE_URL + "/hook" : null;
    }

    /**
     * Where the survey-results copy should post. On a RELEASE ({@code main}) build it routes to the
     * dedicated survey-results channel cap; on a dev/test build it returns {@code null} so the copy
     * falls through to the build's default cap (the dev channel) — the dev preview. The threaded
     * answer (and its maintainer ping) is unaffected either way.
     */
    public static String surveyResultsWebhookOverride() {
        return surveyResultsWebhookOverrideForBranch(VersionInfo.BRANCH);
    }

    /**
     * Pure branch-&gt;survey-results-destination mapping (package-private for unit testing). Only a
     * {@code main} build routes the copy to the dedicated cap; every other branch returns {@code null}
     * → the copy posts to the build's default cap (the dev channel).
     */
    static String surveyResultsWebhookOverrideForBranch(String branch) {
        return "main".equals(branch) ? RELAY_SURVEY_RESULTS_BASE_URL + "/hook" : null;
    }

    /**
     * Where a build-submission announcement should post. On a RELEASE ({@code main}) build it routes
     * to the dedicated build-submissions cap; on a dev/test build it returns {@code null} so the
     * announcement falls through to the build's default cap (the dev channel) — testing a submit
     * never pings the community.
     */
    public static String buildSubmitWebhookOverride() {
        return buildSubmitWebhookOverrideForBranch(VersionInfo.BRANCH);
    }

    /**
     * Pure branch-&gt;build-submissions-destination mapping (package-private for unit testing). Only
     * a {@code main} build routes to the dedicated cap; every other branch returns {@code null}.
     */
    static String buildSubmitWebhookOverrideForBranch(String branch) {
        return "main".equals(branch) ? RELAY_BUILDS_BASE_URL + "/hook" : null;
    }

    /**
     * Where a tributed photo should post. On a RELEASE ({@code main}) build it routes to the
     * dedicated tribute-photos cap; on a dev/test build it returns {@code null} so the post falls
     * through to the build's default cap (the dev channel).
     */
    public static String tributeWebhookOverride() {
        return tributeWebhookOverrideForBranch(VersionInfo.BRANCH);
    }

    /**
     * Pure branch-&gt;tribute-photos-destination mapping (package-private for unit testing). Only a
     * {@code main} build routes to the dedicated cap; every other branch returns {@code null}.
     */
    static String tributeWebhookOverrideForBranch(String branch) {
        return "main".equals(branch) ? RELAY_TRIBUTES_BASE_URL + "/hook" : null;
    }

    /**
     * Guild id for the survey copy's jump-link on this build: the live community server on a
     * {@code main} build, the dev server otherwise — matching the channel the threaded original was
     * posted into. {@code ""} (the unset default) → the copy posts without a link.
     */
    static String linkGuildIdForBranch(String branch) {
        return "main".equals(branch) ? LIVE_GUILD_ID : DEV_GUILD_ID;
    }

    /**
     * Pure branch-&gt;relay-URL mapping (package-private for unit testing). Only the literal {@code main}
     * branch reports to the live community feed; every other branch value (feature branches, worktrees,
     * detached-HEAD short SHA, the {@code "?"} fallback) reports to the dev channel — fail-safe toward
     * dev so a mis-detected branch can never post to the live feed.
     */
    static String relayBaseUrlForBranch(String branch) {
        return "main".equals(branch) ? RELAY_LIVE_BASE_URL : RELAY_DEV_BASE_URL;
    }

    public DungeonTrain(IEventBus modBus, ModContainer modContainer) {
        modBus.addListener(this::commonSetup);

        // Our half of the Immediate Respawn setting: a game rule, so it must exist before any world's rules do.
        games.brennan.dungeontrain.player.ImmediateRespawnMode.register();

        // Before anything else can change them: which mod files this session was loaded from.
        games.brennan.dungeontrain.cheat.LaunchFileRecord.takeAtLaunch();

        // Farmers' Delight: switch its stackable soups off once, before NeoForge loads any COMMON
        // config, and ask before a menu switches it back on. No-op without the mod; fails open.
        games.brennan.dungeontrain.cheat.FarmersDelightSoupStacking.init(
            net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get());

        // Bundled Edible Backpacks: in Dungeon Train, backpack space resets on
        // death (the standalone mod's default is persist-through-death). This
        // only steers the sibling's `resetOnDeath = DEFAULT` config value — a
        // server operator's explicit ON/OFF still wins.
        games.brennan.ediblebackpacks.EdibleBackpacksApi.setHostDefaultResetOnDeath(true);

        // Bundled Dungeon Backup: describe DT's player data ONCE (root, extra trees, legacy
        // config/ locations, probes, hooks). The library migrates it out of config/, takes the
        // restore points, mirrors them outside the instance and offers the recovery card. Must
        // exist before the first ServerStartingEvent, which is why it is here and not in setup.
        games.brennan.dungeontrain.data.DungeonTrainBackup.register();

        // A modpack made from a played game brings that player's "yes" to the internet question along. Take it out
        // here, before NeoForge loads any settings, so nothing ever reads it. Needs the registration above.
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            games.brennan.dungeontrain.client.CopiedFolderReset.runAtStartup(modBus);
        }

        // First DeferredRegister in the project — wires the variant
        // clipboard item produced by the block-variant menu's Copy button.
        ModItems.register(modBus);
        // Perk registries now come from the jarJar'd Dungeon Perks mod (games.brennan.dungeonperks.DungeonPerks).
        // narrative_lectern + its BlockItem — first block-registry in the
        // project. NarrativeLecternHooks (mod-bus) attaches it to vanilla
        // BlockEntityType.LECTERN's valid blocks.
        ModBlocks.register(modBus);
        ModBlockEntities.register(modBus);
        games.brennan.dungeontrain.registry.ModEntities.register(modBus);
        // Live Feed: a block-less Vista broadcast location (compat/vista/LiveBroadcastLocation).
        games.brennan.dungeontrain.compat.vista.LiveBroadcastLocation.register(modBus);

        ModCreativeTabs.register(modBus);
        ModFeatures.register(modBus);
        ModStructureTypes.register(modBus);
        ModMobEffects.register(modBus);
        ModPotions.register(modBus);
        ModSounds.register(modBus);
        games.brennan.dungeontrain.registry.ModStructureProcessors.register(modBus);
        ModMenuTypes.register(modBus);
        // The photo album recipe's disposable-camera slot (compat/DisposableCameraIngredient).
        games.brennan.dungeontrain.registry.ModIngredientTypes.register(modBus);
        // Strips BetterNether/BetterEnd/BoP gear and ores from all loot (see compat.DisabledModContent).
        games.brennan.dungeontrain.compat.StripDisabledItemsLootModifier.register(modBus);
        games.brennan.dungeontrain.compat.EvokerTotemLootModifier.register(modBus);
        games.brennan.dungeontrain.provenance.FreshLootModifier.register(modBus);

        // Global achievements (advancements) — custom criterion triggers
        // + per-player run-state attachment.
        ModAdvancementTriggers.register(modBus);
        games.brennan.dungeontrain.advancement.InNetherBandCondition.register(modBus);
        ModDataAttachments.register(modBus);
        // Item data components: the hand-held TV's on/off switch (compat/vista/TvItems).
        ModDataComponents.register(modBus);
        // The relay's live milestone values (e.g. carts_1000's threshold), fetched once per
        // session and applied at datapack load. Kicked off here rather than at client init so
        // dedicated servers — where advancements are actually evaluated — get them too.
        games.brennan.dungeontrain.advancement.requirement.AdvancementRequirementOverrides.ensureFetched();

        modContainer.registerConfig(
                ModConfig.Type.SERVER,
                DungeonTrainConfig.SPEC,
                "dungeontrain-server.toml");

        // A dedicated server's internet answer is its operator's setting, for Discord Presence too.
        games.brennan.discordpresence.config.NetworkGate.setDedicatedGate(
                games.brennan.dungeontrain.config.MultiplayerServerConfig::internet);
        // What a dedicated server is for the players joining it: uses the internet or not, Adult or Kid.
        modContainer.registerConfig(
                ModConfig.Type.SERVER,
                games.brennan.dungeontrain.config.MultiplayerServerConfig.SPEC,
                "dungeontrain-multiplayer-server.toml");

        // Per-client display preferences (HUD / world-space text scale).
        // Lives at <minecraft>/config/dungeontrain-client.toml so it follows
        // the player across worlds rather than per-save like the server config.
        modContainer.registerConfig(
                ModConfig.Type.CLIENT,
                ClientDisplayConfig.SPEC,
                "dungeontrain-client.toml");
        // Live Feed capture/playback knobs — its own file so the (already huge) display config
        // record stays untouched and the knobs can be edited mid-run without any fair-play meaning.
        modContainer.registerConfig(
                ModConfig.Type.CLIENT,
                games.brennan.dungeontrain.config.LiveFeedClientConfig.SPEC,
                "dungeontrain-live-client.toml");
        // Watching the Live Feed: TV stream sound and muted streamers, apart from the streamer's knobs above.
        modContainer.registerConfig(
                ModConfig.Type.CLIENT,
                games.brennan.dungeontrain.config.LiveViewerClientConfig.SPEC,
                "dungeontrain-live-viewer-client.toml");
        // The Contribute screens' currency choice — its own small file for the same reason.
        modContainer.registerConfig(
                ModConfig.Type.CLIENT,
                games.brennan.dungeontrain.config.SupportClientConfig.SPEC,
                "dungeontrain-support-client.toml");
        // Whether the Drifting Engine Block's Logbook opens with its screen; its own file, as above.
        modContainer.registerConfig(
                ModConfig.Type.CLIENT,
                games.brennan.dungeontrain.config.LogbookClientConfig.SPEC,
                "dungeontrain-logbook-client.toml");
        // The main menu's backdrop choice (logo over live stream / photos, or as it was).
        modContainer.registerConfig(
                ModConfig.Type.CLIENT,
                games.brennan.dungeontrain.config.MenuClientConfig.SPEC,
                "dungeontrain-menu-client.toml");
        // The player's own Discord webhook for tributed photos; a secret, kept apart in its own file.
        modContainer.registerConfig(
                ModConfig.Type.CLIENT,
                games.brennan.dungeontrain.config.TributeWebhookClientConfig.SPEC,
                "dungeontrain-tribute-webhook-client.toml");

        // Common gameplay defaults readable on the title screen (no world) and
        // on a dedicated server. Holds the global DEFAULT PlayerMob spawn rate;
        // per-world overrides live in DungeonTrainWorldData (SavedData).
        modContainer.registerConfig(
                ModConfig.Type.COMMON,
                DungeonTrainCommonConfig.SPEC,
                "dungeontrain-common.toml");

        // Invalidate the memoised WorldGenCycle whenever the COMMON config (re)loads, so the
        // worldgen band classifiers rebuild it from the new values. The base ModConfigEvent
        // listener catches both Loading (clears any pre-load default cycle) and Reloading
        // (config-screen / file-watcher edits); the spec guard ignores SERVER/CLIENT events.
        modBus.addListener((net.neoforged.fml.event.config.ModConfigEvent event) -> {
            if (event.getConfig().getSpec() == DungeonTrainCommonConfig.SPEC) {
                games.brennan.dungeontrain.worldgen.WorldGenCycle.invalidateCache();
                games.brennan.dungeontrain.worldgen.ChuncksBand.invalidateCache();
                games.brennan.dungeontrain.worldgen.SpheresBand.invalidateCache();
                games.brennan.dungeontrain.worldgen.StacksBand.invalidateCache();
                games.brennan.dungeontrain.worldgen.legacy.LegacyBands.invalidateCache();
                games.brennan.dungeontrain.worldgen.MixBand.invalidateCache();
                // The catch-up pacing may now be a different stored value, or AUTO where it wasn't.
                games.brennan.dungeontrain.train.CatchUpBurstAuto.invalidate();
                // Same reasoning as the server-config step below — the common file needs its own
                // migration pass, and AUTO is the first shipped default that has to reach existing
                // installs rather than only fresh ones.
                DungeonTrainCommonConfig.runPendingMigrations();
            }
            // Deliver shipped default changes to installs that already have a server config on disk.
            // NeoForge writes a default only for a MISSING key, so without this a changed DEFAULT_*
            // constant reaches new installs only. Runs on Loading and Reloading alike; it is version-
            // stamped and idempotent, so the write it performs re-entering here is a no-op.
            if (event.getConfig().getSpec() == DungeonTrainConfig.SPEC) {
                DungeonTrainConfig.runPendingMigrations();
            }
            // A balance key edited while a world runs (Configured, the settings screen, a hand edit)
            // is Free Play from that moment — see DtConfigIntegrity. Reloading only: Loading is the
            // boot path, which DtConfigIntegrity already scans at server start.
            if (event instanceof net.neoforged.fml.event.config.ModConfigEvent.Reloading
                    && (event.getConfig().getSpec() == DungeonTrainConfig.SPEC
                        || event.getConfig().getSpec() == DungeonTrainCommonConfig.SPEC)) {
                games.brennan.dungeontrain.cheat.DtConfigIntegrity.onConfigReloaded();
            }
        });

        // No NeoForge.EVENT_BUS.register(this) — every game-bus listener in
        // this mod lives in its own @EventBusSubscriber class (event/*.java,
        // editor/*.java, etc.) which the loader auto-registers. NeoForge
        // 1.21.1 rejects register(this) on classes with no @SubscribeEvent
        // methods, so calling it here would crash mod construction.

        // Caps the `games.brennan.dungeontrain.jitter` namespace. FML's root
        // logger is at `all` and debug.log takes DEBUG, so without a cap every
        // per-event probe (and TRACE too) is written synchronously on the
        // server thread for every player — a 2026-09 lag report stalled 6 s
        // inside that appender. DEBUG in dev (runClient/runServer), INFO for
        // players; -Ddungeontrain.jitterDebug=true|false overrides (see
        // DtLogging). INFO still keeps [baseline], [capture-lag], [tripwire]
        // and [panic.canonicalPos]; the [mspt]-style window summaries lag
        // reports rely on log on the uncapped DtLogging.PERF logger instead.
        //
        // The chatty per-tick probes ([physics], [pivotMoved], [pIdx],
        // [windowManager], [client]) log at TRACE — bump this line to
        // {@link Level#TRACE} to re-enable them when diagnosing a
        // regression of the train-hop fix.
        Configurator.setLevel(DtLogging.JITTER, DtLogging.jitterDebugEnabled() ? Level.DEBUG : Level.INFO);

        // [gen.timing] chunk-gen attribution profiler (see GenProfiler): default ON for dev builds so a
        // dev ride profiles with no command, OFF in prod (the per-quart biome timer is a diagnostic-only
        // cost). Toggle at runtime with /dungeontrain debug gen-timing on|off.
        GenProfiler.setEnabled(isDevBuild());

        // Suppress ONE spammy Sable log line — the per-call stack-trace-capturing "Aborting entity
        // get for abnormally large AABB" ERROR — without touching Sable's log level. It fires on the
        // render thread ~15×/sec when a Vivecraft (VR) player stands on a sub-level (train carriage),
        // hitching frames. Root-caused by the Vivecraft Sable Compat addon, with DT carrying a
        // temporary copy of the melee half (VivecraftMixinPlugin) for players without it; this is the
        // always-on belt under both, for any other trigger. See SableAabbLogFilter.
        SableAabbLogFilter.install();
        // Perks: Dungeon Perks installs the "unlock points spent" rule and balance sync itself (PerkBalances).

        LOGGER.info("Dungeon Train constructor — mod loading");
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        LOGGER.info("Dungeon Train common setup");

        // A shutdown the player had to kill (frozen on "Saving world") leaves its trace behind: log it
        // once, so the next bug report shows where the last one got stuck.
        games.brennan.dungeontrain.event.ShutdownDiagnostics.reportUnfinishedPreviousShutdown();

        // Right clicking a broker opens the consignment window (where the market runs).
        games.brennan.dungeontrain.trader.consign.ConsignmentSetup.register();

        // Restrict Adventure Item Names' ambient mob naming (villagers, passive
        // animals and the 3% hostile roll, see HostileTrainNameEvents) to entities on the train: off-train / vanilla-world mobs are
        // no longer auto-named while DT is installed. PlayerMob naming is left
        // untouched (it bypasses the gate inside AIN). AIN is always bundled via
        // jarJar, so NamingConfig is always present — no ModList.isLoaded guard
        // needed. The gate is a cheap tag-prefix scan (TrainMembership).
        NamingConfig.registerMobNameGate(TrainMembership::isOnTrain);

        // Distant Horizons would otherwise draw the sunk zone's attic (dimensional carriages over an
        // invisible barrier lid) hanging in its horizon. Common side, so a DH server's LODs are filtered
        // too; behind the ModList check because the filter names DH types.
        if (ModList.get().isLoaded("distanthorizons")) {
            games.brennan.dungeontrain.compat.DistantHorizonsAtticFilter.register();
        }

        // Watch the relay's answer to a book upload: a re-upload of a book this player already sent
        // is refused and pauses their uploads, and the writer is told in chat (see
        // SharedBookSubmitResponses). Registration only — no network, no game state.
        games.brennan.dungeontrain.net.relay.SharedBookSubmitResponses.register();
        games.brennan.dungeontrain.net.relay.PriorityBookResponses.register();
        // Live Eye text filter: the relay's verdict on a reported strike (warn / Live Eye burns / ban).
        games.brennan.dungeontrain.event.LiveModeration.register();
        games.brennan.dungeontrain.compat.photo.SharedPhotos.registerResponses();

        // Point the bundled Discord Presence at Dungeon Train's central relay feed: every DT install
        // reports joins / deaths / advancements / chat to one community Discord via the relay at
        // brennan.games, carrying only this revocable relay URL — no Discord webhook/token ships in the
        // jar (DP relay-mode, v0.9.0+). PROVIDER_WINS, so this overrides any local discordpresence config.
        DiscordCredentials.register(new DiscordCredentialsProvider() {
            @Override public String webhookUrl() { return ""; } // unused in relay-mode
            @Override public String relayBaseUrl() {
                return discordRelayBaseUrl();
            }
            @Override public boolean suppressAutoDeathReport() { return true; } // DT posts its own "Run Ended"
            @Override public boolean suppressAutoDisconnectReport() { return true; } // DT posts its own "left the game"
            // Chat-tag ping triggers: typing @dev or @brennanhatton in relayed chat is rewritten to a real
            // <@id> mention so Brennan is pinged in the community feed (DP's trusted allowed_mentions path).
            @Override public List<String> gameRelayMentions() {
                return MENTION_TOKENS.stream()
                        .map(token -> token + "=<@" + BRENNAN_DISCORD_ID + ">")
                        .toList();
            }
            // Track Brennan's Discord presence so the editor welcome (EditorWelcome) can render a
            // "last seen online …" / "online now" line. Unioned with the admin's presenceTrackUserIds
            // config. This requests the privileged GUILD_PRESENCES intent only in DP's direct-bot mode;
            // on DT's default relay-mode (no local gateway) it's a no-op until the relay serves presence,
            // and the query seam stays absent-safe meanwhile, so the welcome line simply omits.
            @Override public List<String> presenceTrackUserIds() {
                return List.of(BRENNAN_DISCORD_ID);
            }
            // The one-time title-screen "use the internet?" popup (DP's NetworkConsentScreen). The card's
            // bullets are supplied PER CONTENT MODE below (networkConsentChoice), so these two seams are
            // deliberately left empty — DP uses them only when a bundler supplies no per-option list, and
            // a stale duplicate here would render above the real list rather than instead of it.
            @Override public List<String> networkConsentFeatures() {
                return List.of();
            }
            @Override public List<String> networkConsentNonFeatures() {
                return List.of();
            }
            // DP's own footnote points at its /chatconnect command. DT players reach all of this from
            // Options -> Dungeon Train..., so point them there instead.
            @Override public String networkConsentFootnote() {
                return tr("gui.dungeontrain.consent.footnote");
            }
            // The Adult / Kid content-mode question, asked on the same card. It rides here rather than on
            // a card of its own because this is the one screen every player answers exactly once, on
            // first launch — a second card would be a second interruption for the same information.
            //
            // The card's whole bullet list is supplied per option: selecting Kid changes the lines, their
            // markers AND their hover text, so the card shows what the choice actually does rather than
            // asserting it. Line order is identical between the two so the eye tracks the flip — the three
            // that never change first, the two that do last.
            //
            // The answer is a CLIENT-scope preference, so DP just reports the index and DT persists it;
            // the option order below must match ContentMode's declaration order. ADULT is the default, so
            // an existing install (which already answered consent and will never see this card) and a
            // player who dismisses with Esc both keep exactly today's behaviour. Also changeable later in
            // Options -> Dungeon Train... (DungeonTrainClientOptionsScreen).
            //
            // Single "I'm ready" button (confirmLabel): a deliberate product decision, taken knowing it
            // leaves Esc as the only way to decline. Options -> Dungeon Train... keeps an Internet
            // Connection toggle, so consent stays revocable after the fact.
            // Raise when what the card ASKS FOR materially changes — a new content stream, a wider
            // permission — and every already-consented client sees it once more after they update.
            // Deliberately NOT tied to mod_version, which bumps on every commit: a re-ask is a
            // decision, not a side effect of shipping. See DiscordCredentialsProvider for the contract.
            @Override public int networkConsentVersion() {
                return CONSENT_VERSION;
            }
            // A player with the internet connection off sees the card again on every launch: it is the
            // one place the content mode, Developer chat and the connection are chosen together, and
            // every online feature (Discord linking, dev chat, shared books) waits on that answer.
            @Override public boolean networkConsentReaskWhenDenied() {
                return true;
            }
            @Override public ConsentChoice networkConsentChoice() {
                return new ConsentChoice(
                        tr("gui.dungeontrain.content_mode.label"),
                        List.of(tr("gui.dungeontrain.content_mode.adult"), tr("gui.dungeontrain.content_mode.kid")),
                        // Open on the mode this client is ALREADY in, not on ADULT. On a first launch
                        // that is the ADULT default; on a re-ask, or when reopened from Options, it must
                        // not silently offer to undo a parent's earlier choice.
                        ClientDisplayConfig.getContentMode().ordinal(),
                        index -> {
                            ContentMode[] modes = ContentMode.values();
                            ContentMode picked = index >= 0 && index < modes.length ? modes[index] : ContentMode.ADULT;
                            // Read before the mode is written: an untouched switch keeps the player's
                            // current setting only when the card was reopened and confirmed on the mode
                            // they were already in (see switchStart).
                            boolean livestream = livestreamStart(picked);
                            boolean devChat = devChatStart(picked);
                            boolean publicPosts = publicPostsStart(picked);
                            consentCardReopened = false;
                            ClientDisplayConfig.setContentMode(picked);
                            // Kid mode always sends Show my name off; Adult sends the stored choice.
                            games.brennan.dungeontrain.client.social.WebsiteNameRelay.syncNow();
                            // The switches land here, after the mode, so an untouched switch takes the
                            // start value of the mode actually confirmed. A non-button close lands here
                            // too: the master consent is DENIED then, and every gate also checks that,
                            // so a stored "on" is inert until the player grants the connection.
                            LIVESTREAM_DRAFT.commit(picked, livestream);
                            DEV_CHAT_DRAFT.commit(picked, devChat);
                            PUBLIC_POSTS_DRAFT.commit(picked, publicPosts);
                            // Which tier players actually choose, and how that moves when the card is
                            // shown again. Fires on every exit path, because the card records the answer
                            // on every exit path — including Esc, where consent lands DENIED and the
                            // event is dropped by the consent gate inside UiAnalytics anyway.
                            UiAnalytics.contentModeChosen(picked.isKid());
                        },
                        List.of(consentBullets(ContentMode.ADULT), consentBullets(ContentMode.KID)),
                        tr("gui.dungeontrain.consent.confirm"));
            }
            // Kid mode: this player's chat never reaches Discord, tag or no tag. The mode is a CLIENT
            // config, so the server reads it from the per-player mirror the client syncs on login —
            // which fails safe to KID for a player it has never heard from. This is the outbound half
            // of "cannot chat with the dev"; DevMessageConsent.onDevMessage is the inbound half.
            @Override public boolean relayGameChatFor(UUID playerId) {
                MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
                if (server == null) return true; // no server context to judge from — leave DP's default
                ServerPlayer player = server.getPlayerList().getPlayer(playerId);
                if (player == null) return true; // not a player we can resolve — not ours to veto
                return !ContentModeMirror.isKid(player);
            }
            // Append a one-time world-info block (DT version + train regeneration data + installed-mods
            // list) under the first player-join message in each world, into the joining player's Discord
            // thread. WorldJoinReport gates it to once per world and is no-throw, so a hiccup can't disrupt
            // the join. Useful for reproducing/debugging a player's run (the train is seed-deterministic).
            @Override public String joinMessageSuffix(UUID playerId, String playerName) {
                // Fire the structured world-info telemetry POST (populates the data explorer's Mods/Seeds
                // cards) as a no-throw side effect on every join, then return the once-per-world Discord
                // suffix. WorldInfoReporter reports per join (no one-shot); the relay dedupes identical records.
                WorldInfoReporter.report(playerId, playerName);
                // Learn the newest release now, so a feedback answer later in the session can say
                // whether this build is current (see SurveyTag).
                LatestReleaseCache.refreshIfStale();
                return WorldJoinReport.suffixFor(playerId, playerName);
            }
            // Append a Dungeon-Train game-state line below each advancement announcement (its own line,
            // outside the embed): the carriage # the player earned it in + their difficulty level — the
            // same values the in-game HUD shows. Computed on the server thread via the compat helper.
            @Override public String advancementMessageSuffix(UUID playerId, String advancementId) {
                return DiscordAdvancementSuffix.forPlayer(playerId);
            }
            // Award "The Great Beyond" when a player finishes the death-screen feedback survey.
            // DP fires this on the server thread once the player has answered every outstanding
            // question; SurveyAdvancement resolves the player and grants it directly (no-throw).
            @Override public void onSurveyCompleted(UUID playerId, String playerName) {
                SurveyAdvancement.onSurveyCompleted(playerId);
            }
            // No ping on submitted feedback-survey answers — the dedicated survey-results channel
            // copy (surveyResultsCopyEnabled below) already surfaces every answer for browsing,
            // so an @-mention per answer is redundant noise. Matches DP's un-overridden default.
            @Override public List<String> surveyPingUserIds() {
                return List.of();
            }
            // Also drop a COPY of every survey answer into a dedicated, flat survey-results channel
            // (on top of the per-player thread), so feedback is browsable in one place. The copy is the
            // same embed plus a jump-link back to the threaded original. On a main build it routes to the
            // survey-results cap; on a dev build the override is null so the copy lands in the dev channel
            // (preview parity). The guild id (needed for the link) follows the same dev-vs-live split.
            @Override public boolean surveyResultsCopyEnabled() { return true; }
            @Override public String surveyResultsWebhookUrl() { return surveyResultsWebhookOverride(); }
            @Override public String surveyResultsLinkGuildId() { return linkGuildIdForBranch(VersionInfo.BRANCH); }
            // Stamp the DT version on genuine survey answers (bug / feedback / improvement) and their
            // results copy as the embed footer — Discord's smallest text. Notices stay unstamped.
            @Override public String surveyEmbedFooter() { return "DT " + VersionInfo.VERSION; }
            // The per-answer form DP actually calls: the same version, led by a dot for how current
            // that build is, then who is answering — their language, how modded the game is, how
            // many games they have played — and how many times they have now answered this question.
            // A bug answer that uploads logs ends with its report id (SurveyAnswerReportId).
            // Server thread, behind DP's network-consent gate.
            @Override public String surveyEmbedFooter(UUID playerId, String clientLanguage, int timesAnswered) {
                LatestReleaseCache.refreshIfStale();
                return games.brennan.dungeontrain.discord.SurveyAnswerReportId.appendTo(
                        SurveyTag.forPlayer(playerId, clientLanguage, timesAnswered));
            }
        });

        // One-line dev-vs-live routing signal at startup: states which Discord channel this build
        // reports to (the cap itself is non-secret). Complements DP 0.29.0's "routing" log.
        LOGGER.info("Dungeon Train Discord relay -> {} (build branch '{}')",
                isDevBuild() ? "DEV channel" : "LIVE community feed", VersionInfo.BRANCH);

        // Mobs never leave a ragdoll corpse: Sable: Ragdolls 0.8.x ragdolls every mob a player kills.
        // Its own cancellable MobRagdollStartEvent gates each mob launch; player ragdolls skip it.
        if (ModList.get().isLoaded(RagdollBridge.MOD_ID)) {
            try {
                RagdollMobCorpseBlocker.install();
            } catch (Throwable t) {
                LOGGER.warn("Sable: Ragdolls present but its mob ragdoll event is unavailable ({}); "
                        + "mob ragdolls are left as the mod ships them.", t.toString());
            }
        }

        // Void Totem (Dungeon Totems, jarJar'd) lands its save on the nearest front pad of the
        // train instead of the player's last safe ground, which on a moving train is empty air.
        if (ModList.get().isLoaded("dungeontotems")) {
            try {
                DungeonTotemsBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("Dungeon Totems present but its rescue seam is unavailable ({}); "
                        + "Void Totems will land on last safe ground.", t.toString());
            }
        }

        // Player mobs use Dungeon Totems: PlayerMob keeps the best one in its offhand by DT's tiers,
        // Dungeon Totems saves and curses it. Needs PlayerMob's totem seam and Dungeon Totems' mob API.
        if (ModList.get().isLoaded("dungeontotems") && ModList.get().isLoaded("playermob")) {
            try {
                PlayerMobTotemBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("Player mob totem seams unavailable ({}); player mobs keep only the vanilla "
                        + "totem's rules.", t.toString());
            }
        }

        // Zombified (Dungeon Totems) locks the main inventory; lock the bundled Edible Backpacks
        // backpack with it: no clicks in or out, no pickups into it, and greyed out like the pack.
        if (ModList.get().isLoaded("dungeontotems") && ModList.get().isLoaded("ediblebackpacks")) {
            try {
                ZombifiedBackpackLockBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("Zombified backpack lock unavailable ({}); the backpack stays usable while "
                        + "Zombified.", t.toString());
            }
            try {
                ZombifiedBackpackLockBridge.installWeaknessException();
            } catch (Throwable t) {
                LOGGER.warn("Zombified Weakness exception unavailable ({}); Weakness items stay locked in the "
                        + "backpack.", t.toString());
            }
        }

        // Befriend advancements (A Silent Friend / Friends) observe PlayerMob
        // item gifts. PlayerMob's feeling-tiered gift rewrite removed the
        // giveItemTo method the old mixins hooked, so subscribe to its
        // PlayerMobSocialHooks seam instead (mob->player via tossGift,
        // player->mob via creditGift). Guarded: only when playermob is loaded,
        // and tolerant of a playermob build that predates the seam (e.g. the
        // bundled published version) — then the install no-ops and these
        // advancements simply won't fire, rather than crashing mod load.
        if (ModList.get().isLoaded("playermob")) {
            try {
                PlayerMobSocialBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("PlayerMob present but social-gift seam unavailable ({}); "
                        + "befriend advancements disabled.", t.toString());
            }
            // Remote-echo encounter stories subscribe to PlayerMob's echo-spawn seam
            // (PlayerMobSpawnHooks, playermob 0.46.0+). Independent try so a build predating
            // the seam (e.g. an older bundled version) degrades to "no encounter stories"
            // rather than disabling the gift bridge above too.
            // Cameras: a PlayerMob picks one up only as a gift from a player it will photograph
            // (PlayerMobPickupHooks floor-gift want, playermob 0.107.0+), then photographs them
            // (reached through the social bridge above).
            try {
                PlayerMobCameraBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("PlayerMob present but pickup seam unavailable ({}); "
                        + "PlayerMobs ignore cameras.", t.toString());
            }
            try {
                PlayerMobSpawnBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("PlayerMob present but echo-spawn seam unavailable ({}); "
                        + "remote-echo encounter stories disabled.", t.toString());
            }
            // Flagged items in echoes: never gifted, traded or dropped by a living echo, and released
            // at most once on an echo's death (PlayerMobItemReleaseHooks, playermob 0.145.0+).
            try {
                games.brennan.dungeontrain.compat.PlayerMobItemReleaseBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("PlayerMob present but item-release seam unavailable ({}); "
                        + "flagged items never drop from PlayerMobs.", t.toString());
            }
            // Tribute rooms: PlayerMobs leave the room's chests alone (PlayerMobContainerHooks,
            // playermob 0.146.0+). Independent try so an older build just keeps raiding.
            try {
                games.brennan.dungeontrain.compat.PlayerMobTributeChestBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("PlayerMob present but container veto seam unavailable ({}); "
                        + "PlayerMobs may raid tribute room chests.", t.toString());
            }
            // Free Play provenance: tag each captured life with the dier's Free Play state and, at
            // spawn, reincarnate a life only for a player whose Free Play state matches — so Free
            // Play ("creative") echoes stay quarantined to Free Play runs and legit to legit (dev
            // builds see all). Rides PlayerMob's FreePlayQuery seam. Independent try so a build
            // predating the seam degrades to "no matching (every echo spawns)" rather than
            // disabling the bridges above.
            try {
                FreePlayBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("PlayerMob present but Free Play seam unavailable ({}); "
                        + "reincarnation echoes will not be provenance-matched.", t.toString());
            }
            // End Crystal rigs: a PlayerMob riding a carriage builds its bunker on the carriage
            // (RigSurfaces seam, playermob 0.117.0+), so the rig rides with the train. Independent
            // try: an older build keeps world-space rigs, which never start on a moving carriage.
            try {
                PlayerMobRigSurfaceBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("PlayerMob present but rig-surface seam unavailable ({}); "
                        + "PlayerMobs cannot rig End Crystals on carriages.", t.toString());
            }
            // Carriage lookups: PlayerMob's "which carriage is this mob on?" (several per echo per
            // tick) answered from DT's per-tick carriage index instead of a walk over every carriage
            // (installCarriageLocator seam, playermob 0.132.0+). An older build keeps its own walk.
            try {
                PlayerMobCarriageLocatorBridge.install();
            } catch (Throwable t) {
                LOGGER.info("PlayerMob predates the carriage-locator seam ({}); it walks the carriages itself.",
                        t.toString());
            }
            // Wild-spawn items: standalone PlayerMob gives a natural spawn items at the nearest
            // player's gear tier (NaturalSpawnGear, playermob 0.123.0+). DT gears PlayerMobs by
            // difficulty itself, so switch it off. A build predating the seam has no such items.
            try {
                PlayerMobNaturalGearBridge.install();
            } catch (Throwable t) {
                LOGGER.info("PlayerMob predates the wild-spawn items seam ({}); nothing to turn off.",
                        t.toString());
            }
        }

        // Lock a Free Play (cheated) run's Ender Chest onto the creative slot via
        // EnderChestPersistence's slot-key provider seam, so cheated items can't
        // reach the player's legit chest. ECP is always bundled (jarJar), but
        // tolerate a build predating the seam (0.1.0): degrade to "no lock".
        if (ModList.get().isLoaded("enderchestpersistence")) {
            try {
                EnderChestLockBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("EnderChestPersistence present but slot-lock seam unavailable ({}); "
                        + "Free Play Ender Chest lock disabled.", t.toString());
            }
        }

        // Price DT-relevant items in Trade Everything's villager "Trade Anything"
        // slot (narrative books, ominous banners, armor trim templates, potions, edible
        // backpacks). TE is bundled
        // (jarJar), but tolerate a build predating the valuation API: degrade to
        // default valuation.
        if (ModList.get().isLoaded("tradeeverything")) {
            try {
                TradeEverythingBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("TradeEverything present but valuation API unavailable ({}); "
                        + "default trade values apply.", t.toString());
            }
        }

        // Feed relayed Discord messages from the dev into the remote-echo chat privacy guard and the
        // in-game dev-message consent flow via DiscordPresence's inbound-message seams
        // (InboundDiscordHooks 0.41.0+, DiscordCommandHooks 0.43.0+ — see DiscordInboundBridge).
        // Tolerate a DP build predating either seam: degrade to whichever guard is still available.
        if (ModList.get().isLoaded("discordpresence")) {
            try {
                DiscordInboundBridge.install();
            } catch (Throwable t) {
                LOGGER.warn("DiscordPresence present but inbound-message seam unavailable ({}); "
                        + "echo-story dev-chat guard falls back to @-mention only.", t.toString());
            }
        }
    }

    /**
     * Which revision of the consent card's ASK this build represents. Bumping it re-shows the card once
     * to every player who has already consented, after they download the build that carries the bump —
     * the terms-of-service pattern. Deliberately hand-managed and unrelated to {@code mod_version}:
     * every commit bumps that, and re-asking on every patch would train players to click through.
     *
     * <p>1 — first version to carry the Adult / Kid content-mode question.</p>
     */
    // 2: the card gained the Livestreaming line (and the Developer chat switch), so everyone who
    // answered version 1 sees it once more and gets the Livestreaming default for their mode.
    // 3: the card gained the Public posts switch (photos and deaths on Discord and the socials) and
    // moved to two columns, so everyone sees it once more and gets the Public posts default for their mode.
    private static final int CONSENT_VERSION = 3;

    /**
     * The card's two switches, held across one showing. Discord Presence reports a click the moment
     * it happens, every switch's final state at close, then the chosen mode; {@link ConsentDraft} turns
     * that into "the confirmed mode's last report, else its start value". One instance each — the card
     * is modal.
     */
    private static final ConsentDraft LIVESTREAM_DRAFT = new ConsentDraft(value -> {
        LiveFeedClientConfig.setStreamingEnabled(value);
        ContentModeSyncClient.syncNow(); // the server's loot gate reads it with the content mode
    });
    private static final ConsentDraft DEV_CHAT_DRAFT = new ConsentDraft(value -> {
        ClientDisplayConfig.setDevChatEnabled(value);
        DevMessageConsentClient.resync();
    });
    private static final ConsentDraft PUBLIC_POSTS_DRAFT = new ConsentDraft(value -> {
        ClientDisplayConfig.setPublicPosts(value);
        ContentModeSyncClient.syncNow(); // the server's Discord gates read it with the content mode
        PublicPostsRelay.syncNow();
    });

    /**
     * True while the consent card is open because the player reopened it from Options (the Content
     * row), not because it is a first launch or a {@link #CONSENT_VERSION} re-ask. A reopen starts the
     * switches at the player's current settings; the other two start them at the mode's defaults.
     * Cleared when the card reports its answer. Client-only state; the card is modal.
     */
    private static volatile boolean consentCardReopened;

    /** The Options Content row is about to open the consent card over itself. */
    public static void markConsentCardReopened() {
        consentCardReopened = true;
    }

    /** The player backed out of a reopened card: its next showing decides afresh where the switches start. */
    public static void clearConsentCardReopened() {
        consentCardReopened = false;
    }

    /**
     * The card is about to be asked again of a player who had answered {@code answeredVersion} of it, so their
     * switches start where they left them. An older answer never covered every switch: those start at the defaults.
     */
    public static void openConsentCardOnOwnChoices(int answeredVersion) {
        if (answeredVersion >= CONSENT_VERSION) consentCardReopened = true;
    }

    /** Where the card's Livestreaming switch starts (and lands, if untouched) for {@code shown}. */
    private static boolean livestreamStart(ContentMode shown) {
        return switchStart(consentCardReopened, shown, ClientDisplayConfig.getContentMode(),
                LiveFeedClientConfig.streamingEnabled(), livestreamDefault(shown));
    }

    /** Where the card's Developer chat switch starts (and lands, if untouched) for {@code shown}. */
    private static boolean devChatStart(ContentMode shown) {
        return switchStart(consentCardReopened, shown, ClientDisplayConfig.getContentMode(),
                ClientDisplayConfig.isDevChatEnabled(), devChatDefault(shown));
    }

    /** Where the card's Public posts switch starts (and lands, if untouched) for {@code shown}. */
    private static boolean publicPostsStart(ContentMode shown) {
        return switchStart(consentCardReopened, shown, ClientDisplayConfig.getContentMode(),
                ClientDisplayConfig.isPublicPosts(), publicPostsDefault(shown));
    }

    /**
     * A consent-card switch's starting value. Reopened from Options on the mode the player is already
     * in, it shows what they have now; on the other mode, or on a first launch or re-ask, it shows that
     * mode's default — picking a different mode is a fresh choice. Pure, for the tests.
     */
    static boolean switchStart(boolean reopened, ContentMode shown, ContentMode current,
                               boolean stored, boolean modeDefault) {
        return reopened && shown == current ? stored : modeDefault;
    }

    /** Livestreaming default per mode: on for Adult, off for Kid. */
    static boolean livestreamDefault(ContentMode mode) {
        return !mode.isKid();
    }

    /** Developer chat default per mode: on for Adult; Kid has no switch and is always off. */
    static boolean devChatDefault(ContentMode mode) {
        return !mode.isKid();
    }

    /** Public posts default per mode: on for Adult, off for Kid. */
    static boolean publicPostsDefault(ContentMode mode) {
        return !mode.isKid();
    }

    /** A localized string for the consent card — DP takes raw Strings, not Components, on these seams. */
    private static String tr(String key) {
        return Component.translatable(key).getString();
    }

    /**
     * The consent card's bullet list for one content mode. Discord Presence lays the card out in two
     * columns, the first half of this list on the left and the rest on the right, so the order is the
     * layout: the four lines that never change on the left (player content, telemetry, reincarnations,
     * and the soul joke), the three switches on the right (livestreaming, developer chat, public posts).
     * Both modes list the same seven things in the same places so the eye tracks what flips. Every hover
     * is one line, so the card fits a small window.
     *
     * <p>Player content stays on for both modes but narrows to the AI-reviewed kid-safe subset. Developer
     * chat is the one real capability Kid mode removes. Livestreaming and Public posts are switches in
     * both modes, on for adults and off for kids by default. Telemetry and reincarnations are on either
     * way — reincarnations deliberately so: an echo carries another player's name and skin, and a skin is
     * an image that nothing in the moderation pipeline can review, so it is not part of the choice.</p>
     */
    private static List<ConsentBullet> consentBullets(ContentMode mode) {
        boolean kid = mode.isKid();
        // Rebuilt on every card re-init (a pill click included), so nothing is reset here: each switch
        // reports under its own mode and ConsentDraft keeps only the confirmed mode's last report.
        return List.of(
                new ConsentBullet(
                        tr(kid ? "gui.dungeontrain.consent.content.kid" : "gui.dungeontrain.consent.content.adult"),
                        true,
                        tr(kid ? "gui.dungeontrain.consent.content.kid.tip" : "gui.dungeontrain.consent.content.adult.tip")),
                new ConsentBullet(
                        tr("gui.dungeontrain.consent.telemetry"), true,
                        tr("gui.dungeontrain.consent.telemetry.tip")),
                new ConsentBullet(
                        tr("gui.dungeontrain.consent.reincarnations"), true,
                        tr(kid ? "gui.dungeontrain.consent.reincarnations.kid.tip"
                               : "gui.dungeontrain.consent.reincarnations.adult.tip")),
                // The soul line is the one whose marker flips the "wrong" way — off for adults, on for
                // kids — which is the joke. Its hovers carry it, in the developer's own first person.
                new ConsentBullet(
                        tr("gui.dungeontrain.consent.harvest_soul"), kid,
                        tr(kid ? "gui.dungeontrain.consent.harvest_soul.kid.tip"
                               : "gui.dungeontrain.consent.harvest_soul.adult.tip")),
                // Livestreaming: a switch in both modes, on for adults and off for kids by default. The
                // Kid hover says what a stream shares only once the switch is on; off, it just says so.
                kid
                        ? ConsentBullet.toggle(
                                tr("gui.dungeontrain.consent.livestream"), livestreamStart(mode),
                                tr("gui.dungeontrain.consent.livestream.kid.tip"),
                                tr("gui.dungeontrain.consent.livestream.kid.tip_off"),
                                v -> LIVESTREAM_DRAFT.touch(mode, v))
                        : ConsentBullet.toggle(
                                tr("gui.dungeontrain.consent.livestream"), livestreamStart(mode),
                                tr("gui.dungeontrain.consent.livestream.adult.tip"),
                                v -> LIVESTREAM_DRAFT.touch(mode, v)),
                // Developer chat: a switch for adults; for kids a fixed off line, because the Kid block
                // (RelayChatClient.canConnect, ContentModeMirror) is a safety rule, not a preference.
                kid
                        ? new ConsentBullet(
                                tr("gui.dungeontrain.consent.dev_chat"), false,
                                tr("gui.dungeontrain.consent.dev_chat.kid.tip"))
                        : ConsentBullet.toggle(
                                tr("gui.dungeontrain.consent.dev_chat"), devChatStart(mode),
                                tr("gui.dungeontrain.consent.dev_chat.adult.tip"),
                                v -> DEV_CHAT_DRAFT.touch(mode, v)),
                // Public posts: photos and deaths on Discord and the socials. On for adults, off for kids.
                kid
                        ? ConsentBullet.toggle(
                                tr("gui.dungeontrain.consent.public_posts"), publicPostsStart(mode),
                                tr("gui.dungeontrain.consent.public_posts.tip"),
                                tr("gui.dungeontrain.consent.livestream.kid.tip_off"),
                                v -> PUBLIC_POSTS_DRAFT.touch(mode, v))
                        : ConsentBullet.toggle(
                                tr("gui.dungeontrain.consent.public_posts"), publicPostsStart(mode),
                                tr("gui.dungeontrain.consent.public_posts.tip"),
                                v -> PUBLIC_POSTS_DRAFT.touch(mode, v)));
    }
}
