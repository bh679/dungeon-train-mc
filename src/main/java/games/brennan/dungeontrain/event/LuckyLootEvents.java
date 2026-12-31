package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.editor.LuckyBonusRoller;
import games.brennan.dungeonperks.perks.effects.hoarder.HoarderLuck;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * Spends a train chest's pre-rolled Luck bonus ({@link LuckyBonusRoller}) the first time
 * a player opens it. A lucky opener gets some of the candidates dropped into empty slots before the
 * menu opens (more per Luck level, {@link LuckyBonusRoller#bonusCountFor}); an opener with Bad Luck
 * loses some of what the chest rolled instead ({@link LuckyBonusRoller#crumbleCountFor}). Either way the
 * bonus is consumed, so an already-looted chest can't be revisited with a potion.
 * A Live Eye among the bonus is decided for the opener as it goes in ({@link LiveEyeContainerEvents#see}).
 *
 * <p>Vases (decorated pots) spend theirs on <em>break</em> instead ({@link #onBlockDrops}): a lucky
 * breaker — mining it, or shattering it with an arrow they fired — gets up to two baked stacks
 * ({@link LuckyBonusRoller#vaseBonusFor}) dropped alongside the vase's own contents, and Bad Luck may
 * crumble the vase's own item ({@link LuckyBonusRoller#vaseCrumbles}).</p>
 *
 * <p>{@link PlayerInteractEvent.RightClickBlock} rather than {@code PlayerContainerEvent.Open}
 * because the click hands us the block entity directly (the open event only carries the
 * menu, whose backing container is a {@code CompoundContainer} for double chests). The
 * event fires in plot space for carriage blocks, so no world→ship transform is needed —
 * and the presence of the bonus key is itself the "this is DT-rolled train loot" test,
 * so no carriage lookup is needed either.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LuckyLootEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Action-bar line shown when the bonus lands; {@code %s} = items added. */
    private static final String MSG_BONUS = "chat.dungeontrain.lucky_loot.bonus";
    /** Action-bar line shown when a vase's bonus drops. */
    private static final String MSG_VASE_BONUS = "chat.dungeontrain.lucky_loot.vase_bonus";
    /** Action-bar line shown when more than one vase bonus drops; {@code %s} = items. */
    private static final String MSG_VASE_BONUS_MANY = "chat.dungeontrain.lucky_loot.vase_bonus_many";
    /** Action-bar line shown when Bad Luck crumbles part of a chest; {@code %s} = items lost. */
    private static final String MSG_CRUMBLE = "chat.dungeontrain.lucky_loot.crumble";
    /** Action-bar line shown when Bad Luck crumbles a vase's own item. */
    private static final String MSG_VASE_CRUMBLE = "chat.dungeontrain.lucky_loot.vase_crumble";
    /** BE persistent data: how many bonus items a vase's breaker claimed, settled just before it broke. */
    static final String NBT_VASE_CLAIM = "dt_lucky_vase_claim";
    /** Positional jitter for the bonus drop, matching {@code Block.popResource}. */
    private static final double DROP_JITTER = 0.25;

    private LuckyLootEvents() {}

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        // RightClickBlock fires once per hand — act on the main hand only.
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (!LuckyBonusRoller.isBonusContainer(state)) return;
        // Sneaking with a block in hand places against the chest instead of opening it.
        if (player.isShiftKeyDown() && event.getItemStack().getItem() instanceof BlockItem) return;
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof Container container) || !LuckyBonusRoller.hasBonus(be)) return;

        List<ItemStack> candidates = LuckyBonusRoller.takeBonus(be, level.registryAccess());
        // Hoarder Luck perk: some containers roll as if the opener had Luck (I, then one level more per 10 points);
        // a roll the perk decides also gives the Luck effect for 3 seconds (HoarderLuck#luckFor)
        float luck = HoarderLuck.luckFor(player, level.getRandom());
        if (luck < 0f) {
            crumble(container, be, player, state, pos, luck, level.getRandom());
            return;
        }
        int wanted = LuckyBonusRoller.bonusCountFor(luck, level.getRandom());
        if (wanted <= 0 || candidates.isEmpty()) return;

        List<String> existing = describeContents(container);
        List<String> placed = new ArrayList<>();
        int added = placeIntoEmptySlots(container, candidates, wanted, placed);
        if (added <= 0) return;
        be.setChanged();
        // The bonus went in after the chest's own Live Eyes were decided: decide any it added before the menu opens.
        LiveEyeContainerEvents.see(player, level, pos);
        player.displayClientMessage(Component.translatable(MSG_BONUS, added), true);
        LOGGER.debug("[lucky-loot] {} opened {} at {} with luck {} -> +{} bonus item(s) placed={} "
                + "existing(before)={} nonEmpty(after)={}",
            player.getGameProfile().getName(), state.getBlock().getName().getString(), pos,
            luck, added, placed, existing, describeContents(container).size());
    }

    /**
     * Vase path. {@link BlockDropsEvent} rather than {@code BlockEvent.BreakEvent} because it covers
     * both ways a vase breaks — mined by a player and shattered by a projectile (vanilla's
     * {@code DecoratedPotBlock.onProjectileHit} → {@code Level.destroyBlock}) — and hands us the
     * <em>pre-removal</em> block entity, whose persistent data still carries the bonus. The vase's own
     * contents were already spilled by {@code onRemove}; the bonus is added to this event's drop list so
     * it spawns in the same level (plot space on a carriage) as the vase's own drop.
     */
    /**
     * Mining a vase: settle its luck before the block goes, while its own item is still inside
     * ({@link #settleVase}). Lowest priority so a protection mod's cancel comes first.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        settleVase(level, event.getPos(), event.getState(), player);
    }

    /** Shattering a vase with an arrow: the same, for a projectile that will break it (vanilla's own test). */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (event.isCanceled() || !(event.getRayTraceResult() instanceof BlockHitResult hit)) return;
        Projectile projectile = event.getProjectile();
        if (!(projectile.level() instanceof ServerLevel level)) return;
        if (!(projectile.getOwner() instanceof ServerPlayer player)) return;
        BlockPos pos = hit.getBlockPos();
        if (!projectile.mayInteract(level, pos) || !projectile.mayBreak(level)) return;
        settleVase(level, pos, level.getBlockState(pos), player);
    }

    /**
     * Rolls a vase breaker's luck once, before the vase breaks (its own item spills in {@code onRemove},
     * before {@link #onBlockDrops} runs). Bad Luck may crumble that item now; Luck stores how many bonus
     * items to drop ({@value #NBT_VASE_CLAIM}) for {@link #onBlockDrops} to hand out.
     */
    private static void settleVase(ServerLevel level, BlockPos pos, BlockState state, ServerPlayer player) {
        if (!LuckyBonusRoller.isVase(state)) return;
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || !LuckyBonusRoller.hasBonus(be) || be.getPersistentData().contains(NBT_VASE_CLAIM)) return;
        float luck = HoarderLuck.luckFor(player, level.getRandom());
        int claim = LuckyBonusRoller.vaseBonusFor(luck, level.getRandom());
        be.getPersistentData().putInt(NBT_VASE_CLAIM, claim);
        if (LuckyBonusRoller.vaseCrumbles(luck, level.getRandom()) && be instanceof Container pot && !pot.isEmpty()) {
            ItemStack lost = pot.removeItemNoUpdate(0);
            be.setChanged();
            player.displayClientMessage(Component.translatable(MSG_VASE_CRUMBLE), true);
            LOGGER.debug("[lucky-loot] {} broke a vase at {} with luck {} -> its item crumbled: {}",
                player.getGameProfile().getName(), pos, luck, describe(0, lost));
        }
    }

    /**
     * Vase path. {@link BlockDropsEvent} rather than {@code BlockEvent.BreakEvent} because it covers
     * both ways a vase breaks — mined by a player and shattered by a projectile (vanilla's
     * {@code DecoratedPotBlock.onProjectileHit} → {@code Level.destroyBlock}) — and hands us the
     * <em>pre-removal</em> block entity, whose persistent data still carries the bonus. The vase's own
     * contents were already spilled by {@code onRemove}; the bonus is added to this event's drop list so
     * it spawns in the same level (plot space on a carriage) as the vase's own drop. The luck was rolled
     * before the break ({@link #settleVase}); a break neither hook saw rolls it here.
     */
    @SubscribeEvent
    public static void onBlockDrops(BlockDropsEvent event) {
        BlockState state = event.getState();
        if (!LuckyBonusRoller.isVase(state)) return;
        BlockEntity be = event.getBlockEntity();
        if (be == null || !LuckyBonusRoller.hasBonus(be)) return;
        ServerPlayer player = breakingPlayer(event.getBreaker());
        if (player == null) return;
        ServerLevel level = event.getLevel();

        CompoundTag data = be.getPersistentData();
        int wanted = data.contains(NBT_VASE_CLAIM)
            ? data.getInt(NBT_VASE_CLAIM)
            : LuckyBonusRoller.vaseBonusFor(HoarderLuck.luckFor(player, level.getRandom()), level.getRandom());
        data.remove(NBT_VASE_CLAIM);
        List<ItemStack> candidates = LuckyBonusRoller.takeBonus(be, level.registryAccess());
        int count = Math.min(wanted, candidates.size());
        if (count <= 0) return;

        BlockPos pos = event.getPos();
        for (int i = 0; i < count; i++) event.getDrops().add(bonusDrop(level, pos, candidates.get(i).copy()));
        player.displayClientMessage(count == 1
            ? Component.translatable(MSG_VASE_BONUS)
            : Component.translatable(MSG_VASE_BONUS_MANY, count), true);
        LOGGER.debug("[lucky-loot] {} broke a vase at {} -> +{} bonus item(s) {}",
            player.getGameProfile().getName(), pos, count, candidates.subList(0, count));
    }

    /**
     * Bad Luck on a chest's first opening: some of what it rolled crumbles
     * ({@link LuckyBonusRoller#crumbleCountFor}, never the last item).
     */
    private static void crumble(Container container, BlockEntity be, ServerPlayer player, BlockState state,
                                BlockPos pos, float luck, RandomSource random) {
        List<Integer> filled = new ArrayList<>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            if (!container.getItem(slot).isEmpty()) filled.add(slot);
        }
        int lost = LuckyBonusRoller.crumbleCountFor(luck, filled.size(), random);
        if (lost <= 0) return;
        List<String> removed = new ArrayList<>();
        for (int i = 0; i < lost; i++) {
            int slot = filled.remove(random.nextInt(filled.size()));
            removed.add(describe(slot, container.removeItemNoUpdate(slot)));
        }
        be.setChanged();
        player.displayClientMessage(Component.translatable(MSG_CRUMBLE, lost), true);
        LOGGER.debug("[lucky-loot] {} opened {} at {} with luck {} -> {} item(s) crumbled: {}",
            player.getGameProfile().getName(), state.getBlock().getName().getString(), pos, luck, lost, removed);
    }

    /** The player credited with the break: the breaker itself, or the owner of the projectile that shattered it. */
    @Nullable
    private static ServerPlayer breakingPlayer(@Nullable Entity breaker) {
        if (breaker instanceof ServerPlayer player) return player;
        if (breaker instanceof Projectile projectile && projectile.getOwner() instanceof ServerPlayer owner) return owner;
        return null;
    }

    /** An item entity at the vase's position with the same small jitter vanilla gives block drops. */
    private static ItemEntity bonusDrop(ServerLevel level, BlockPos pos, ItemStack stack) {
        RandomSource random = level.getRandom();
        double x = pos.getX() + 0.5 + Mth.nextDouble(random, -DROP_JITTER, DROP_JITTER);
        double y = pos.getY() + 0.5 + Mth.nextDouble(random, -DROP_JITTER, DROP_JITTER);
        double z = pos.getZ() + 0.5 + Mth.nextDouble(random, -DROP_JITTER, DROP_JITTER);
        ItemEntity drop = new ItemEntity(level, x, y, z, stack);
        drop.setDefaultPickUpDelay();
        StartingBookEvents.markLootDrop(drop);
        return drop;
    }

    /** {@code slot:item xCount} for every non-empty slot — the log's before/after evidence. */
    private static List<String> describeContents(Container container) {
        List<String> out = new ArrayList<>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty()) out.add(describe(slot, stack));
        }
        return out;
    }

    private static String describe(int slot, ItemStack stack) {
        return slot + ":" + BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath() + " x" + stack.getCount();
    }

    /**
     * Drop up to {@code wanted} of {@code candidates} into the container's empty slots, in
     * order. Stops when the container is full — leftovers are simply forfeited.
     *
     * @param placedOut receives one {@code slot:item xCount} entry per stack placed, for the log
     * @return how many stacks were placed
     */
    private static int placeIntoEmptySlots(Container container, List<ItemStack> candidates, int wanted,
                                           List<String> placedOut) {
        int placed = 0;
        int slot = 0;
        int limit = Math.min(wanted, candidates.size());
        while (placed < limit && slot < container.getContainerSize()) {
            if (container.getItem(slot).isEmpty()) {
                ItemStack stack = candidates.get(placed).copy();
                container.setItem(slot, stack);
                placedOut.add(describe(slot, stack));
                placed++;
            }
            slot++;
        }
        return placed;
    }
}
