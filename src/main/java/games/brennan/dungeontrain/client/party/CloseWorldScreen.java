package games.brennan.dungeontrain.client.party;

import games.brennan.dungeontrain.client.nap.party.PartyText;
import games.brennan.dungeontrain.player.restart.PartyLife;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** The host is about to close their world while friends are still alive in it. */
final class CloseWorldScreen extends PartyListScreen {

    @Nullable private final Screen parent;
    private final List<PartyLife> friends;
    private final Runnable proceed;
    private final Runnable onStay;

    CloseWorldScreen(@Nullable Screen parent, List<PartyLife> friends, Runnable proceed, Runnable onStay) {
        super(PartyText.of("close.title"));
        this.parent = parent;
        this.friends = friends;
        this.proceed = proceed;
        this.onStay = onStay;
    }

    @Override
    Component question() {
        return PartyText.of("close.question");
    }

    @Override
    List<PartyRows.Row> rows() {
        return friends.stream().map(f -> new PartyRows.Row(f.id(), name(f), PartyText.of(switch (f.state()) {
            case ALIVE -> "close.state.alive";
            case BODY -> "close.state.body";
            case AWAY -> "close.state.away";
        }), f.state() == PartyLife.State.AWAY ? PartyRows.GREY : PartyRows.RISK, null, 0)).toList();
    }

    private static Component name(PartyLife friend) {
        return friend.name().isEmpty() ? PartyText.of("someone") : Component.literal(friend.name());
    }

    @Override
    Message message() {
        return new Message(PartyText.of("close.message", PartyText.names(friends.stream().map(CloseWorldScreen::name).toList())),
            PartyRows.BAD);
    }

    @Override
    void buttons(int y) {
        addButtons(y, tinted(PartyText.of("close.button.close"), 1.0F, 0.30F, 0.30F, () -> {
            Minecraft.getInstance().setScreen(parent);
            proceed.run();
        }), plain(PartyText.of("close.button.stay"), this::onClose));
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
        onStay.run();
    }
}
