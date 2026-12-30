package games.brennan.dungeontrain.combat;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.train.MobBreakContext;
import games.brennan.dungeontrain.train.PlayerBlockBreakOff;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Breaking a block as a mob, on a carriage or in the world: how long it takes, the crack players see, and the
 * break itself. Shared by {@link MobDigGoal} and {@link WebBreaking}.
 */
final class MobBlockBreaking {

    private static final double CRACK_RANGE_SQR = 32.0 * 32.0;

    private MobBlockBreaking() {}

    /** Ticks a player holding {@code tool} under the mob's conditions would take to break {@code state}. */
    static int ticks(ServerLevel level, Mob mob, ItemStack tool, BlockState state, float hardness) {
        if (hardness == 0) return 1;
        float speed = tool.getDestroySpeed(state);
        if (speed > 1.0F) {
            int efficiency = EnchantmentHelper.getItemEnchantmentLevel(
                    level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY), tool);
            if (efficiency > 0) speed += efficiency * efficiency + 1;
        }
        if (MobEffectUtil.hasDigSpeed(mob)) {
            speed *= 1.0F + (MobEffectUtil.getDigSpeedAmplification(mob) + 1) * 0.2F;
        }
        var fatigue = mob.getEffect(MobEffects.DIG_SLOWDOWN);
        if (fatigue != null) {
            speed *= switch (fatigue.getAmplifier()) {
                case 0 -> 0.3F;
                case 1 -> 0.09F;
                case 2 -> 0.0027F;
                default -> 8.1E-4F;
            };
        }
        if (mob.isEyeInFluid(FluidTags.WATER)) speed /= 5.0F;
        if (!mob.onGround()) speed /= 5.0F;
        float perTick = speed / hardness / (canHarvest(tool, state) ? 30.0F : 100.0F);
        if (perTick <= 0) return Integer.MAX_VALUE;
        return (int) Math.ceil(1.0F / perTick);
    }

    static boolean canHarvest(ItemStack tool, BlockState state) {
        return !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
    }

    /**
     * Break the block at {@code levelPos} (its plot position on a carriage, else its world cell) and drop at
     * {@code worldPos} what a player using {@code tool} would get. {@code ship} and {@code subLevel} are null in
     * the world. Returns whether a block was removed.
     */
    static boolean breakBlock(ServerLevel level, Mob mob, ItemStack tool, ManagedShip ship, ServerSubLevel subLevel,
                              BlockPos levelPos, BlockPos worldPos) {
        if (ship != null) {
            // As a player's hands would: stone dug bare-handed comes off without dropping.
            BlockState state = CarriageDeck.blockInPlot(subLevel.getPlot(), levelPos);
            return MobBreakContext.run(() -> PlayerBlockBreakOff.breakOff(
                    level, ship, subLevel, levelPos, worldPos, mob, tool, canHarvest(tool, state)));
        }
        // destroyBlock rolls its drops with no tool, so drop them here with the mob's own (Silk Touch, Fortune).
        BlockState before = level.getBlockState(levelPos);
        boolean broke = level.destroyBlock(levelPos, false, mob);
        if (broke && canHarvest(tool, before)) Block.dropResources(before, level, levelPos, null, mob, tool);
        return broke;
    }

    /**
     * Show (or with {@code stage < 0} clear) the crack on the block at {@code levelPos} to players near
     * {@code worldCentre}. Sent directly: a carriage block's level position is in its far-off plot, where
     * {@code destroyBlockProgress}'s own range check would find nobody.
     */
    static void sendCrack(ServerLevel level, Mob mob, Vec3 worldCentre, BlockPos levelPos, int stage) {
        ClientboundBlockDestructionPacket packet = new ClientboundBlockDestructionPacket(mob.getId(), levelPos, stage);
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(worldCentre) < CRACK_RANGE_SQR) player.connection.send(packet);
        }
    }
}
