package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.discord.DiscordService;
import games.brennan.dungeontrain.archivebot.archive.ArchiveBotBookEvents;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.AdvancementAwards;
import games.brennan.dungeontrain.advancement.AdvancementVouch;
import games.brennan.dungeontrain.advancement.EmeraldAdvancements;
import games.brennan.dungeontrain.advancement.GlobalLivestreamStats;
import games.brennan.dungeontrain.advancement.AdvancementRevocations;
import games.brennan.dungeontrain.advancement.KeptAdvancements;
import games.brennan.dungeontrain.advancement.TotemJourneyAdvancements;
import games.brennan.dungeontrain.advancement.BurritoClock;
import games.brennan.dungeontrain.advancement.CompletionistAdvancement;
import games.brennan.dungeontrain.advancement.DeferredCapstoneGrants;
import games.brennan.dungeontrain.advancement.StartAgainAdvancement;
import games.brennan.dungeontrain.advancement.GlobalBiomeProgress;
import games.brennan.dungeontrain.advancement.GlobalRandomBookProgress;
import games.brennan.dungeontrain.advancement.TenBurritosAdvancement;
import games.brennan.dungeontrain.advancement.TerraOmnia;
import games.brennan.dungeontrain.advancement.TerraOmniaMigration;
import games.brennan.dungeontrain.advancement.TabGateways;
import games.brennan.dungeontrain.advancement.TabCompleteAdvancements;
import games.brennan.dungeontrain.advancement.FarStartAdvancement;
import games.brennan.dungeontrain.advancement.FirstEverAdvancements;
import games.brennan.dungeontrain.advancement.GlobalAchievementStore;
import games.brennan.dungeontrain.advancement.GlobalCriteriaProgress;
import games.brennan.dungeontrain.advancement.GlobalBookBurnStats;
import games.brennan.dungeontrain.advancement.GlobalNarrativeProgress;
import games.brennan.dungeontrain.advancement.GlobalPlayerStats;
import games.brennan.dungeontrain.advancement.LeatherOverDiamondAdvancement;
import games.brennan.dungeontrain.advancement.AdvancementProfiles;
import games.brennan.dungeontrain.advancement.AllAtOnceAdvancement;
import games.brennan.dungeontrain.advancement.LifeChallengeAdvancements;
import games.brennan.dungeontrain.advancement.LifeDisqualification;
import games.brennan.dungeontrain.advancement.NothingButBooksAdvancement;
import games.brennan.dungeontrain.advancement.PacifistAdvancement;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.discord.MilestoneAdvancementReporter;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import games.brennan.dungeontrain.advancement.TotemReveal;
import games.brennan.dungeontrain.advancement.requirement.AdvancementRequirements;
import games.brennan.dungeontrain.compat.photo.PhotoAdvancementEvents;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.narrative.NarrativeProgress;
import games.brennan.dungeontrain.narrative.NarrativeProgressData;
import games.brennan.dungeontrain.narrative.PlayerPlayedMarker;
import games.brennan.dungeontrain.narrative.RandomBookFile;
import games.brennan.dungeontrain.narrative.RandomBookRegistry;
import games.brennan.dungeontrain.narrative.StartingBookContext;
import games.brennan.dungeontrain.narrative.StartingBookFactory;
import games.brennan.dungeontrain.narrative.StartingBookRegistry;
import games.brennan.dungeontrain.narrative.StoryFile;
import games.brennan.dungeontrain.narrative.StoryRegistry;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.RiddenBiomesPacket;
import games.brennan.dungeontrain.player.PlayerRunState;
import games.brennan.dungeontrain.portal.PortalTripTracker;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerAdvancementManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.Container;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Wires the mod's custom criterion triggers ({@link ModAdvancementTriggers})
 * to gameplay signals, and bridges per-world vanilla advancement state to
 * the cross-world {@link GlobalAchievementStore} sidecar.
 *
 * <p>Hooks:
 * <ul>
 *   <li>{@link PlayerInteractEvent.RightClickBlock} (chest/trapped/barrel with loot in it, or
 *       one already in the streak) → update {@link PlayerRunState#uniqueChests}, fire
 *       {@link ModAdvancementTriggers#UNIQUE_CHESTS_OPENED}.</li>
 *   <li>{@link PlayerInteractEvent.RightClickBlock} (chest/barrel) → break the
 *       "no container opened" streak by stamping
 *       {@link ModDataAttachments#CARTS_AT_LAST_CONTAINER_OPEN}; (ender chest) →
 *       set {@link ModDataAttachments#OPENED_ENDER_CHEST_THIS_LIFE}, as the Dungeon Chest, Tribute Chest
 *       and tribute vault do through {@link #markStashOpened}.</li>
 *   <li>{@link BlockEvent.BreakEvent} → stamp
 *       {@link ModDataAttachments#CARTS_AT_LAST_BLOCK_BREAK} for any block, and for a
 *       broken chest/barrel break the "no container opened" streak exactly as an
 *       open does — mining a container spills the same loot.</li>
 *   <li>{@link LivingDeathEvent} → grant {@code contained_loop} for a life of
 *       1000+ carriages that never opened an ender chest or another stash.</li>
 *   <li>{@link PlayerEvent.PlayerRespawnEvent} → reset
 *       {@link PlayerRunState} (both streak set and cart counter), plus the
 *       per-life container/ender-chest markers.</li>
 *   <li>{@link PlayerEvent.PlayerLoggedInEvent} → grant the multiplayer-join
 *       advancement when applicable, absorb this world's already-earned
 *       advancements into the sidecar, then read the sidecar and replay any
 *       previously-earned advancements onto this world's
 *       {@code PlayerAdvancements}.</li>
 *   <li>{@link AdvancementEvent.AdvancementEarnEvent} → append any granted
 *       GUI-visible advancement (vanilla, Dungeon Train, or other mod) to the
 *       sidecar so it survives world deletion; the hidden recipe tree is
 *       excluded (see {@link AdvancementProfiles#shouldPersist}).</li>
 * </ul>
 *
 * <p>Static notify methods are called by other event classes:
 * <ul>
 *   <li>{@link #notifyCartAdvance(ServerPlayer, int)} — called from
 *       {@link BoardingProgressEvents} on the leader's per-tick advance.</li>
 *   <li>{@link #notifyStoryProgress(ServerPlayer)} — called from
 *       {@link games.brennan.dungeontrain.narrative.NarrativeBookEvents}
 *       after every story / random-book read.</li>
 * </ul>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class AchievementEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Per-player debounce for {@link PlayerInteractEvent.RightClickBlock}:
     * RightClickBlock can fire multiple times for a single user action
     * (server + client roundtrip, off-hand pass) — within this many ticks
     * we treat a click on the same block as a duplicate of the previous.
     */
    private static final int CHEST_CLICK_DEBOUNCE_TICKS = 10;

    // The milestone thresholds below are the jar's historical values, kept as FALLBACKS: the
    // number in force is the advancement JSON's `threshold` (relay override applied), read through
    // AdvancementRequirements so a rebalance needs no build. The ids are the advancements that
    // carry them.
    /** Carriages travelled since the last chest/barrel open for "Not My Chest". */
    private static final int NO_CONTAINER_CARTS_TIER_1 = 100;
    /** Carriages travelled since the last chest/barrel open for "Still Not My Chest". */
    private static final int NO_CONTAINER_CARTS_TIER_2 = 1000;
    /** Carriages travelled since the last block broken for "Look, Don't Touch". */
    private static final int NO_BREAK_CARTS_TIER_1 = 100;
    /** Carriages travelled since the last block broken for "Museum Rules". */
    private static final int NO_BREAK_CARTS_TIER_2 = 1000;
    /** Carriages that must be exceeded in one life for "Contained Loop". */
    private static final int CONTAINED_LOOP_CARTS = 1000;

    private static final ResourceLocation NO_CONTAINER_100_ID = dtAdvancement("no_container_100");
    private static final ResourceLocation NO_CONTAINER_1000_ID = dtAdvancement("no_container_1000");
    private static final ResourceLocation NO_BREAK_100_ID = dtAdvancement("no_break_100");
    private static final ResourceLocation NO_BREAK_1000_ID = dtAdvancement("no_break_1000");
    private static final ResourceLocation CONTAINED_LOOP_ID = dtAdvancement("contained_loop");

    private static ResourceLocation dtAdvancement(String name) {
        return ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "dungeon_train/" + name);
    }

    /** Per-player last-right-clicked chest pos + tick, for debouncing only. */
    private static final Map<UUID, BlockPos> LAST_CHEST_POS = new HashMap<>();
    private static final Map<UUID, Long> LAST_CHEST_TICK = new HashMap<>();

    private AchievementEvents() {}

    // ---------------- Chest opens ----------------

    /**
     * The loot containers the "no chest or barrel" streak is about.
     *
     * <p>{@link ChestBlock} covers both regular and trapped chests (in vanilla 1.21.1
     * {@code TrappedChestBlock extends ChestBlock}). {@link EnderChestBlock} does NOT extend it and
     * is deliberately out — an ender chest is the player's own, and only disqualifies "Contained
     * Loop". Decorated pots are out too: vases have always been fair game for this streak.
     * The {@link DungeonChestBlock} is in: opening one counts as opening a chest, even though it
     * holds the player's own gear (it never feeds the unique-chest streak, having no world loot).</p>
     *
     * <p>Shared by the open path ({@link #onRightClickBlock}) and the break path
     * ({@link #onBlockBreak}) so the two can never drift apart on what counts as loot.</p>
     */
    static boolean isLootContainer(Block block) {
        return block instanceof ChestBlock || block instanceof BarrelBlock || block instanceof DungeonChestBlock;
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = event.getPos();
        BlockState state = event.getLevel().getBlockState(pos);
        Block block = state.getBlock();
        // Ender chests are their own thing: they never break the no-container
        // streak (that one is about train loot), they only disqualify this life
        // from "Contained Loop". Handled before the chest/barrel gate below,
        // which EnderChestBlock does not match.
        if (block instanceof EnderChestBlock) {
            if (player.isShiftKeyDown() && event.getItemStack().getItem() instanceof BlockItem) return;
            markStashOpened(player);
            return;
        }
        if (!isLootContainer(block)) return;
        // Skip the "sneaking-with-block-to-place" case so adjacent placements
        // don't get counted as chest opens.
        if (player.isShiftKeyDown() && event.getItemStack().getItem() instanceof BlockItem) return;
        // A Dungeon Chest only opens where perks are on (DungeonChestBlock#useWithoutItem); a click
        // that opens nothing is not a chest open.
        if (block instanceof DungeonChestBlock && (!PerksGate.isOn(player) || player.isSpectator())) return;
        // Debounce duplicate-fire on the same pos within a short window.
        UUID uuid = player.getUUID();
        long tick = event.getLevel().getGameTime();
        BlockPos lastPos = LAST_CHEST_POS.get(uuid);
        Long lastTick = LAST_CHEST_TICK.get(uuid);
        if (pos.equals(lastPos) && lastTick != null && tick - lastTick < CHEST_CLICK_DEBOUNCE_TICKS) return;
        LAST_CHEST_POS.put(uuid, pos.immutable());
        LAST_CHEST_TICK.put(uuid, tick);

        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        // Flat per-open counter for the death-screen summary — increments on
        // every (debounced) chest/barrel open, including repeats of the same
        // position — AND ends the chest-free streak. Decorated-pot breaks feed
        // the counter from RunStatsEvents.onPotBreak but leave the streak alone,
        // which is the rule the advancement below has always used.
        int step = games.brennan.dungeontrain.nap.NapGateData.step(player);
        run.openedLootContainer(step);
        AllAtOnceAdvancement.markLost(player);
        // Break the "no chest or barrel" streak: the next milestone is measured
        // from this carriage reading onward. Decorated pots never reach here —
        // vases are allowed (their breaks feed containersOpened from RunStatsEvents).
        resetContainerStreak(player, run);
        // "Respect The Rules" only counts chests with loot in them: an empty chest that is not
        // already in the streak is ignored outright. One already counted still resets the streak
        // when reopened, emptied or not.
        if (!run.uniqueChests().contains(pos) && !hasLoot(event.getLevel(), pos, state)) return;
        if (step < 0) {
            // Behind a nap point: a re-rolled chest takes one off the streak instead of adding one.
            run.shrinkChestStreak();
            return;
        }
        boolean added = run.addChestPos(pos);
        if (!added) {
            // Streak broken — duplicate open. Reset and start fresh from this chest.
            run.clearChests();
            run.addChestPos(pos);
            LOGGER.debug("[DungeonTrain] Chest streak reset by duplicate open at {} (player {})",
                pos, player.getName().getString());
            LifeDisqualification.notifyStreakReset(player, LifeDisqualification.CHEST_STREAK);
        }
        ModAdvancementTriggers.UNIQUE_CHESTS_OPENED.get().trigger(player, run.chestStreak());
    }

    /**
     * {@code player} opened something their other lives fill or empty: an ender chest, a Dungeon Chest, a
     * Tribute Chest or a tribute vault. Rules out "Contained Loop" and the All at Once tiers for this life.
     * DT's own ones call it where they really open, so a refused click never counts.
     */
    public static void markStashOpened(ServerPlayer player) {
        AllAtOnceAdvancement.markLost(player);
        if (player.getData(ModDataAttachments.OPENED_ENDER_CHEST_THIS_LIFE.get())) return;
        player.setData(ModDataAttachments.OPENED_ENDER_CHEST_THIS_LIFE.get(), Boolean.TRUE);
        LifeDisqualification.notify(player, List.of(LifeDisqualification.CONTAINED_LOOP));
    }

    /**
     * Whether the chest/barrel at {@code pos} holds loot: items, or a loot table not yet rolled.
     * For a double chest the other half counts too, since the loot may sit in the half not clicked.
     */
    static boolean hasLoot(Level level, BlockPos pos, BlockState state) {
        if (hasLoot(level.getBlockEntity(pos))) return true;
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            return hasLoot(level.getBlockEntity(pos.relative(ChestBlock.getConnectedDirection(state))));
        }
        return false;
    }

    /**
     * The loot table is checked before {@link Container#isEmpty()} so a pending table is never
     * unpacked here, outside the opener's loot context.
     */
    static boolean hasLoot(BlockEntity be) {
        if (be instanceof RandomizableContainerBlockEntity randomizable && randomizable.getLootTable() != null) {
            return true;
        }
        return be instanceof Container container && !container.isEmpty();
    }

    // ---------------- Block breaks ----------------

    /**
     * Any block a player breaks ends the "no block broken" streak: the next milestone is
     * measured from this carriage reading onward. Deliberately unfiltered — decorated pots
     * count here, unlike the chest/barrel streak below where vases are fair game.
     *
     * <p>Breaking a chest or barrel additionally counts as <em>opening</em> it. Mining a container
     * spills the same loot on the floor, so leaving the break path out let a player empty every
     * carriage on the train and still take "Not My Chest" and the top of the {@code
     * carriages_no_chest} board. The break path therefore runs the same
     * {@link PlayerRunState#openedLootContainer()} + {@code CARTS_AT_LAST_CONTAINER_OPEN} pair the
     * right-click path does, which is what keeps the advancement and the leaderboard agreeing.</p>
     *
     * <p>Fires on the same {@link BlockEvent.BreakEvent} that {@code RunStatsEvents.onPotBreak}
     * uses, so a pot mined with a tool lands here too. A pot shattered from range by a
     * projectile never raises this event and so cannot break the streak — the same blind spot
     * the existing pot accounting has, and now the container streak's too: a chest destroyed with
     * no player attributed (an explosion, say) breaks neither streak.</p>
     */
    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled()) return;
        if (event.getLevel().isClientSide()) return;
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        // Any block — chests, barrels and vases included — ends "All at Once" for this life.
        AllAtOnceAdvancement.markLost(player);
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        // A streak worth telling a tracking player about is one that had actually got somewhere —
        // breaking a second block in the same carriage resets nothing they hadn't already lost.
        int travelled = effectiveTravelled(run);
        boolean hadBreakStreak = travelled > player.getData(ModDataAttachments.CARTS_AT_LAST_BLOCK_BREAK.get());
        player.setData(ModDataAttachments.CARTS_AT_LAST_BLOCK_BREAK.get(), travelled);
        if (hadBreakStreak) {
            LifeDisqualification.notifyStreakReset(player, LifeDisqualification.BREAK_STREAK);
        }

        // Broke a chest or barrel — that is an open. Ends the chest-free streak (advancement AND
        // leaderboard) and feeds the containers-opened tally. The unique-chest streak stays
        // right-click-only: smashing a chest is not "opening a distinct chest".
        if (!isLootContainer(event.getState().getBlock())) return;
        run.openedLootContainer(games.brennan.dungeontrain.nap.NapGateData.step(player));
        resetContainerStreak(player, run);
    }

    /**
     * Restart the chest-free streak at the current carriage reading, telling a tracking player
     * about it only when there was a streak to lose (the first open in a carriage after any
     * travel — not the second chest in the same carriage).
     */
    private static void resetContainerStreak(ServerPlayer player, PlayerRunState run) {
        int travelled = effectiveTravelled(run);
        boolean hadStreak = travelled > player.getData(ModDataAttachments.CARTS_AT_LAST_CONTAINER_OPEN.get());
        player.setData(ModDataAttachments.CARTS_AT_LAST_CONTAINER_OPEN.get(), travelled);
        if (hadStreak) {
            LifeDisqualification.notifyStreakReset(player, LifeDisqualification.CONTAINER_STREAK);
        }
    }

    // ---------------- Carriages-in-run ----------------

    /**
     * Called from {@link BoardingProgressEvents} every tick the leader player
     * advances along the train. Accepts signed {@code delta}: forward
     * (positive) and backward (negative). Owns the leader's
     * {@link PlayerRunState#travelledCarriageIndex} advance (via
     * {@link PlayerRunState#recordLeaderAdvance}) so every milestone below reads
     * the post-advance count.
     *
     * <p>{@link ModAdvancementTriggers#CARTS_IN_RUN} (tiers 100 / 1000 / 10000)
     * fires off {@code Math.abs(PlayerRunState.travelledCarriageIndex())} —
     * the same per-player counter that
     * {@link games.brennan.dungeontrain.event.MobDifficultyEvents} reads for
     * spawn-time tier (via {@code max(...)} across online players). The
     * on-screen difficulty progression and the achievement progression now
     * stay coherent: both reset on the player's death, both tick off the
     * same leader delta.</p>
     *
     * <p>{@link ModAdvancementTriggers#CARTS_BOTH_DIRECTIONS} ("The Long Way
     * Back") reads the highest and lowest signed {@code travelledCarriageIndex}
     * of this life ({@link ModDataAttachments#LONG_WAY_BACK_MAX_CARRIAGE} /
     * {@link ModDataAttachments#LONG_WAY_BACK_MIN_CARRIAGE}): reach carriage
     * +100 and carriage -100, in either order.</p>
     *
     * <p>{@link PacifistAdvancement} (100 / 250 / 1000 tiers) uses the same
     * travelled-carriage counter as {@code carts_100}, gated on
     * {@link PlayerRunState#harmedNobody()} — both reset
     * together on death, so a fresh life always has a clean shot at the chain.</p>
     */
    public static void notifyCartAdvance(ServerPlayer player, int delta) {
        if (delta == 0) return;
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        // Advance the travelled index BEFORE any milestone reads it, so a threshold is met
        // on the advance that reaches it — not one advance later.
        int travelled = run.recordLeaderAdvance(delta);
        // Carriage-distance milestones read the EFFECTIVE progress (raw travel + the
        // admin difficulty offset), so an admin-set difficulty is treated as genuine
        // progress here too. The forward/backward subtotals below stay on the real
        // signed movement — "The Long Way Back" is about actual back-and-forth travel.
        int effectiveTravelled = Math.abs(DifficultyProgression.effectiveTravelled(travelled));
        ModAdvancementTriggers.CARTS_IN_RUN.get()
            .trigger(player, effectiveTravelled);
        recordLongWayBackEnds(player, travelled);
        // "The Far Start" — same travelled-carriage counter as carts_100 but a
        // longer haul, reached while still carrying the (unread, unburned)
        // starting book. Gated cheaply, so the inventory scan only runs past the threshold.
        FarStartAdvancement.checkAndGrant(player, effectiveTravelled);
        // "Pacifist" chain — same travelled-carriage counter as carts_100 but
        // requires having harmed nobody this life at each threshold.
        PacifistAdvancement.checkAndGrant(player, effectiveTravelled, run.harmedNobody());
        // Apple / melon / naked challenges: same counter, each gated by its per-life flag.
        LifeChallengeAdvancements.checkAndGrant(player, effectiveTravelled);
        // "All at Once" / "The Challenge": the same counter with every one of those rules held at once.
        AllAtOnceAdvancement.checkAndGrant(player, effectiveTravelled);
        // "Not My Chest" / "Still Not My Chest" — carriages travelled since the
        // last chest/barrel open this life. The admin difficulty offset is in
        // both terms, so it cancels in the subtraction.
        int sinceContainer = effectiveTravelled
            - player.getData(ModDataAttachments.CARTS_AT_LAST_CONTAINER_OPEN.get());
        if (sinceContainer >= AdvancementRequirements.intValue(NO_CONTAINER_100_ID, NO_CONTAINER_CARTS_TIER_1)) {
            ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "no_container_100_carts");
        }
        if (sinceContainer >= AdvancementRequirements.intValue(NO_CONTAINER_1000_ID, NO_CONTAINER_CARTS_TIER_2)) {
            ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "no_container_1000_carts");
        }
        // "Look, Don't Touch" / "Museum Rules" — carriages travelled since the last
        // block broken this life. Same shape as the container streak above (the admin
        // difficulty offset is in both terms and cancels), but every block counts,
        // decorated pots included.
        int sinceBreak = effectiveTravelled
            - player.getData(ModDataAttachments.CARTS_AT_LAST_BLOCK_BREAK.get());
        if (sinceBreak >= AdvancementRequirements.intValue(NO_BREAK_100_ID, NO_BREAK_CARTS_TIER_1)) {
            ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "no_break_100_carts");
        }
        if (sinceBreak >= AdvancementRequirements.intValue(NO_BREAK_1000_ID, NO_BREAK_CARTS_TIER_2)) {
            ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "no_break_1000_carts");
        }
    }

    /**
     * The travelled-carriage reading the milestone advancements use: absolute
     * progress including the admin difficulty offset, exactly as
     * {@link #notifyCartAdvance} feeds {@link ModAdvancementTriggers#CARTS_IN_RUN}.
     */
    public static int effectiveTravelled(PlayerRunState run) {
        return Math.abs(DifficultyProgression.effectiveTravelled(run.travelledCarriageIndex()));
    }

    // ---------------- Contained Loop (death-granted) ----------------

    /**
     * "Contained Loop" — die having travelled more than
     * {@link #CONTAINED_LOOP_CARTS} carriages in this life without opening an
     * ender chest (or another stash, {@link #markStashOpened}) even once.
     * Granted at death because that is the moment the "whole life" claim becomes true: the ender-chest stash is the one store
     * that survives dying (EnderChestPersistence), so the achievement is about
     * having run the entire life self-contained.
     */
    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.getData(ModDataAttachments.OPENED_ENDER_CHEST_THIS_LIFE.get())) return;
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        if (effectiveTravelled(run) <= AdvancementRequirements.intValue(CONTAINED_LOOP_ID, CONTAINED_LOOP_CARTS)) return;
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "contained_loop");
    }

    // ---------------- Biome-diversity milestones ----------------

    /**
     * Called from {@link BoardingProgressEvents} when a boarded player's
     * distinct-biome count grows. {@code distinctBiomes} is the player's
     * single-life {@link games.brennan.dungeontrain.player.PlayerBiomeProgress#biomeCount()}.
     * Drives the exploration count tiers ("Far Afield", "Many Lands", "World
     * Without End"). Terra Omnia keeps its own, permanent list: {@link #recordLifetimeBiomes}.
     */
    public static void notifyBiomesVisited(ServerPlayer player, int distinctBiomes) {
        ModAdvancementTriggers.BIOMES_VISITED.get().trigger(player, distinctBiomes);
    }

    /**
     * Add {@code biomes} to the biomes {@code player} has ever ridden through ({@link GlobalBiomeProgress}),
     * which Terra Omnia asks to hold every biome. That list is kept for good: across deaths and worlds, and
     * nothing removes from it. A cheated run adds nothing, as with the other cross-world stats.
     */
    public static void recordLifetimeBiomes(ServerPlayer player, Set<ResourceLocation> biomes) {
        if (biomes.isEmpty() || RunIntegrity.isOffRecord(player)) return;
        if (!GlobalBiomeProgress.addAll(player.getUUID(), biomes)) return;
        checkTerraOmnia(player);
        syncRiddenBiomes(player);
    }

    /** Award Terra Omnia once {@code player}'s permanent list holds every biome. Re-firing an earned one is a no-op. */
    public static void checkTerraOmnia(ServerPlayer player) {
        Set<ResourceLocation> ridden = GlobalBiomeProgress.biomes(player.getUUID());
        if (TerraOmnia.isComplete(ridden, player.registryAccess().registryOrThrow(Registries.BIOME))) {
            ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, TerraOmnia.ACTION);
        }
    }

    /** Send {@code player} every biome they have ever ridden through, for Terra Omnia's checklist. */
    public static void syncRiddenBiomes(ServerPlayer player) {
        DungeonTrainNet.sendTo(player, new RiddenBiomesPacket(
            GlobalBiomeProgress.biomes(player.getUUID()).stream().map(ResourceLocation::toString).toList()));
    }

    // ---------------- Train-time milestones ----------------

    /**
     * Called from {@link BoardingProgressEvents} per-scan for every boarded
     * player. {@code totalTicks} is the player's cumulative
     * {@link games.brennan.dungeontrain.advancement.GlobalPlayerStats#trainTicks}
     * across all worlds and sessions.
     */
    public static void notifyTrainTime(ServerPlayer player, long totalTicks) {
        ModAdvancementTriggers.TRAIN_TIME.get().trigger(player, totalTicks);
    }

    /**
     * Called from {@link BoardingProgressEvents} per-scan for every boarded
     * player. {@code runTicks} is the player's single-life
     * {@link PlayerRunState#trainTimeTicks} (boarded-only, resets on death).
     * Drives the single-life time milestones ("One for the Road", "Marathon
     * Passenger"), the per-run twins of the cross-world train-time chain.
     */
    public static void notifyRunTrainTime(ServerPlayer player, long runTicks) {
        ModAdvancementTriggers.RUN_TRAIN_TIME.get().trigger(player, runTicks);
    }

    /**
     * Called from {@link BoardingProgressEvents} per-scan for every boarded
     * player. {@code runMeters} is the player's single-life
     * {@link PlayerRunState#distanceBlocks} (boarded-only, resets on death).
     * Drives the single-life distance milestones.
     */
    public static void notifyRunDistance(ServerPlayer player, double runMeters) {
        ModAdvancementTriggers.RUN_DISTANCE.get().trigger(player, runMeters);
        LiveCloseCallEvents.onProgress(player, runMeters);
    }

    /**
     * Called from {@link BoardingProgressEvents} per-scan for every boarded
     * player. {@code lifetimeMeters} is the player's cross-world
     * {@link GlobalPlayerStats#distanceBlocks(UUID)} accumulator. Drives the
     * lifetime distance milestones.
     */
    public static void notifyLifetimeDistance(ServerPlayer player, double lifetimeMeters) {
        ModAdvancementTriggers.LIFETIME_DISTANCE.get().trigger(player, lifetimeMeters);
    }

    // ---------------- Portal rooms ----------------

    /**
     * "Train inside a train?" — called from {@link BoardingProgressEvents} once a player has spent
     * {@link games.brennan.dungeontrain.portal.PortalTripTracker#DWELL_SCANS} consecutive scans in a
     * portal room's body rather than in one of its corridors.
     *
     * <p>Fired every scan from then on, not once: vanilla advancement dedupe makes the repeat free,
     * and the alternative — the caller keeping an "already granted" set — is a second place for the
     * grant to be wrong. Same reasoning as every other {@code gameplay_action} marker.</p>
     */
    public static void notifyEnteredPortalRoom(ServerPlayer player) {
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "entered_portal_room");
    }

    /**
     * "A new way out" — called from {@code PortalCarriageEvents} when a player leaves a portal room,
     * with how far the corridor they left by is from the one they came in through.
     *
     * <p>Gated here rather than at the call site so the threshold and the advancement that reads it
     * stay together; below it the call is simply a no-op.</p>
     */
    public static void notifyPortalExitDistance(ServerPlayer player, double metres) {
        if (!PortalTripTracker.isDistantExit(metres)) return;
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "distant_portal_exit");
    }

    /**
     * Called from {@link games.brennan.dungeontrain.narrative.NarrativeBookEvents}
     * after every random-book held-right-click. {@code totalReads} is the
     * player's cumulative {@link GlobalPlayerStats#randomBooksRead} across
     * all worlds and sessions. Re-reads count.
     */
    public static void notifyRandomBooksRead(ServerPlayer player, long totalReads) {
        ModAdvancementTriggers.RANDOM_BOOKS_READ.get().trigger(player, totalReads);
    }

    /**
     * Called from {@link games.brennan.dungeontrain.narrative.NarrativeBookEvents}
     * after every starting-book held-right-click. {@code totalReads} is the
     * player's cumulative {@link GlobalPlayerStats#startingBooksRead} across
     * all worlds and sessions. Re-reads count.
     */
    public static void notifyStartingBooksRead(ServerPlayer player, long totalReads) {
        ModAdvancementTriggers.STARTING_BOOKS_READ.get().trigger(player, totalReads);
    }

    /**
     * Called from {@link games.brennan.dungeontrain.event.StartingBookEvents#onEntityJoinLevel}
     * when a starting/random book burns without ever having been opened.
     * {@code totalBurned} is the player's cumulative
     * {@link GlobalBookBurnStats#booksBurnedUnread} across all worlds and sessions.
     */
    public static void notifyBooksBurnedUnread(ServerPlayer player, long totalBurned) {
        ModAdvancementTriggers.BOOKS_BURNED_UNREAD.get().trigger(player, totalBurned);
    }

    /**
     * Called from {@link games.brennan.dungeontrain.event.StartingBookEvents#onEntityJoinLevel}
     * when a leaderboard board burns. A board only becomes burnable once it has been held, so
     * this fires for a board the player actually carried away — one-shot, no threshold.
     */
    public static void notifyLeaderboardBookBurned(ServerPlayer player) {
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "burned_leaderboard_book");
    }

    /**
     * Called from {@link games.brennan.dungeontrain.event.StartingBookEvents#onEntityJoinLevel}
     * when a run-stat note — a page of the holder's own statistics — burns. Held-gated the same
     * way as the board above, and likewise one-shot.
     */
    public static void notifyStatBookBurned(ServerPlayer player) {
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "burned_stat_book");
    }

    // ---------------- Player encounters ----------------

    /**
     * Called from {@link games.brennan.dungeontrain.event.RunStatsEvents}'s
     * proximity scan when a player comes near a PlayerMob it has not yet seen
     * this run. {@code total} is the player's cumulative
     * {@link GlobalPlayerStats#playersEncountered} across all worlds and
     * sessions. Drives the "Strangers on a Train" milestone.
     */
    public static void notifyEncounter(ServerPlayer player, long total) {
        ModAdvancementTriggers.ENCOUNTERED_PLAYERS.get().trigger(player, total);
    }

    /**
     * Called from {@link games.brennan.dungeontrain.event.RunStatsEvents}'s
     * proximity scan when a player comes within ~4 blocks of another passenger
     * (a PlayerMob or another real player) while both are on the train. Drives
     * the "I'm Not Alone" advancement; vanilla dedupe keeps it to one grant.
     */
    public static void notifyProximityOnTrain(ServerPlayer player) {
        ModAdvancementTriggers.PROXIMITY_ON_TRAIN.get().trigger(player);
    }

    /**
     * Fired whenever a player reads a book of any kind — narrative (lectern or
     * held), random, starting, shared/community, or a plain player-written
     * written book. Drives "The Enchiridion" (read your first book). Routed
     * through the generic {@link ModAdvancementTriggers#GAMEPLAY_ACTION} marker
     * with action id {@code read_any_book}; vanilla award is idempotent so
     * re-reads are harmless.
     */
    public static void notifyBookRead(ServerPlayer player) {
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "read_any_book");
    }

    /**
     * Fired when a lectern read finishes a player-written narrative series — every letter it currently
     * has is read in this world. Drives "A Library In Motion". Routed through the generic
     * {@link ModAdvancementTriggers#GAMEPLAY_ACTION} marker with action id {@code finished_player_series};
     * vanilla award is idempotent so later finishes are harmless.
     */
    public static void notifyPlayerSeriesFinished(ServerPlayer player) {
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "finished_player_series");
    }

    /**
     * Fired when a player tags {@code @dev} / {@code @brennanhatton} in chat.
     * Drives "Summon The Creator". Routed through the generic
     * {@link ModAdvancementTriggers#GAMEPLAY_ACTION} marker with action id
     * {@code tagged_creator}; earns regardless of whether Brennan is online.
     */
    public static void notifyTaggedCreator(ServerPlayer player) {
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "tagged_creator");
    }

    /**
     * Fired whenever a relayed Developer message is actually delivered to a player's in-game
     * chat. Drives "The Creator Answers". Routed through the generic
     * {@link ModAdvancementTriggers#GAMEPLAY_ACTION} marker with action id
     * {@code creator_answered}; called from
     * {@link games.brennan.dungeontrain.event.DevMessageConsent} at both delivery sites
     * (immediate delivery and held-message flush on consent).
     */
    public static void notifyCreatorAnswered(ServerPlayer player) {
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "creator_answered");
    }

    // ---------------- Narrative progress ----------------

    /**
     * Called from {@link games.brennan.dungeontrain.narrative.NarrativeBookEvents}
     * after every successful story-letter or random-book-variant mark. Cheap:
     * scans the registry-vs-progress state and fires the appropriate
     * trigger only if a set just transitioned to complete; vanilla
     * advancement dedupe suppresses repeat grants.
     */
    public static void notifyStoryProgress(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        ServerLevel overworld = server.overworld();
        NarrativeProgressData data = NarrativeProgressData.get(overworld);

        if (anyStoryRead()) {
            ModAdvancementTriggers.STORY_SET_COMPLETED.get().trigger(player, "any_story");
        }
        Map<String, Set<Integer>> lifetime = GlobalRandomBookProgress.seen(player.getUUID());
        if (allFaulthurstTitlesSeen(data, lifetime)) {
            ModAdvancementTriggers.STORY_SET_COMPLETED.get().trigger(player, "faulthurst_all_titles");
        }
        fireFaulthurstVariantsSeen(player, data, lifetime);
        if (allFaulthurstSeen(data, lifetime)) {
            ModAdvancementTriggers.STORY_SET_COMPLETED.get().trigger(player, "faulthurst");
        }
        if (allStoriesRead()) {
            ModAdvancementTriggers.STORY_SET_COMPLETED.get().trigger(player, "all_stories");
        }
        if (allStoryVariantsSeen()) {
            ModAdvancementTriggers.STORY_SET_COMPLETED.get().trigger(player, "all_story_variants");
        }
        if (allStartingBookTitlesSeen(data)) {
            ModAdvancementTriggers.STORY_SET_COMPLETED.get().trigger(player, "starting_books_all_titles");
        }
        // Starting-book sets are folder-driven. The grand-slam all_starting_books
        // set spans every context; each context that declares an
        // achievementSetId() also fires as its own "read this folder" set. A new
        // dimension book-set needs no change here — only a case in
        // StartingBookContext.achievementSetId() plus its advancement JSON + lang.
        Set<String> dimSeen = PlayerPlayedMarker.seenDimensionVariants(player.getUUID());
        if (allStartingBooksSeen(data, dimSeen)) {
            ModAdvancementTriggers.STORY_SET_COMPLETED.get().trigger(player, "all_starting_books");
        }
        for (StartingBookContext ctx : StartingBookContext.values()) {
            Optional<String> setId = ctx.achievementSetId();
            if (setId.isPresent() && dimensionSetComplete(ctx, dimSeen)) {
                ModAdvancementTriggers.STORY_SET_COMPLETED.get().trigger(player, setId.get());
            }
        }
    }

    /**
     * Merge this world's per-world story reads (byStory + story-variant seen)
     * into the cross-world {@link GlobalNarrativeProgress}. Idempotent
     * (set-union). Called on login so progress predating the global store — or
     * earned in another world — counts toward the cross-world story
     * advancements. Lectern selection still reads the per-world data, untouched.
     */
    /**
     * Login: re-evaluate the story advancements against the cross-world record, so progress earned in
     * other worlds (or before that record existed) can complete them here.
     *
     * <p>Runs AFTER the profile replay. Every new ride is a fresh world with an empty tree, so before
     * the replay this pass granted every story set the player already held live, with a chat
     * announcement, at the start of every ride. After it, banked sets are already restored and only a
     * genuinely first completion is announced (and banked).</p>
     *
     * <p>A Free Play run never banks, so its sets would still be announced every ride: there the pass
     * runs silently. Nothing is lost, since nothing it grants would be banked anyway.</p>
     */
    private static void reevaluateStoryOnLogin(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server != null && RunIntegrity.isCheated(player)) {
            AdvancementProfiles.grantSilently(server, () -> notifyStoryProgress(player));
        } else {
            notifyStoryProgress(player);
        }
    }

    private static void absorbWorldStoryProgressIntoGlobal(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        NarrativeProgressData data = NarrativeProgressData.get(server.overworld());
        // Both snapshots are already in the shape GlobalNarrativeProgress wants
        // (byStory: basename -> letters; variants: "basename#letter" -> variants),
        // so hand them straight to the single-write bulk merge.
        Map<String, Set<Integer>> letters = new HashMap<>();
        data.snapshotStories().forEach((basename, p) -> letters.put(basename, p.readLetters()));
        Map<String, Set<Integer>> variants = new HashMap<>();
        data.storyVariantsSnapshot().forEach((key, p) -> variants.put(key, p.readLetters()));
        GlobalNarrativeProgress.absorbAll(letters, variants);
    }

    /**
     * True when every variant of every letter of every story currently
     * loaded by {@link StoryRegistry} has been marked seen in the cross-world
     * {@link GlobalNarrativeProgress}. Drives the
     * {@code read_all_story_variants} ("Every Reality, Every Word")
     * achievement. Empty registry → false.
     */
    private static boolean allStoryVariantsSeen() {
        java.util.List<String> all = StoryRegistry.basenames();
        if (all.isEmpty()) return false;
        Map<String, NarrativeProgress> snapshot = GlobalNarrativeProgress.storyVariantsSnapshot();
        for (String basename : all) {
            StoryFile file = StoryRegistry.getByBasename(basename).orElse(null);
            if (file == null) return false;
            for (var letter : file.letters()) {
                int totalVariants = letter.variants().size();
                if (totalVariants == 0) continue;
                NarrativeProgress p = snapshot.getOrDefault(
                    basename + "#" + letter.index(),
                    new NarrativeProgress()
                );
                Set<Integer> seen = p.readLetters();
                for (int v = 0; v < totalVariants; v++) {
                    if (!seen.contains(v)) return false;
                }
            }
        }
        return true;
    }

    /**
     * True when every <em>reachable</em> starting book has at least one
     * variant marked seen. Drives the {@code starting_books_all_titles}
     * milestone ("Welcome Back") — weaker than {@link #allStartingBooksSeen};
     * requires every title to have been encountered at least once, not every
     * variant.
     *
     * <p>Scoped to lifecycle folders only ({@code ctx.achievementSetId()}
     * empty) — dimension-routed folders (NETHER/END) are excluded because a
     * new world can no longer be created starting in the Nether or the End
     * (Nether/End presets were dropped from the {@code #minecraft:normal}
     * world-preset tag; see PR #639), so their books can never be delivered
     * to a fresh player. Mirrors the same dimension-routed vs. lifecycle
     * split {@link #allStartingBooksSeen} already applies. JOINED_WORLD is
     * excluded too — it only rolls at first login on a world someone else was
     * already welcomed in, never on respawn, so a solo player can't collect it.
     * The exact set lives in {@link StartingBookContext#countsTowardWelcomeBack()}.</p>
     */
    private static boolean allStartingBookTitlesSeen(games.brennan.dungeontrain.narrative.NarrativeProgressData data) {
        java.util.List<String> all = games.brennan.dungeontrain.narrative.StartingBookRegistry.basenames(
            StartingBookContext::countsTowardWelcomeBack);
        if (all.isEmpty()) return false;
        java.util.Map<String, games.brennan.dungeontrain.narrative.NarrativeProgress> snapshot =
            data.startingBookSeenSnapshot();
        for (String basename : all) {
            var bookOpt = games.brennan.dungeontrain.narrative.StartingBookRegistry.getByBasename(basename);
            if (bookOpt.isEmpty()) return false;
            if (bookOpt.get().variants().isEmpty()) continue;
            games.brennan.dungeontrain.narrative.NarrativeProgress p =
                snapshot.getOrDefault(basename, new games.brennan.dungeontrain.narrative.NarrativeProgress());
            if (p.readLetters().isEmpty()) return false;
        }
        return true;
    }

    /**
     * True when every variant of every starting book — across <em>every</em>
     * {@link StartingBookContext} folder — has been seen by this player. Backs
     * the grand-slam {@code all_starting_books} set (Inter-Reality Passenger):
     * the ultimate "every book, every variant, every context", Nether and End
     * included.
     *
     * <p>Folder-driven, so it auto-expands as book content grows — add a book,
     * a variant, or a whole folder and it is required here with no code change.
     * The seen-store is chosen per folder by its delivery model: dimension-
     * routed folders (those with a {@link StartingBookContext#achievementSetId()})
     * cycle per-installation and live in {@code dimSeen}
     * ({@link PlayerPlayedMarker#seenDimensionVariants}); every other folder is
     * world-scoped in {@link NarrativeProgressData#startingBookSeenSnapshot()}.</p>
     */
    private static boolean allStartingBooksSeen(NarrativeProgressData data, Set<String> dimSeen) {
        Map<String, NarrativeProgress> snapshot = data.startingBookSeenSnapshot();
        boolean anyBook = false;
        for (StartingBookContext ctx : StartingBookContext.values()) {
            // The note-story folders are the exception to "every context": one is only delivered
            // when a Death Note or Love Note this player signed lands in someone else's world, so
            // requiring them would make a solo player's grand slam depend on other people's lives.
            // They are collectible, just not part of this set.
            // The perk book is skipped too: only players with perks are ever given it.
            if (!ctx.countsTowardGrandSlam()) continue;
            List<RandomBookFile> books = StartingBookRegistry.booksIn(ctx);
            if (books.isEmpty()) continue;
            anyBook = true;
            if (ctx.achievementSetId().isPresent()) {
                // Dimension-routed folder — defer to the per-folder check, which
                // reads the per-installation delivery store.
                if (!dimensionSetComplete(ctx, dimSeen)) return false;
                continue;
            }
            // Lifecycle folder — world-scoped seen snapshot, per variant.
            // Variant indices are 0-based (the NarrativeProgress.markRead
            // variant-0 fix landed in PR #290), so the full 0..total-1 range
            // must be present for completion.
            for (RandomBookFile book : books) {
                int total = book.variants().size();
                if (total == 0) continue;
                NarrativeProgress p = snapshot.getOrDefault(book.basename(), new NarrativeProgress());
                for (int i = 0; i < total; i++) {
                    if (!p.readLetters().contains(i)) return false;
                }
            }
        }
        return anyBook;
    }

    /**
     * True when a dimension-routed folder ({@code ctx}) has had every one of
     * its {@code (book, variant)} tuples delivered to this player. Backs the
     * per-folder sets declared by {@link StartingBookContext#achievementSetId()}
     * and is the per-folder subset of {@link #allStartingBooksSeen}. Reuses
     * {@link StartingBookFactory#hasUnseenDimensionTuples} so set membership
     * stays identical to the welcome-cycle's own notion of "exhausted"; auto-
     * expands when books or variants are added to the folder. An empty pool is
     * never complete.
     */
    private static boolean dimensionSetComplete(StartingBookContext ctx, Set<String> dimSeen) {
        return StartingBookRegistry.countFor(ctx) > 0
            && !StartingBookFactory.hasUnseenDimensionTuples(ctx, dimSeen);
    }

    /**
     * True when at least one story is fully read (every letter marked) in the
     * cross-world {@link GlobalNarrativeProgress}. Drives the
     * {@code collecting_stories} milestone — the player's first complete story.
     */
    private static boolean anyStoryRead() {
        for (String basename : StoryRegistry.basenames()) {
            StoryFile file = StoryRegistry.getByBasename(basename).orElse(null);
            if (file == null) continue;
            NarrativeProgress p = GlobalNarrativeProgress.progressFor(basename);
            if (p.isComplete(file.letters().size())) return true;
        }
        return false;
    }

    /**
     * True when every story currently loaded by {@link StoryRegistry} has
     * all letters marked read in the cross-world {@link GlobalNarrativeProgress}.
     * Mirrors the 1-based letter indexing used by
     * {@link NarrativeProgress#isComplete}.
     */
    private static boolean allStoriesRead() {
        java.util.List<String> all = StoryRegistry.basenames();
        if (all.isEmpty()) return false;
        for (String basename : all) {
            StoryFile file = StoryRegistry.getByBasename(basename).orElse(null);
            if (file == null) return false;
            NarrativeProgress p = GlobalNarrativeProgress.progressFor(basename);
            if (!p.isComplete(file.letters().size())) return false;
        }
        return true;
    }

    /**
     * True when every random-book file whose basename contains
     * {@code "faulthurst"} has every variant seen, in this world or in the
     * player's lifetime record ({@link GlobalRandomBookProgress}) — so a new
     * world no longer starts it from zero. Drives the
     * {@code faulthurst_all_variants} milestone ("Faulthurst's Favourite").
     */
    private static boolean allFaulthurstSeen(NarrativeProgressData data, Map<String, Set<Integer>> lifetime) {
        boolean anyFaulthurst = false;
        for (String basename : RandomBookRegistry.basenames()) {
            if (!basename.toLowerCase().contains("faulthurst")) continue;
            anyFaulthurst = true;
            RandomBookFile file = RandomBookRegistry.getByBasename(basename).orElse(null);
            if (file == null) return false;
            int total = file.variants().size();
            Set<Integer> seen = seenAnywhere(data, lifetime, basename);
            for (int i = 0; i < total; i++) {
                if (!seen.contains(i)) return false;
            }
        }
        return anyFaulthurst;
    }

    /**
     * One {@code random_book_variant_seen} per seen variant of every Faulthurst random-book, in this
     * world or the player's lifetime record: the per-variant criteria behind Faulthurst's Favourite's
     * progress bar. Already-held criteria are
     * no-ops, so re-firing the whole set after each read is harmless.
     */
    private static void fireFaulthurstVariantsSeen(ServerPlayer player, NarrativeProgressData data,
                                                   Map<String, Set<Integer>> lifetime) {
        for (String basename : RandomBookRegistry.basenames()) {
            if (!basename.toLowerCase().contains("faulthurst")) continue;
            for (int variant : seenAnywhere(data, lifetime, basename)) {
                ModAdvancementTriggers.RANDOM_BOOK_VARIANT_SEEN.get().trigger(player, basename, variant);
            }
        }
    }

    /**
     * True when every Faulthurst random-book has at least one variant
     * marked seen. Drives the {@code faulthurst_all_titles} milestone
     * ("I Must Know"). Weaker than {@link #allFaulthurstSeen} — requires
     * the player to have encountered every title, not every variant.
     */
    private static boolean allFaulthurstTitlesSeen(NarrativeProgressData data, Map<String, Set<Integer>> lifetime) {
        boolean anyFaulthurst = false;
        for (String basename : RandomBookRegistry.basenames()) {
            if (!basename.toLowerCase().contains("faulthurst")) continue;
            anyFaulthurst = true;
            if (seenAnywhere(data, lifetime, basename).isEmpty()) return false;
        }
        return anyFaulthurst;
    }

    /** The variants of {@code basename} seen in this world or in the player's lifetime record. */
    private static Set<Integer> seenAnywhere(NarrativeProgressData data, Map<String, Set<Integer>> lifetime,
                                             String basename) {
        Set<Integer> seen = new HashSet<>(data.randomBookSnapshot()
            .getOrDefault(basename, new NarrativeProgress())
            .readLetters());
        seen.addAll(lifetime.getOrDefault(basename, Set.of()));
        return seen;
    }

    /**
     * Fold this world's random-book variants into the player's lifetime record, so a player part-way
     * through "Faulthurst's Favourite" in a world from before that record existed keeps what they have.
     * Grow-only; a Free Play run adds nothing.
     */
    private static void absorbWorldRandomBooksIntoLifetime(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null || RunIntegrity.isOffRecord(player)) return;
        Map<String, Set<Integer>> world = new HashMap<>();
        NarrativeProgressData.get(server.overworld()).randomBookSnapshot()
            .forEach((basename, p) -> world.put(basename, p.readLetters()));
        GlobalRandomBookProgress.addAll(player.getUUID(), world);
    }

    /**
     * "The Long Way Back": widen this life's furthest-forward / furthest-back carriage marks with the raw
     * {@code travelled} index (real travel, not the admin difficulty offset), then test both ends.
     */
    private static void recordLongWayBackEnds(ServerPlayer player, int travelled) {
        int max = Math.max(player.getData(ModDataAttachments.LONG_WAY_BACK_MAX_CARRIAGE.get()), travelled);
        int min = Math.min(player.getData(ModDataAttachments.LONG_WAY_BACK_MIN_CARRIAGE.get()), travelled);
        player.setData(ModDataAttachments.LONG_WAY_BACK_MAX_CARRIAGE.get(), max);
        player.setData(ModDataAttachments.LONG_WAY_BACK_MIN_CARRIAGE.get(), min);
        ModAdvancementTriggers.CARTS_BOTH_DIRECTIONS.get().trigger(player, max, min);
    }

    // ---------------- Respawn reset ----------------

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.isEndConquered()) return; // End → overworld portal, not a death.
        resetLifeState(player);
        LOGGER.debug("[DungeonTrain] Respawn: reset PlayerRunState for {}", player.getName().getString());
    }

    /**
     * Start {@code player}'s life afresh: every per-life counter, streak and challenge flag cleared, and the
     * client's ruled-out mirror and HUD told. Run on respawn, and again as the tribute room visit after death
     * ends ({@code TributeRoomVisitService#end}): that visit is already the new life, but nothing done in the
     * room (the old life's kit worn, blocks broken, chests opened) may count against the life on the train.
     */
    public static void resetLifeState(ServerPlayer player) {
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        run.resetAll();
        // The count tiers' biomes are per-life — clear them for the new run. Terra Omnia's
        // list (GlobalBiomeProgress) is kept for good and is not touched here.
        player.getData(ModDataAttachments.PLAYER_BIOME_PROGRESS.get()).clear();
        player.getData(ModDataAttachments.AFK_LIFE_STATS.get()).clear();
        // A new life is solo until someone else is on the world again.
        player.removeData(ModDataAttachments.SHARED_LIFE.get());
        // Marked again at once where they are: a guest who leaves in the next second was still part of this life.
        SharedLifeEvents.markNow(player);
        // Per-life container markers. Neither attachment is copyOnDeath, so the
        // respawn clone already starts clean — cleared explicitly for the same
        // defensive reason PlayerRunState is.
        player.setData(ModDataAttachments.CARTS_AT_LAST_CONTAINER_OPEN.get(), 0);
        player.setData(ModDataAttachments.LONG_WAY_BACK_MAX_CARRIAGE.get(), 0);
        player.setData(ModDataAttachments.LONG_WAY_BACK_MIN_CARRIAGE.get(), 0);
        player.setData(ModDataAttachments.OPENED_ENDER_CHEST_THIS_LIFE.get(), Boolean.FALSE);
        player.setData(ModDataAttachments.STARTING_BOOK_BURNED_THIS_LIFE.get(), Boolean.FALSE);
        LifeChallengeAdvancements.resetForNewLife(player);
        EmeraldAdvancements.startLife(player);
        // A fresh life rules nothing out yet — clear the client's greyed-out mirror.
        LifeDisqualification.sync(player);
        // Per-life travelled-carriage-index is now 0; push the HUD packet
        // immediately so the overlay reflects the reset without waiting for
        // the next 10-tick BoardingProgressEvents scan.
        BoardingProgressEvents.sendPlayerHudPacket(player);
    }

    // ---------------- Multiplayer join ----------------

    /**
     * Grant {@code dungeontrain:multiplayer_join} when the world this player
     * just joined is a multiplayer one. A dedicated server (or any host this
     * player doesn't own) is multiplayer on its own; an integrated LAN host
     * becomes multiplayer the moment a second player is connected.
     *
     * <p>When detected, every currently-connected player is awarded — so the
     * LAN host who was already online earns "someone joined yours" alongside
     * the guest who earns "joined a multiplayer world". Opening a single-player
     * world to LAN does not re-login the host, so awarding all online players
     * when the guest connects is what retroactively grants the host. Vanilla
     * advancement dedupe makes the repeated firing idempotent (a no-op once the
     * advancement is already complete).</p>
     *
     * <p>The "is this multiplayer?" test itself lives in {@link MultiplayerState} — shared with the
     * world-info telemetry that feeds the explorer's play-mode stat, so the advancement and the
     * stat always mean the same thing by "multiplayer".</p>
     */
    private static void awardMultiplayerJoinIfApplicable(ServerPlayer joined) {
        MinecraftServer server = joined.getServer();
        if (server == null) return;
        if (!MultiplayerState.observeJoin(server, joined)) return;
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            ModAdvancementTriggers.MULTIPLAYER_JOIN.get().trigger(online);
        }
    }

    // ---------------- Global sidecar ↔ vanilla mirror ----------------
    // Partitioning, persist policy, absorb / replay / reconcile: AdvancementProfiles.

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Before anything is granted: if this world's tree mirrors another difficulty's advancement
        // profile (a world from before the split, or a difficulty changed while offline), bank it
        // there and swap in this difficulty's. First, so a fresh world's tree is still empty.
        AdvancementProfiles.alignOnLogin(player);
        // Advancements the developer took back (relay revocations): strip any earn they cover from
        // this world and the profile BEFORE absorb/replay below, or either would put it back. From
        // the on-disk cache now; the relay's fresh list is applied when it answers.
        AdvancementRevocations.applyCached(player);
        AdvancementRevocations.fetchAndApply(player);
        // Multiplayer-join grant runs next, independent of the sidecar replay
        // below — a first-time joiner has an empty sidecar and would otherwise
        // be skipped by the early-return inside AdvancementProfiles.replay.
        awardMultiplayerJoinIfApplicable(player);
        // Absorb this world's story reads into the cross-world global record. The story advancements
        // (which read that record) are re-evaluated after the replay below — see reevaluateStoryOnLogin.
        absorbWorldStoryProgressIntoGlobal(player);
        absorbWorldRandomBooksIntoLifetime(player);
        // Absorb this world's already-earned advancements into the cross-world
        // store FIRST, so progress that predates this store — or a freshly-
        // updated player's complete vanilla / other-mod trees, which will never
        // re-fire AdvancementEarnEvent — is captured before the replay below
        // mirrors the store back onto this world.
        // Terra Omnia keeps every biome ever ridden: fold in this life's, then (once) retire its old
        // 150-biome version, crediting its earners up to 150. Before the replay below, which would only
        // warn about the retired id.
        recordLifetimeBiomes(player, player.getData(ModDataAttachments.PLAYER_BIOME_PROGRESS.get()).biomes());
        TerraOmniaMigration.apply(player);
        checkTerraOmnia(player);
        syncRiddenBiomes(player);
        AdvancementProfiles.absorb(player, AdvancementProfiles.currentKey(player));
        // Half-finished collections too (Most Wanted's 34 mobs): the store above only holds
        // finished advancements, so without this a new world started them from zero.
        AdvancementProfiles.absorbCriteria(player, AdvancementProfiles.currentKey(player));
        // Advancements held on trust that the relay saw this player claim cleanly go back to earned,
        // so the burrito and the tab-completes can make their records again (AdvancementVouch).
        AdvancementVouch.onLogin(player);
        // Replay the cross-world sidecar onto this world's advancements, then
        // re-evaluate the "Everything Burrito" capstone. The capstone check runs
        // last and unconditionally: a player who finished every other advancement
        // on another world — or before this capstone existed — has no further
        // earn to fire the live check in onAdvancementEarn, so login is the only
        // place that backfill can happen. It reads this world's restored
        // (post-replay) progress and grants normally (replaying is false here).
        AdvancementProfiles.replay(player, AdvancementProfiles.currentKey(player));
        AdvancementProfiles.replayCriteria(player, AdvancementProfiles.currentKey(player));
        TotemReveal.backfill(player);
        reevaluateStoryOnLogin(player);
        // Tab copies follow their originals as restored above (or revoked by Start Again).
        TabGateways.sync(player);
        TabCompleteAdvancements.checkAndGrant(player);
        CompletionistAdvancement.checkAndGrant(player);
        TenBurritosAdvancement.checkAndGrant(player);
        // Fully Developed's disc, once: backfills anyone who held it before the reward existed.
        games.brennan.dungeontrain.advancement.DarkroomDiscReward.onLogin(player);
        // Advancements the developer gave this player (relay awards): granted as real earns once the
        // relay answers, after the replay above so one already held elsewhere is just "already done".
        AdvancementAwards.fetchAndApply(player);
        // Reset their advancements before the kept list existed: give back what paid them perk points.
        KeptAdvancements.recoverOnLogin(player);
        // Reset them on a version that left their Archive Bot programs installed: uninstall those, once.
        ArchiveBotBookEvents.catchUpOldReset(player);
        // Vanilla sent this player's command tree before any of the above ran. If they hold the
        // banked capstone — replayed just now, or granted just now — /advancement revoke @s
        // everything is theirs to run, so send the tree again with it in.
        if (StartAgainAdvancement.holdsBankedCapstone(player)) {
            StartAgainAdvancement.refreshCommandTree(player);
        }
        // After the replay above so an advancement restored from the sidecar is not reported as
        // disqualified — re-derived from persisted per-life state, so a mid-life relog agrees.
        LifeDisqualification.sync(player);
        EmeraldAdvancements.onLogin(player);
    }

    /**
     * Flush this player's cumulative stats (train-time) to disk on logout
     * so a crash before server-stop doesn't lose their session's accrual.
     * Also evict from the in-memory cache — the next login re-loads.
     *
     * <p>Also reconciles the global achievement sidecar: any persisted
     * advancement (vanilla, Dungeon Train, or other mod) currently in the
     * sidecar but NOT in this world's state has been revoked via
     * {@code /advancement revoke} (since login-replay would otherwise
     * keep them in sync). Drop revoked entries from the sidecar so the
     * revoke sticks across worlds.</p>
     */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        UUID uuid = player.getUUID();
        StartAgainAdvancement.disarm(uuid); // drop a pending arm from a disconnect mid-command
        KeptAdvancements.onLogout(uuid);
        GlobalPlayerStats.flush(uuid);
        GlobalPlayerStats.evict(uuid);
        BurritoClock.evict(uuid);
        GlobalBookBurnStats.flush(uuid);
        GlobalBookBurnStats.evict(uuid);
        GlobalLivestreamStats.flush(uuid);
        GlobalLivestreamStats.evict(uuid);
        GlobalBiomeProgress.evict(uuid);   // every biome was written when it was added
        GlobalRandomBookProgress.evict(uuid);   // likewise every random-book variant
        AdvancementProfiles.reconcileRevokes(player);
        // After the reconcile, which may still strike ids. Queued writes finish in the background.
        GlobalAchievementStore.evict(uuid);
        GlobalCriteriaProgress.evict(uuid);
    }

    /**
     * Final flush on server stop. Catches every cached player at once;
     * complements the per-player logout flush for the case where the server
     * shuts down while players are still online.
     */
    @SubscribeEvent
    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        GlobalPlayerStats.flushAll();
        BurritoClock.flushAll();
        GlobalBookBurnStats.flushAll();
        GlobalLivestreamStats.flushAll();
        GlobalAchievementStore.flushAndClearAll();
        GlobalCriteriaProgress.flushAndClearAll();
    }

    /**
     * Throttled per-player check for "Nothing But Books" — the condition
     * (every main-storage slot holds a story book) isn't tied to any single
     * gameplay signal (item pickup, inventory-screen close, etc. could all
     * complete or break it), so a cheap periodic scan is the simplest correct
     * trigger. Once-per-second per player; {@link NothingButBooksAdvancement
     * #checkAndGrant} itself early-returns once already earned.
     * "Cover me in ...leather?" ({@link LeatherOverDiamondAdvancement}) rides
     * the same throttled scan — worn-equipment stats have the same
     * many-signals-could-change-it shape.
     */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Unthrottled, and deliberately ahead of the once-a-second block: the
        // "It's Not That Simple" grant has to land on the tick right after the
        // revoke that earns it. Costs one lookup on an almost-always-empty set.
        StartAgainAdvancement.checkArmed(player);
        if (player.tickCount % 20 != 0) return;
        NothingButBooksAdvancement.checkAndGrant(player);
        LeatherOverDiamondAdvancement.checkAndGrant(player);
        TotemJourneyAdvancements.checkHeldStack(player);
        TotemJourneyAdvancements.checkZombieRide(player);
    }

    /**
     * Arm "It's Not That Simple" when a player who already holds the
     * "Everything Burrito" capstone runs {@code /advancement revoke @s everything} —
     * that exact form only, self-target included.
     *
     * <p>{@link CommandEvent} fires <b>before</b> execution, so this can only arm —
     * granting here would award the advancement into the very tree the command is
     * about to wipe. {@link StartAgainAdvancement#checkArmed} does the grant on the
     * next player tick, once the capstone is confirmed gone.</p>
     *
     * <p>When it arms, vanilla's revoke is cancelled and {@link StartAgainAdvancement#wipe} runs in
     * its place: only the advancements that make up the capstone are cleared, everything that never
     * counted towards it (The Secrete Menu, the editor tree, other mods') stays earned.</p>
     *
     * <p>Ignores console / command-block / function sources — there is no player to
     * award. Runs at {@link EventPriority#LOWEST} so a cancelling handler gets there
     * first and this never arms off a command that won't run: notably
     * {@link games.brennan.dungeontrain.event.CheatDetectionEvents}, whose Free Play
     * gate holds a tainting command instead of executing it. {@code /advancement revoke}
     * is exempt from that gate (see
     * {@link games.brennan.dungeontrain.cheat.CommandAllowlist}), so in practice the
     * revoke reaches execution untainted.</p>
     */
    /**
     * The fence around {@link games.brennan.dungeontrain.advancement.SelfRevokeCommandAccess}: a
     * player <em>without</em> permission 2 may run {@code /advancement …} in exactly one form,
     * {@code /advancement revoke @s everything}. The requirement rewrite already hides
     * {@code grant} and the narrowing {@code revoke} forms from them, but {@code <targets>} is a
     * free argument, so {@code revoke SomeoneElse everything} would still parse. Cancel anything
     * that isn't the exact form.
     *
     * <p>{@link EventPriority#HIGHEST} on purpose: a cancelled event is not delivered to
     * {@link CheatDetectionEvents#onCommand}, so a non-op poking at other forms gets "unknown
     * command" and no Free Play prompt — the command never existed for them, and it still
     * doesn't. Operators are untouched (vanilla path, cheat detector, the lot).</p>
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onNonOpAdvancementCommand(CommandEvent event) {
        var source = event.getParseResults().getContext().getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null || source.hasPermission(2)) return;
        var nodes = event.getParseResults().getContext().getNodes();
        if (nodes.isEmpty() || !"advancement".equals(nodes.get(0).getNode().getName())) return;
        if (StartAgainAdvancement.isSelfRevokeEverything(event.getParseResults().getReader().getString())) return;
        event.setCanceled(true);
        source.sendFailure(Component.translatable("command.unknown.command"));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCommand(CommandEvent event) {
        ServerPlayer player = event.getParseResults().getContext().getSource().getPlayer();
        if (player == null) return;
        if (!StartAgainAdvancement.isSelfRevokeEverything(event.getParseResults().getReader().getString())) return;
        // Not a player who earned the burrito: vanilla revoke as usual. Only an operator can run it, and an
        // operator is always in Free Play, so nothing saved (Archive Bot programs included) changes.
        if (!StartAgainAdvancement.holdsBankedCapstone(player)) return;
        // A Free Play run changes nothing that is saved: the reset is this world's only, so the kept
        // list, the burrito clock, the attempt number and the photo set (all profile-wide) stay as they are.
        boolean worldOnly = RunIntegrity.isCheated(player);
        // Any saved reset by one who did, the first or a later one: their perk points stay.
        if (!worldOnly) KeptAdvancements.beforeReset(player);
        boolean earning = StartAgainAdvancement.armIfEligible(player);
        // Clear the tabs that count towards the burrito, not everything (see StartAgainAdvancement#wipe).
        event.setCanceled(true);
        // The burrito starts again, so its play-time clock does too. First: its attempt number is what
        // tells every other world of this profile, or this one after a crash, that its tree is out of date.
        if (!worldOnly) BurritoClock.reset(player);
        int cleared = StartAgainAdvancement.wipe(player, !earning, worldOnly);
        ArchiveBotBookEvents.onAdvancementsReset(player);
        if (!worldOnly) {
            AdvancementProfiles.markCurrentAttempt(player);
            PhotoAdvancementEvents.startNewSet(player);
        }
        if (!earning) StartAgainAdvancement.refreshCommandTree(player);
        event.getParseResults().getContext().getSource().sendSuccess(() -> Component.translatable(
                "commands.advancement.revoke.many.to.one.success", cleared, player.getDisplayName()), true);
    }

    /**
     * Bank each criterion of a half-finished collection as it lands (or strike it when revoked), so
     * the next world carries the progress on — see {@link GlobalCriteriaProgress}.
     */
    @SubscribeEvent
    public static void onAdvancementProgress(AdvancementEvent.AdvancementProgressEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        AdvancementProfiles.recordProgress(player, event.getAdvancement(), event.getAdvancementProgress(),
            event.getCriterionName(),
            event.getProgressType() == AdvancementEvent.AdvancementProgressEvent.ProgressType.GRANT);
    }

    @SubscribeEvent
    public static void onAdvancementEarn(AdvancementEvent.AdvancementEarnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        AdvancementHolder advancement = event.getAdvancement();
        ResourceLocation id = advancement.id();
        // An Enchiridion camera advancement remembers the photo that earned it (client keeps the copy).
        games.brennan.dungeontrain.compat.photo.AdvancementPhotoCapture.onEarn(player, id, AdvancementProfiles.isReplaying());
        // An advancement that unlocks a tab earns that tab's head (a copy, or an unlockedBy link). Those
        // heads follow their source, not achievements: no persistence, hint, accolade or capstone check.
        TabGateways.onEarned(player, id);
        // Fully Developed pays its disc as an advancement reward; record the earn so login won't backfill it.
        games.brennan.dungeontrain.advancement.DarkroomDiscReward.onEarned(player, id);
        if (TabGateways.isLinked(id)) return;
        // The Live Eye streamer's earn, told to their client for the stream's Live chat (LiveMomentEvents).
        if (!AdvancementProfiles.isReplaying()) LiveMomentEvents.onAdvancement(player, advancement);
        // Persist across worlds: capture every GUI-visible advancement — vanilla,
        // Dungeon Train, and other mods alike — not just dungeontrain:*. The
        // hidden display-less recipe tree is filtered out by shouldPersist.
        // Cheated runs earn live but don't write to the cross-world profile
        // (editor/* authoring stays exempt) — see RunIntegrity.
        // A Free Play earn stays on this world's tree: note it so a later clean login can't bank it.
        AdvancementProfiles.noteFreePlay(player, advancement);
        if (AdvancementProfiles.record(player, advancement)) {
            LOGGER.info("[DungeonTrain] Wrote global achievement {} for {}",
                id, player.getName().getString());
            games.brennan.dungeontrain.backup.PlayerBackupEvents.progressChanged(player);
        }
        // A genuine (non-replay) Dungeon Train gameplay-advancement earn. Scoped to
        // dungeontrain:* (persistence above covers every namespace; without this guard
        // the capstone re-check would fire on every vanilla/mod earn). editor/* is
        // excluded — a creative-mode dev tab.
        if (!AdvancementProfiles.isReplaying()
                && id.getNamespace().equals(DungeonTrain.MOD_ID)
                && !id.getPath().startsWith("editor/")) {
            // Death-screen "accolades": record this genuine, non-editor Dungeon Train
            // earn into the per-life run state; read into the death packet on death.
            player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).recordEarnedAdvancement(id);
            // A grant derived from the whole profile (the burrito, a tab-complete) is only a record
            // when the profile it stands on was seen earned here: progress absorbed from a world's
            // own advancement file, or read from an unsealed profile, is replayed but not vouched
            // for, and a forged file must not end as a Discord post or a relay first.
            // "It's Not That Simple" stands on the burrito its reset just cleared, so it is judged on
            // what the profile held before the wipe (StartAgainAdvancement.Arm).
            boolean unverifiedReset = StartAgainAdvancement.isUnverifiedEarn(id);
            boolean record = !unverifiedReset && (!CompletionistAdvancement.isDerivedGrant(id)
                    || CompletionistAdvancement.isVerifiedEarn(player));
            if (record) {
                // The three milestone earns go to the public passenger log and ping Brennan —
                // genuine earns only (this block), clean runs only (the reporter checks).
                MilestoneAdvancementReporter.maybePost(player, advancement);
                // Any clean DT earn may be the first ever — the relay decides, and a confirmed first is
                // told in chat and announced the same way (a pending milestone post is retitled, not doubled).
                // The burrito's play time (since first played or the last reset) is recorded here and rides
                // the relay claim below, for the fastest-burrito board.
                BurritoClock.Completion burrito = id.equals(CompletionistAdvancement.ID) ? BurritoClock.recordEarn(player) : null;
                // The Challenge is a one-life feat, so its time is this life's time aboard — the
                // fastest-challenge board.
                long challengeTicks = id.equals(AllAtOnceAdvancement.THE_CHALLENGE)
                        ? player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).trainTimeTicks() : 0L;
                FirstEverAdvancements.onEarn(player, advancement, burrito, challengeTicks);
            } else {
                // Not lost either: the relay keeps it for review, and hears that this profile needs a look.
                FirstEverAdvancements.onUnverifiedEarn(player, advancement, unverifiedReset
                        ? StartAgainAdvancement.onTrustAtReset() : CompletionistAdvancement.heldOnTrust(player));
            }
            // Re-evaluate the "Everything Burrito" capstone (every non-editor
            // advancement earned). Each tab's "tab complete" advancement (Dungeon Train Explored and friends): every advancement
            // in that tab. Before the burrito, which needs them. Both a moment later, so their cards
            // always follow the one that finished them (DeferredCapstoneGrants). A tab-complete's own
            // earn schedules again: that is the burrito's turn. The burrito's own earn schedules
            // for the advancement that counts burritos (TenBurritosAdvancement).
            DeferredCapstoneGrants.schedule(player);
        }
    }
}
