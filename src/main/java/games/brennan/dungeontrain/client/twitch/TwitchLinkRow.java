package games.brennan.dungeontrain.client.twitch;

import games.brennan.dungeontrain.client.SettingsRowList;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Optional;

/**
 * The Account tab's "Add Twitch link" row: {@code twitch.tv/}, a box for the name after it, and Save, for a player who wants their channel shown
 * without signing in to Twitch. It saves what {@code /twitch save} does, a typed handle that is good for
 * shout-outs only; streaming to the channel still needs the real link.
 *
 * <p>The screen keeps one of these across its rebuilds (a relay answer can redraw the tab at any moment), so
 * the half-typed text, the focus and the last result live here, not in the widgets.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class TwitchLinkRow {

    private static final String KEY = "gui.dungeontrain.options.account.twitch.type";
    /** The fixed part of the address, printed before the box; the same in every language. */
    private static final String PREFIX = "twitch.tv/";
    private static final int BOX_W = 84;
    private static final int SAVE_W = 40;
    /** Only the name is asked for, but a full pasted URL still works, query and all. */
    private static final int MAX_LENGTH = 200;

    private final Runnable onChange;
    private String draft = "";
    private boolean saving = false;
    @Nullable private Component result = null;
    @Nullable private EditBox box = null;
    @Nullable private Button save = null;
    @Nullable private SettingsRowList.Entry entry = null;

    /** @param onChange redraws the tab, on the render thread */
    public TwitchLinkRow(Runnable onChange) {
        this.onChange = onChange;
    }

    /** Add the row to {@code list}; {@code change} words it for a player who already typed a channel. */
    public void addTo(SettingsRowList list, SettingsRowList.Icon icon, Font font, boolean change) {
        Component name = Component.translatable(change ? KEY + ".change" : KEY);
        EditBox field = new EditBox(font, 0, 0, BOX_W, SettingsRowList.CONTROL_H, name) {
            @Override
            public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
                if (isFocused() && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
                    submit();
                    return true;
                }
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
        };
        field.setMaxLength(MAX_LENGTH);
        field.setHint(Component.translatable(KEY + ".placeholder").withStyle(ChatFormatting.DARK_GRAY));
        field.setValue(this.draft);
        field.setResponder(text -> this.draft = text);
        Button button = Button.builder(Component.translatable(KEY + ".save"), b -> submit())
                .bounds(0, 0, SAVE_W, SettingsRowList.CONTROL_H).build();
        button.active = !this.saving;
        StringWidget prefix = new StringWidget(Component.literal(PREFIX).withStyle(ChatFormatting.GRAY), font);
        this.box = field;
        this.save = button;
        this.entry = list.addSetting(icon, name, Component.translatable(KEY + ".hint"),
                List.of(prefix, field, button), Component.translatable(KEY + ".tip"));
    }

    /** What the last Save came to, or {@code null} before one. */
    @Nullable
    public Component result() {
        return this.result;
    }

    /** The row is not on the tab this time round. */
    public void hide() {
        this.box = null;
        this.save = null;
        this.entry = null;
    }

    /** Drop the last result, e.g. once the channel it names is unlinked. */
    public void clearResult() {
        this.result = null;
    }

    /** Whether the player is typing in the box right now. */
    public boolean isTyping() {
        return this.box != null && this.box.isFocused();
    }

    /** Put the cursor back in the box after a redraw took it away. */
    public void resumeTyping(SettingsRowList list) {
        if (this.entry == null || this.box == null || !list.children().contains(this.entry)) return;
        list.setFocused(this.entry);
        this.entry.setFocused(this.box);
    }

    private void submit() {
        if (this.saving) return;
        Optional<String> login = TwitchHandle.fromField(this.draft);
        if (login.isEmpty()) {
            finish(Component.translatable(KEY + ".not_a_link").withStyle(ChatFormatting.RED));
            return;
        }
        this.saving = true;
        if (this.save != null) this.save.active = false;
        TwitchAccountState.saveTyped(login.get(), s -> {
            this.saving = false;
            if (s.ok()) {
                this.draft = "";
                TwitchHandleCapture.close();
                finish(Component.translatable(KEY + ".saved", s.login()).withStyle(ChatFormatting.GREEN));
            } else {
                finish(s.error() == TwitchLinkClient.Error.CHANNEL_TAKEN
                        ? Component.translatable(KEY + ".taken").withStyle(ChatFormatting.YELLOW) // the Get link button is right here
                        : TwitchLinkCommand.saveError(s.error(), login.get()));
            }
        });
    }

    private void finish(Component message) {
        this.result = message;
        this.onChange.run();
    }
}
