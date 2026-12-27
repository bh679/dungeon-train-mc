package games.brennan.dungeontrain.compat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeonperks.perks.item.CosmicAppleHoldings;
import games.brennan.dungeontrain.item.CosmicAppleStrip;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.slf4j.Logger;

/**
 * Takes every Cosmic Apple off a PlayerMob the first time it enters a server level. An echo is built
 * from what its player died carrying, so without this an apple could ride into the next life inside
 * an echo (the Ender Chest already refuses them) and other players' echoes would hand out free perk
 * points. Containers keep everything but the apples ({@link CosmicAppleStrip}).
 *
 * <p>Runs once per mob, flagged in its persistent data, so an apple a player gives a live echo later
 * stays with it across reloads. The flag is not part of PlayerMob's snapshot NBT, so a friend echo
 * built from this mob is checked again.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PlayerMobAppleStripEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Persistent-data flag: this mob's gear was already checked. */
    static final String TAG = "dungeontrain_apples_stripped";

    private PlayerMobAppleStripEvents() {}

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (!(event.getEntity() instanceof PlayerMobEntity mob)) return;
        CompoundTag data = mob.getPersistentData();
        if (data.getBoolean(TAG)) return;
        data.putBoolean(TAG, true);
        try {
            long points = strip(mob);
            if (points > 0) {
                LOGGER.debug("[DungeonTrain] Took {} perk points of Cosmic Apples off {}", points, mob.getName().getString());
            }
        } catch (RuntimeException e) {
            LOGGER.error("[DungeonTrain] Failed to take Cosmic Apples off {}", mob.getName().getString(), e);
        }
    }

    /** Strips worn and backpack slots; returns the apple points removed. */
    private static long strip(PlayerMobEntity mob) {
        long points = 0;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack worn = mob.getItemBySlot(slot);
            ItemStack kept = CosmicAppleStrip.withoutApples(worn);
            if (kept != worn) {
                points += CosmicAppleHoldings.applePoints(worn);
                mob.setItemSlot(slot, kept);
            }
        }
        SimpleContainer pack = mob.getInventory();
        for (int i = 0; i < pack.getContainerSize(); i++) {
            ItemStack stack = pack.getItem(i);
            ItemStack kept = CosmicAppleStrip.withoutApples(stack);
            if (kept != stack) {
                points += CosmicAppleHoldings.applePoints(stack);
                pack.setItem(i, kept);
            }
        }
        return points;
    }
}
