package games.brennan.dungeontrain.mail;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.portal.PortalStampRecord;
import games.brennan.dungeontrain.block.mail.MailboxBlock;
import games.brennan.dungeontrain.block.mail.MailboxBlockEntity;
import games.brennan.dungeontrain.block.mail.MailboxFinish;
import games.brennan.dungeontrain.registry.ModBlocks;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.Shipyards;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.train.engine.EngineSpot;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The train delivers the mailbox. Once a second, a boarded player with unheld mail
 * ({@link MailSources#hasUnheldMail}) and no mailbox gets one in the nearest unshared carriage group ahead
 * of theirs (theirs when none is), never a portal group or its twin ({@link #isPortal}), at a spot
 * {@link MailboxSpotFinder} picks: in place of a solid carriage block, its slot facing air. It goes into
 * that carriage's plot, so it rides with the train, and the block it replaced goes back when it goes. One per player, remembered in {@link ModDataAttachments#MAILBOX}.
 *
 * <p>Nothing is said when it arrives. Its bell waits until the owner is in the mailbox's own carriage, then
 * rings once, from the block ({@link #ringIfInside}).</p>
 *
 * <p>Empty, it stays with its slot closed and opens again when more mail comes. It is taken away on
 * logout, death and dimension change; a carriage that is culled takes it along, and the next tick delivers
 * a new one ahead while mail is still waiting. A mailbox no spot points at puts its block back by itself
 * ({@link MailboxBlockEntity#serverTick}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MailboxDelivery {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int CHECK_TICKS = 20;

    /** How many groups ahead of the player's are tried before their own. */
    static final int GROUPS_AHEAD = 3;

    /** Players whose mailbox found no room lately: not looked for again every second. */
    static final DeliveryBackoff BACKOFF = new DeliveryBackoff();

    private MailboxDelivery() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % CHECK_TICKS != 0) return;
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            try {
                tick(player);
            } catch (RuntimeException e) {
                LOGGER.warn("[DT-Mailbox] delivery tick failed for {}", player.getGameProfile().getName(), e);
            }
        }
    }

    private static void tick(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator()) return;
        MailboxSpot s = spot(player);
        if (s.placed()) {
            keep(player, s);
            return;
        }
        if (!MailSources.hasUnheldMail(player)) return;
        SubLevel frame = Sable.HELPER.getTrackingSubLevel(player);
        if (frame == null || frame.isRemoved()) return;
        long now = System.currentTimeMillis();
        if (BACKOFF.skip(player.getUUID(), frame.getUniqueId(), now)) return;
        if (!deliver(player)) BACKOFF.failed(player.getUUID(), frame.getUniqueId(), now);
    }

    /**
     * A placed mailbox: still there? Forget it when it is not; light it again when new mail came, and put
     * the lamp out when no letter is left for it and no burst is running (mail held some other way). While
     * lit, its waiting bell rings once the owner is in its carriage.
     */
    private static void keep(ServerPlayer player, MailboxSpot s) {
        ServerLevel level = player.serverLevel();
        if (!level.dimension().equals(s.dimension())) {
            remove(player);
            return;
        }
        BlockPos pos = BlockPos.of(s.pos());
        if (s.subLevel().isPresent() && subLevel(level, s.subLevel().get()) == null || !level.isLoaded(pos)) {
            forget(player); // its carriage has gone or is out of range; a block left there clears itself
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof MailboxBlock)) {
            forget(player);
            return;
        }
        boolean mail = MailSources.hasUnheldMail(player);
        boolean lit = state.getValue(MailboxBlock.LIT);
        if (!lit && mail) { // new mail: slot opens
            level.setBlock(pos, state.setValue(MailboxBlock.LIT, true), Block.UPDATE_CLIENTS);
            if (level.getBlockEntity(pos) instanceof MailboxBlockEntity be) {
                be.setBellDue(true);
                ringIfInside(player, level, pos, be);
            }
        } else if (lit && mail) {
            if (level.getBlockEntity(pos) instanceof MailboxBlockEntity be) ringIfInside(player, level, pos, be);
        } else if (lit && !(level.getBlockEntity(pos) instanceof MailboxBlockEntity be && be.burst())) {
            level.setBlock(pos, state.setValue(MailboxBlock.LIT, false), Block.UPDATE_CLIENTS);
            net.minecraft.world.phys.Vec3 at = games.brennan.dungeontrain.ship.PlotWorldPositions.worldCenter(level, pos);
            level.playSound(null, at.x, at.y, at.z, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.6F, 1.3F);
        }
    }

    /**
     * Put a mailbox in for the player now (the tick, or {@code /dungeontrain debug mailbox place}). False
     * when they are not on a carriage or no group near them has room.
     * The tick backs off after a miss ({@link #BACKOFF}); a direct call (the debug command) always looks.
     */
    public static boolean deliver(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        SubLevel frame = Sable.HELPER.getTrackingSubLevel(player);
        if (frame == null || frame.isRemoved()) return false;
        List<Trains.Carriage> train = Trains.allCarriages(level);
        Trains.Carriage own = null;
        for (Trains.Carriage c : train) {
            if (c.ship().subLevelId().equals(frame.getUniqueId())) {
                own = c;
                break;
            }
        }
        if (own == null) return false;
        for (Trains.Carriage group : candidates(train, own)) {
            if (isPortal(level, group)) continue;
            Optional<MailboxSpotFinder.Spot> found = findIn(level, group);
            if (found.isEmpty()) continue;
            BlockPos at = start(group).offset(found.get().x(), found.get().y(), found.get().z());
            LOGGER.debug("[DT-Mailbox] spot {} in group {} (dims {}, carriages {})", found.get(),
                group.provider().getPIdx(), group.provider().dims(), group.provider().getGroupSize());
            boolean ok = place(player, level, group, at, found.get().facing());
            if (ok) BACKOFF.clear(player.getUUID());
            return ok;
        }
        LOGGER.debug("[DT-Mailbox] no room for {}'s mailbox near carriage group {}",
            player.getGameProfile().getName(), own.provider().getPIdx());
        return false;
    }

    /**
     * A portal group (its corridors, the cart between and the twin they are copied to) never takes a
     * mailbox: the corridors must match their twin block for block. Asked at group level, recorded stamps
     * first and the portal lottery for one not yet confirmed, as {@link PortalStampRecord#groupVerdict}.
     */
    static boolean isPortal(ServerLevel level, Trains.Carriage group) {
        int size = Math.max(1, group.provider().getGroupSize());
        return PortalStampRecord.groupVerdict(level, group.provider().getPIdx(), size) != PortalStampRecord.Verdict.ORDINARY;
    }

    /** The groups ahead of {@code own} on its train, nearest first, then {@code own}. */
    static List<Trains.Carriage> candidates(List<Trains.Carriage> train, Trains.Carriage own) {
        UUID trainId = own.provider().getTrainId();
        int after = own.provider().getGroupHighestPIdx();
        List<Trains.Carriage> ahead = new ArrayList<>();
        for (Trains.Carriage c : train) {
            if (trainId.equals(c.provider().getTrainId()) && c.provider().getPIdx() > after && c.ship().isResident()) {
                ahead.add(c);
            }
        }
        ahead.sort(Comparator.comparingInt(c -> c.provider().getPIdx()));
        List<Trains.Carriage> out = new ArrayList<>(ahead.subList(0, Math.min(GROUPS_AHEAD, ahead.size())));
        out.add(own);
        return out;
    }

    private static Optional<MailboxSpotFinder.Spot> findIn(ServerLevel level, Trains.Carriage group) {
        BlockPos start = start(group);
        if (!level.isLoaded(start)) return Optional.empty();
        CarriageDims dims = group.provider().dims();
        UUID subLevel = group.ship().subLevelId();
        MailboxSpotFinder.Cells cells = new MailboxSpotFinder.Cells() {
            @Override
            public int grade(int x, int y, int z) {
                BlockPos p = start.offset(x, y, z);
                if (!level.isLoaded(p)) return EngineSpot.NONE;
                if (SharedCarriageRegistry.resolve(subLevel, p.getX(), p.getY(), p.getZ()) != null) return EngineSpot.NONE;
                BlockState state = level.getBlockState(p);
                if (state.hasBlockEntity() || !state.isCollisionShapeFullBlock(level, p)) return EngineSpot.NONE;
                return EngineSpot.grade(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
            }

            @Override
            public boolean air(int x, int y, int z) {
                BlockPos p = start.offset(x, y, z);
                return level.isLoaded(p) && level.getBlockState(p).isAir();
            }

            @Override
            public boolean solid(int x, int y, int z) {
                BlockPos p = start.offset(x, y, z);
                return level.isLoaded(p) && level.getBlockState(p).isCollisionShapeFullBlock(level, p);
            }
        };
        return MailboxSpotFinder.find(cells, dims.length(), dims.width(), dims.height(),
            Math.max(1, group.provider().getGroupSize()));
    }

    /** The group's first carriage's back-wall, floor-row, near-side corner in plot space (as TimedPotApple). */
    private static BlockPos start(Trains.Carriage group) {
        int size = Math.max(1, group.provider().getGroupSize());
        CarriageDims dims = group.provider().dims();
        return group.provider().getShipyardOrigin().offset(size > 1 ? CarriagePlacer.halfPadLen(dims) : 0, 0, 0);
    }

    private static boolean place(ServerPlayer player, ServerLevel level, Trains.Carriage group, BlockPos at,
                                 Direction facing) {
        BlockState replaced = level.getBlockState(at);
        BlockState state = ModBlocks.MAILBOX.get().defaultBlockState().setValue(MailboxBlock.FACING, facing)
            .setValue(MailboxBlock.FINISH, MailboxFinish.random(level.random));
        if (!level.setBlock(at, state, Block.UPDATE_ALL)) return false;
        if (level.getBlockEntity(at) instanceof MailboxBlockEntity be) {
            be.setOwner(player);
            be.setReplaced(replaced);
            be.setBellDue(true);
        }
        player.setData(ModDataAttachments.MAILBOX.get(),
            MailboxSpot.at(level.dimension(), group.ship().subLevelId(), at.asLong()));
        LOGGER.info("[DT-Mailbox] mailbox for {} at {} in place of {} (group {}, facing {}, finish {})",
            player.getGameProfile().getName(), at, BuiltInRegistries.BLOCK.getKey(replaced.getBlock()),
            group.provider().getPIdx(), facing, state.getValue(MailboxBlock.FINISH).getSerializedName());
        return true;
    }

    /** Ring the waiting bell, once, from the mailbox and to its owner alone, if they are in its carriage. */
    private static void ringIfInside(ServerPlayer player, ServerLevel level, BlockPos pos, MailboxBlockEntity be) {
        if (!be.bellDue() || !inMailboxCarriage(player, level, pos)) return;
        be.setBellDue(false);
        net.minecraft.world.phys.Vec3 at = games.brennan.dungeontrain.ship.PlotWorldPositions.worldCenter(level, pos);
        player.connection.send(new ClientboundSoundPacket(SoundEvents.NOTE_BLOCK_BELL, SoundSource.BLOCKS,
            at.x, at.y, at.z, 0.6F, 1.2F, level.random.nextLong()));
        LOGGER.debug("[DT-Mailbox] bell for {} from the mailbox at {}, player at {}",
            player.getGameProfile().getName(), at, player.position());
    }

    /** Is the player inside the one carriage the mailbox at {@code pos} is in? Measured in the plot's own frame. */
    private static boolean inMailboxCarriage(ServerPlayer player, ServerLevel level, BlockPos pos) {
        UUID subLevel = spot(player).subLevel().orElse(null);
        if (subLevel == null) return false;
        for (Trains.Carriage group : Trains.allCarriages(level)) {
            if (!group.ship().subLevelId().equals(subLevel)) continue;
            BlockPos start = start(group);
            CarriageDims dims = group.provider().dims();
            Vector3d feet = new Vector3d(player.getX(), player.getY(), player.getZ());
            group.ship().worldToShip(feet);
            return MailboxRules.sameCarriage(feet.x - start.getX(), feet.y - start.getY(), feet.z - start.getZ(),
                pos.getX() - start.getX(), dims.length(), dims.width(), dims.height(),
                Math.max(1, group.provider().getGroupSize()));
        }
        return false;
    }

    static MailboxSpot spot(ServerPlayer player) {
        return player.getData(ModDataAttachments.MAILBOX.get());
    }

    /** The player's loaded mailbox, or null. */
    private static BlockPos loadedMailbox(ServerPlayer player) {
        MailboxSpot s = spot(player);
        if (!s.placed() || !player.serverLevel().dimension().equals(s.dimension())) return null;
        BlockPos pos = BlockPos.of(s.pos());
        ServerLevel level = player.serverLevel();
        if (!level.isLoaded(pos) || !(level.getBlockState(pos).getBlock() instanceof MailboxBlock)) return null;
        return pos;
    }

    /** Debug: stand {@code distance} out from the face, looking at it (world space, wherever the carriage is). */
    public static boolean standBefore(ServerPlayer player, double distance) {
        BlockPos pos = loadedMailbox(player);
        if (pos == null) return false;
        ServerLevel level = player.serverLevel();
        Direction face = level.getBlockState(pos).getValue(MailboxBlock.FACING);
        net.minecraft.world.phys.Vec3 feet = games.brennan.dungeontrain.ship.PlotWorldPositions.worldPoint(level, pos,
            0.5 + face.getStepX() * (0.5 + distance), 0.0, 0.5 + face.getStepZ() * (0.5 + distance));
        net.minecraft.world.phys.Vec3 box = games.brennan.dungeontrain.ship.PlotWorldPositions.worldCenter(level, pos);
        double dx = box.x - feet.x, dz = box.z - feet.z, dy = box.y - (feet.y + player.getEyeHeight());
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        player.teleportTo(level, feet.x, feet.y + 0.05, feet.z, yaw, pitch);
        return true;
    }

    /** Debug: press the player's mailbox button as its owner, through the same call a right-click makes. */
    public static boolean pressAsOwner(ServerPlayer player) {
        BlockPos pos = loadedMailbox(player);
        if (pos == null) return false;
        ServerLevel level = player.serverLevel();
        MailboxDispense.press(level, pos, level.getBlockState(pos), player);
        return true;
    }

    /** Debug: break the player's mailbox through their own game mode, as finishing mining it does. */
    public static boolean mineAsPlayer(ServerPlayer player) {
        return mineAs(player, player);
    }

    /** Debug: {@code miner} tries to break {@code owner}'s mailbox through their own game mode. */
    public static boolean mineAs(ServerPlayer miner, ServerPlayer owner) {
        BlockPos pos = loadedMailbox(owner);
        return pos != null && miner.serverLevel() == owner.serverLevel() && miner.gameMode.destroyBlock(pos);
    }

    /** The player's mailbox spot in words, for {@code /dungeontrain debug mailbox status}. */
    public static String describe(ServerPlayer player) {
        MailboxSpot s = spot(player);
        if (!s.placed()) return "none";
        BlockPos pos = BlockPos.of(s.pos());
        ServerLevel level = player.serverLevel();
        String here = "";
        if (level.isLoaded(pos)) {
            BlockState state = level.getBlockState(pos);
            here = " holds " + BuiltInRegistries.BLOCK.getKey(state.getBlock());
            if (state.getBlock() instanceof MailboxBlock) {
                BlockPos front = pos.relative(state.getValue(MailboxBlock.FACING));
                here += " facing " + state.getValue(MailboxBlock.FACING) + " onto "
                    + BuiltInRegistries.BLOCK.getKey(level.getBlockState(front).getBlock()) + "/"
                    + BuiltInRegistries.BLOCK.getKey(level.getBlockState(front.above()).getBlock())
                    + ", world " + games.brennan.dungeontrain.ship.PlotWorldPositions.worldBlock(level, pos).toShortString();
            }
        }
        return pos.toShortString() + " in " + s.dimension().location()
            + s.subLevel().map(id -> " (carriage " + id + ")").orElse("") + here;
    }

    private static void forget(ServerPlayer player) {
        player.setData(ModDataAttachments.MAILBOX.get(), MailboxSpot.NONE);
    }

    /** The mailbox at {@code pos} went by itself: forget it if it was the player's. */
    static void forgetIfAt(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (owns(player, level, pos)) forget(player);
    }

    /** Is the player's spot this mailbox? For the block's own check that it still belongs to someone. */
    public static boolean owns(ServerPlayer player, ServerLevel level, BlockPos pos) {
        return spot(player).isAt(level.dimension(), pos.asLong());
    }

    /**
     * Take the mailbox away (if it is still there), putting its carriage block back, and forget it. Unheld
     * mail stays unheld.
     */
    public static void remove(ServerPlayer player) {
        MailboxSpot s = spot(player);
        if (!s.placed()) return;
        ServerLevel level = player.server.getLevel(s.dimension());
        BlockPos pos = BlockPos.of(s.pos());
        if (level != null && (s.subLevel().isEmpty() || subLevel(level, s.subLevel().get()) != null)
                && level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof MailboxBlock) {
            BlockState back = level.getBlockEntity(pos) instanceof MailboxBlockEntity be
                ? be.replaced() : Blocks.AIR.defaultBlockState();
            level.setBlock(pos, back, Block.UPDATE_ALL);
            LOGGER.info("[DT-Mailbox] removed {}'s mailbox at {}: put back {}", player.getGameProfile().getName(), pos, back);
        }
        forget(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        BACKOFF.clear(event.getEntity().getUUID());
        if (event.getEntity() instanceof ServerPlayer player) safeRemove(player);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) safeRemove(player); // left by a crash
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) safeRemove(player);
    }

    private static void safeRemove(ServerPlayer player) {
        try {
            remove(player);
        } catch (RuntimeException e) {
            LOGGER.warn("[DT-Mailbox] could not remove {}'s mailbox", player.getGameProfile().getName(), e);
            forget(player);
        }
    }

    /** The train's velocity (blocks a second) at a plot block; zero off the train. */
    static Vector3dc trainVelocity(ServerLevel level, BlockPos pos) {
        ManagedShip ship = Shipyards.of(level).findAt(pos);
        if (ship != null) {
            for (Trains.Carriage c : Trains.allCarriages(level)) {
                if (c.ship().subLevelId().equals(ship.subLevelId())) return c.provider().getTargetVelocity();
            }
        }
        return new Vector3d();
    }

    private static SubLevel subLevel(ServerLevel level, UUID id) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return null;
        SubLevel sub = container.getSubLevel(id);
        return sub == null || sub.isRemoved() ? null : sub;
    }
}
