package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.combat.MobBreakBoatGoal;
import games.brennan.dungeontrain.combat.MobBreakWebGoal;
import games.brennan.dungeontrain.combat.MobDigGoal;
import games.brennan.dungeontrain.combat.MobFreeAllyGoal;
import games.brennan.dungeontrain.combat.MobFreeWebbedAllyGoal;
import games.brennan.dungeontrain.combat.MobTrickGoals;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * Re-gives a tool mob its {@link MobDigGoal} when it loads from disk. Goals are not saved; the mob's
 * break tier is (persistent data), like the blocks and pearls
 * it has left ({@link MobTrickGoals}), and a freshly spawned one gets its goals from the difficulty roll.
 * Every hostile mob also gets its boat goals ({@link MobBreakBoatGoal}, {@link MobFreeAllyGoal}) and
 * cobweb goals ({@link MobBreakWebGoal}, {@link MobFreeWebbedAllyGoal}) here.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MobDigGoalEvents {

    private MobDigGoalEvents() {}

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (!(event.getEntity() instanceof Mob mob)) return;
        MobDigGoal.attach(mob);
        MobTrickGoals.attach(mob);
        MobBreakBoatGoal.attach(mob);
        MobFreeAllyGoal.attach(mob);
        MobBreakWebGoal.attach(mob);
        MobFreeWebbedAllyGoal.attach(mob);
    }
}
