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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.Optional;

/**
 * What pressing the mailbox's button does. One press: one letter. Three presses in quick succession (all
 * inside {@link MailboxRules#TRIPLE_WINDOW_MS}, real time) start a burst, one letter every
 * {@link MailboxRules#BURST_TICKS} until none are left. A letter goes straight into the owner's inventory when they stand in front of the
 * face ({@link MailboxRules#inFront}) and is held at once; else it is shot out of the face, for the owner
 * alone to pick up, and is only in transit until they do ({@link MailSources#inTransit}). Once
 * the last letter is out the lamp goes off and the slot closes (red); it stays, and opens again when more
 * mail comes ({@link MailboxDelivery}).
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
        LOGGER.debug("[DT-Mailbox] press by {} at {} ms{}", player.getGameProfile().getName(), nowMs,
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

    /** The button comes back out; a burst goes on. */
    public static void scheduledTick(ServerLevel level, BlockPos pos, BlockState state) {
        if (!(level.getBlockEntity(pos) instanceof MailboxBlockEntity be)) return;
        if (state.getValue(MailboxBlock.TRIGGERED)) {
            state = state.setValue(MailboxBlock.TRIGGERED, false);
            level.setBlock(pos, state, Block.UPDATE_CLIENTS);
        }
        ServerPlayer owner = be.owner() == null ? null : level.getServer().getPlayerList().getPlayer(be.owner());
        if (be.burst()) {
            if (owner == null) {
                be.setBurst(false);
            } else {
                dispenseOne(level, pos, be, owner);
                if (MailSources.hasUnheldMail(owner)) level.scheduleTick(pos, state.getBlock(), MailboxRules.BURST_TICKS);
                else be.setBurst(false);
            }
        }
    }

    /** Take one letter out and hand it over; then, if that was the last, close the slot. */
    static void dispenseOne(ServerLevel level, BlockPos pos, MailboxBlockEntity be, ServerPlayer owner) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof MailboxBlock)) return;
        Optional<MailSources.Taken> letter = MailSources.take(owner);
        letter.ifPresent(l -> deliver(level, pos, state.getValue(MailboxBlock.FACING), owner, l));
        if (MailSources.hasUnheldMail(owner)) return;
        be.setBurst(false);
        BlockState now = level.getBlockState(pos);
        if (now.getValue(MailboxBlock.LIT)) {
            level.setBlock(pos, now.setValue(MailboxBlock.LIT, false), Block.UPDATE_CLIENTS);
            Vec3 at = PlotWorldPositions.worldCenter(level, pos);
            level.playSound(null, at.x, at.y, at.z, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.6F, 1.3F);
        }
    }

    private static void deliver(ServerLevel level, BlockPos pos, Direction face, ServerPlayer owner,
                                MailSources.Taken letter) {
        if (standsInFront(level, pos, face, owner) && intoInventory(owner, letter)) return;
        eject(level, pos, face, owner, letter);
    }

    /** Straight into the owner's inventory, held at once. False (nothing changed) when it is full. */
    private static boolean intoInventory(ServerPlayer owner, MailSources.Taken letter) {
        if (!owner.getInventory().add(letter.book().copy())) return false;
        MailSources.held(owner, letter.letterId());
        owner.level().playSound(null, owner.getX(), owner.getY(), owner.getZ(), SoundEvents.ITEM_PICKUP,
            SoundSource.PLAYERS, 0.3F, 1.4F);
        owner.inventoryMenu.broadcastChanges();
        return true;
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
    private static void eject(ServerLevel level, BlockPos pos, Direction face, ServerPlayer owner,
                              MailSources.Taken letter) {
        ItemStack book = letter.book();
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
        // A delivery, not a discard: a burnable book (a note story) must land intact, as the welcome
        // strike's own drop does. Once picked up and dropped again it burns as normal.
        item.getPersistentData().putBoolean(
            games.brennan.dungeontrain.event.StartingBookEvents.ENTITY_TAG_SPAWN_BOOK, true);
        if (!level.addFreshEntity(item)) return; // not out: stays unheld, offered again
        MailSources.inTransit(owner, letter.letterId());
        level.playSound(null, start.x, start.y, start.z, SoundEvents.DISPENSER_DISPENSE, SoundSource.BLOCKS, 1.0F, 1.0F);
        level.sendParticles(ParticleTypes.SMOKE, start.x, start.y, start.z, 4, 0.05, 0.05, 0.05, 0.01);
    }

    /** Most letters one mined mailbox gives up: one page's worth; the rest come in the next mailbox. */
    static final int SPILL_CAP = 27;

    /**
     * Its owner mined the mailbox (no one else can: {@link MailboxEvents#onBreak}): every letter it still
     * holds (up to {@link #SPILL_CAP}) goes into their inventory, held; what does not fit is shot out of the
     * face, in transit, as a press would. Never dropped at the block itself, where the carriage block it
     * stood in for goes back. Anyone else, or no owner: nothing comes out, and the mail stays unheld.
     */
    public static void spillOnMined(ServerLevel level, BlockPos pos, BlockState state, ServerPlayer miner) {
        if (!(level.getBlockEntity(pos) instanceof MailboxBlockEntity be) || be.owner() == null) return;
        be.setBurst(false);
        if (miner == null || !be.isOwner(miner)) return;
        Direction face = state.getValue(MailboxBlock.FACING);
        for (int i = 0; i < SPILL_CAP; i++) {
            Optional<MailSources.Taken> letter = MailSources.take(miner);
            if (letter.isEmpty()) break;
            if (!intoInventory(miner, letter.get())) eject(level, pos, face, miner, letter.get());
        }
        MailboxDelivery.forgetIfAt(miner, level, pos);
    }
}
