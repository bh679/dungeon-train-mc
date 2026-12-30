package games.brennan.dungeontrain.registry;

import com.mojang.serialization.Codec;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.player.AfkLifeStats;
import games.brennan.dungeontrain.player.PlayerBiomeProgress;
import games.brennan.dungeontrain.player.PlayerRunState;
import games.brennan.dungeontrain.player.leave.LastTrainSpot;
import games.brennan.dungeontrain.worldgen.SampledCells;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.List;
import java.util.function.Supplier;

/**
 * Mod-side AttachmentType registry. Wires {@link PlayerRunState} onto
 * {@link net.minecraft.world.entity.player.Player} so per-player streak
 * state survives world save/reload.
 *
 * <p>Registered from {@link DungeonTrain}'s constructor on the mod-event
 * bus, mirroring {@link ModItems#register(IEventBus)}.</p>
 */
public final class ModDataAttachments {

    public static final DeferredRegister<AttachmentType<?>> TYPES =
        DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, DungeonTrain.MOD_ID);

    /**
     * Per-player run state. Codec-serialized so the streak persists across
     * world reload; the {@code AchievementEvents} respawn hook explicitly
     * clears it on player death.
     */
    public static final Supplier<AttachmentType<PlayerRunState>> PLAYER_RUN_STATE =
        TYPES.register("player_run_state",
            () -> AttachmentType.builder(PlayerRunState::new)
                .serialize(PlayerRunState.CODEC)
                .build()
        );

    /**
     * Per-player run biome-exploration progress — the distinct biomes ridden
     * through this life. Codec-serialized so progress survives world reload;
     * deliberately <b>not</b> {@code copyOnDeath}, so the respawn clone starts
     * empty (the {@code AchievementEvents} respawn hook also clears it
     * explicitly). Drives the exploration advancements.
     */
    public static final Supplier<AttachmentType<PlayerBiomeProgress>> PLAYER_BIOME_PROGRESS =
        TYPES.register("player_biome_progress",
            // Explicit lambda (not a `PlayerBiomeProgress::new` method reference): the class also has a
            // 1-arg constructor (List<ResourceLocation>), which makes a bare method reference ambiguous
            // between AttachmentType.builder(Supplier) and builder(Function<IAttachmentHolder, T>).
            () -> AttachmentType.builder(() -> new PlayerBiomeProgress())
                .serialize(PlayerBiomeProgress.CODEC)
                .build()
        );

    /**
     * Is this player dead and watching the party as a spectator ({@code player/spectate/DeadSpectators})?
     * Saved, so a quit keeps them watching, and kept across a death so a spectator who is killed
     * anyway is still known as one.
     */
    public static final Supplier<AttachmentType<Boolean>> DEAD_SPECTATOR =
        TYPES.register("dead_spectator",
            () -> AttachmentType.builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL, dead -> dead)
                .copyOnDeath()
                .build()
        );

    /**
     * Was any of this life shared: lived on a dedicated server, or with another player on the world at
     * some point ({@code event/SharedLifeEvents})? Sent with the run summary so the relay can tell a
     * multiplayer life from a solo one. Latched: a guest leaving does not make the life solo again.
     * Saved so a quit keeps it; not {@code copyOnDeath}, and cleared with the other per-life data.
     */
    public static final Supplier<AttachmentType<Boolean>> SHARED_LIFE =
        TYPES.register("shared_life",
            () -> AttachmentType.builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL, shared -> shared)
                .build()
        );

    /**
     * Per-life record of how the AFK rules treated the player (clock stops by reason, auto-pauses,
     * refused advancements), sent with the run summary at death. Persisted so a life spanning a quit
     * keeps its counts; not {@code copyOnDeath}, and cleared on respawn by {@code AchievementEvents}.
     */
    public static final Supplier<AttachmentType<AfkLifeStats>> AFK_LIFE_STATS =
        TYPES.register("afk_life_stats",
            () -> AttachmentType.builder(() -> new AfkLifeStats())
                .serialize(AfkLifeStats.CODEC)
                .build()
        );

    /**
     * Per-chunk list of spheres-band sphere ids ({@code SphereField.Sphere#id}) whose terrain this chunk
     * is still owed — spheres cut from another dimension, or built around a structure, are generated
     * off-thread and written in a moment after the chunk loads ({@code WorldSpheresEvents}). Persisted
     * so a chunk that unloads before its fill arrives is filled the next time it loads; an entry is
     * removed once written, so a sphere is never filled twice (a player who digs one out keeps the hole).
     * Serialized only while non-empty.
     */
    public static final Supplier<AttachmentType<List<Long>>> SPHERE_PENDING =
        TYPES.register("sphere_pending",
            () -> AttachmentType.<List<Long>>builder(() -> List.of())
                .serialize(Codec.LONG.listOf(), list -> !list.isEmpty())
                .build()
        );

    /**
     * Per-chunk difficulty profile ({@code DifficultyPartition.keyFor}) that the loot stored in this chunk
     * belongs to. Stamped on every loaded chunk when the difficulty changes, and when a chunk is first seen;
     * a chunk that loads with a different key still holds the old difficulty's loot, which
     * {@code DifficultyWorldLootEvents} clears before re-stamping it. Serialized only while set.
     */
    public static final Supplier<AttachmentType<String>> DIFFICULTY_LOOT_KEY =
        TYPES.register("difficulty_loot_key",
            () -> AttachmentType.<String>builder(() -> "")
                .serialize(Codec.STRING, key -> !key.isEmpty())
                .build()
        );

    /**
     * Per-chunk flag: a player has changed this chunk (broke, placed or used a block, an explosion, a
     * portal built for them), so it is always saved. An untouched chunk is dropped once no player is near
     * it and regenerates from the seed instead ({@code UntouchedChunkSaves}). Set once, never cleared.
     * Serialized only while set.
     */
    public static final Supplier<AttachmentType<Boolean>> CHUNK_TOUCHED =
        TYPES.register("chunk_touched",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL, touched -> touched)
                .build()
        );

    /**
     * Per-chunk flag: this chunk sits in a BetterEnd End-band pass and is still owed its real-End terrain,
     * which is generated off-thread and written in a moment after the chunk loads
     * ({@code WorldEndBandEvents}). Persisted so a chunk that unloads first is filled on its next load;
     * cleared once written, so the terrain is never written twice. Serialized only while set.
     */
    public static final Supplier<AttachmentType<Boolean>> END_BAND_PENDING =
        TYPES.register("end_band_pending",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL, pending -> pending)
                .build()
        );

    /**
     * Per-chunk record of the cells the End-band sampler wrote during the chunk's own worldgen
     * ({@code EndBandInlineTerrain}, the {@code endBandTerrain = worldgen} default), so the void erosion
     * that runs when the chunk goes live ({@code WorldDisintegrationEvents}) leaves exactly those cells
     * alone. Copied verbatim from the proto chunk to the live chunk on promotion (the default copy path
     * needs a serializer, which would persist 12 KB per chunk for nothing). Persisted only as a marker
     * while a record exists, and read back as {@link SampledCells#ALL}: the one way a chunk is promoted
     * without its record is a chunk saved mid-generation and finished on a later boot, where skipping its
     * erosion beats erasing its islands.
     */
    public static final Supplier<AttachmentType<SampledCells>> END_BAND_SAMPLED_CELLS =
        TYPES.register("end_band_sampled_cells",
            () -> AttachmentType.builder(() -> SampledCells.NONE)
                .serialize(Codec.BOOL.xmap(written -> written ? SampledCells.ALL : SampledCells.NONE,
                                           cells -> cells != SampledCells.NONE),
                           cells -> cells != SampledCells.NONE && !cells.isEmpty())
                .copyHandler((cells, holder, provider) -> cells)   // after serialize(): the builder insists
                .build()
        );

    /**
     * Drift Gift Repaid: sixteenths paid out this life, net of charge-backs, held against the per-life
     * cap ({@code perks/effects/builder/DriftGiftPayout#LIFE_CAP_SIXTEENTHS}). Saved so a relog does not
     * reset it; not {@code copyOnDeath}, so a new life starts at zero.
     */
    public static final Supplier<AttachmentType<Long>> DRIFT_GIFT_PAID_LIFE =
        TYPES.register("drift_gift_paid_life",
            () -> AttachmentType.<Long>builder(() -> 0L)
                .serialize(Codec.LONG, paid -> paid > 0)
                .build()
        );

    /**
     * When this life began, in ms since 1970 (0 = not known yet), for the death report
     * ({@code discord/LifeClock}). Saved, so a relog or a nap keeps it; not {@code copyOnDeath}.
     */
    public static final Supplier<AttachmentType<Long>> LIFE_STARTED_AT =
        TYPES.register("life_started_at",
            () -> AttachmentType.<Long>builder(() -> 0L)
                .serialize(Codec.LONG, at -> at > 0)
                .build()
        );

    /**
     * Per-life list of the drifting carriages (name ids; relay ids in older saves) that owe this player
     * no Bonus Blocks share: they gave one already, or the player made them this life by setting an
     * engine down ({@code trainperks/builder/BonusBlocksEvents}). Saved so a relog does not
     * hand them out again; not {@code copyOnDeath}, so a new life starts empty.
     */
    public static final Supplier<AttachmentType<List<String>>> BONUS_BLOCKS_LIFE =
        TYPES.register("bonus_blocks_life",
            () -> AttachmentType.<List<String>>builder(() -> List.of())
                .serialize(Codec.STRING.listOf(), list -> !list.isEmpty())
                .build()
        );

    /**
     * The mailbox the train put in a carriage for this player ({@code mail/MailboxDelivery}), until it goes.
     * Saved so a restart can still clear it; not {@code copyOnDeath}: death removes it (the mail stays unheld).
     */
    public static final Supplier<AttachmentType<games.brennan.dungeontrain.mail.MailboxSpot>> MAILBOX =
        TYPES.register("mailbox",
            () -> AttachmentType.builder(() -> games.brennan.dungeontrain.mail.MailboxSpot.NONE)
                .serialize(games.brennan.dungeontrain.mail.MailboxSpot.CODEC)
                .build()
        );

    /**
     * Overworld game time at which the player last saw a Live Eye in a container (0 = never). Starts the
     * 15-minute window in which loot Live Eyes become TVs for them ({@code event/LiveEyeLootResolver}).
     * {@code copyOnDeath} so dying doesn't reset it.
     */
    public static final Supplier<AttachmentType<Long>> LIVE_EYE_SEEN_AT =
        TYPES.register("live_eye_seen_at",
            () -> AttachmentType.<Long>builder(() -> 0L)
                .serialize(Codec.LONG)
                .copyOnDeath()
                .build()
        );

    /**
     * Legacy: this world's streaming ticks from before the lifetime total left the world. Nothing adds to
     * it now; {@code event/LiveTvAdvancements} moves what an older save holds into
     * {@code advancement/GlobalLivestreamStats} at login and zeroes it. Stays registered so those saves load.
     */
    public static final Supplier<AttachmentType<Long>> LIVESTREAM_TICKS =
        TYPES.register("livestream_ticks",
            () -> AttachmentType.<Long>builder(() -> 0L)
                .serialize(Codec.LONG)
                .copyOnDeath()
                .build()
        );

    /** Favourite Author: the relay's list of followed authors, mirrored; {@code copyOnDeath}, it outlives lives. */
    public static final Supplier<AttachmentType<games.brennan.dungeontrain.trainperks.follow.AuthorFollows>> PERK_FOLLOWS =
        TYPES.register("perk_follows",
            () -> AttachmentType.<games.brennan.dungeontrain.trainperks.follow.AuthorFollows>builder(games.brennan.dungeontrain.trainperks.follow.AuthorFollows::empty)
                .serialize(games.brennan.dungeontrain.trainperks.follow.AuthorFollows.CODEC, f -> !f.isEmpty())
                .copyOnDeath()
                .build()
        );

    /** Favourite Author: books and photos found this life per author (per life, not copied). */
    public static final Supplier<AttachmentType<games.brennan.dungeontrain.trainperks.follow.FollowFinds>> PERK_FOLLOW_FINDS =
        TYPES.register("perk_follow_finds",
            () -> AttachmentType.<games.brennan.dungeontrain.trainperks.follow.FollowFinds>builder(games.brennan.dungeontrain.trainperks.follow.FollowFinds::empty)
                .serialize(games.brennan.dungeontrain.trainperks.follow.FollowFinds.CODEC, f -> !f.isEmpty())
                .build()
        );

    /**
     * Per-player flag: has this player already seen the fly-up spawn intro
     * cinematic in this world? Set once on first login and serialized so it
     * survives logout / world reload. {@code copyOnDeath} preserves it across
     * the respawn clone so a death never re-triggers the intro (it only fires
     * on login via {@code PlayerJoinEvents}).
     */
    public static final Supplier<AttachmentType<Boolean>> SEEN_INTRO_CINEMATIC =
        TYPES.register("seen_intro_cinematic",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL)
                .copyOnDeath()
                .build()
        );

    /**
     * Per-player "this world's run has been cheated" flag. Set the moment a
     * cheat is detected — a switch to creative/spectator/cinematographer, or any
     * non-allowlisted command (see
     * {@link games.brennan.dungeontrain.cheat.RunIntegrity} /
     * {@link games.brennan.dungeontrain.event.CheatDetectionEvents}). While set,
     * advancements still earn live but are NOT written to the cross-world
     * profile, and global lifetime stats stop accruing.
     *
     * <p>Sticky per-world: serialized so it survives relog, and
     * {@code copyOnDeath} so it survives the respawn clone (a cheated world stays
     * cheated). A brand-new world / run starts {@code false}. Deliberately has
     * <b>no</b> reset hook (unlike {@code PLAYER_BIOME_PROGRESS}).</p>
     */
    public static final Supplier<AttachmentType<Boolean>> RUN_CHEATED =
        TYPES.register("run_cheated",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL)
                .copyOnDeath()
                .build()
        );

    /**
     * What a guest's game was caught with on this run (a cheat mod, an unapproved one), kept so
     * that leaving and rejoining without it does not make the same run count again. Written and
     * read by {@link games.brennan.dungeontrain.cheat.ClientModIntegrity} alone. {@code copyOnDeath}
     * like {@link #RUN_CHEATED}; on a dedicated server, where a death starts a new run, that class
     * removes it on the respawn clone. <b>Presence matters</b>: test {@code hasData} first.
     */
    public static final Supplier<AttachmentType<games.brennan.dungeontrain.cheat.ModCheckLatch>> MOD_CHECK_LATCH =
        TYPES.register("mod_check_latch",
            () -> AttachmentType.builder(() -> games.brennan.dungeontrain.cheat.ModCheckLatch.EMPTY)
                .serialize(games.brennan.dungeontrain.cheat.ModCheckLatch.CODEC)
                .copyOnDeath()
                .build()
        );

    /**
     * Set next to {@link #RUN_CHEATED} when a guest without cheats went Free Play on somebody else's
     * world (LAN or a hosted world): the stamp is theirs alone and the world was not marked. Without
     * it their next login would read as "a Free Play player on a world that doesn't know it yet" and
     * mark everyone ({@code RunIntegrity#spreadToWorld}). Removed once a cheat of theirs does reach
     * the world. Absent on older saves, which reads as false. Kept across death with the stamp.
     */
    public static final Supplier<AttachmentType<Boolean>> RUN_CHEATED_ALONE =
        TYPES.register("run_cheated_alone",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL)
                .copyOnDeath()
                .build()
        );

    /**
     * Dedicated servers only: the world's fair-play event count
     * ({@code DungeonTrainWorldData#fairPlayEvents}) as of the start of this player's current run,
     * or the last time they were brought up to date. Lower than the world's means a cheat command
     * ran while this run was alive and the player was offline. <b>Presence matters</b>: a player
     * with none is new to the world (or older than this) and starts level. Not {@code copyOnDeath};
     * {@code SharedWorldFairPlay} sets it for each new run.
     */
    public static final Supplier<AttachmentType<Integer>> FAIR_PLAY_SEEN =
        TYPES.register("fair_play_seen",
            () -> AttachmentType.<Integer>builder(() -> 0)
                .serialize(Codec.INT)
                .build()
        );

    /**
     * Why this player's run went Free Play — the same soft cause phrase the chat notice showed at
     * the moment it tripped (e.g. "You switched to Creative Mode.", "You used /give."). Recorded by
     * {@link games.brennan.dungeontrain.cheat.RunIntegrity#markCheated} next to {@link #RUN_CHEATED},
     * which it exists to explain, and read back for the Free Play effect's hover tooltip
     * ({@code client/FreePlayTooltip}) — the one surface that can still answer "why?" long after the
     * chat line has scrolled away.
     *
     * <p>Stored as a {@link Component} via {@link ComponentSerialization#CODEC} rather than a plain
     * string, so the translatable key and its arguments survive the save and the reader localizes it
     * in <em>their</em> language.</p>
     *
     * <p>Serialized and {@code copyOnDeath}, exactly like the flag it accompanies. <b>Presence is the
     * "recorded yet?" flag</b> (same idiom as {@link #RUN_SPAWN_X}) — always test {@code hasData}
     * before {@code getData}, since {@code getData} materialises the empty default. Saves tainted
     * before this attachment existed have the flag with no cause; that case falls back to a generic
     * line rather than showing nothing.</p>
     */
    public static final Supplier<AttachmentType<Component>> FREE_PLAY_CAUSE =
        TYPES.register("free_play_cause",
            () -> AttachmentType.<Component>builder(() -> Component.empty())
                .serialize(ComponentSerialization.CODEC)
                .copyOnDeath()
                .build()
        );

    /**
     * World-X where this player's current life began — the origin the relay's per-death
     * {@code distanceTravelled} (signed X displacement, {@code deathX - spawnX}) is measured from.
     *
     * <p>Deliberately its own attachment rather than a {@link PlayerRunState} field: that codec's
     * {@code RecordCodecBuilder.group(...)} is already at its 16-field cap (see
     * {@code PlayerRunState.narrativeLetters}), and unlike the other overflow fields this one must
     * survive a mid-run logout — recapturing it further down the line would silently understate every
     * subsequent death's displacement.</p>
     *
     * <p>Serialized, and <b>no</b> {@code copyOnDeath}: the respawn clone starts with no value, which
     * is exactly the per-life reset this needs. <b>Presence is the "captured yet?" flag</b> (same
     * idiom as {@link #NEEDS_UPSIDE_DOWN_MIRROR}) — always test {@code hasData} before
     * {@code getData}, since {@code getData} materialises the default. Written on respawn and, for a
     * world's first life (no respawn event), lazily on the first boarded distance sample — both in
     * {@code BoardingProgressEvents}.</p>
     */
    public static final Supplier<AttachmentType<Integer>> RUN_SPAWN_X =
        TYPES.register("run_spawn_x",
            () -> AttachmentType.<Integer>builder(() -> 0)
                .serialize(Codec.INT)
                .build()
        );

    /**
     * Per-chunk flag: this in-band overworld chunk still needs the upside-down mirror post-process
     * applied. The mirror is no longer run synchronously at {@code ChunkEvent.Load}; it is deferred and
     * re-applied over later ticks under a per-tick budget (see {@code WorldUpsideDownEvents} +
     * {@code TrainTickEvents}) so a streaming train doesn't spike the server tick. This marker is set the
     * moment a band chunk generates and cleared once the mirror has been applied.
     *
     * <p>Lives <b>on the chunk</b> (not a side saved-data set) so the marker and the mirrored blocks
     * persist atomically in the same {@code .mca} unit: on disk it is always "marker present ⟺ blocks not
     * yet mirrored". This makes the deferral crash-safe — a chunk saved un-mirrored keeps its marker and
     * re-enqueues on reload; one saved after applying has no marker and is never touched again. The marker
     * check-and-clear (on the single server thread) is the <b>sole</b> idempotency guarantee: {@code
     * applyMirror} re-snapshots the column each call, so a double-apply would mirror the mirror. Default
     * {@code FALSE} + {@code Codec.BOOL}; presence (via {@code hasData}) means "needs mirror". No
     * {@code copyOnDeath} (chunks don't respawn).</p>
     */
    public static final Supplier<AttachmentType<Boolean>> NEEDS_UPSIDE_DOWN_MIRROR =
        TYPES.register("needs_upside_down_mirror",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL)
                .build()
        );

    /**
     * Travelled-carriage reading (the same {@code effectiveTravelled} value the carts tiers use) at
     * the moment this player last opened a chest or barrel this life. The "no container" streak is
     * {@code effectiveTravelled - this}, driving the {@code no_container_100} / {@code no_container_1000}
     * advancements ("Not My Chest" / "Still Not My Chest"). Decorated pots deliberately do NOT touch it —
     * vases are fair game.
     *
     * <p>Its own attachment rather than a {@link games.brennan.dungeontrain.player.PlayerRunState} field
     * because that codec is at its 16-field cap (see {@link #RUN_SPAWN_X}). Serialized so the streak
     * survives a mid-run logout, and <b>no</b> {@code copyOnDeath}: the respawn clone starts at 0, which
     * is exactly the per-life reset wanted — the travelled counter resets with it.</p>
     */
    public static final Supplier<AttachmentType<Integer>> CARTS_AT_LAST_CONTAINER_OPEN =
        TYPES.register("carts_at_last_container_open",
            () -> AttachmentType.<Integer>builder(() -> 0)
                .serialize(Codec.INT)
                .build()
        );

    /**
     * Highest raw {@link games.brennan.dungeontrain.player.PlayerRunState#travelledCarriageIndex} this
     * player has stood at this life. With {@link #LONG_WAY_BACK_MIN_CARRIAGE} it drives "The Long Way
     * Back": reach carriage +threshold and carriage -threshold, in either order
     * ({@link games.brennan.dungeontrain.advancement.CartsBothDirectionsTrigger}). Same shape and
     * per-life reset as {@link #CARTS_AT_LAST_CONTAINER_OPEN}, for the same codec-cap reason.
     */
    public static final Supplier<AttachmentType<Integer>> LONG_WAY_BACK_MAX_CARRIAGE =
        TYPES.register("long_way_back_max_carriage",
            () -> AttachmentType.<Integer>builder(() -> 0)
                .serialize(Codec.INT)
                .build()
        );

    /** Lowest raw travelled-carriage index this life; see {@link #LONG_WAY_BACK_MAX_CARRIAGE}. */
    public static final Supplier<AttachmentType<Integer>> LONG_WAY_BACK_MIN_CARRIAGE =
        TYPES.register("long_way_back_min_carriage",
            () -> AttachmentType.<Integer>builder(() -> 0)
                .serialize(Codec.INT)
                .build()
        );

    /**
     * Per-life flag: has this player opened an ender chest, or a Dungeon Chest, Tribute
     * Chest or tribute vault ({@code AchievementEvents#markStashOpened}), during the current life? Gates
     * {@code contained_loop} ("Contained Loop"), granted on death after 1000+ carriages travelled
     * without ever dipping into the (cross-life, EnderChestPersistence-backed) ender-chest
     * stash or the others. The id keeps its first name so saved lives carry over.
     *
     * <p>Serialized so a mid-life logout can't launder the flag away, and <b>no</b> {@code copyOnDeath}
     * so every new life starts clean.</p>
     */
    public static final Supplier<AttachmentType<Boolean>> OPENED_ENDER_CHEST_THIS_LIFE =
        TYPES.register("opened_ender_chest_this_life",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL)
                .build()
        );

    /**
     * Emeralds this player has burned in a fire this life ({@code advancement/EmeraldAdvancements}).
     * {@code copyOnDeath}, because the count carries on through the death screen and the tribute room;
     * {@code EmeraldAdvancements#startLife} clears it as the next life starts.
     */
    public static final Supplier<AttachmentType<Long>> EMERALDS_BURNED_THIS_LIFE =
        TYPES.register("emeralds_burned_this_life",
            () -> AttachmentType.<Long>builder(() -> 0L)
                .serialize(Codec.LONG)
                .copyOnDeath()
                .build()
        );

    /**
     * Per-life flag: has this player's starting book burned during the current life? Once it has,
     * {@code the_far_start} ("The Far Start" — carry the book past the threshold unread) is out of
     * reach until the next life hands out a fresh book, so
     * {@link games.brennan.dungeontrain.advancement.LifeDisqualification} greys it out.
     *
     * <p>Serialized so a mid-life logout can't launder the flag away, and <b>no</b> {@code copyOnDeath}
     * so every new life starts clean — the same shape as {@link #OPENED_ENDER_CHEST_THIS_LIFE}.</p>
     */
    public static final Supplier<AttachmentType<Boolean>> STARTING_BOOK_BURNED_THIS_LIFE =
        TYPES.register("starting_book_burned_this_life",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL)
                .build()
        );

    /**
     * Per-life flag: has an apple or edible backpack been in this player's inventory this life? Rules out the apple challenges. See
     * {@link games.brennan.dungeontrain.advancement.LifeChallengeAdvancements}. Same shape as
     * {@link #OPENED_ENDER_CHEST_THIS_LIFE}: serialized, no {@code copyOnDeath}.
     */
    public static final Supplier<AttachmentType<Boolean>> HELD_APPLE_THIS_LIFE =
        TYPES.register("held_apple_this_life",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL)
                .build()
        );

    /**
     * Per-life flag: has this player eaten anything but melon this life? Rules out The Last Melon. See
     * {@link games.brennan.dungeontrain.advancement.LifeChallengeAdvancements}. Same shape as
     * {@link #OPENED_ENDER_CHEST_THIS_LIFE}: serialized, no {@code copyOnDeath}.
     */
    public static final Supplier<AttachmentType<Boolean>> ATE_NON_MELON_THIS_LIFE =
        TYPES.register("ate_non_melon_this_life",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL)
                .build()
        );

    /**
     * Per-life list of flatbeds (keyed by the anchor pIdx of the group after each) that have already
     * left this player a challenge melon. See {@code train.ChallengeMelonSpawner}. Cleared on respawn by
     * {@code LifeChallengeAdvancements#resetForNewLife}; serialized only while non-empty.
     */
    public static final Supplier<AttachmentType<List<Integer>>> CHALLENGE_MELON_FLATBEDS_THIS_LIFE =
        TYPES.register("challenge_melon_flatbeds_this_life",
            () -> AttachmentType.<List<Integer>>builder(() -> List.of())
                .serialize(Codec.INT.listOf(), list -> !list.isEmpty())
                .build()
        );

    /**
     * Per-life list of the rare advancements ({@code id@early} / {@code id@final}) this player has already been reported "close" to on the
     * Live Eye stream. See {@code event.LiveCloseCallEvents}. Cleared on respawn by
     * {@code LifeChallengeAdvancements#resetForNewLife}; serialized only while non-empty.
     */
    public static final Supplier<AttachmentType<List<String>>> CLOSE_CALLS_SENT_THIS_LIFE =
        TYPES.register("close_calls_sent_this_life",
            () -> AttachmentType.<List<String>>builder(() -> List.of())
                .serialize(Codec.STRING.listOf(), list -> !list.isEmpty())
                .build()
        );

    /**
     * Per-life flag: has this player worn armor (an elytra aside) this life? Rules out the naked challenges. See
     * {@link games.brennan.dungeontrain.advancement.LifeChallengeAdvancements}. Same shape as
     * {@link #OPENED_ENDER_CHEST_THIS_LIFE}: serialized, no {@code copyOnDeath}.
     */
    public static final Supplier<AttachmentType<Boolean>> WORE_ARMOR_THIS_LIFE =
        TYPES.register("wore_armor_this_life",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL)
                .build()
        );

    /**
     * Per-life flag: has this player broken any rule of "All at Once" / "The Challenge" this life — a
     * block broken, a chest or barrel opened, an ender chest opened, damage dealt, an apple held,
     * non-melon eaten or armor worn? See
     * {@link games.brennan.dungeontrain.advancement.AllAtOnceAdvancement}. Same shape as
     * {@link #OPENED_ENDER_CHEST_THIS_LIFE}: serialized, no {@code copyOnDeath}.
     */
    public static final Supplier<AttachmentType<Boolean>> ALL_AT_ONCE_LOST_THIS_LIFE =
        TYPES.register("all_at_once_lost_this_life",
            () -> AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL)
                .build()
        );

    /**
     * Travelled-carriage reading (the same {@code effectiveTravelled} value the carts tiers use) at
     * the moment this player last broke a block this life. The "no block broken" streak is
     * {@code effectiveTravelled - this}, driving the {@code no_break_100} / {@code no_break_1000}
     * advancements ("Look, Don't Touch" / "Museum Rules"). Every block counts — decorated pots
     * included, unlike {@link #CARTS_AT_LAST_CONTAINER_OPEN}, which vases deliberately never touch.
     *
     * <p>Its own attachment rather than a {@link games.brennan.dungeontrain.player.PlayerRunState} field
     * because that codec is at its 16-field cap (see {@link #RUN_SPAWN_X}). Serialized so the streak
     * survives a mid-run logout, and <b>no</b> {@code copyOnDeath}: the respawn clone starts at 0, which
     * is exactly the per-life reset wanted — the travelled counter resets with it.</p>
     */
    public static final Supplier<AttachmentType<Integer>> CARTS_AT_LAST_BLOCK_BREAK =
        TYPES.register("carts_at_last_block_break",
            () -> AttachmentType.<Integer>builder(() -> 0)
                .serialize(Codec.INT)
                .build()
        );

    /**
     * Effective carriages travelled when this player became a zombie (Dungeon Totems' Zombified curse),
     * or {@code -1} while they are not one. "Undead Commuter" is the gap at the cure
     * ({@link games.brennan.dungeontrain.advancement.TotemJourneyAdvancements}). Serialized so the ride
     * survives a logout; <b>no</b> {@code copyOnDeath}, since dying ends the curse uncured.
     */
    public static final Supplier<AttachmentType<Integer>> CARTS_AT_ZOMBIFIED =
        TYPES.register("carts_at_zombified",
            () -> AttachmentType.<Integer>builder(() -> -1)
                .serialize(Codec.INT)
                .build()
        );

    /**
     * The full stack of totems this player is holding for a "hold a full stack" advancement, as
     * {@code "<item id>@<carriages travelled when they took it up>"}, or empty. Not serialized: a logout
     * lets go of it, and so does dying.
     */
    public static final Supplier<AttachmentType<String>> HELD_TOTEM_STACK =
        TYPES.register("held_totem_stack",
            () -> AttachmentType.<String>builder(() -> "").build()
        );

    /**
     * How many times this player has paid Tribute to their own photo this life — each one triples the
     * next one's cost ({@link games.brennan.dungeontrain.compat.photo.OwnPhotoTribute#cost}).
     *
     * <p>Serialized so a mid-life logout can't reset the price, and <b>no</b> {@code copyOnDeath} so
     * every new life starts back at the base cost — the same shape as {@link #CARTS_AT_LAST_CONTAINER_OPEN}.</p>
     */
    public static final Supplier<AttachmentType<Integer>> OWN_PHOTO_TRIBUTES_THIS_LIFE =
        TYPES.register("own_photo_tributes_this_life",
            () -> AttachmentType.<Integer>builder(() -> 0)
                .serialize(Codec.INT)
                .build()
        );

    /**
     * A random id for this life, sent with every photo upload and Tribute so the relay can keep the
     * one-life photo leaderboards ({@link games.brennan.dungeontrain.compat.photo.SharedPhotos#lifeFields}).
     * Blank until the life's first photo event mints it.
     *
     * <p>Serialized so a mid-life logout keeps the same life, and <b>no</b> {@code copyOnDeath} so every
     * new life gets a new one — the same shape as {@link #OWN_PHOTO_TRIBUTES_THIS_LIFE}.</p>
     */
    public static final Supplier<AttachmentType<String>> PHOTO_LIFE_ID =
        TYPES.register("photo_life_id",
            () -> AttachmentType.<String>builder(() -> "")
                .serialize(Codec.STRING)
                .build()
        );

    /**
     * What this player has put in their Tribute Chest this run and may still take back
     * ({@link games.brennan.dungeontrain.tribute.TributeRunDeposits}).
     *
     * <p>Serialized so it is saved and rolled back together with the inventory, and <b>no</b>
     * {@code copyOnDeath}: what a past life left in the chest stays there.</p>
     */
    public static final Supplier<AttachmentType<games.brennan.dungeontrain.tribute.TributeRunDeposits>> TRIBUTE_RUN_DEPOSITS =
        TYPES.register("tribute_run_deposits",
            () -> AttachmentType.builder(() -> games.brennan.dungeontrain.tribute.TributeRunDeposits.NONE)
                .serialize(games.brennan.dungeontrain.tribute.TributeRunDeposits.CODEC)
                .build()
        );

    /**
     * Which advancement profile ({@link games.brennan.dungeontrain.player.DifficultyPartition} key) this
     * world's live advancement tree currently mirrors — see
     * {@link games.brennan.dungeontrain.advancement.AdvancementProfiles}. Blank means the legacy (Normal)
     * profile: every tree written before advancements were split by difficulty holds the combined
     * history, which is Normal's.
     *
     * <p>{@code copyOnDeath}: the advancement tree belongs to the player, not the body, so it survives a
     * respawn and so must the note of whose tree it is.</p>
     */
    /**
     * Advancements this player earned, or gained a criterion of, on this world's tree during Free Play.
     * Free Play never banks them, but the tree keeps them, so a later clean session's login absorb
     * ({@code AdvancementProfiles#absorb}) would bank them on trust; it skips these instead. Written
     * by {@code AdvancementProfiles#noteFreePlay}; never cleared, since the tree never forgets them.
     */
    public static final Supplier<AttachmentType<java.util.List<net.minecraft.resources.ResourceLocation>>> FREE_PLAY_ADVANCEMENTS =
        TYPES.register("free_play_advancements",
            () -> AttachmentType.<java.util.List<net.minecraft.resources.ResourceLocation>>builder(() -> java.util.List.of())
                .serialize(net.minecraft.resources.ResourceLocation.CODEC.listOf())
                .copyOnDeath()
                .build()
        );

    /**
     * Advancements a Free Play reset cleared on this world's tree ({@code StartAgainAdvancement#wipe},
     * world only). The saved profile still holds them, so the login replay leaves them cleared here and
     * the logout clean-up leaves them in the profile ({@code AdvancementProfiles#keptOffThisWorld}).
     */
    public static final Supplier<AttachmentType<java.util.List<net.minecraft.resources.ResourceLocation>>> FREE_PLAY_RESET_ADVANCEMENTS =
        TYPES.register("free_play_reset_advancements",
            () -> AttachmentType.<java.util.List<net.minecraft.resources.ResourceLocation>>builder(() -> java.util.List.of())
                .serialize(net.minecraft.resources.ResourceLocation.CODEC.listOf())
                .copyOnDeath()
                .build()
        );

    /**
     * Which attempt of its profile this world's advancement tree belongs to ({@code BurritoClock#attempt}).
     * Lower than the profile's means the profile was reset since, here or in another world. 1 when absent:
     * a world from before resets were tracked holds first-attempt progress.
     */
    public static final Supplier<AttachmentType<Integer>> ADVANCEMENT_ATTEMPT =
        TYPES.register("advancement_attempt",
            () -> AttachmentType.<Integer>builder(() -> 1)
                .serialize(Codec.INT)
                .copyOnDeath()
                .build()
        );

    public static final Supplier<AttachmentType<String>> ADVANCEMENT_PARTITION =
        TYPES.register("advancement_partition",
            () -> AttachmentType.<String>builder(() -> "")
                .serialize(Codec.STRING)
                .copyOnDeath()
                .build()
        );

    /**
     * Per-player profile key ({@code ProfileKey.current}) the player's carried inventory and XP belong
     * to, stamped at every login on a dedicated server. A difficulty change there waits for the next
     * restart, so a player who logs in to find the server on another difficulty is starting a new run:
     * {@code DifficultyRestartBankEvents} banks what they carry under this key and loads the new
     * profile's. Blank until the first login that stamps it.
     */
    public static final Supplier<AttachmentType<String>> LOADOUT_PARTITION =
        TYPES.register("loadout_partition",
            () -> AttachmentType.<String>builder(() -> "")
                .serialize(Codec.STRING, key -> !key.isEmpty())
                .copyOnDeath()
                .build()
        );

    /**
     * How many times this player has walked into each dimensional sub-variant that carries visit
     * rules (ordered steps, seen again, weight after the Xth visit) — see
     * {@code portal/PortalRoomVisits}. Keyed by room name.
     *
     * <p>{@code copyOnDeath}: visits count per player for good, so a lobby seen in one life is not
     * offered again in the next.</p>
     */
    public static final Supplier<AttachmentType<java.util.Map<String, Integer>>> PORTAL_ROOM_VISITS =
        TYPES.register("portal_room_visits",
            () -> AttachmentType.<java.util.Map<String, Integer>>builder(() -> java.util.Map.of())
                .serialize(Codec.unboundedMap(Codec.STRING, Codec.INT), map -> !map.isEmpty())
                .copyOnDeath()
                .build()
        );

    /**
     * This player's per-pair marks for visit-ruled rooms in this world: rooms stamped for them and not
     * yet walked into, and pairs whose visit was already counted — see
     * {@code portal/PortalRoomPairMarks}. On the player so a save and quit keeps them; {@code copyOnDeath}
     * like the visit counts they go with.
     */
    public static final Supplier<AttachmentType<games.brennan.dungeontrain.portal.PortalRoomPairMarks>>
        PORTAL_ROOM_PAIR_MARKS = TYPES.register("portal_room_pair_marks",
            () -> AttachmentType.builder(() -> games.brennan.dungeontrain.portal.PortalRoomPairMarks.EMPTY)
                .serialize(games.brennan.dungeontrain.portal.PortalRoomPairMarks.CODEC, marks -> !marks.isEmpty())
                .copyOnDeath()
                .build()
        );

    /**
     * The consignment trader market's items in flight for this player (escrowed requests, delivered
     * tokens awaiting an ack) — see {@code market/MarketPlayerData}. On the player so it saves in the same
     * file as the inventory; {@code copyOnDeath} so nothing in flight is lost.
     */
    public static final Supplier<AttachmentType<games.brennan.dungeontrain.market.MarketPlayerData>> MARKET =
        TYPES.register("market",
            () -> AttachmentType.builder(() -> games.brennan.dungeontrain.market.MarketPlayerData.EMPTY)
                .serialize(games.brennan.dungeontrain.market.MarketPlayerData.CODEC, d -> !d.isEmpty())
                .copyOnDeath()
                .build()
        );

    private ModDataAttachments() {}

    /**
     * The carriage a player stood on when they last left this world
     * ({@link games.brennan.dungeontrain.player.leave.LastTrainSpot}), written at logout and read at
     * the next login so they land where they left instead of at the front of the train.
     *
     * <p><b>Presence is the "recorded?" flag</b> (same idiom as {@link #RUN_SPAWN_X}): test
     * {@code hasData} first. Removed at a logout off the train. Serialized, and no
     * {@code copyOnDeath}: a new life starts wherever respawning puts it.</p>
     */
    public static final Supplier<AttachmentType<LastTrainSpot>> LAST_TRAIN_SPOT =
        TYPES.register("last_train_spot",
            () -> AttachmentType.<LastTrainSpot>builder(() -> LastTrainSpot.NONE)
                .serialize(LastTrainSpot.CODEC)
                .build()
        );

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
    }
}
