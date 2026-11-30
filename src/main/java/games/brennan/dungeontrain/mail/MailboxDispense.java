package games.brennan.dungeontrain.mail;

import games.brennan.dungeontrain.block.mail.MailboxBlock;
import games.brennan.dungeontrain.block.mail.MailboxBlockEntity;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.PlotWorldPositions;
import games.brennan.dungeontrain.ship.Shipyards;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.Optional;

/**
 * What pressing the mailbox's button does. One press: one letter. Three presses in quick succession (all
 * inside {@link MailboxRules#TRIPLE_WINDOW_MS}, real time) start a burst, one letter every
 * {@link MailboxRules#BURST_TICKS} until none are left. A letter goes straight into the owner's inventory when they stand in front of the
 * face ({@link MailboxRules#inFront}), else it is shot out of the face, for the owner alone to pick up. Once
 * the last letter is out the lamp goes off and, {@link MailboxRules#VANISH_TICKS} later, the mailbox goes.
 *
 * <p>Sounds and particles are played at the block's world position (where the carriage has carried it),
 * never at its plot position.</p>
 */
public final class MailboxDispense {

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    private MailboxDispense() {}

    /** A player pressed the button. */
    public static void press(ServerLevel level, BlockPos pos, BlockState state, ServerPlayer player) {
        if (!(level.getBlockEntity(pos) instanceof MailboxBlockEntity be)) return;
        Vec3 at = PlotWorldPositions.worldCenter(level, pos);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.6F, 1.2F);
        if (!state.getValue(MailboxBlock.TRIGGERED)) {
            level.setBlock(pos, state.setValue(MailboxBlock.TRIGGERED, true), Block.UPDATE_CLIENTS);
        }
        level.scheduleTick(pos, state.getBlock(), MailboxRules.RELEASE_TICKS);
        if (!be.isOwner(player)) {
            player.displayClientMessage(Component.translatable("chat.dungeontrain.mailbox.not_yours", be.ownerName())
                .withStyle(ChatFormatting.GRAY), false);
            return;
        }
        if (be.burst()) return;
        long nowMs = net.minecraft.Util.getMillis();
        boolean triple = be.press(nowMs);
        LOGGER.info("[DT-Mailbox] press by {} at {} ms{}", player.getGameProfile().getName(), nowMs,
            triple ? " (third quick press: emptying)" : "");
        dispenseOne(level, pos, be, player);
        if (triple && MailSources.hasUnheldMail(player)) {
            be.setBurst(true);
            level.scheduleTick(pos, state.getBlock(), MailboxRules.BURST_TICKS);
        }
    }

    /** Redstone changed: a rising edge is one press, while the owner is close by. */
    public static void redstone(ServerLevel level, BlockPos pos, BlockState state, boolean powered) {
        if (!(level.getBlockEntity(pos) instanceof MailboxBlockEntity be)) return;
        boolean rising = powered && !be.powered();
        be.setPowered(powered);
        if (!rising || be.owner() == null) return;
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(be.owner());
        if (owner == null || owner.serverLevel() != level) return;
        Vec3 at = PlotWorldPositions.worldCenter(level, pos);
        if (owner.position().distanceTo(at) > MailboxRules.REDSTONE_OWNER_RANGE) return;
        press(level, pos, state, owner);
    }

    /** The button comes back out, a burst goes on, the mailbox goes when it is due. */
    public static void scheduledTick(ServerLevel level, BlockPos pos, BlockState state) {
        if (!(level.getBlockEntity(pos) instanceof MailboxBlockEntity be)) return;
        if (state.getValue(MailboxBlock.TRIGGERED)) {
            state = state.setValue(MailboxBlock.TRIGGERED, false);
            level.setBlock(pos, state, Block.UPDATE_CLIENTS);
        }
        ServerPlayer owner = be.owner() == null ? null : level.getServer().getPlayerList().getPlayer(be.owner());
        long now = level.getGameTime();
        if (be.burst()) {
            if (owner == null) {
                be.setBurst(false);
            } else {
                dispenseOne(level, pos, be, owner);
                if (MailSources.hasUnheldMail(owner)) level.scheduleTick(pos, state.getBlock(), MailboxRules.BURST_TICKS);
                else be.setBurst(false);
            }
        }
        if (be.vanishAt() < 0) return;
        if (owner != null && MailSources.hasUnheldMail(owner)) { // more mail came before it went
            be.setVanishAt(-1);
            level.setBlock(pos, level.getBlockState(pos).setValue(MailboxBlock.LIT, true), Block.UPDATE_CLIENTS);
        } else if (now >= be.vanishAt()) {
            vanish(level, pos, owner);
        } else {
            level.scheduleTick(pos, state.getBlock(), (int) (be.vanishAt() - now));
        }
    }

    /** Take one letter out and hand it over; then, if that was the last, put the lamp out. */
    static void dispenseOne(ServerLevel level, BlockPos pos, MailboxBlockEntity be, ServerPlayer owner) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof MailboxBlock)) return;
        Optional<ItemStack> book = MailSources.take(owner);
        book.ifPresent(b -> deliver(level, pos, state.getValue(MailboxBlock.FACING), owner, b));
        if (MailSources.hasUnheldMail(owner)) return;
        be.setBurst(false);
        if (be.vanishAt() < 0) be.setVanishAt(level.getGameTime() + MailboxRules.VANISH_TICKS);
        level.setBlock(pos, level.getBlockState(pos).setValue(MailboxBlock.LIT, false), Block.UPDATE_CLIENTS);
        level.scheduleTick(pos, state.getBlock(), MailboxRules.VANISH_TICKS);
    }

    private static void deliver(ServerLevel level, BlockPos pos, Direction face, ServerPlayer owner, ItemStack book) {
        if (standsInFront(level, pos, face, owner) && owner.getInventory().add(book)) {
            owner.level().playSound(null, owner.getX(), owner.getY(), owner.getZ(), SoundEvents.ITEM_PICKUP,
                SoundSource.PLAYERS, 0.3F, 1.4F);
            owner.inventoryMenu.broadcastChanges();
            return;
        }
        eject(level, pos, face, owner, book);
    }

    private static boolean standsInFront(ServerLevel level, BlockPos pos, Direction face, ServerPlayer owner) {
        if (owner.serverLevel() != level) return false;
        Vector3d feet = new Vector3d(owner.getX(), owner.getY(), owner.getZ());
        ManagedShip ship = Shipyards.of(level).findAt(pos);
        if (ship != null) feet = ship.worldToShip(feet);
        return MailboxRules.inFront(feet.x - (pos.getX() + 0.5), feet.y - pos.getY(), feet.z - (pos.getZ() + 0.5),
            face.getStepX(), face.getStepZ());
    }

    /** Out of the face, dispenser-like, carried along at the train's speed so it lands in the carriage. */
    private static void eject(ServerLevel level, BlockPos pos, Direction face, ServerPlayer owner, ItemStack book) {
        double ox = 0.5 + face.getStepX() * 0.7, oz = 0.5 + face.getStepZ() * 0.7;
        Vec3 start = PlotWorldPositions.worldPoint(level, pos, ox, 0.4, oz);
        Vec3 ahead = PlotWorldPositions.worldPoint(level, pos, ox + face.getStepX(), 0.4, oz + face.getStepZ());
        Vec3 dir = ahead.subtract(start).normalize();
        Vector3dc train = MailboxDelivery.trainVelocity(level, pos);
        double perTick = 1.0 / 20.0;
        ItemEntity item = new ItemEntity(level, start.x, start.y, start.z, book,
            dir.x * 0.2 + train.x() * perTick, 0.15, dir.z * 0.2 + train.z() * perTick);
        item.setTarget(owner.getUUID());
        item.setPickUpDelay(10);
        level.addFreshEntity(item);
        level.playSound(null, start.x, start.y, start.z, SoundEvents.DISPENSER_DISPENSE, SoundSource.BLOCKS, 1.0F, 1.0F);
        level.sendParticles(ParticleTypes.SMOKE, start.x, start.y, start.z, 4, 0.05, 0.05, 0.05, 0.01);
    }

    /** Most letters one mined mailbox spills: one page's worth; the rest come in the next mailbox. */
    static final int SPILL_CAP = 27;

    /**
     * Someone mined the mailbox: every letter it still holds (up to {@link #SPILL_CAP}) drops where it
     * stood, for its owner alone to pick up, and counts as held. No block drops. Nothing when the owner is
     * offline (then nothing can be taken out for them; the mail stays unheld for the next mailbox).
     */
    public static void spillOnMined(ServerLevel level, BlockPos pos, BlockState state) {
        if (!(level.getBlockEntity(pos) instanceof MailboxBlockEntity be) || be.owner() == null) return;
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(be.owner());
        if (owner == null) return;
        be.setBurst(false);
        Vec3 at = PlotWorldPositions.worldCenter(level, pos);
        Vector3dc train = MailboxDelivery.trainVelocity(level, pos);
        double perTick = 1.0 / 20.0;
        for (int i = 0; i < SPILL_CAP; i++) {
            Optional<ItemStack> book = MailSources.take(owner);
            if (book.isEmpty()) break;
            ItemEntity item = new ItemEntity(level, at.x, at.y, at.z, book.get(),
                (level.random.nextDouble() - 0.5) * 0.1 + train.x() * perTick, 0.2,
                (level.random.nextDouble() - 0.5) * 0.1 + train.z() * perTick);
            item.setTarget(owner.getUUID());
            item.setPickUpDelay(10);
            level.addFreshEntity(item);
        }
        MailboxDelivery.forgetIfAt(owner, level, pos);
    }

    private static void vanish(ServerLevel level, BlockPos pos, ServerPlayer owner) {
        Vec3 at = PlotWorldPositions.worldCenter(level, pos);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        if (owner != null) MailboxDelivery.forgetIfAt(owner, level, pos);
        level.sendParticles(ParticleTypes.POOF, at.x, at.y, at.z, 12, 0.3, 0.3, 0.3, 0.02);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.BUNDLE_DROP_CONTENTS, SoundSource.BLOCKS, 0.8F, 1.0F);
    }
}
