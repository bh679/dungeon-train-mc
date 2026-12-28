package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.combat.MobBreakBoatGoal;
import games.brennan.dungeontrain.combat.MobBuildGoal;
import games.brennan.dungeontrain.combat.MobDigGoal;
import games.brennan.dungeontrain.combat.MobFreeAllyGoal;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * Re-gives a tool mob its {@link MobDigGoal} when it loads from disk. Goals are not saved; the mob's
 * break tier is (persistent data), like the blocks a builder has left ({@link MobBuildGoal}), and a freshly spawned one gets its goal from the difficulty roll.
 * Every hostile mob also gets its {@link MobBreakBoatGoal} and {@link MobFreeAllyGoal} here.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MobDigGoalEvents {

    private MobDigGoalEvents() {}

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (!(event.getEntity() instanceof Mob mob)) return;
        MobDigGoal.attach(mob);
        MobBuildGoal.attach(mob);
        MobBreakBoatGoal.attach(mob);
        MobFreeAllyGoal.attach(mob);
    }
}
