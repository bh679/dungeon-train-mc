package games.brennan.dungeontrain.client.menu;

import games.brennan.dungeontrain.client.nap.party.PartyText;
import net.minecraft.Util;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The host wants a new train while this player is in their tribute room, or still on the death screen: let it
 * happen and lose what is shown, or stop it for now. The clock is the server's; running out is a yes.
 */
@OnlyIn(Dist.CLIENT)
public final class NewTrainAskScreen extends ItemLossScreen {

    private static final int AMBER = 0xFFC857;

    private final boolean inRoom;
    private final long deadlineMs;
    private final Consumer<Boolean> answer;
    @Nullable private Screen parent;
    @Nullable private StringWidget clock;

    /** @param answer given the player's answer once; it puts the last screen back */
    public NewTrainAskScreen(String hostName, boolean inRoom, long deadlineMs, List<ItemStack> carried,
                             List<ItemStack> enderChest, Consumer<Boolean> answer) {
        super(PartyText.of("restart.ask.title", hostName), carried, enderChest);
        this.inRoom = inRoom;
        this.deadlineMs = deadlineMs;
        this.answer = answer;
    }

    public void over(@Nullable Screen last) {
        this.parent = last;
    }

    @Nullable
    public Screen parent() {
        return parent;
    }

    @Override
    List<Component> body() {
        List<Component> out = new ArrayList<>();
        out.add(PartyText.of(inRoom ? "restart.ask.leave_room" : "restart.ask.skip_room"));
        if (losesItems()) out.add(Component.translatable("gui.dungeontrain.tribute_leave_confirm.body"));
        return out;
    }

    @Override
    AbstractWidget footer(int width) {
        clock = new StringWidget(width, this.font.lineHeight, left(), this.font).setColor(AMBER);
        return clock;
    }

    private Component left() {
        return PartyText.of("restart.ask.left", PartyText.clock((int) Math.max(0L, (deadlineMs - Util.getMillis() + 999L) / 1000L)));
    }

    @Override
    public void tick() {
        if (clock != null) clock.setMessage(left());
    }

    @Override
    Component backLabel() {
        return PartyText.of("restart.ask.not_yet");
    }

    @Override
    Component yesLabel() {
        return losesItems() ? Component.translatable("gui.dungeontrain.tribute_leave_confirm.yes") : PartyText.of("restart.ask.yes");
    }

    /** Escape stops nothing for good either: it is Not yet. */
    @Override
    public void onClose() {
        answer.accept(false);
    }

    @Override
    void confirmed() {
        answer.accept(true);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
