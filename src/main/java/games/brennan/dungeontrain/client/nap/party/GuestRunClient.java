package games.brennan.dungeontrain.client.nap.party;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.backup.NapBackupUpload;
import games.brennan.dungeontrain.client.NextRunNap;
import games.brennan.dungeontrain.client.snapshot.NapRideSnapshots;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.mixin.client.DisconnectedScreenAccessor;
import games.brennan.dungeontrain.nap.NapSlot;
import games.brennan.dungeontrain.nap.NapSnapshot;
import games.brennan.dungeontrain.nap.NapStore;
import games.brennan.dungeontrain.nap.NapWakeReports;
import games.brennan.dungeontrain.nap.party.NapParty;
import games.brennan.dungeontrain.nap.party.RunParts;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.party.RunAskPacket;
import games.brennan.dungeontrain.net.party.RunOfferPacket;
import games.brennan.dungeontrain.net.party.RunPartPacket;
import games.brennan.dungeontrain.net.party.RunStoredPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A guest's own game: it keeps the run a friend's world saved for them, hands it over when they join that
 * world again, and stays out of other worlds while another run waits in the slot they would save into.
 * Client thread.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class GuestRunClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** What the "disconnected" screen becomes. */
    private enum Ending { RESTING, RESTING_ALONE, LEFT_BEHIND, BLOCKED, BLOCKED_SOLO }

    /** @param napId the run in the way of a join; null otherwise */
    private record Card(Ending ending, String hostName, @Nullable UUID napId) {
        Card(Ending ending, String hostName) {
            this(ending, hostName, null);
        }
    }

    @Nullable private static Card card;
    @Nullable private static RunParts.Incoming incoming;
    /** The run kept here whose host hasn't said it let go of its own copy yet. */
    @Nullable private static UUID unconfirmed;

    private GuestRunClient() {}

    // ------------------------------------------------------------------ logging in

    /** The world asks for the run saved in it. */
    public static void onAsk(RunAskPacket packet, IPayloadContext ctx) {
        card = null;
        if (games.brennan.dungeontrain.client.party.FollowParty.isWrongWorld(packet.runId())) {
            ctx.disconnect(Component.translatable("disconnect.dungeontrain.party.new_train", ""));
            return;
        }
        UUID player = player();
        NapStore store = NapStore.local();
        Optional<NapStore.Pending> here = store.pending(player).stream()
            .filter(p -> !p.tampered() && isRun(p.nap(), packet.runId()))
            .max(Comparator.comparingLong(p -> p.nap().savedAtEpochMs()));
        if (here.isPresent()) {
            try {
                List<byte[]> parts = RunParts.split(here.get().nap());
                for (int i = 0; i < parts.size(); i++) {
                    ctx.reply(new RunOfferPacket(i == 0, i == parts.size() - 1, parts.get(i)));
                }
                LOGGER.info("[DungeonTrain] LAN run {} handed over in {} part(s)", here.get().nap().napId(), parts.size());
            } catch (IOException e) {
                LOGGER.error("[DungeonTrain] LAN run {} could not be handed over", here.get().nap().napId(), e);
                ctx.disconnect(Component.translatable("multiplayer.disconnect.generic"));
            }
            return;
        }
        Optional<NapSnapshot> inTheWay = NapSlot.isSlot(packet.slot())
            ? store.load(player, packet.slot()).filter(nap -> NextRunNap.waits(nap, player) && !isRun(nap, packet.runId()))
            : Optional.empty();
        if (inTheWay.isEmpty()) {
            ctx.reply(RunOfferPacket.none());
            return;
        }
        NapParty.Guest guest = inTheWay.get().guestOf();
        card = guest == null ? new Card(Ending.BLOCKED_SOLO, "") : new Card(Ending.BLOCKED, guest.hostName(), inTheWay.get().napId());
        LOGGER.info("[DungeonTrain] Not joining: run {} is waiting in {}", inTheWay.get().napId(), packet.slot());
        ctx.disconnect(guest == null ? Component.translatable("gui.dungeontrain.party.blocked.solo_title")
            : Component.translatable("gui.dungeontrain.party.blocked.title", guest.hostName()));
    }

    private static boolean isRun(NapSnapshot nap, UUID runId) {
        return nap.guestOf() != null && nap.guestOf().runId().equals(runId);
    }

    // ------------------------------------------------------------------ a save

    /** Part of the run the host just saved; the last one is written to disk before the host is told. */
    public static void onPart(RunPartPacket packet) {
        if (packet.first()) incoming = new RunParts.Incoming();
        RunParts.Incoming into = incoming;
        if (into == null) return;
        if (!into.add(packet.bytes())) {
            incoming = null;
            return;
        }
        if (!packet.last()) return;
        incoming = null;
        NapSnapshot nap = into.finish();
        if (nap == null || nap.guestOf() == null || !NapSlot.isSlot(packet.slot())) {
            LOGGER.warn("[DungeonTrain] The run sent by the host did not read; it stays with them");
            return;
        }
        boolean stored = store(packet.slot(), nap);
        DungeonTrainNet.sendToServer(new RunStoredPacket(nap.napId(), stored));
        if (!stored) return;
        card = new Card(packet.alone() ? Ending.RESTING_ALONE : Ending.RESTING, nap.guestOf().hostName());
        NapRideSnapshots.stash(nap.photoKey());
    }

    private static boolean store(String slot, NapSnapshot nap) {
        UUID player = player();
        NapStore store = NapStore.local();
        // A run waiting from somewhere else is never written over: the host keeps this one instead.
        boolean taken = store.load(player, slot).filter(old -> NextRunNap.waits(old, player)
            && !isRun(old, nap.guestOf().runId())).isPresent();
        if (taken) {
            LOGGER.warn("[DungeonTrain] LAN run {} not kept here: another run waits in {}", nap.napId(), slot);
            return false;
        }
        ServerData server = Minecraft.getInstance().getCurrentServer();
        String address = server == null ? "" : server.ip;
        try {
            store.save(player, slot, nap.withParty(nap.guestOf().withAddress(address)));
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[DungeonTrain] LAN run {} could not be stored", nap.napId(), e);
            return false;
        }
        unconfirmed = nap.napId();
        // Its slot goes by difficulty, so the title screen looks where the run is.
        Difficulty difficulty = Difficulty.byName(NapSlot.profileOf(slot));
        if (difficulty != null) ClientDisplayConfig.setNewRunDifficulty(difficulty);
        LOGGER.info("[DungeonTrain] LAN run {} stored in {}", nap.napId(), slot);
        return true;
    }

    /** The host let go of its copy: this is the only one now. */
    public static void onConfirmed(UUID napId) {
        find(napId).ifPresent(p -> {
            NapSnapshot sure = p.nap().withParty(p.nap().guestOf().asConfirmed());
            try {
                NapStore.local().save(player(), p.slot(), sure, backup(p.slot(), sure));
                unconfirmed = null;
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("[DungeonTrain] LAN run {}: could not note that it is the only copy", napId, e);
            }
        });
    }

    /** It is alive in the friend's world again, and saved there. */
    public static void onWoke(UUID napId) {
        find(napId).ifPresent(p -> {
            try {
                NapStore.local().consume(player(), p.slot(), p.nap());
                LOGGER.info("[DungeonTrain] LAN run {} woke in the friend's world; it no longer waits here", napId);
            } catch (IOException e) {
                LOGGER.warn("[DungeonTrain] LAN run {} woke but could not be let go of here", napId, e);
            }
            if (consented()) NapWakeReports.wokeElsewhere(player(), p.slot(), p.nap());
        });
    }

    /** {@code hostName} saved without this player, whose death comes next. */
    public static void onLeftBehind(String hostName) {
        card = new Card(Ending.LEFT_BEHIND, hostName);
    }

    /**
     * Make the run in {@code slot} a singleplayer one. One way: without the friend's world on it, that world
     * no longer takes it.
     */
    static boolean moveToSingleplayer(String slot, NapSnapshot nap) {
        NapSnapshot moved = nap.withParty(null);
        try {
            NapStore.local().save(player(), slot, moved, backup(slot, moved));
            LOGGER.info("[DungeonTrain] LAN run {} moved to singleplayer", nap.napId());
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[DungeonTrain] LAN run {} could not be moved to singleplayer", nap.napId(), e);
            return false;
        }
    }

    // ------------------------------------------------------------------ leaving

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        incoming = null;
        UUID napId = unconfirmed;
        unconfirmed = null;
        // The host still has a copy, but this one is worth a backup all the same.
        if (napId != null) find(napId).ifPresent(p -> resave(p));
    }

    private static void resave(NapStore.Pending p) {
        try {
            NapStore.local().save(player(), p.slot(), p.nap(), backup(p.slot(), p.nap()));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] LAN run {} not backed up", p.nap().napId(), e);
        }
    }

    @SubscribeEvent
    public static void onLoggedIn(ClientPlayerNetworkEvent.LoggingIn event) {
        FriendReboard.arrivedOrGaveUp();
    }

    /** The "disconnected" screen that ends a save, a death or a join that can't be is ours. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Screen next = event.getNewScreen();
        if (next instanceof TitleScreen) {
            card = null;
            FriendReboard.arrivedOrGaveUp();
        }
        if (!(next instanceof DisconnectedScreen ended)) return;
        Card shown = card;
        if (shown == null) {
            Screen neverReached = FriendReboard.neverReached(ended.getTitle(),
                ((DisconnectedScreenAccessor) ended).dungeontrain$details().reason());
            if (neverReached != null) event.setNewScreen(neverReached);
            return;
        }
        card = null;
        event.setNewScreen(screenFor(shown));
    }

    private static Screen screenFor(Card shown) {
        String host = shown.hostName();
        return switch (shown.ending()) {
            case RESTING -> PartyCardScreen.of("resting.title", host).line("resting.body", host).mainMenu();
            case RESTING_ALONE -> PartyCardScreen.of("resting.alone_title").line("resting.alone_body", host).mainMenu();
            case LEFT_BEHIND -> PartyCardScreen.of("left_behind.title").line("left_behind.body", host).mainMenu();
            case BLOCKED -> {
                Screen wrongWorld = FriendReboard.wrongWorld(shown.napId());
                yield wrongWorld != null ? wrongWorld : PartyCardScreen.of("blocked.title", host).line("blocked.body").back();
            }
            case BLOCKED_SOLO -> PartyCardScreen.of("blocked.solo_title").line("blocked.body").back();
        };
    }

    // ------------------------------------------------------------------ helpers

    private static Optional<NapStore.Pending> find(UUID napId) {
        return NapStore.local().pending(player()).stream()
            .filter(p -> p.nap().napId().equals(napId) && p.nap().guestOf() != null).findFirst();
    }

    private static java.util.function.Consumer<byte[]> backup(String slot, NapSnapshot nap) {
        return NapBackupUpload.onSaved(consented(), player(), Minecraft.getInstance().getUser().getName(), slot, nap,
            NapBackupUpload.TRIGGER_NAP);
    }

    private static boolean consented() {
        try {
            return DiscordPresenceClientConfig.isGranted();
        } catch (RuntimeException e) {
            return false;
        }
    }

    static UUID player() {
        return Minecraft.getInstance().getUser().getProfileId();
    }
}
