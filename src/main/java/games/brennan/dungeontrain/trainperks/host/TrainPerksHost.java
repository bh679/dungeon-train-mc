package games.brennan.dungeontrain.trainperks.host;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.AdvancementCredit;
import games.brennan.dungeontrain.advancement.AdvancementProfiles;
import games.brennan.dungeontrain.advancement.BandAdvancements;
import games.brennan.dungeontrain.advancement.CompletionistAdvancement;
import games.brennan.dungeontrain.advancement.StartAgainAdvancement;
import games.brennan.dungeontrain.advancement.TabCompleteAdvancements;
import games.brennan.dungeontrain.advancement.TabGateways;
import games.brennan.dungeontrain.backup.PlayerBackupEvents;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.compat.vista.TvItems;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import games.brennan.dungeontrain.difficulty.DifficultyApplier;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.difficulty.ItemStatLevelScaling;
import games.brennan.dungeontrain.difficulty.VillagerOfferRoll;
import games.brennan.dungeontrain.editor.ContainerContentsRoller;
import games.brennan.dungeontrain.editor.VaultLoot;
import games.brennan.dungeontrain.event.KillCredit;
import games.brennan.dungeontrain.event.LiveEyeHoldings;
import games.brennan.dungeontrain.event.RunStatsEvents;
import games.brennan.dungeontrain.net.AbandonRunPacket;
import games.brennan.dungeonperks.perks.host.PerksHost;
import games.brennan.dungeontrain.player.DifficultyPartition;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.provenance.PerkAllowanceStamp;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import games.brennan.dungeontrain.trainperks.FirstAppleBoost;
import games.brennan.dungeontrain.trainperks.PerksLaunch;
import games.brennan.dungeontrain.trainperks.TrainPerks;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.playermob.entity.PlayerMobEntity;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Dungeon Train's answers for perk code. */
public final class TrainPerksHost implements PerksHost {

    @Override
    public boolean isDevBuild() {
        return DungeonTrain.isDevBuild();
    }

    @Override
    public boolean launched() {
        return PerksLaunch.launchedHere();
    }

    @Override
    public boolean isPerksTestWorld(ServerLevel overworld) {
        return DungeonTrainWorldData.get(overworld).isPerksTest();
    }

    @Override
    public void markPerksTestWorld(ServerLevel overworld) {
        DungeonTrainWorldData.get(overworld).markPerksTest();
    }

    @Override
    public boolean isFreePlay(ServerPlayer player) {
        return RunIntegrity.isCheated(player);
    }

    @Override
    public String currentProfile(ServerPlayer player) {
        return AdvancementProfiles.currentKey(player);
    }

    @Override
    public String profileFor(Difficulty difficulty) {
        return DifficultyPartition.keyFor(difficulty);
    }

    @Override
    public Path perksDir() {
        return PlayerDataPaths.dir(PlayerDataPaths.PERKS);
    }

    @Override
    public Path statsDir() {
        return PlayerDataPaths.dir(PlayerDataPaths.STATS);
    }

    @Override
    public void progressChanged(ServerPlayer player) {
        PlayerBackupEvents.progressChanged(player);
    }

    @Override
    public boolean isReplayingAdvancements() {
        return AdvancementProfiles.isReplaying();
    }

    /**
     * Only Dungeon Train's own tabs earn points: vanilla and other mods' advancements count for
     * nothing, and nor do editor authoring and tab-head copies.
     */
    @Override
    public boolean paysUnlockPoints(ResourceLocation id) {
        if (!DungeonTrain.MOD_ID.equals(id.getNamespace())) return false;
        String path = id.getPath();
        if (path.startsWith("editor/")) return false;
        return !TabGateways.isLinked(id);
    }

    /** Banked live-run advancements across every difficulty, each once (see {@link AdvancementCredit}). */
    @Override
    public Credited creditedAdvancements(ServerPlayer player) {
        return AdvancementCredit.of(player);
    }

    /** Everything Burrito, It's Not That Simple and every tab-complete advancement: 10 points each. */
    @Override
    public boolean isCapstone(ResourceLocation id) {
        return id.equals(CompletionistAdvancement.ID) || id.equals(StartAgainAdvancement.ID)
            || TabCompleteAdvancements.isTabComplete(id);
    }

    @Override
    public boolean isSecretMenu(ResourceLocation id) {
        return id.getPath().startsWith(BandAdvancements.SECRETE_MENU_PREFIX);
    }

    @Override
    public boolean isAbandonedRun(DamageSource source) {
        return AbandonRunPacket.isAbandonCause(source);
    }

    @Override
    public boolean isInDeathRoom(UUID player) {
        return TributeRoomVisitSessions.isVisiting(player);
    }

    @Override
    public Optional<Entity> killer(LivingEntity victim, DamageSource source) {
        return KillCredit.resolveKiller(victim, source);
    }

    @Override
    public boolean isLightningKill(LivingEntity victim, DamageSource source) {
        return KillCredit.isLightningKill(victim, source);
    }

    /** The difficulty tier of the carriage the player stands in, falling back to their travelled tier. */
    @Override
    public int levelTier(ServerPlayer player) {
        Integer pIdx = TrainCarriageAppender.lastCarriageIndex(player.getUUID());
        if (pIdx != null) return DifficultyProgression.positionTier(pIdx);
        int travelled = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).travelledCarriageIndex();
        return DifficultyProgression.tierForTravelled(DifficultyProgression.effectiveTravelled(travelled));
    }

    @Override
    public double statBonus(ItemStack stack, int tier) {
        return ItemStatLevelScaling.primaryStatBonus(stack, tier);
    }

    @Override
    public double maxDurabilityFactor(ItemStack stack, int tier) {
        return ItemStatLevelScaling.maxDurabilityFactor(stack, tier);
    }

    /** The gear a carriage mob of this kind would roll at the train's current level; no potion effects. */
    @Override
    public void rollGear(ServerLevel level, Mob mob) {
        if (!DungeonTrainConfig.getDifficultyEnabled()) return;
        DifficultyApplier.StatScaling scaling = mob instanceof PlayerMobEntity ? DifficultyApplier.StatScaling.FULL
            : DungeonTrainConfig.getDifficultyScaleHostileGearPastCap() ? DifficultyApplier.StatScaling.PAST_MATERIAL_CAP
            : DifficultyApplier.StatScaling.NONE;
        DifficultyApplier.apply(mob, DifficultyProgression.maxTravelledCarriageIndex(level), mob.getRandom(), false, scaling);
    }

    @Override
    public Optional<MerchantOffers> rollTrades(Villager villager, ServerLevel serverLevel, int level) {
        return VillagerOfferRoll.roll(villager, serverLevel, level, true);
    }

    @Override
    public void onAppleEaten(ServerPlayer player) {
        FirstAppleBoost.onEaten(player);
    }

    @Override
    public void stampPerkAllowance(ItemStack result, Player maker, List<ItemStack> inputs) {
        PerkAllowanceStamp.stamp(result, maker, inputs);
    }

    /** Deeper Darker's gloomslate pot. */
    @Override
    public boolean isVase(BlockState state) {
        return ContainerContentsRoller.isGloomslatePot(state);
    }

    @Override
    public Map<ResourceLocation, Double> vaultChances(BlockEntity vault) {
        return VaultLoot.chanceByItem(vault);
    }

    @Override
    public float friendFeelingMin() {
        return RunStatsEvents.FRIEND_FEELING_MIN;
    }

    @Override
    public boolean isLiveEye(ItemStack head) {
        return LiveEyeHoldings.isRealEye(head);
    }

    @Override
    public boolean isWornTv(ItemStack head) {
        return TvItems.isTv(head);
    }

    @Override
    public void declarePerks(Slot slot) {
        TrainPerks.declare(slot);
    }

    /**
     * Dungeon Train keeps its own perk tree and Engine Star layouts (the perks site edits them here), so
     * Dungeon Perks reads these copies, not the ones in its jar.
     */
    @Override
    public java.io.InputStream bundledResource(String path) {
        return TrainPerksHost.class.getResourceAsStream(path);
    }
}
