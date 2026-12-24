package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.ship.sable.SableEntityCarry;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

/**
 * Keeps an AFK rewind ({@code train/AfkRewind}) from flinging the player.
 *
 * <p>The train jumps back hundreds of blocks in one tick. In single player the client decides the
 * player's movement, and Sable's client-side carry can read that jump as speed: the inherited
 * velocity it hands the rider then throws them off the back of the train (seen in testing). On the
 * rewind's ack the carry is shed, and for {@link #GUARD_TICKS} ticks of play after it (the pause sits
 * in between, and the client's copy of the jump may land after it) the inherited velocity is zeroed
 * every tick. The tracking sub-level is left alone, so the carriage still carries them by position.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class AfkRewindClientGuard {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Unpaused client ticks to keep zeroing after a rewind (2 s). */
    static final int GUARD_TICKS = 40;

    private static int ticksLeft = 0;

    private AfkRewindClientGuard() {}

    /** The server rolled the train back and put the player on their spot. Client thread. */
    public static void arm() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) SableEntityCarry.shed(mc.player);
        ticksLeft = GUARD_TICKS;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (ticksLeft <= 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            ticksLeft = 0;
            return;
        }
        if (mc.isPaused()) return;
        SableEntityCarry.zeroInheritedVelocity(mc.player);
        ticksLeft--;
        if (ticksLeft % 10 == 0) {
            LOGGER.debug("[DungeonTrain] AFK rewind guard: x={} ({} ticks left)",
                String.format("%.1f", mc.player.getX()), ticksLeft);
        }
    }
}
