package games.brennan.dungeontrain.editor;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.BlockVariantEditPacket;
import games.brennan.playermob.PlayerMobRegistry;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.menu.PlayerMobMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One author editing one player mob row in the PlayerMob mod's own screen.
 *
 * <p>That screen edits a live mob, and a row is only data, so Edit stands a frozen copy of the
 * row's mob on the cell, opens the screen on it, and on close writes the mob back into the row
 * and removes it. The stand-in carries {@link VariantPlayerMob#EDIT_TAG}; one that outlives its
 * session (a crash with the screen open) is dropped the next time it loads.</p>
 *
 * <p>Saving goes through {@link BlockVariantMenuController#applyEdit} as a
 * {@code SAVE_PLAYER_MOB} edit, so undo, lock groups and the client sync behave as for any other
 * row change. The data never crosses the wire: the edit only names the row, and the controller
 * collects the data from here ({@link #takePending}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PlayerMobRowEditSession {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** An open edit: which row, the stand-in, and the menu the screen is showing. */
    private record Session(String plotKey, BlockPos localPos, int entryIndex,
                           PlayerMobEntity mob, AbstractContainerMenu menu) {}

    private static final Map<UUID, Session> OPEN = new ConcurrentHashMap<>();
    private static final Map<UUID, CompoundTag> PENDING = new ConcurrentHashMap<>();

    private PlayerMobRowEditSession() {}

    /**
     * Open the player mob screen for {@code row}. Returns false when the stand-in could not be
     * made or the screen did not open; nothing is left in the world then.
     */
    public static boolean open(ServerPlayer player, ServerLevel level, String plotKey,
                               BlockPos localPos, int entryIndex, BlockPos worldPos, VariantState row) {
        if (PlayerMobRegistry.MENU_OPENER == null) return false;
        discard(player);
        PlayerMobEntity mob = createStandIn(level, worldPos, row, FrozenMobs.yawFacing(player));
        if (mob == null) return false;
        level.addFreshEntity(mob);
        PlayerMobRegistry.MENU_OPENER.open(player, mob);
        if (!(player.containerMenu instanceof PlayerMobMenu menu)) {
            mob.discard();
            return false;
        }
        OPEN.put(player.getUUID(), new Session(plotKey, localPos.immutable(), entryIndex, mob, menu));
        return true;
    }

    /** The data a just-closed screen left for the {@code SAVE_PLAYER_MOB} edit; taken once. */
    @Nullable
    public static CompoundTag takePending(ServerPlayer player) {
        return PENDING.remove(player.getUUID());
    }

    @Nullable
    private static PlayerMobEntity createStandIn(ServerLevel level, BlockPos worldPos,
                                                 VariantState row, float yaw) {
        try {
            CompoundTag data = row.blockEntityNbt();
            Entity entity;
            if (data != null) {
                CompoundTag spawn = FrozenMobs.thaw(data.copy());
                spawn.putString("id", VariantPlayerMob.ID);
                entity = EntityType.create(spawn, level).orElse(null);
            } else {
                Optional<EntityType<?>> type = EntityType.byString(VariantPlayerMob.ID);
                entity = type.isPresent() ? type.get().create(level) : null;
            }
            if (!(entity instanceof PlayerMobEntity mob)) return null;
            Vec3 at = Vec3.atBottomCenterOf(worldPos);
            mob.moveTo(at.x, at.y, at.z, yaw, 0.0f);
            if (data == null) {
                // A row never edited: show a freshly rolled mob, as a spawn egg would make.
                mob.finalizeSpawn(level, level.getCurrentDifficultyAt(worldPos), MobSpawnType.SPAWN_EGG, null);
            }
            FrozenMobs.freeze(mob, yaw);
            mob.addTag(VariantPlayerMob.EDIT_TAG);
            return mob;
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Player mob row edit: could not create the stand-in at {}: {}",
                worldPos, e.toString());
            return null;
        }
    }

    /** Screen closed: write the mob back into its row, then remove it. */
    @SubscribeEvent
    public static void onContainerClose(PlayerContainerEvent.Close event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Session session = OPEN.get(player.getUUID());
        if (session == null || session.menu() != event.getContainer()) return;
        OPEN.remove(player.getUUID());
        PlayerMobEntity mob = session.mob();
        try {
            if (mob.isAlive()) {
                CompoundTag saved = new CompoundTag();
                mob.saveWithoutId(saved);
                PENDING.put(player.getUUID(), VariantPlayerMob.cleanForRow(saved));
                BlockVariantMenuController.applyEdit(player, new BlockVariantEditPacket(
                    BlockVariantEditPacket.Op.SAVE_PLAYER_MOB, session.plotKey(), session.localPos(),
                    session.entryIndex(), "", 0));
            }
        } catch (RuntimeException e) {
            LOGGER.error("[DungeonTrain] Player mob row edit: save failed for {} {}: {}",
                session.plotKey(), session.localPos(), e.toString());
        } finally {
            PENDING.remove(player.getUUID());
            mob.discard();
        }
    }

    /** Left with the screen open: the row keeps what it had. */
    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) discard(player);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (UUID id : new ArrayList<>(OPEN.keySet())) {
            Session session = OPEN.remove(id);
            if (session != null) session.mob().discard();
        }
        PENDING.clear();
    }

    /** A stand-in loading from disk has no screen attached any more: a crash left it behind. */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !event.loadedFromDisk()) return;
        if (event.getEntity().getTags().contains(VariantPlayerMob.EDIT_TAG)) {
            event.setCanceled(true);
        }
    }

    private static void discard(ServerPlayer player) {
        Session session = OPEN.remove(player.getUUID());
        if (session != null) session.mob().discard();
        PENDING.remove(player.getUUID());
    }
}
