package games.brennan.dungeontrain.perks.effects.hoarder;

import games.brennan.dungeontrain.perks.PerkOverflow;
import games.brennan.dungeontrain.perks.Perks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/**
 * Hoarder tier 3 "Luck": a container the player opens (a lucky chest, a vase or a vault, see
 * {@code event/LuckyLootEvents} and {@code mixin/VaultServerMixin}) rolls its bonus as if the player had
 * Luck. Each point is {@value #PERCENT_PER_RANK}% on the overflow curve ({@link PerkOverflow}): up to 10
 * points that is the chance of Luck I; past 10 Luck I is certain and the rest is the chance of Luck II,
 * and so on up. Every level counts: chests, vases and vaults each get more per Luck level up to Luck V
 * ({@code LuckyBonusRoller}, {@code VaultLuck}). The player's own Luck (potions, attribute) still counts when it
 * is higher, and a perk roll above a player's Bad Luck replaces it.
 *
 * <p>When the perk decides a roll (it rolled more Luck than the player already had) the player gets the
 * Luck effect at that level for {@value #EFFECT_TICKS} ticks, so they see it land. That effect raises
 * {@code getLuck()}, so it is recorded ({@value #NBT_KEY}) and left out of the player's "own" Luck on the
 * next roll: otherwise one lucky roll would make every container opened in the next 3 seconds lucky too.
 * A Luck effect that ends no later than the latest grant is the perk's; a potion lasts minutes, so one
 * drunk on top counts as the player's own again. A weaker potion hidden under the perk's effect reads as
 * no Luck for those 3 seconds, which only means the perk rolls fresh.</p>
 */
public final class HoarderLuck {

    public static final String PERK_ID = "luck";
    public static final int PERCENT_PER_RANK = 10;
    /** How long the Luck effect a lucky roll grants lasts: 3 seconds. */
    public static final int EFFECT_TICKS = 60;
    /** Player persistent data: the game tick the latest perk-granted Luck effect ends. */
    static final String NBT_KEY = "dt_perk_luck_until";

    private HoarderLuck() {}

    /** The overflow percentage at {@code rank}: 10% per point, uncapped. */
    public static int percent(int rank) {
        return rank <= 0 ? 0 : rank * PERCENT_PER_RANK;
    }

    /** Luck levels one container roll gets at {@code rank}. */
    public static int rollLevels(int rank, RandomSource random) {
        return PerkOverflow.rollSteps(percent(rank), random);
    }

    /**
     * The luck a roll uses: the higher of the player's own and the perk's levels. A perk roll of nothing
     * leaves the player's own luck as it is, Bad Luck included.
     */
    public static float effectiveLuck(float playerLuck, int perkLevels) {
        return perkLevels > 0 ? Math.max(playerLuck, perkLevels) : playerLuck;
    }

    /** Whether the perk's roll decided this container: it gave more Luck than the player had. */
    public static boolean perkDecides(float ownLuck, int perkLevels) {
        return perkLevels > 0 && perkLevels > ownLuck;
    }

    /**
     * The player's luck without a Luck effect this perk granted. The active effect is the perk's when it
     * ends no later than the latest grant ({@code grantRemaining} ticks from now): a potion that replaced
     * it lasts longer, and a grant that has run out ({@code grantRemaining <= 0}) is gone.
     *
     * @param activeAmp amplifier of the active Luck effect, or -1 for none
     */
    public static float ownLuckExcludingGrant(float totalLuck, int activeAmp, int activeRemaining,
                                              long grantRemaining) {
        if (activeAmp < 0 || grantRemaining <= 0 || activeRemaining > grantRemaining) return totalLuck;
        return totalLuck - (activeAmp + 1);
    }

    /** The luck {@code player} opens a container with, rolling the perk once (and granting the effect). */
    public static float luckFor(ServerPlayer player, RandomSource random) {
        float own = ownLuck(player);
        int rank = Perks.rank(player, PERK_ID);
        if (rank <= 0) return own;
        int levels = rollLevels(rank, random);
        if (perkDecides(own, levels)) grantEffect(player, levels);
        return effectiveLuck(own, levels);
    }

    private static float ownLuck(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (!data.contains(NBT_KEY)) return player.getLuck();
        MobEffectInstance active = player.getEffect(MobEffects.LUCK);
        long remaining = data.getLong(NBT_KEY) - player.level().getGameTime();
        return ownLuckExcludingGrant(player.getLuck(),
            active == null ? -1 : active.getAmplifier(), active == null ? 0 : active.getDuration(), remaining);
    }

    private static void grantEffect(ServerPlayer player, int levels) {
        player.addEffect(new MobEffectInstance(MobEffects.LUCK, EFFECT_TICKS, levels - 1));
        CompoundTag data = player.getPersistentData();
        long until = player.level().getGameTime() + EFFECT_TICKS;
        data.putLong(NBT_KEY, Math.max(until, data.getLong(NBT_KEY)));
    }
}
