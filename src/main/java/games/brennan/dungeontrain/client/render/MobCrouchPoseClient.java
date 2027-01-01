package games.brennan.dungeontrain.client.render;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.model.EndermanModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

/**
 * Shows a crouching mob crouching. Every humanoid model can, but vanilla only ever tells a player's; deep mobs
 * crouch against the wind ({@code wind.MobWindSense}). Armor follows its wearer's model. Endermen put half their
 * limbs back where they were, so they are left standing.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class MobCrouchPoseClient {

    private MobCrouchPoseClient() {}

    @SubscribeEvent
    public static void onRender(RenderLivingEvent.Pre<?, ?> event) {
        if (event.getEntity() instanceof Player) return;
        // Set both ways: one model is shared by every mob of its kind.
        if (event.getRenderer().getModel() instanceof HumanoidModel<?> model && !(model instanceof EndermanModel<?>)) {
            model.crouching = event.getEntity().isCrouching();
        }
    }
}
