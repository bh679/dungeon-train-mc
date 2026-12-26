package games.brennan.dungeontrain.client.review;

import games.brennan.dungeontrain.client.menu.CommandRunner;
import games.brennan.dungeontrain.net.ReviewStatePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/** Presses a review button, from the panel or from the X menu. */
public final class ReviewActions {

    private ReviewActions() {}

    /** Do what {@code action} does. False, and nothing sent, when it cannot be pressed right now. */
    public static boolean press(ReviewAction action) {
        ReviewStatePacket state = ReviewClientState.snapshot();
        if (!ReviewControls.enabled(action, state)) return false;
        clickSound();
        if (action == ReviewAction.COMMENT) {
            ReviewControls.current(state).ifPresent(ReviewCommentScreen::open);
        } else if (!ReviewControls.selected(action, state)) {
            // The vote they already have standing needs no second sending.
            CommandRunner.run(action.command());
        }
        return true;
    }

    /** Go to one build of the list. */
    public static void jump(int relayId) {
        clickSound();
        CommandRunner.run(ReviewAction.jumpCommand(relayId));
    }

    private static void clickSound() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
    }
}
