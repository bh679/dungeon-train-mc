package games.brennan.dungeontrain.client.party;

import games.brennan.dungeontrain.client.CustomContentGate;
import games.brennan.dungeontrain.client.nap.party.PartyText;
import games.brennan.dungeontrain.nap.party.PartyRow.Answer;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.party.RestartActionPacket;
import games.brennan.dungeontrain.net.party.RestartActionPacket.Action;
import games.brennan.dungeontrain.net.party.RestartPromptPacket;
import games.brennan.dungeontrain.net.party.RestartPromptPacket.Stage;
import games.brennan.dungeontrain.player.restart.RestartRow;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** The host's choice once everyone is dead: a new train for all of them, or back to this one. */
final class PartyRestartScreen extends PartyListScreen {

    private RestartPromptPacket shown;
    @Nullable private Component note;

    PartyRestartScreen(RestartPromptPacket packet) {
        super(PartyText.of("restart.title"));
        this.shown = packet;
        this.note = packet.note().orElse(null);
    }

    void update(RestartPromptPacket packet) {
        boolean changed = packet.stage() != shown.stage();
        boolean resized = packet.rows().size() != shown.rows().size();
        shown = packet;
        if (packet.note().isPresent()) note = packet.note().get();
        else if (changed) note = null;
        if (this.minecraft == null) return;
        if (changed) buttonsChanged();
        else if (resized) rebuildWidgets();
    }

    @Override
    Component question() {
        return PartyText.of("restart.question");
    }

    @Override
    List<PartyRows.Row> rows() {
        return shown.rows().stream().map(PartyRestartScreen::row).toList();
    }

    private static PartyRows.Row row(RestartRow row) {
        Component name = row.self() ? PartyText.of("you_row", row.name()) : Component.literal(row.name());
        Component tag = switch (row.answer()) {
            case NONE, SLEEP_ASKED -> null;
            case ASKED -> PartyText.of("answer.asked", PartyText.clock(row.seconds()));
            case YES -> PartyText.of("answer.yes");
            case NO -> PartyText.of("answer.no");
        };
        int tagColour = row.answer() == Answer.ASKED ? PartyRows.RISK : row.answer() == Answer.YES ? PartyRows.OK : PartyRows.BLUE;
        Component state = PartyText.of(switch (row.state()) {
            case READY -> "restart.state.ready";
            case IN_ROOM -> "restart.state.in_room";
            case ON_DEATH_SCREEN -> "restart.state.on_death_screen";
        });
        return new PartyRows.Row(row.id(), name, state, row.ready() ? PartyRows.OK : PartyRows.RISK,
            row.ready() ? null : tag, tagColour);
    }

    @Override
    Message message() {
        if (shown.stage() == Stage.LEAVING) return new Message(PartyText.of("restart.message.leaving"), PartyRows.OK);
        if (shown.stage() == Stage.ASKING) {
            return new Message(PartyText.of("message.waiting", PartyText.names(shown.rows().stream()
                .filter(r -> r.answer() == Answer.ASKED).map(r -> (Component) Component.literal(r.name())).toList())), PartyRows.RISK);
        }
        if (note != null) return new Message(note, PartyRows.RISK);
        return new Message(PartyText.of("restart.message.choose", PartyText.clock(shown.seconds())), PartyRows.GREY);
    }

    @Override
    void buttons(int y) {
        ButtonMaker back = plain(PartyText.of("restart.button.back"), () -> send(Action.BACK_TO_TRAIN));
        switch (shown.stage()) {
            case CHOOSE -> addButtons(y, tinted(PartyText.of("restart.button.new_train"), 0.30F, 1.0F, 0.30F, this::newTrain), back);
            case ASKING -> addButtons(y, plain(CommonComponents.GUI_CANCEL, () -> send(Action.CANCEL)), back);
            default -> { }
        }
    }

    /** What the host alone could be asked comes first: once the guests have left there is no turning back. */
    private void newTrain() {
        note = null;
        CloseWorldWarning.confirmThen(this, () -> {
            Runnable go = () -> {
                if (this.minecraft != null && this.minecraft.screen != this) this.minecraft.setScreen(this);
                send(Action.NEW_TRAIN);
            };
            if (!CustomContentGate.askFirst(this, go)) go.run();
        });
    }

    private static void send(Action action) {
        DungeonTrainNet.sendToServer(new RestartActionPacket(action));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** The choice stays owed, so Escape is the pause menu; this comes back once that closes. */
    @Override
    public void onClose() {
        if (this.minecraft != null && shown.stage() != Stage.LEAVING) this.minecraft.setScreen(new PauseScreen(true));
    }
}
