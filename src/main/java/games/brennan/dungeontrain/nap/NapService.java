package games.brennan.dungeontrain.nap;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.survey.SurveyManager;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestCommit;
import games.brennan.dungeontrain.backup.NapBackupUpload;
import games.brennan.dungeontrain.backup.PlayerBackupEvents;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.compat.PlayerMobLifeBridge;
import games.brennan.dungeontrain.compat.photo.album.CarriedPhotos;
import games.brennan.dungeontrain.difficulty.BoardingProgressData;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.event.RunStatsEvents;
import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.narrative.NarrativeProgressData;
import games.brennan.dungeontrain.trainperks.TimedPotAppleState;
import games.brennan.dungeontrain.nap.party.AwayRuns;
import games.brennan.dungeontrain.nap.party.GuestHandOver;
import games.brennan.dungeontrain.nap.party.PartyRunData;
import games.brennan.dungeontrain.nap.party.PartySave;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.player.SharedRun;
import games.brennan.dungeontrain.net.NapBackupResultPacket;
import games.brennan.dungeontrain.net.NapSavedPacket;
import games.brennan.dungeontrain.net.ShowNapPromptPacket;
import games.brennan.dungeontrain.player.PlayerRunState;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.world.RunWorldNames;
import games.brennan.dungeontrain.worldgen.BandLabel;
import games.brennan.dungeontrain.worldgen.WorldGenCycle;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The server half of a nap: offer it, and on Main Menu save the player to a {@link NapSnapshot} and
 * tell the client to leave and delete the world ({@link NapSavedPacket}), after the feedback survey and
 * Contribute page ({@code NarrativeDeathScreen#afterNap}).
 *
 * <p>Each offer also backs the player up to the relay and tells the client how that went
 * ({@link NapBackupResultPacket}). With the copy stored Main Menu skips its confirmation; without one it
 * asks first, and its Try Online Backup takes another backup ({@link #onTryBackup}).</p>
 *
 * <p>The offer is remembered per player with the bed it came from, so an answer only counts for a
 * prompt the server actually sent, and the bed is checked again before saving: it could have been
 * broken while the screen was open.</p>
 */
public final class NapService {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** {@code TrainRelocation}'s calibrated carriage length, for the carriage number only. */
    static final double BLOCKS_PER_CARRIAGE = games.brennan.dungeontrain.event.TrainRelocation.BLOCKS_PER_CARRIAGE;

    /** What the relay is told caused the backup taken for an offer. */
    private static final String BACKUP_TRIGGER = "nap_prompt";

    private record Offer(BlockPos bedPos, boolean night) {}

    /** Server-thread only. */
    private static final Map<UUID, Offer> OFFERS = new HashMap<>();

    private NapService() {}

    /** What a bed or anchor use came to, for the caller's feedback. */
    public enum Outcome {
        /** The prompt is open. */
        OFFERED,
        /** No nap here; vanilla carries on as if this class did not exist. */
        NONE,
        /** A spot that works, but monsters are nearby: vanilla's "monsters nearby" refusal. */
        MONSTERS,
        /** The slot this run would be saved in holds one from a friend's world. */
        FRIENDS_RUN
    }

    /** Whether the save would replace a run {@code host} has waiting in a friend's world. */
    private static boolean savedElsewhere(ServerPlayer host) {
        String slot = NapSlot.keyFor(RunIntegrity.isCheated(host), host.serverLevel().getDifficulty(),
            games.brennan.dungeontrain.cheat.OffRecordWorld.profile());
        return NapStore.local().load(host.getUUID(), slot).filter(nap -> nap.guestOf() != null).isPresent();
    }

    /** Ask {@code player} about a nap at the bed or anchor at {@code spot}, if it and the run allow one. */
    public static Outcome offer(ServerPlayer player, BlockPos spot, boolean night) {
        MinecraftServer server = player.getServer();
        if (!NapEligibility.runAllowsNap(player) || levelIdOf(server) == null) return Outcome.NONE;
        if (!NapEligibility.spotWorks(player.serverLevel(), spot)) return Outcome.NONE;
        if (NapEligibility.restBlocked(player, spot)) return Outcome.MONSTERS;
        boolean owner = server.isSingleplayerOwner(player.getGameProfile());
        if (owner && SharedRun.othersHere(server)) {
            PartySave.open(player, spot, night);
            return Outcome.OFFERED;
        }
        // The host is asking everyone to get to a bed: this is that, not a save of their own.
        if (!owner && PartySave.guestRests(player, spot)) return Outcome.OFFERED;
        if (owner && savedElsewhere(player)) return Outcome.FRIENDS_RUN;
        Offer offer = new Offer(spot.immutable(), night);
        OFFERS.put(player.getUUID(), offer);
        LOGGER.info("[DungeonTrain] Nap offered to {} ({}) at {}", player.getName().getString(),
            night ? "night" : "day", spot);
        // Prompt first: the backup's result must find it open.
        DungeonTrainNet.sendTo(player, new ShowNapPromptPacket(night, NetworkConsentMirror.isGranted(player)));
        backUp(player, offer);
        return Outcome.OFFERED;
    }

    /** Try Online Backup on the confirmation: another backup for the prompt that is open, if one is. */
    public static void onTryBackup(ServerPlayer player) {
        Offer offer = OFFERS.get(player.getUUID());
        if (offer == null) return;
        if (!backUp(player, offer)) DungeonTrainNet.sendTo(player, new NapBackupResultPacket(false));
    }

    /** Back the player up for {@code offer}, its result going to their prompt. False without internet consent. */
    private static boolean backUp(ServerPlayer player, Offer offer) {
        MinecraftServer server = player.getServer();
        UUID playerId = player.getUUID();
        return PlayerBackupEvents.backUpNow(player, BACKUP_TRIGGER, stored -> backupResult(server, playerId, offer, stored));
    }

    /** How the backup for {@code offer} went: tell its prompt, if that is still the open one. Any thread. */
    private static void backupResult(MinecraftServer server, UUID playerId, Offer offer, boolean stored) {
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player == null || OFFERS.get(playerId) != offer) return;
            LOGGER.info("[DungeonTrain] Nap offer: {} is {}", player.getName().getString(),
                stored ? "backed up, no confirmation needed" : "not backed up, Main Menu asks first");
            DungeonTrainNet.sendTo(player, new NapBackupResultPacket(stored));
        });
    }

    /** The line for a run waiting in a friend's world, or null for any other outcome. */
    public static Component refusalMessage(Outcome outcome) {
        return outcome == Outcome.FRIENDS_RUN ? Component.translatable("chat.dungeontrain.nap.friends_run") : null;
    }

    /** Tells {@code player} why a spot offers no nap, as a short action-bar line; most outcomes say nothing. */
    public static void tellRefusal(ServerPlayer player, Outcome outcome) {
        Component line = refusalMessage(outcome);
        if (line != null) player.displayClientMessage(line, true);
    }

    public static void forget(UUID player) {
        OFFERS.remove(player);
    }

    static void clear() {
        OFFERS.clear();
    }

    public static void onResponse(ServerPlayer player, boolean accepted) {
        Offer offer = OFFERS.remove(player.getUUID());
        if (offer == null) return;
        if (!accepted) {
            if (offer.night() && player.isSleeping()) player.stopSleepInBed(true, true);
            return;
        }
        String levelId = levelIdOf(player.getServer());
        if (levelId == null || !NapEligibility.canNap(player, offer.bedPos())) {
            refuse(player, "no longer eligible");
            return;
        }
        // The prompt doesn't pause the game, so a mob may have walked up to the anchor or obelisk since.
        if (NapEligibility.isAnchorOrObelisk(player.level().getBlockState(offer.bedPos()))
            && NapEligibility.hostilesNearby(player, offer.bedPos())) {
            LOGGER.info("[DungeonTrain] Nap for {} refused: hostile mobs nearby", player.getName().getString());
            player.displayClientMessage(Component.translatable("block.minecraft.bed.not_safe"), true);
            return;
        }
        if (!player.getServer().isSingleplayerOwner(player.getGameProfile())) {
            String failure = GuestHandOver.begin(player, offer.bedPos(), true);
            if (failure != null) refuse(player, failure);
            return;
        }
        if (NapGuests.othersConnected(player.getServer())) {
            refuse(player, "another player is connecting");
            return;
        }
        saveAndLeave(player, levelId, offer.bedPos());
    }

    /** The host's half of a save with others on ({@link PartySave}): their guests are saved and gone. False when it failed. */
    public static boolean saveParty(ServerPlayer host, BlockPos spot) {
        String levelId = levelIdOf(host.getServer());
        if (levelId == null) {
            refuse(host, "not a generated run world");
            return false;
        }
        return saveAndLeave(host, levelId, spot);
    }

    private static boolean saveAndLeave(ServerPlayer player, String levelId, BlockPos spot) {
        String failure = save(player, levelId, spot);
        if (failure != null) {
            refuse(player, failure);
            return false;
        }
        sendSurveyQuestions(player);
        sendLifetimeStats(player);
        DungeonTrainNet.sendTo(player, new NapSavedPacket(levelId));
        return true;
    }

    /**
     * Write {@code player}'s nap for the world {@code levelId}, taken at {@code spot}. Returns null once
     * it is saved, or why it could not be. The caller has already checked the nap is allowed.
     */
    private static String save(ServerPlayer player, String levelId, BlockPos spot) {
        // The nap carries the player off in a file of its own, so their Dungeon Chest is written first.
        if (!DungeonChestCommit.now(player)) return "the player could not be saved";
        NapSnapshot captured = capture(player, levelId, spot);
        NapSnapshot withParty;
        try {
            withParty = withParty(player, levelId, captured);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Nap for {}: another player's run could not be kept", player.getName().getString(), e);
            return "another player's run could not be kept";
        }
        NapSnapshot nap = withParty.withMarket(MarketService.handOver(player));
        try {
            String slot = NapSlot.keyFor(nap.cheated(), player.serverLevel().getDifficulty(), games.brennan.dungeontrain.cheat.OffRecordWorld.profile());
            NapStore.local().save(player.getUUID(), slot, nap, NapBackupUpload.onSaved(
                NetworkConsentMirror.isGranted(player), player.getUUID(), player.getGameProfile().getName(), slot, nap,
                NapBackupUpload.TRIGGER_NAP));
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Nap for {} could not be saved", player.getName().getString(), e);
            MarketService.takeBack();
            return "save failed";
        }
        PartySave.closeWorld();
        LOGGER.info("[DungeonTrain] Nap {} saved for {}: save=#{} x={} carriage={} band={} direction={} cheated={}",
            nap.napId(), player.getName().getString(), PlayerRunState.napSavesIn(nap.runExtras()),
            Math.round(nap.x()), nap.carriage(), nap.band(), nap.direction(), nap.cheated());
        return null;
    }

    /**
     * {@code nap} carrying the shared run it belongs to, with the runs of everyone who is not here kept in it
     * ({@link AwayRuns}): the world is thrown away after this. Unchanged for a run nobody ever joined.
     */
    private static NapSnapshot withParty(ServerPlayer host, String levelId, NapSnapshot nap) throws IOException {
        MinecraftServer server = host.getServer();
        PartyRunData data = PartyRunData.get(server);
        if (!data.shared() && !NapGuests.othersSaved(server, host.getUUID())) return nap;
        data.markShared();
        server.overworld().getDataStorage().save(); // what the files are read for below
        java.util.Set<UUID> online = server.getPlayerList().getPlayers().stream().map(ServerPlayer::getUUID)
            .collect(java.util.stream.Collectors.toSet());
        AwayRuns.World world = new AwayRuns.World(server.getWorldPath(LevelResource.ROOT).normalize(), levelId,
            host.getUUID(), host.getGameProfile().getName(), modVersion(), WorldGenCycle.fromConfig(), nap.x(),
            System.currentTimeMillis());
        return nap.withParty(AwayRuns.collect(world, data.host(), online)
            .withPort(server.isPublished() ? Math.max(0, server.getPort()) : 0));
    }

    /**
     * A bed save without the bed, for the host alone on a shared world who has been idle too long
     * ({@code event/MultiplayerAfk}). Every rule a bed has still applies: a run that allows a nap, the
     * player on the train, no hostile mob nearby (the stricter anchor test, since no band is ruled
     * out by a bed that would explode), and nobody else joining this world. Returns the
     * world's id once the nap is saved, or null when a bed would have refused; the caller then only
     * saves and closes the world.
     */
    public static String afkSave(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        String levelId = levelIdOf(server);
        BlockPos spot = player.blockPosition();
        String refusal = afkRefusal(levelId != null, NapEligibility.runAllowsNap(player),
            () -> NapEligibility.playerOnTrain(player),
            () -> NapEligibility.hostilesNearby(player, spot),
            () -> NapGuests.othersConnected(server));
        if (refusal == null) refusal = save(player, levelId, spot);
        if (refusal != null) {
            LOGGER.info("[DungeonTrain] AFK bed save for {} not taken: {}", player.getName().getString(), refusal);
            return null;
        }
        OFFERS.remove(player.getUUID());
        return levelId;
    }

    /** Why an AFK bed save is refused, or null when it may go ahead. Checked in a bed's own order. */
    static String afkRefusal(boolean generatedWorld, boolean runAllows, java.util.function.BooleanSupplier onTrain,
                             java.util.function.BooleanSupplier hostilesNearby,
                             java.util.function.BooleanSupplier othersConnected) {
        if (!generatedWorld) return "not a generated run world";
        if (!runAllows) return "the run does not allow a nap";
        if (!onTrain.getAsBoolean()) return "not on the train";
        if (hostilesNearby.getAsBoolean()) return "hostile mobs nearby";
        if (othersConnected.getAsBoolean()) return "another player is connecting";
        return null;
    }

    /** Lifetime totals for the farewell's "a life ongoing" page, sent ahead of {@link NapSavedPacket}. */
    private static void sendLifetimeStats(ServerPlayer player) {
        try {
            DungeonTrainNet.sendTo(player, RunStatsEvents.napPacket(player));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Nap: lifetime stats could not be sent to {}", player.getName().getString(), e);
        }
    }

    /**
     * The feedback questions a death sends, so the client's nap farewell ({@code NapQuit}) can show the
     * survey before leaving. Sent ahead of {@link NapSavedPacket} on the same connection, so they land
     * first; an empty list when the player hasn't consented, which leaves only the Contribute page.
     */
    private static void sendSurveyQuestions(ServerPlayer player) {
        try {
            SurveyManager.get().onPlayerDeath(player);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Nap: survey questions could not be sent to {}", player.getName().getString(), e);
        }
    }

    /**
     * This world is deleted once the nap is taken, and an Exposure photo's picture lives in it, so the
     * photos the player carries, and the run's camera shots, are kept outside any world first
     * ({@link CarriedPhotos#keep});
     * without it they wake as blank paper. A failure only costs the pictures, never the nap.
     */
    private static void keepCarriedPhotos(ServerPlayer player) {
        try {
            CarriedPhotos.keep(player);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Nap: photos carried by {} not kept", player.getName().getString(), e);
        }
    }

    public static NapSnapshot capture(ServerPlayer player, String levelId, BlockPos bedPos) {
        MinecraftServer server = player.getServer();
        keepCarriedPhotos(player);
        CompoundTag playerTag = NapPerkTimers.rebased(player.saveWithoutId(new CompoundTag()), server.overworld().getGameTime());
        // The train's X (the bed's, as the carriage stands now), not wherever the player happens to be.
        NapTrainSpot spot = NapTrainSpot.at(player.serverLevel(), bedPos);
        double x = spot.xOr(player.getX());
        String band = "";
        try {
            band = BandLabel.bandAt(server.overworld(), Mth.floor(x));
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] Nap: no band label at x={}", x, e);
        }
        // Flushed first, so the files read below are this moment's.
        player.getAdvancements().save();
        player.getStats().save();
        String advancements = readPlayerFile(server, LevelResource.PLAYER_ADVANCEMENTS_DIR, player.getUUID());
        String stats = readPlayerFile(server, LevelResource.PLAYER_STATS_DIR, player.getUUID());
        CompoundTag narrative = new CompoundTag();
        try {
            narrative = NarrativeProgressData.get(server.overworld()).exportFor(player.getUUID());
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Nap: narrative progress not carried", e);
        }
        // The run-state fields the attachment codec can't hold (the rest are in playerTag already).
        CompoundTag runExtras = new CompoundTag();
        try {
            // This nap counts itself: the woken life has been saved one more time.
            runExtras = PlayerRunState.withNapSaved(
                player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).napExtras(player.registryAccess()));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Nap: run-state extras not carried", e);
        }
        // Per-player streak counters hold offset-inclusive values, so the woken world takes this offset.
        int difficultyOffset = DungeonTrainWorldData.get(server.overworld()).getDifficultyTravelledOffset();
        return new NapSnapshot(UUID.randomUUID(), System.currentTimeMillis(), modVersion(),
            levelId, playerTag, x, (int) Math.floor(x / BLOCKS_PER_CARRIAGE), band, facingAlongX(player),
            BoardingProgressData.get(server.overworld()).travelledCarriageIndex(), RunIntegrity.isCheated(player),
            // Test mode and Server Test record their own profile in place of the difficulty, so NapSlot
            // can never match such a nap to a live slot.
            games.brennan.dungeontrain.cheat.OffRecordWorld.profileOr(server.getWorldData().getDifficulty().getKey()),
            advancements, stats, narrative,
            runExtras, difficultyOffset).withPlace(placeAt(server, x))
            // The bed's carriage number, so the woken train numbers on from here instead of from 0.
            .withPIdx(spot.carriageOr(
                games.brennan.dungeontrain.train.TrainCarriageAppender.lastCarriageIndex(player.getUUID())))
            // How they treated PlayerMobs so far, which the echo of this life is made from.
            .withEchoLife(PlayerMobLifeBridge.exportLife(player))
            .withPotApple(potApple(player));
    }

    /** The player's pot apple clock and apples owed, for the world they wake in; empty when unreadable. */
    private static CompoundTag potApple(ServerPlayer player) {
        try {
            return TimedPotAppleState.get(player.getServer()).exportFor(player.getUUID());
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Nap: pot apple progress not carried", e);
            return new CompoundTag();
        }
    }

    /** The train's band place at {@code x} plus the world's reverse-slide state, or null with no layout. */
    private static NapSnapshot.Place placeAt(MinecraftServer server, double x) {
        try {
            WorldGenCycle.BandPosition pos = WorldGenCycle.fromConfig().bandPosition(Mth.floor(x));
            if (pos == null) return null;
            DungeonTrainWorldData data = DungeonTrainWorldData.get(server.overworld());
            return new NapSnapshot.Place(pos, data.getReverseOriginX(), data.getReverseReachX(),
                data.getReverseEarned(), data.getReverseSlide());
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Nap: band place not recorded at x={}; it will wake by X", x, e);
            return null;
        }
    }

    /** {@code <dir>/<uuid>.json} of this world as text, or empty when it is missing or unreadable. */
    private static String readPlayerFile(MinecraftServer server, LevelResource dir, UUID player) {
        Path file = server.getWorldPath(dir).resolve(player + ".json");
        if (!Files.isRegularFile(file)) return "";
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Nap: could not read {}; not carried", file, e);
            return "";
        }
    }

    public static String modVersion() {
        return net.neoforged.fml.ModList.get().getModContainerById(DungeonTrain.MOD_ID)
            .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
    }

    /** +1 facing +X, -1 facing -X: the X part of the look vector is {@code -sin(yaw)}. */
    static int facingAlongX(ServerPlayer player) {
        return -Mth.sin(player.getYRot() * Mth.DEG_TO_RAD) >= 0 ? 1 : -1;
    }

    /** The world's save folder, when it is one DT generated (and so may delete); otherwise null. */
    public static String levelIdOf(MinecraftServer server) {
        if (server == null) return null;
        try {
            String id = server.getWorldPath(LevelResource.ROOT).normalize().getFileName().toString();
            return RunWorldNames.isAutoGenerated(id) ? id : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static void refuse(ServerPlayer player, String why) {
        LOGGER.info("[DungeonTrain] Nap for {} refused: {}", player.getName().getString(), why);
        player.displayClientMessage(Component.translatable("chat.dungeontrain.nap.failed")
            .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC), true);
        if (player.isSleeping()) player.stopSleepInBed(true, true);
    }
}
