package games.brennan.dungeontrain.client.nap.party;

import games.brennan.dungeontrain.client.join.JoinCardLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * One card about a run in a friend's world: a title, some lines and one or two buttons. Built with
 * {@link #of}; every key is under {@code gui.dungeontrain.party.}. Escape is the last button, unless told otherwise.
 */
public final class PartyCardScreen extends Screen {

    private static final String PREFIX = "gui.dungeontrain.party.";

    private record Action(Component label, Runnable press) {}

    private final List<Component> lines = new ArrayList<>();
    private final List<Action> actions = new ArrayList<>();
    @org.jetbrains.annotations.Nullable private Runnable escape;
    private JoinCardLayout card;

    private PartyCardScreen(Component title) {
        super(title);
    }

    public static PartyCardScreen of(String key, Object... args) {
        return new PartyCardScreen(Component.translatable(PREFIX + key, args));
    }

    public PartyCardScreen line(String key, Object... args) {
        lines.add(Component.translatable(PREFIX + key, args));
        return this;
    }

    public PartyCardScreen button(String key, Runnable press) {
        actions.add(new Action(Component.translatable(PREFIX + key), press));
        return this;
    }

    PartyCardScreen mainMenu() {
        return mainMenu(PartyCardScreen::title);
    }

    /** As above, where getting to the main menu takes more than opening it. */
    public PartyCardScreen mainMenu(Runnable press) {
        actions.add(new Action(Component.translatable("gui.dungeontrain.nap.main_menu"), press));
        return this;
    }

    /** What Escape does, when it isn't the last button. */
    public PartyCardScreen escape(Runnable press) {
        escape = press;
        return this;
    }

    PartyCardScreen back() {
        actions.add(new Action(CommonComponents.GUI_BACK, PartyCardScreen::title));
        return this;
    }

    PartyCardScreen cancel(Runnable press) {
        actions.add(new Action(CommonComponents.GUI_CANCEL, press));
        return this;
    }

    private static void title() {
        Minecraft.getInstance().setScreen(new TitleScreen());
    }

    @Override
    protected void init() {
        card = new JoinCardLayout(this.font, this.width);
        for (Component line : lines) card.text(line, JoinCardLayout.WHITE);
        card.place(this.width, this.height, 0);
        int count = actions.size();
        if (count == 0) return;
        int each = (card.innerWidth() - JoinCardLayout.GAP * (count - 1)) / count;
        int x = card.left();
        for (Action action : actions) {
            addRenderableWidget(Button.builder(action.label(), b -> action.press().run())
                .bounds(x, card.buttonY(), each, JoinCardLayout.BUTTON_H).build());
            x += each + JoinCardLayout.GAP;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        card.render(g, this.title);
    }

    @Override
    public void onClose() {
        if (escape != null) escape.run();
        else if (!actions.isEmpty()) actions.get(actions.size() - 1).press().run();
    }
}
