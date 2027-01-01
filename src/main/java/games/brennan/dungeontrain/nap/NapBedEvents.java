package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.TributeRoomGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * When a bed offers a nap ({@link NapService}).
 *
 * <ul>
 *   <li><b>By day</b> a bed on the train answers vanilla's "You can only sleep at night" with the daytime
 *       prompt. The refusal is swapped for {@code OTHER_PROBLEM}, which vanilla shows no message for;
 *       every other refusal (monsters nearby, obstructed, too far) is left alone.</li>
 *   <li><b>At night</b> the prompt comes once the player has drifted off
 *       ({@link Player#isSleepingLongEnough}), once per sleep.</li>
 * </ul>
 *
 * <p>A bed anywhere refuses a night's sleep with a monster within {@link NapEligibility#REST_RANGE} blocks.</p>
 *
 * <p>Any bed on the train works, in a dimensional carriage too, the train's own or one a player placed. Anchors offer their nap from
 * {@code RespawnAnchorBlockMixin}, Respawn Obelisks from {@link #onObeliskUse}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class NapBedEvents {

    /** Players already offered a nap in their current sleep. Server-thread only. */
    private static final Set<UUID> OFFERED_THIS_SLEEP = new HashSet<>();

    private NapBedEvents() {}

    /** A broken obelisk's Amber Gems go with it. */
    @SubscribeEvent
    public static void onObeliskBroken(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockState state = event.getState();
        if (RespawnObelisks.isObelisk(state)) {
            RespawnObeliskGems.get(level).forget(RespawnObelisks.bottom(event.getPos(), state));
        }
    }

    /**
     * A Respawn Obelisk clicked in survival, decided here on the server before DT's disabled-block veto
     * (which lets obelisks through so the click reaches the server). Natural or placed, one explodes outside
     * an End core or the End band (its crumbling strip included), except in a tribute room, where it does nothing. In one, and only on the train, it offers a nap (or says monsters are nearby) once it holds
     * {@value RespawnObeliskGems#MAX} Amber Gems ({@link RespawnObeliskGems}); until then a click with
     * Amber Gems puts them in, and any other click says how many more it needs. It never sets a spawn
     * point, so the click is always consumed: what isn't a nap or an explosion stays as blocked as before.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onObeliskUse(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity().isCreative()) return;
        if (event.getLevel().isClientSide()) {
            consumeOnClient(event);
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (!RespawnObelisks.isObelisk(state)) return;
        InteractionResult result = InteractionResult.FAIL;
        if (!HostileBandBeds.obeliskWorks(level, pos)) {
            // In a tribute room it only stands there: the blast would be saved into the room.
            boolean spared = TributeRoomGuard.inTributeRoom(level, pos);
            if (!spared) RespawnObelisks.explode(level, pos, state);
            result = spared ? InteractionResult.FAIL : InteractionResult.SUCCESS;
        } else if (NapTrainSpot.at(level, pos).onTrain()) {
            // Naps are train-only: off the train an obelisk takes no gems and offers nothing.
            result = useObelisk(event, level, player, pos, state);
        }
        event.setCanceled(true);
        event.setCancellationResult(result);
    }

    /**
     * On the client an obelisk click counts as used, as a bed's does. BetterEnd's obelisk answers the
     * client with a fail, so the click went on to the held item (a book opening over the nap prompt
     * closed it, and so cancelled the offer) and then to the off hand. Cancelling here still sends the
     * click to the server, which {@link #onObeliskUse} decides. A main-hand click with Amber Gems only in
     * the off hand passes, so the off hand's click can feed them.
     */
    private static void consumeOnClient(PlayerInteractEvent.RightClickBlock event) {
        if (!RespawnObelisks.isObelisk(event.getLevel().getBlockState(event.getPos()))) return;
        Player player = event.getEntity();
        boolean mainGems = RespawnObelisks.isAmberGem(player.getMainHandItem());
        boolean offGems = RespawnObelisks.isAmberGem(player.getOffhandItem());
        if (!clientConsumesClick(event.getHand(), mainGems, offGems)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /** False only for a main-hand click while the gems are in the off hand alone. Pure, for tests. */
    static boolean clientConsumesClick(InteractionHand hand, boolean mainHoldsGems, boolean offHoldsGems) {
        return !(hand == InteractionHand.MAIN_HAND && !mainHoldsGems && offHoldsGems);
    }

    /** An obelisk in an End core: fed Amber Gems until full, then the nap spot. */
    private static InteractionResult useObelisk(PlayerInteractEvent.RightClickBlock event, ServerLevel level,
                                                       ServerPlayer player, BlockPos pos, BlockState state) {
        RespawnObeliskGems gems = RespawnObeliskGems.get(level);
        BlockPos bottom = RespawnObelisks.bottom(pos, state);
        boolean filledByThisClick = false;
        if (gems.get(bottom) < RespawnObeliskGems.MAX) {
            ItemStack held = event.getItemStack();
            if (!RespawnObelisks.isAmberGem(held)) {
                // The other hand's click feeds it, when that hand holds the gems.
                if (RespawnObelisks.isAmberGem(player.getItemInHand(otherHand(event.getHand())))) {
                    return InteractionResult.FAIL;
                }
                showNeeds(player, gems.get(bottom));
                return InteractionResult.FAIL;
            }
            int taken = gems.add(bottom, held.getCount());
            if (taken > 0) {
                held.shrink(taken);
                level.playSound(null, pos, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, 1.0F, 1.0F);
            }
            if (gems.get(bottom) < RespawnObeliskGems.MAX) {
                showNeeds(player, gems.get(bottom));
                return InteractionResult.SUCCESS;
            }
            filledByThisClick = true;
        }
        if (!offersNap(event.getHand(), filledByThisClick)) return InteractionResult.FAIL;
        NapService.Outcome outcome = NapService.offer(player, pos, false);
        if (outcome == NapService.Outcome.MONSTERS) {
            player.displayClientMessage(Component.translatable("block.minecraft.bed.not_safe"), true);
        }
        NapService.tellRefusal(player, outcome);
        return outcome == NapService.Outcome.OFFERED ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }

    /**
     * Whether this hand's click on a full obelisk offers the nap. One right-click can reach the server
     * twice: BetterEnd's obelisk fails the client's main-hand use (unless it holds more than 5 Amber
     * Gems), so the client sends the off hand's use too. Offering on both sent two prompts, and the
     * second replacing the first answered "no" for it, cancelling the offer before Main Menu was
     * pressed. So a full obelisk offers on the main hand's click, and on whichever click's gems just
     * filled it. Pure, for tests.
     */
    static boolean offersNap(InteractionHand hand, boolean filledByThisClick) {
        return filledByThisClick || hand == InteractionHand.MAIN_HAND;
    }

    private static void showNeeds(ServerPlayer player, int held) {
        player.displayClientMessage(games.brennan.dungeontrain.narrative.PluralRules.clause(
            games.brennan.dungeontrain.discord.WorldInfoReporter.clientLanguage(player),
            "chat.dungeontrain.nap.obelisk_needs", RespawnObeliskGems.MAX - held), true);
    }

    private static InteractionHand otherHand(InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    @SubscribeEvent
    public static void onTrySleep(CanPlayerSleepEvent event) {
        ServerPlayer player = event.getEntity();
        // Vanilla's own night check stops at 8 blocks; ours reaches further.
        if (event.getProblem() == null && NapEligibility.monstersNearby(player, event.getPos())) {
            event.setProblem(Player.BedSleepingProblem.NOT_SAFE);
            return;
        }
        if (event.getProblem() != Player.BedSleepingProblem.NOT_POSSIBLE_NOW) return;
        NapService.Outcome outcome = NapService.offer(player, event.getPos(), false);
        switch (outcome) {
            case OFFERED -> event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);
            case MONSTERS -> event.setProblem(Player.BedSleepingProblem.NOT_SAFE);
            case FRIENDS_RUN -> {
                event.setProblem(Player.BedSleepingProblem.OTHER_PROBLEM);
                NapService.tellRefusal(player, outcome);
            }
            case NONE -> { }
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!player.isSleeping()) {
            OFFERED_THIS_SLEEP.remove(player.getUUID());
            return;
        }
        if (!player.isSleepingLongEnough() || !OFFERED_THIS_SLEEP.add(player.getUUID())) return;
        player.getSleepingPos().ifPresent(bed -> NapService.tellRefusal(player, NapService.offer(player, bed, true)));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        OFFERED_THIS_SLEEP.remove(event.getEntity().getUUID());
        NapService.forget(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        OFFERED_THIS_SLEEP.clear();
        NapService.clear();
    }
}
