package games.brennan.dungeontrain.client.review;

import games.brennan.dungeontrain.client.menu.editorscreen.EditorScreenLang;
import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.ReviewCommentPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.Optional;

/**
 * What a reviewer has to say about the build they are in: one box, Cancel and Save.
 *
 * <p>Opens on the comment they already left, with where it stands, or on one that was refused. Saving an
 * empty box takes the comment back. Never opens in Kid mode, and shuts itself if that comes on, or the review
 * ends, while it is up.</p>
 */
public final class ReviewCommentScreen extends Screen {

    private static final int FIELD_WIDTH = 300;
    private static final int BOX_HEIGHT = 80;
    private static final int ROW_HEIGHT = 20;
    private static final int ROW_GAP = 6;
    private static final int SIDE_MARGIN = 32;
    private static final int MIN_TOP = 8;
    private static final int TITLE_Y = 8;
    private static final int NAME_Y = 22;
    private static final int STATE_Y = 34;
    private static final int HEADER_HEIGHT = 50;
    private static final int COUNTER_GAP = 14;
    private static final int BOX_PADDING = 4;
    private static final int TEXT_COLOUR = 0xFFFFFFFF;
    private static final int HINT_COLOUR = 0xFFA0A0A0;
    private static final int PLACEHOLDER_COLOUR = 0xFF707070;

    private static final String STATE_PENDING = "pending";
    private static final String STATE_APPROVED = "approved";
    private static final String STATE_REJECTED = "rejected";

    private final Screen backScreen;
    private final ReviewRow row;
    private String comment;
    private MultiLineEditBox box;
    private int top;

    private ReviewCommentScreen(Screen backScreen, ReviewRow row) {
        super(Component.translatable(EditorScreenLang.REVIEW_COMMENT_TITLE));
        this.backScreen = backScreen;
        this.row = row;
        this.comment = ReviewDrafts.textFor(row);
    }

    /** Open over whatever is up, for {@code row}, and return to it afterwards. */
    public static void open(ReviewRow row) {
        if (!allowed()) return;
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new ReviewCommentScreen(mc.screen, row));
    }

    private static boolean allowed() {
        return ReviewClientState.active() && !ReviewClientState.kid();
    }

    /** The lang key for where a comment stands, or empty when there is none to say it of. */
    static Optional<String> stateKey(String state) {
        return switch (state) {
            case STATE_PENDING -> Optional.of(EditorScreenLang.REVIEW_COMMENT_PENDING);
            case STATE_APPROVED -> Optional.of(EditorScreenLang.REVIEW_COMMENT_APPROVED);
            case STATE_REJECTED -> Optional.of(EditorScreenLang.REVIEW_COMMENT_REJECTED);
            default -> Optional.empty();
        };
    }

    @Override
    protected void init() {
        int width = Math.min(FIELD_WIDTH, this.width - SIDE_MARGIN);
        int x = this.width / 2 - width / 2;
        this.top = Math.max(MIN_TOP, (this.height - HEADER_HEIGHT - BOX_HEIGHT - COUNTER_GAP - ROW_HEIGHT) / 2);
        int y = top + HEADER_HEIGHT;
        this.box = new MultiLineEditBox(this.font, x, y, width, BOX_HEIGHT,
            Component.translatable(EditorScreenLang.REVIEW_COMMENT_HINT), this.title);
        box.setCharacterLimit(ReviewCommentPacket.TEXT_MAX);
        box.setValue(comment);
        box.setValueListener(value -> comment = value);
        addRenderableWidget(box);
        setInitialFocus(box);
        y += BOX_HEIGHT + COUNTER_GAP;
        int half = (width - ROW_GAP) / 2;
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
            .bounds(x, y, half, ROW_HEIGHT).build());
        addRenderableWidget(Button.builder(Component.translatable(EditorScreenLang.REVIEW_COMMENT_SAVE), b -> save())
            .bounds(x + width - half, y, half, ROW_HEIGHT).build());
    }

    private void save() {
        // Built first, because the packet tidies the text: what it holds is what would be stored.
        ReviewCommentPacket packet = new ReviewCommentPacket(row.id(), comment);
        if (packet.text().equals(row.myComment())) {
            ReviewDrafts.forget(row.id());
        } else {
            ReviewDrafts.remember(row.id(), packet.text());
            DungeonTrainNet.sendToServer(packet);
        }
        onClose();
    }

    @Override
    public void tick() {
        super.tick();
        if (!allowed()) onClose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int middle = this.width / 2;
        g.drawCenteredString(this.font, this.title, middle, top + TITLE_Y, TEXT_COLOUR);
        g.drawCenteredString(this.font, ReviewControls.nameOf(row), middle, top + NAME_Y, HINT_COLOUR);
        stateKey(row.myCommentState()).ifPresent(key ->
            g.drawCenteredString(this.font, Component.translatable(key), middle, top + STATE_Y, HINT_COLOUR));
        if (comment.isEmpty()) {
            // Vanilla draws a box's hint only while it is unfocused, and this one opens focused.
            g.drawWordWrap(this.font, Component.translatable(EditorScreenLang.REVIEW_COMMENT_HINT),
                box.getX() + BOX_PADDING, box.getY() + BOX_PADDING, box.getWidth() - BOX_PADDING * 2, PLACEHOLDER_COLOUR);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(backScreen);
    }
}
