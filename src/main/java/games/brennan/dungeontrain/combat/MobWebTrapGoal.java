package games.brennan.dungeontrain.combat;

import games.brennan.dungeontrain.difficulty.WebTrappers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.Blocks;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * A mob holding cobwebs in its off-hand ({@link WebTrappers}) puts one at the feet of the player it is fighting.
 * On the train or in a dimensional room only, and respecting mob griefing. The web travels with the carriage the
 * player stands on ({@link BuildFrame}).
 *
 * <p>It claims neither movement nor aim, so the mob fights on. A roll each second, a wait after each web, and a
 * wait shared by every mob around the same player keep the player from being webbed without a break.</p>
 */
public final class MobWebTrapGoal extends Goal {

    static final int PRIORITY = 0;
    static final double RANGE = 3.5;
    /** One roll this often while in range. */
    static final int ROLL_EVERY_TICKS = 20;
    /** One roll in this many places a web. */
    static final int ONE_IN = 4;
    /** How long a mob waits after placing one. */
    static final int MOB_COOLDOWN_TICKS = 200;
    /** How long a player is left alone after any mob's web. */
    static final int PLAYER_COOLDOWN_TICKS = 120;

    /** Game time each player was last webbed. Server thread only. */
    private static final Map<ServerPlayer, Long> LAST_WEBBED = new WeakHashMap<>();

    private final Mob mob;
    private int nextRollTick;

    private MobWebTrapGoal(Mob mob) {
        this.mob = mob;
    }

    /** Give {@code mob} the goal if it holds cobwebs in its off-hand and doesn't have it yet. */
    static void attach(Mob mob) {
        if (mob.level().isClientSide() || !WebTrappers.hasWeb(mob)) return;
        MobTrickGoals.addOnce(mob, PRIORITY, MobWebTrapGoal.class, MobWebTrapGoal::new);
    }

    @Override
    public boolean canUse() {
        if (mob.tickCount < nextRollTick || !WebTrappers.hasWeb(mob)) return false;
        ServerPlayer player = PlayerPrey.of(mob);
        if (player == null || mob.distanceTo(player) > RANGE) return false;
        nextRollTick = mob.tickCount + ROLL_EVERY_TICKS;
        return mob.getRandom().nextInt(ONE_IN) == 0 && trap((ServerLevel) mob.level(), player);
    }

    /** All of it happens in {@link #canUse}: one web, then it is over. */
    @Override
    public boolean canContinueToUse() {
        return false;
    }

    private boolean trap(ServerLevel level, ServerPlayer player) {
        if (!leftAloneLongEnough(LAST_WEBBED.get(player), level.getGameTime())) return false;
        if (player.isPassenger() || !player.onGround() || player.isInWater()) return false;
        if (!mob.getSensing().hasLineOfSight(player) || WebBreaking.touching(level, player) != null) return false;
        if (!BoatBreaking.allowedHere(level, mob)) return false;
        BuildFrame frame = BuildFrame.under(level, player);
        BlockPos feet = frame.feetCell(player);
        if (!frame.state(feet).isAir()) return false;
        if (!MobBlockPlacing.place(mob, frame, feet, Blocks.COBWEB.defaultBlockState(), InteractionHand.OFF_HAND, false)) {
            return false;
        }
        WebTrappers.useWeb(mob);
        LAST_WEBBED.put(player, level.getGameTime());
        nextRollTick = mob.tickCount + MOB_COOLDOWN_TICKS;
        return true;
    }

    /** Whether a player last webbed at {@code last} (null = never) may be webbed again at {@code now}. */
    static boolean leftAloneLongEnough(Long last, long now) {
        // A world opened later can have an earlier clock.
        return last == null || now < last || now - last >= PLAYER_COOLDOWN_TICKS;
    }
}
