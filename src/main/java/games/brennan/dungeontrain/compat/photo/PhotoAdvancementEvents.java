package games.brennan.dungeontrain.compat.photo;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.BandAdvancements;
import games.brennan.dungeontrain.advancement.EnchiridionAdvancements;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import games.brennan.dungeontrain.advancement.TerraOmnia;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.compat.EchoIdentity;
import games.brennan.dungeontrain.event.PlayerActivityTracker;
import games.brennan.dungeontrain.event.StartingBookEvents;
import games.brennan.dungeontrain.narrative.TechnobladePigNames;
import games.brennan.pigmanvillagers.api.PigmanVillagersApi;
import games.brennan.playermob.entity.PlayerMobEntity;
import io.github.mortuusars.exposure.neoforge.api.event.FrameAddedEvent;
import io.github.mortuusars.exposure.util.ExtraData;
import io.github.mortuusars.exposure.world.camera.frame.Frame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Rabbit;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.neoforged.neoforge.common.Tags;
import games.brennan.dungeontrain.event.RunStatsEvents;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.PhotoBiomesPacket;
import games.brennan.dungeontrain.net.PhotoSetResetPacket;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.worldgen.WorldGenCycle;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Feeds The Enchiridion's camera advancements ({@link EnchiridionAdvancements}).
 *
 * <p>A photo is read off Exposure's server-side {@link FrameAddedEvent}, which every camera posts —
 * the Polaroid and DT's disposable camera alike — the moment the frame lands on the camera. Only a
 * player's shot counts; a PlayerMob's own photo (it photographs its giver) is credited to the subject
 * instead, when they pick the print up ({@link #onPickup}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PhotoAdvancementEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Player persistent-data key: the distinct biome ids this player has photographed. */
    static final String PHOTO_BIOMES_KEY = "dungeontrain_photo_biomes";

    /** Player persistent-data key: which photo set ({@link GlobalPhotoProgress.Tally#set}) this world's tallies belong to. */
    static final String PHOTO_SET_KEY = "dungeontrain_photo_set";

    /** {@code gameplay_action} fired once every biome has been photographed. */
    static final String PHOTOGRAPHED_EVERY_BIOME = "photographed_every_biome";

    private PhotoAdvancementEvents() {}

    @SubscribeEvent
    public static void onFrameAdded(FrameAddedEvent event) {
        if (!(event.getCameraHolderEntity() instanceof ServerPlayer player)) return;
        // A shot is play wherever it is taken: it restarts the progress window and refreshes the idle
        // clocks before the triggers below run, so the shot itself can never be refused as idle.
        PlayerActivityTracker.creditProgress(player, "took a photo");
        player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).incrementPhotoShots(games.brennan.dungeontrain.nap.NapGateData.step(player));
        rememberSubjects(player, event);
        LiveMomentPhotos.onFrameAdded(player, event.getFrame());
        // Every advancement this shot earns remembers it — see AdvancementPhotoCapture.
        // and each one it moved along without earning gets a line in chat — see PhotoProgressNotice.
        AdvancementPhotoCapture.during(event.getFrame(),
                () -> PhotoProgressNotice.during(player, () -> photoTriggers(player, event)));
    }

    private static void photoTriggers(ServerPlayer player, FrameAddedEvent event) {
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, EnchiridionAdvancements.TOOK_PHOTO);
        try {
            ExtraData data = event.getFrame().extraData();
            List<LivingEntity> inFrame = event.getEntitiesInFrame();
            ModAdvancementTriggers.PHOTO_SUBJECT.get().trigger(player,
                    PhotoSubjects.keys(facts(player, data, inFrame), PhotoScene.of(player, inFrame)));
            SelfieChallengeHints.send(player, event, data.getOrDefault(Frame.SELFIE, false));
            if (SelfieStreamTv.earns(player, data.getOrDefault(Frame.SELFIE, false))) {
                ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, EnchiridionAdvancements.SELFIE_WITH_OWN_STREAM);
            }
            BeaconPhotoHints.onShot(player, event);
            PhotoCounts.record(player, PhotoSubjectTally.of(player, inFrame));
            PhotoFinalMoments.remember(player, event.getFrame(), inFrame);
            data.get(Frame.BIOME).ifPresent(biome -> recordBiome(player, biome));
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't read photo subjects for {}: {}", player.getName().getString(), e.toString());
        }
    }

    /** Hold what the shot shows until its print uploads — the relay's photo-subject boards. */
    private static void rememberSubjects(ServerPlayer player, FrameAddedEvent event) {
        try {
            Frame frame = event.getFrame();
            if (!frame.identifier().isId()) return;
            PhotoSubjectTally.record(frame.identifier().id(), PhotoSubjectTally.of(player, event.getEntitiesInFrame()));
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] Couldn't tally photo subjects for {}: {}", player.getName().getString(), e.toString());
        }
    }

    /**
     * Carry the photo tallies across worlds ({@link GlobalPhotoProgress}), give older photos their one-time
     * Terra Omnia credit ({@link PhotoBiomeRideCredit}), then tell the client which biomes the photos already
     * cover, so the biome album matches.
     */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        GlobalPhotoProgress.Tally world = worldTally(player);
        GlobalPhotoProgress.Tally merged = world.merge(GlobalPhotoProgress.read(player.getUUID()));
        if (!merged.sameTallies(world)) writeWorldTally(player, merged);
        mirrorTally(player);
        PhotoBiomeRideCredit.apply(player, world.biomes());
        // Photos that already cover every biome Terra Omnia asks for earn Coffee Table Book without another shot.
        checkEveryBiome(player, player.getPersistentData().getList(PHOTO_BIOMES_KEY, Tag.TAG_STRING));
        // Zombies and skeletons already in Most Wanted count toward Family Photo and Skeleton Crew once the
        // client reports their photos (PhotoAlbumReportPacket → SharedPhotoCriteria#onAlbumReport).
        syncPhotographedBiomes(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        GlobalPhotoProgress.evict(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        GlobalPhotoProgress.flushAndClearAll();
    }

    /**
     * Push this world's tallies to the cross-world copy. A Free Play run keeps its own. Login has already
     * brought this world up to the current photo set, so a lower number here is only the tag lost with the
     * rest of the persistent data at a respawn.
     */
    static void mirrorTally(ServerPlayer player) {
        if (RunIntegrity.isOffRecord(player)) return;
        GlobalPhotoProgress.Tally world = worldTally(player);
        int current = GlobalPhotoProgress.read(player.getUUID()).set();
        GlobalPhotoProgress.merge(player.getUUID(), world.set() < current ? world.inSet(current) : world);
    }

    /**
     * An advancement reset: the photo counts and photographed biomes start again at zero, here and in every
     * other world, and the client puts the photos it holds away as an earlier set. A perks test world resets
     * only its own tallies: its profile is not the player's real one.
     */
    public static void startNewSet(ServerPlayer player) {
        GlobalPhotoProgress.Tally banked = GlobalPhotoProgress.read(player.getUUID());
        GlobalPhotoProgress.Tally fresh = banked.startSet(Math.max(banked.set(), worldTally(player).set()) + 1);
        writeWorldTally(player, fresh);
        if (!RunIntegrity.isOffRecordWorld()) {
            GlobalPhotoProgress.merge(player.getUUID(), fresh);
            DungeonTrainNet.sendTo(player, PhotoSetResetPacket.INSTANCE);
        }
        syncPhotographedBiomes(player);
    }

    private static GlobalPhotoProgress.Tally worldTally(ServerPlayer player) {
        CompoundTag countsTag = player.getPersistentData().getCompound(PhotoCounts.KEY);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String category : countsTag.getAllKeys()) counts.put(category, countsTag.getInt(category));
        Set<String> biomes = new LinkedHashSet<>();
        for (Tag t : player.getPersistentData().getList(PHOTO_BIOMES_KEY, Tag.TAG_STRING)) biomes.add(t.getAsString());
        return new GlobalPhotoProgress.Tally(counts, biomes, false, player.getPersistentData().getInt(PHOTO_SET_KEY));
    }

    private static void writeWorldTally(ServerPlayer player, GlobalPhotoProgress.Tally tally) {
        CompoundTag countsTag = new CompoundTag();
        tally.counts().forEach(countsTag::putInt);
        player.getPersistentData().put(PhotoCounts.KEY, countsTag);
        ListTag biomes = new ListTag();
        for (String biome : tally.biomes()) biomes.add(StringTag.valueOf(biome));
        player.getPersistentData().put(PHOTO_BIOMES_KEY, biomes);
        player.getPersistentData().putInt(PHOTO_SET_KEY, tally.set());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) syncPhotographedBiomes(player);
    }

    private static void syncPhotographedBiomes(ServerPlayer player) {
        ListTag seen = player.getPersistentData().getList(PHOTO_BIOMES_KEY, Tag.TAG_STRING);
        List<String> biomes = new java.util.ArrayList<>(seen.size());
        for (Tag t : seen) biomes.add(t.getAsString());
        DungeonTrainNet.sendTo(player, new PhotoBiomesPacket(biomes, worldTally(player).counts()));
    }

    /** Each animal or mob a collection gains keeps its own photo (when a photo is behind it). */
    @SubscribeEvent
    public static void onProgress(AdvancementEvent.AdvancementProgressEvent event) {
        if (event.getProgressType() != AdvancementEvent.AdvancementProgressEvent.ProgressType.GRANT) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        AdvancementPhotoCapture.onCriterion(player, event.getAdvancement(), event.getCriterionName());
        PhotoProgressNotice.noteCollection(player, event.getAdvancement());
        SharedPhotoCriteria.share(player, event.getAdvancement(), event.getCriterionName());
    }

    /** A print a PlayerMob took and tossed to its subject: whoever catches it earned "Candid". */
    @SubscribeEvent
    public static void onPickup(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        if (!event.getItemEntity().getPersistentData().getBoolean(StartingBookEvents.ENTITY_TAG_HANDED_PHOTO)) return;
        AdvancementPhotoCapture.during(event.getOriginalStack(), () ->
                ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, EnchiridionAdvancements.PHOTOGRAPHED_BY_PLAYERMOB));
    }

    private static PhotoSubjects.Facts facts(ServerPlayer player, ExtraData data, List<LivingEntity> inFrame) {
        Set<String> types = new HashSet<>();
        boolean playerMob = false, friend = false, echo = false, ownEcho = false, otherEcho = false;
        boolean pigman = false, killerBunny = false, techno = false;
        for (LivingEntity e : inFrame) {
            if (e == player) continue;
            types.add(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString());
            if (e instanceof PlayerMobEntity mob) {
                playerMob = true;
                if (mob.feelingToward(player) > RunStatsEvents.FRIEND_FEELING_MIN) friend = true;
                if (EchoIdentity.sourcePlayer(e).isPresent()) {
                    echo = true;
                    if (EchoIdentity.isOwnEcho(e, player.getUUID())) ownEcho = true;
                    else otherEcho = true;
                }
            }
            if (PigmanVillagersApi.isPigman(e)) pigman = true;
            if (e instanceof Rabbit rabbit && rabbit.getVariant() == Rabbit.Variant.EVIL) killerBunny = true;
            if (e instanceof Pig pig && pig.hasCustomName()
                    && TechnobladePigNames.names().contains(pig.getCustomName().getString())) techno = true;
        }
        String dimension = data.get(Frame.DIMENSION).map(ResourceLocation::toString)
                .orElse(player.level().dimension().location().toString());
        return new PhotoSubjects.Facts(types, playerMob, friend, echo, ownEcho, otherEcho, pigman, killerBunny,
                techno, data.getOrDefault(Frame.IN_CAVE, false) || inCave(player), inOverworldBand(player),
                data.getOrDefault(Frame.SELFIE, false), dimension, bandAt(player), transitionBandsAt(player));
    }

    /**
     * Underground, without Exposure's own test's catch: it wants the photographer below sea level with
     * no skylight at all, which a cave inside one of the train's raised mountains rarely is. A cave biome
     * counts outright; otherwise no skylight and no sky above.
     */
    private static boolean inCave(ServerPlayer player) {
        Level level = player.level();
        BlockPos pos = player.blockPosition();
        if (level.getBiome(pos).is(Tags.Biomes.IS_UNDERGROUND)) return true;
        return level.getBrightness(LightLayer.SKY, pos) == 0 && !level.canSeeSky(pos);
    }

    /**
     * In one of the train's Overworld bands (plain, WWOO, Biomes O' Plenty): an overworld slot of the
     * cycle layout. A world without a layout is all plain overworld.
     */
    private static boolean inOverworldBand(ServerPlayer player) {
        if (player.level().dimension() != Level.OVERWORLD) return false;
        WorldGenCycle cycle = WorldGenCycle.fromConfig();
        return !cycle.hasLayout() || cycle.overworldStyleAt(player.getBlockX()) != null;
    }

    /** The dimensional band the photographer stands in — the bands are overworld X ranges. */
    private static String bandAt(ServerPlayer player) {
        if (player.level().dimension() != Level.OVERWORLD) return null;
        return BandAdvancements.bandAt((ServerLevel) player.level(), player.getBlockX());
    }

    /** The bands a photo in a band's transition counts for — see {@link PhotoBands}. */
    private static Set<String> transitionBandsAt(ServerPlayer player) {
        if (player.level().dimension() != Level.OVERWORLD) return Set.of();
        return PhotoBands.transitionBandsAt((ServerLevel) player.level(), player.getBlockX());
    }

    private static void recordBiome(ServerPlayer player, ResourceLocation biome) {
        ListTag seen = player.getPersistentData().getList(PHOTO_BIOMES_KEY, Tag.TAG_STRING);
        String id = biome.toString();
        for (Tag t : seen) {
            if (id.equals(t.getAsString())) {
                ModAdvancementTriggers.PHOTO_BIOMES.get().trigger(player, seen.size());
                checkEveryBiome(player, seen);
                return;
            }
        }
        ListTag updated = seen.copy();
        updated.add(StringTag.valueOf(id));
        player.getPersistentData().put(PHOTO_BIOMES_KEY, updated);
        mirrorTally(player);
        noteBiomeTier(player, updated, biome);
        // A new biome: its photo joins the biome tiers' album (the frame is current — see onFrameAdded).
        AdvancementPhotoCapture.sendEntry(player,
                ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, EnchiridionAdvancements.BIOME_ALBUM), id);
        ModAdvancementTriggers.PHOTO_BIOMES.get().trigger(player, updated.size());
        checkEveryBiome(player, updated);
    }

    /**
     * A new biome's line in chat: the next biome tier it counts toward. Coffee Table Book counts only
     * the biomes Terra Omnia asks for, so a biome outside that list moves nothing once it is the next tier.
     */
    private static void noteBiomeTier(ServerPlayer player, ListTag photographed, ResourceLocation biome) {
        Set<ResourceLocation> wanted = TerraOmnia.ordered(player.registryAccess().registryOrThrow(Registries.BIOME)).keySet();
        String everyBiome = EnchiridionAdvancements.BIOME_TIER_ORDER.get(EnchiridionAdvancements.BIOME_TIER_ORDER.size() - 1);
        PhotoProgressNotice.noteNextTier(player, EnchiridionAdvancements.BIOME_TIER_ORDER,
                tier -> tier.equals(everyBiome) ? countWanted(photographed, wanted) : photographed.size(),
                tier -> tier.equals(everyBiome)
                        ? (wanted.contains(biome) ? wanted.size() : 0)
                        : EnchiridionAdvancements.BIOME_TIER_TARGETS.getOrDefault(tier, 0));
    }

    private static int countWanted(ListTag photographed, Set<ResourceLocation> wanted) {
        int n = 0;
        for (Tag t : photographed) {
            ResourceLocation id = ResourceLocation.tryParse(t.getAsString());
            if (id != null && wanted.contains(id)) n++;
        }
        return n;
    }

    /** "Coffee Table Book": a photo taken in every biome Terra Omnia asks for ({@link TerraOmnia#ordered}). */
    private static void checkEveryBiome(ServerPlayer player, ListTag photographed) {
        Set<ResourceLocation> biomes = new HashSet<>();
        for (Tag t : photographed) {
            ResourceLocation id = ResourceLocation.tryParse(t.getAsString());
            if (id != null) biomes.add(id);
        }
        if (TerraOmnia.holdsEvery(biomes, player.registryAccess().registryOrThrow(Registries.BIOME))) {
            ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, PHOTOGRAPHED_EVERY_BIOME);
        }
    }
}
