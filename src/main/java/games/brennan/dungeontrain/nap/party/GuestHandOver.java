package games.brennan.dungeontrain.nap.party;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestCommit;
import games.brennan.dungeontrain.cheat.OffRecordWorld;
import games.brennan.dungeontrain.cheat.ProtectionHolds;
import games.brennan.dungeontrain.nap.NapService;
import games.brennan.dungeontrain.nap.NapSlot;
import games.brennan.dungeontrain.nap.NapSnapshot;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.party.RunConfirmedPacket;
import games.brennan.dungeontrain.net.party.RunPartPacket;
import games.brennan.dungeontrain.player.leave.LeftBodies;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A guest's bed save: their run is captured here, signed, and sent to their own game to keep.
 *
 * <p>A copy is kept with this world first ({@link NapParty.Host#held}) and dropped only when their game
 * says it has the run on disk. With no answer in {@link #WAIT_TICKS} the copy stays and wakes them the next
 * time they join. Either way the guest leaves without a body, and their files leave this world. Between the
 * capture and their leaving nothing they hold can be put down, so no item can end up in both places.
 * Server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class GuestHandOver {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How long a guest's game has to say it stored the run (10 seconds). */
    static final int WAIT_TICKS = 200;
    /** Renewed every tick while waiting, so nothing kills someone whose life is already saved. */
    private static final int HOLD_TICKS = 40;

    private record Waiting(UUID napId, int deadline) {}

    private static final Map<UUID, Waiting> WAITING = new HashMap<>();
    /** Guests whose run is saved and who are on their way out. */
    private static final Set<UUID> SAVED = new HashSet<>();

    private GuestHandOver() {}

    /** Whether {@code player}'s run has just been saved: they leave no body and die no death. */
    public static boolean isSaved(UUID player) {
        return SAVED.contains(player);
    }

    /** Whether any guest's game still has to answer. */
    static boolean waiting() {
        return !WAITING.isEmpty();
    }

    /**
     * Save {@code guest}'s run at {@code spot} and send it to them.
     *
     * @param alone they saved by themselves; the host plays on
     * @return null once it is on its way, or why it could not be saved (they are still in the run)
     */
    public static String begin(ServerPlayer guest, BlockPos spot, boolean alone) {
        MinecraftServer server = guest.getServer();
        LanRun run = LanRun.current();
        if (server == null || run == null) return "no run is hosted here";
        UUID id = guest.getUUID();
        if (SAVED.contains(id)) return null;
        guest.closeContainer();
        if (!DungeonChestCommit.now(guest)) return "the player could not be saved";
        PartyRunData data = PartyRunData.get(server);
        NapSnapshot captured = NapService.capture(guest, "", spot);
        Optional<NapSnapshot> signed = RunSignature.sign(data.host().key(), id, captured,
            new NapParty.Guest(run.runId(), run.hostName(), String.valueOf(NapService.levelIdOf(server))));
        if (signed.isEmpty()) return "the run could not be signed";
        NapSnapshot nap = signed.get();
        List<byte[]> parts;
        try {
            parts = RunParts.split(nap);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] LAN run of {} could not be packed", guest.getName().getString(), e);
            return "the run could not be packed";
        }
        String slot = NapSlot.keyFor(nap.cheated(), guest.serverLevel().getDifficulty(), OffRecordWorld.profile());
        data.update(host -> host.holding(id, HeldRun.safe(nap, slot)));
        server.overworld().getDataStorage().save();
        SAVED.add(id);
        WAITING.put(id, new Waiting(nap.napId(), server.getTickCount() + WAIT_TICKS));
        for (int i = 0; i < parts.size(); i++) {
            DungeonTrainNet.sendTo(guest, new RunPartPacket(i == 0, i == parts.size() - 1, alone, slot, parts.get(i)));
        }
        LOGGER.info("[DungeonTrain] LAN run {} of {} saved and sent to their game ({} part(s), alone={})",
            nap.napId(), guest.getName().getString(), parts.size(), alone);
        return null;
    }

    /** {@code guest}'s game answered: it has the run, or it could not keep it. */
    public static void onStored(ServerPlayer guest, UUID napId, boolean stored) {
        Waiting waiting = WAITING.get(guest.getUUID());
        if (waiting == null || !waiting.napId().equals(napId)) return;
        finish(guest, stored);
    }

    private static void finish(ServerPlayer guest, boolean stored) {
        UUID id = guest.getUUID();
        MinecraftServer server = guest.getServer();
        Waiting waiting = WAITING.remove(id);
        LanRun run = LanRun.current();
        String host = run == null ? "" : run.hostName();
        if (stored) {
            PartyRunData.get(server).update(h -> h.handedTo(id));
            server.overworld().getDataStorage().save();
            DungeonTrainNet.sendTo(guest, new RunConfirmedPacket(waiting.napId()));
        }
        LOGGER.info("[DungeonTrain] LAN run {} of {}: {}", waiting.napId(), guest.getName().getString(),
            stored ? "kept by their game" : "kept here until they join again");
        guest.connection.disconnect(Component.translatable("disconnect.dungeontrain.party.kept", host));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (SAVED.isEmpty()) return;
        MinecraftServer server = event.getServer();
        for (UUID id : Set.copyOf(SAVED)) {
            ServerPlayer guest = server.getPlayerList().getPlayer(id);
            if (guest == null) continue;
            ProtectionHolds.hold(guest, ProtectionHolds.Reason.PLACEMENT, HOLD_TICKS);
            Waiting waiting = WAITING.get(id);
            if (waiting != null && server.getTickCount() >= waiting.deadline()) finish(guest, false);
        }
    }

    /** Gone, by our doing or theirs. Vanilla writes their file right after this event, so it goes a tick later. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        WAITING.remove(id);
        if (!SAVED.contains(id) || !(event.getEntity() instanceof ServerPlayer guest)) return;
        MinecraftServer server = guest.getServer();
        LeftBodies.get(server).remove(id);
        server.tell(new TickTask(server.getTickCount(), () -> {
            SAVED.remove(id);
            PlayerFiles.delete(server, id);
        }));
    }

    @SubscribeEvent
    public static void onToss(ItemTossEvent event) {
        if (!isSaved(event.getPlayer().getUUID())) return;
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseBlock(PlayerInteractEvent.RightClickBlock event) {
        if (isSaved(event.getEntity().getUUID())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseItem(PlayerInteractEvent.RightClickItem event) {
        if (isSaved(event.getEntity().getUUID())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUseEntity(PlayerInteractEvent.EntityInteract event) {
        if (isSaved(event.getEntity().getUUID())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHitBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (isSaved(event.getEntity().getUUID())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        WAITING.clear();
        SAVED.clear();
    }
}
