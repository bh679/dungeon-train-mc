package games.brennan.dungeontrain.echo;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

/**
 * Fail-closed backstop for a PlayerMob older than the item-release seam (0.145.0). DT does not raise
 * the PlayerMob floor for the one-drop rule, so on an older PlayerMob the seam bridge never installs
 * and no item would be gated. Then this removes every flagged item (or container holding one) from a
 * PlayerMob's death drops: on an old PlayerMob a hacked item never drops from an echo at all.
 *
 * <p>Inactive once the seam is installed ({@link HackedEchoItems#seamInstalled}); the seam handles
 * death with the relay's one-time release. Matches the entity by registry id so this class never
 * loads a PlayerMob class.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class HackedEchoDropFallback {

    private static final ResourceLocation PLAYER_MOB = ResourceLocation.fromNamespaceAndPath("playermob", "player_mob");

    private HackedEchoDropFallback() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDrops(LivingDropsEvent event) {
        if (HackedEchoItems.seamInstalled() || !isPlayerMob(event.getEntity())) {
            return;
        }
        event.getDrops().removeIf(HackedEchoDropFallback::isFlagged);
    }

    static boolean isPlayerMob(Entity entity) {
        return entity != null && !entity.level().isClientSide()
            && PLAYER_MOB.equals(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
    }

    private static boolean isFlagged(ItemEntity drop) {
        return drop != null && (HackedEchoItems.key(drop.getItem()).isPresent()
            || HackedEchoItems.holdsFlagged(drop.getItem()));
    }
}
