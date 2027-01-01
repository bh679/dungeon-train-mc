package games.brennan.dungeontrain.client.party;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.nap.party.FriendReboard;
import games.brennan.dungeontrain.client.nap.party.LanRunFinder;
import games.brennan.dungeontrain.client.nap.party.PartyCardScreen;
import games.brennan.dungeontrain.mixin.client.DisconnectedScreenAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A guest on the way to their party's next train: they have left the old world, and wait on a card until the
 * new one announces itself on the network, then join it. A world shared through Essential can't be seen from
 * here, so there they join with a button once the host has it open. Client thread.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class FollowParty {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** A new world takes well under a minute to make; a slow computer gets plenty more. */
    private static final long GIVE_UP_MS = 5 * 60_000L;
    private static final String PARTY_REASON = "disconnect.dungeontrain.party.";

    /** @param address where the old world was, which is where the new one should be */
    private record Following(UUID runId, String hostName, String address, long giveUpAtMs, AtomicBoolean cancelled) {
        Following again(long until) {
            return new Following(runId, hostName, address, until, new AtomicBoolean());
        }
    }

    @Nullable private static Following following;

    private FollowParty() {}

    static void start(UUID runId, String hostName) {
        Minecraft mc = Minecraft.getInstance();
        ServerData server = mc.getCurrentServer();
        String address = server == null ? "" : server.ip;
        LOGGER.info("[DungeonTrain] Party restart: leaving for {}'s next train, run {}", hostName, runId);
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect(PartyCardScreen.of("restart.follow.title", hostName));
        look(new Following(runId, hostName, address, System.currentTimeMillis() + GIVE_UP_MS, new AtomicBoolean()));
    }

    /** Whether a world asking for run {@code runId} is some other one than the party's. */
    public static boolean isWrongWorld(UUID runId) {
        return following != null && !following.runId().equals(runId);
    }

    private static void look(Following next) {
        Minecraft mc = Minecraft.getInstance();
        following = next;
        boolean essential = LanRunFinder.isEssential(next.address());
        PartyCardScreen card = PartyCardScreen.of("restart.follow.title", next.hostName())
            .line(essential ? "restart.follow.essential" : "restart.follow.body", next.hostName());
        if (essential) card.button("restart.follow.join", () -> FriendReboard.join(mc, next.address(), next.hostName()));
        mc.setScreen(card.mainMenu(FollowParty::giveUp));
        if (essential) return;
        LanRunFinder.await(next.runId(), next.address(), next.giveUpAtMs(), next.cancelled(), address -> mc.execute(() -> {
            if (following != next || mc.level != null) return;
            if (address == null) unreachable(next);
            else {
                LOGGER.info("[DungeonTrain] Party restart: joining {}'s next train", next.hostName());
                FriendReboard.join(mc, address, next.hostName());
            }
        }));
    }

    private static void unreachable(Following gone) {
        stop();
        Minecraft.getInstance().setScreen(PartyCardScreen.of("unreachable.title", gone.hostName())
            .button("restart.follow.again", () -> look(gone.again(System.currentTimeMillis() + GIVE_UP_MS)))
            .mainMenu(FollowParty::giveUp));
    }

    private static void giveUp() {
        stop();
        Minecraft.getInstance().setScreen(new TitleScreen());
    }

    private static void stop() {
        if (following != null) following.cancelled().set(true);
        following = null;
    }

    /** A join that only came too early, or reached the old world: keep waiting. Anything else is told as it is. */
    private static boolean tooEarly(Component reason) {
        return FriendReboard.isNoAnswer(reason)
            || reason.getContents() instanceof TranslatableContents said && said.getKey().startsWith(PARTY_REASON);
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Following now = following;
        if (now == null) return;
        if (event.getNewScreen() instanceof TitleScreen) {
            stop();
            return;
        }
        if (!(event.getNewScreen() instanceof DisconnectedScreen ended)) return;
        Component reason = ((DisconnectedScreenAccessor) ended).dungeontrain$details().reason();
        if (!tooEarly(reason)) {
            LOGGER.info("[DungeonTrain] Party restart: turned away from {}'s next train: {}", now.hostName(), reason.getString());
            stop();
            return;
        }
        now.cancelled().set(true);
        event.setNewScreen(PartyCardScreen.of("restart.follow.title", now.hostName()));
        Following again = now.again(now.giveUpAtMs());
        following = again;
        Minecraft.getInstance().tell(() -> {
            if (following == again) look(again);
        });
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        stop();
    }
}
