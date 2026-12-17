package games.brennan.dungeontrain.perks.host;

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

/**
 * What perk code asks the game mode it runs in. Dungeon Train answers through
 * {@code trainperks/host/TrainPerksHost}. Anything about carriages is in {@link CarriageHost}, anything
 * on screen in {@code client/perks/host/PerksClientHost}.
 */
public interface PerksHost {

    static PerksHost get() {
        return Holder.HOST;
    }

    /** Loaded on first use, so it does not matter which mod loads first. */
    final class Holder {
        private static final PerksHost HOST = HostLoader.load(PerksHost.class);

        private Holder() {}
    }

    /** A build from a branch, where dev commands are on. */
    boolean isDevBuild();

    // ---- switched on, saves and profiles ----

    /** Are perks live for everyone? False leaves them on in perks test worlds only. */
    boolean launched();

    /** Is this saved world marked as a perks test world? */
    boolean isPerksTestWorld(ServerLevel overworld);

    void markPerksTestWorld(ServerLevel overworld);

    /** Free Play: nothing the player does is saved to their real profile. */
    boolean isFreePlay(ServerPlayer player);

    /** The save profile the player is on right now. */
    String currentProfile(ServerPlayer player);

    /** The save profile of a difficulty. */
    String profileFor(Difficulty difficulty);

    /** The folder perk unlocks are saved in. */
    Path perksDir();

    /** The folder lifetime stats are saved in. */
    Path statsDir();

    /** A perk unlock changed: whoever backs players up may want to. */
    void progressChanged(ServerPlayer player);

    // ---- unlock points ----

    /** Are advancements being granted back from a save rather than earned? */
    boolean isReplayingAdvancements();

    /** Does this advancement pay unlock points? */
    boolean paysUnlockPoints(ResourceLocation advancement);

    /** An advancement for finishing a whole set, which pays more. */
    boolean isCapstone(ResourceLocation advancement);

    /** Is it in the secret menu's tab? */
    boolean isSecretMenu(ResourceLocation advancement);

    // ---- lives ----

    /** Did the player end this life by choice (giving up the run)? */
    boolean isAbandonedRun(DamageSource source);

    /** Respawned, but still in the room the death menu carries on in? */
    boolean isInDeathRoom(UUID player);

    /** Who gets the credit for a kill. */
    Optional<Entity> killer(LivingEntity victim, DamageSource source);

    boolean isLightningKill(LivingEntity victim, DamageSource source);

    // ---- levels, loot and trades ----

    /** The level gear is looted at where the player is. */
    int levelTier(ServerPlayer player);

    /** The flat bonus to a piece of gear's main stat at {@code tier}. */
    double statBonus(ItemStack stack, int tier);

    /** The most a piece of gear's max durability can be multiplied by at {@code tier}. */
    double maxDurabilityFactor(ItemStack stack, int tier);

    /** Give a mob the gear one of its kind would have at the current level. */
    void rollGear(ServerLevel level, Mob mob);

    /** A fresh set of trades at {@code level}, without Mending; empty when the villager has none. */
    Optional<MerchantOffers> rollTrades(Villager villager, ServerLevel serverLevel, int level);

    /** The player ate a perk apple. */
    void onAppleEaten(ServerPlayer player);

    /** {@code maker}'s perk let {@code result}, made from {@code inputs}, go past the usual limits. */
    void stampPerkAllowance(ItemStack result, Player maker, List<ItemStack> inputs);

    /** A vase other than vanilla's decorated pot. */
    boolean isVase(BlockState state);

    /** Each item a vault can hold, with its chance in percent. */
    Map<ResourceLocation, Double> vaultChances(BlockEntity vault);

    // ---- friends and broadcasting ----

    /** A mob feeling more than this for a player is their friend. */
    float friendFeelingMin();

    boolean isLiveEye(ItemStack head);

    boolean isWornTv(ItemStack head);

    // ---- perks of the host's own ----

    /** Where in the declaration order the host's own perks go, so cards and stats keep their order. */
    enum Slot { ARCHIVIST_AUTHOR, ARCHIVIST_VOTE, TIER_ONE, CLASS }

    /** Declare the host's own perks for this slot. */
    void declarePerks(Slot slot);
}
