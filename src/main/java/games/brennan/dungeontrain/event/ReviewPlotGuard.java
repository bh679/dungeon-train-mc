package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.editor.review.ReviewSessions;
import games.brennan.dungeontrain.editor.review.ReviewStatus;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

/**
 * Keeps the See Build plot of Review Builds look-only, as {@link LostCityPlotGuard} does the official city
 * buildings: it is another player's work, shown as they saved it. No block in it is broken, placed or used
 * by anyone, operators included, so its chests cannot be emptied either.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ReviewPlotGuard {

    private ReviewPlotGuard() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (guarded(event.getLevel(), event.getPos())) {
            event.setCanceled(true);
            tell(event.getPlayer());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (guarded(event.getLevel(), event.getPos())) {
            event.setCanceled(true);
            tell(event.getEntity());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMultiPlace(BlockEvent.EntityMultiPlaceEvent event) {
        for (BlockSnapshot snapshot : event.getReplacedBlockSnapshots()) {
            if (guarded(event.getLevel(), snapshot.getPos())) {
                event.setCanceled(true);
                tell(event.getEntity());
                return;
            }
        }
    }

    /** Chests, levers, doors, and anything an item does to a block. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onUse(PlayerInteractEvent.RightClickBlock event) {
        if (guarded(event.getLevel(), event.getPos())) {
            event.setCanceled(true);
            tell(event.getEntity());
        }
    }

    /** A bucket finds its own target and places through no block event, so refuse it by where it aims. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBucket(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getItemStack().getItem() instanceof BucketItem)) return;
        HitResult target = event.getEntity().pick(event.getEntity().blockInteractionRange(), 1.0F, true);
        if (!(target instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        if (guarded(event.getLevel(), hit.getBlockPos())
                || guarded(event.getLevel(), hit.getBlockPos().relative(hit.getDirection()))) {
            event.setCanceled(true);
            tell(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        Level level = event.getLevel();
        event.getAffectedBlocks().removeIf(pos -> guarded(level, pos));
    }

    private static boolean guarded(LevelAccessor level, BlockPos pos) {
        return level instanceof ServerLevel server && server.dimension() == Level.OVERWORLD
            && ReviewSessions.inSeePlot(pos);
    }

    private static void tell(Entity who) {
        if (who instanceof ServerPlayer player) {
            player.displayClientMessage(Component.translatable(ReviewStatus.LOOK_ONLY)
                .withStyle(ChatFormatting.YELLOW), true);
        }
    }
}
