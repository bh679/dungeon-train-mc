package games.brennan.dungeontrain.client.nap.party;

import games.brennan.dungeontrain.nap.NapSnapshot;
import games.brennan.dungeontrain.nap.NapStore;
import games.brennan.dungeontrain.nap.party.LanRun;
import games.brennan.dungeontrain.nap.party.NapParty;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** The title screen's Reboard for a run saved in a friend's world: find that world and join it. */
public final class FriendReboard {

    /** The run a Reboard is on its way to its friend's world with. */
    @org.jetbrains.annotations.Nullable private static Seeking seeking;

    private static final Set<String> NO_ANSWER = Set.of("disconnect.genericReason", "disconnect.unknownHost",
        "disconnect.timeout", "disconnect.endOfStream");

    private record Seeking(String slot, NapSnapshot nap) {}

    private FriendReboard() {}

    /** What to say when the world that answered is not the one run {@code napId} is from; null for any other join. */
    @org.jetbrains.annotations.Nullable
    static Screen wrongWorld(java.util.UUID napId) {
        Seeking sought = seeking;
        seeking = null;
        return sought == null || !sought.nap().napId().equals(napId) ? null
            : unreachable(sought.slot(), sought.nap(), sought.nap().guestOf());
    }

    /** What to say when the join ended before the friend's world was ever reached; null when it was. */
    @org.jetbrains.annotations.Nullable
    static Screen neverReached(Component title, Component reason) {
        Seeking sought = seeking;
        if (sought == null || !title.equals(CommonComponents.CONNECT_FAILED) || !isNoAnswer(reason)) return null;
        seeking = null;
        return unreachable(sought.slot(), sought.nap(), sought.nap().guestOf());
    }

    /** Minecraft's own reasons for a join nobody answered, as opposed to a world that turned the player away. Pure. */
    public static boolean isNoAnswer(Component reason) {
        return reason.getContents() instanceof TranslatableContents said && NO_ANSWER.contains(said.getKey());
    }

    static void arrivedOrGaveUp() {
        seeking = null;
    }

    /** The extra part this computer's LAN announcement carries; empty when it hosts no run. */
    public static String announcement() {
        LanRun run = LanRun.current();
        return run == null ? "" : LanRunFinder.mark(run.runId());
    }

    /** Reboard was pressed with the run in {@code slot} waiting. */
    public static void start(String slot) {
        NapSnapshot nap = NapStore.local().load(GuestRunClient.player(), slot).orElse(null);
        if (nap == null || nap.guestOf() == null) return;
        NapParty.Guest guest = nap.guestOf();
        Minecraft mc = Minecraft.getInstance();
        AtomicBoolean cancelled = new AtomicBoolean();
        Screen looking = PartyCardScreen.of("looking", guest.hostName()).cancel(() -> {
            cancelled.set(true);
            mc.setScreen(new TitleScreen());
        });
        mc.setScreen(looking);
        LanRunFinder.search(guest.runId(), guest.address(), cancelled, address -> mc.execute(() -> {
            if (mc.screen != looking) return;
            if (address == null) mc.setScreen(unreachable(slot, nap, guest));
            else {
                seeking = new Seeking(slot, nap);
                join(mc, address, guest.hostName());
            }
        }));
    }

    public static void join(Minecraft mc, String address, String hostName) {
        ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(address),
            new ServerData(hostName, address, LanRunFinder.isEssential(address) ? ServerData.Type.OTHER
                : ServerData.Type.LAN), false, null);
    }

    private static Screen unreachable(String slot, NapSnapshot nap, NapParty.Guest guest) {
        PartyCardScreen card = PartyCardScreen.of("unreachable.title", guest.hostName());
        // The friend may still have a copy of it: only the last one can go anywhere else.
        if (!guest.confirmed()) return card.line("unreachable.wait").back();
        return card.line("unreachable.ask").line("unreachable.warning", guest.hostName())
            .button("unreachable.move", () -> {
                GuestRunClient.moveToSingleplayer(slot, nap);
                Minecraft.getInstance().setScreen(new TitleScreen());
            }).back();
    }
}
