package games.brennan.dungeontrain.client.nap.party;

import games.brennan.dungeontrain.client.ClientLanguage;
import games.brennan.dungeontrain.nap.party.PartyRow;
import games.brennan.dungeontrain.nap.party.PartyRow.Answer;
import games.brennan.dungeontrain.nap.party.PartyRow.State;
import games.brennan.dungeontrain.nap.party.PartySave.Button;
import games.brennan.dungeontrain.narrative.PluralRules;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.party.PartyActionPacket;
import games.brennan.dungeontrain.net.party.PartyActionPacket.Action;
import games.brennan.dungeontrain.net.party.PartyPromptPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * The host's bed screen while friends are on: everyone and whether their run can be saved, and one main
 * button that goes Request Sleep, Main Menu &amp; Kill, Cancel or Save All. The server decides which
 * ({@code nap/party/PartySave}); this shows it. Pointing at the main button marks who it is about.
 */
final class PartyPromptScreen extends Screen {

    private static final int WHITE = 0xFFFFFFFF, OK = 0xFF6FE36F, RISK = 0xFFFFC857, BAD = 0xFFFF6B6B, BLUE = 0xFF8CC4FF,
        GREY = 0xFFA0A0A0;
    private static final int ROW = 0xFF1B1B1F, ROW_EDGE = 0xFF38383E, ROW_DIE = 0xFF7A0F0F, ROW_DIE_EDGE = 0xFFFF5555,
        ROW_CALL = 0xFF123F78, ROW_CALL_EDGE = 0xFF5AA9FF;
    private static final int ROW_W = 360, ROW_H = 18, ROW_GAP = 2, FACE = 12, PAD = 5;
    private static final int LINE = 11, SECTION = 10, MESSAGE_LINES = 2;
    private static final int BUTTON_W = 150, BUTTON_H = 20, BUTTON_GAP = 8;
    private static final long FADE_MS = 1000L;
    private static final float FADE = 0.95F;
    /** A main button that just changed ignores presses this long, so a click meant for the last one is lost. */
    private static final long LOCK_MS = 1000L;

    private final long openedAt = Util.getMillis();
    private PartyPromptPacket shown;
    @Nullable private Component note;
    private long buttonSince = openedAt - LOCK_MS;
    private long savingSince = -1L;
    private boolean done;

    private PartyMainButton main;
    private List<FormattedCharSequence> title = List.of();
    private int titleY;
    private int rowsY;
    private int rowsShown;
    private int messageY;

    PartyPromptScreen(PartyPromptPacket packet) {
        super(Component.translatable(titleKey(packet.night(), "title")));
        this.shown = packet;
        this.note = packet.note().orElse(null);
    }

    private static String titleKey(boolean night, String part) {
        return "gui.dungeontrain.nap." + (night ? "night." : "day.") + part;
    }

    void update(PartyPromptPacket packet) {
        boolean changed = packet.button() != shown.button();
        boolean resized = packet.rows().size() != shown.rows().size();
        shown = packet;
        if (packet.note().isPresent()) note = packet.note().get();
        else if (changed && packet.button() != Button.LEAVE_BEHIND && packet.button() != Button.REQUEST_SLEEP) note = null;
        if (changed) buttonSince = Util.getMillis();
        if (packet.button() == Button.SAVING && savingSince < 0L) savingSince = Util.getMillis();
        if (changed || resized) rebuildWidgets();
    }

    /** The server ended it: nothing to tell it back. */
    void closeQuietly() {
        done = true;
        if (this.minecraft != null) this.minecraft.setScreen(null);
    }

    @Override
    protected void init() {
        title = this.font.split(Component.translatable(titleKey(shown.night(), "title")).append("\n")
            .append(Component.translatable(titleKey(shown.night(), "question"))), Math.min(ROW_W, this.width - 20));
        int fixed = title.size() * LINE + SECTION + SECTION + MESSAGE_LINES * LINE + SECTION + BUTTON_H;
        int room = Math.max(1, (this.height - 16 - fixed) / (ROW_H + ROW_GAP));
        rowsShown = shown.rows().size() <= room ? shown.rows().size() : Math.max(1, room - 1);
        int rowSpace = Math.min(room, shown.rows().size()) * (ROW_H + ROW_GAP);
        titleY = Math.max(8, (this.height - fixed - rowSpace) / 2);
        rowsY = titleY + title.size() * LINE + SECTION;
        messageY = rowsY + rowSpace + SECTION;
        if (shown.button() == Button.SAVING) return;
        int buttonY = messageY + MESSAGE_LINES * LINE + SECTION;
        int w = Math.min(BUTTON_W, (this.width - 20 - BUTTON_GAP) / 2);
        int x = (this.width - 2 * w - BUTTON_GAP) / 2;
        main = addRenderableWidget(new PartyMainButton(x, buttonY, w, BUTTON_H, label(shown.button()), shown.button(),
            b -> pressMain()));
        addRenderableWidget(net.minecraft.client.gui.components.Button.builder(PartyText.of("button.stay_awake"), b -> onClose())
            .bounds(x + w + BUTTON_GAP, buttonY, w, BUTTON_H).build());
    }

    private static Component label(Button button) {
        return switch (button) {
            case REQUEST_SLEEP -> PartyText.of("button.request_sleep");
            case LEAVE_BEHIND -> PartyText.of("button.leave_behind");
            case CANCEL -> CommonComponents.GUI_CANCEL;
            case SAVE_ALL, SAVING -> PartyText.of("button.save_all");
        };
    }

    private boolean locked() {
        return Util.getMillis() - buttonSince < LOCK_MS;
    }

    private void pressMain() {
        if (locked()) return;
        Action action = switch (shown.button()) {
            case REQUEST_SLEEP -> Action.REQUEST_SLEEP;
            case LEAVE_BEHIND -> Action.LEAVE_BEHIND;
            case CANCEL -> Action.CANCEL;
            case SAVE_ALL -> Action.SAVE_ALL;
            case SAVING -> null;
        };
        if (action == null) return;
        note = action == Action.CANCEL ? PartyText.of("note.cancelled") : null;
        DungeonTrainNet.sendToServer(new PartyActionPacket(action));
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        float alpha = FADE * Mth.clamp((Util.getMillis() - openedAt) / (float) FADE_MS, 0.0F, 1.0F);
        if (savingSince >= 0L) {
            alpha = Mth.lerp(Mth.clamp((Util.getMillis() - savingSince) / (float) FADE_MS, 0.0F, 1.0F), alpha, 1.0F);
        }
        g.fill(0, 0, this.width, this.height, Math.round(alpha * 255.0F) << 24);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (shown.button() == Button.SAVING) return;
        int y = titleY;
        for (FormattedCharSequence line : title) {
            g.drawCenteredString(this.font, line, this.width / 2, y, WHITE);
            y += LINE;
        }
        boolean pointed = main != null && main.isHoveredOrFocused() && !locked();
        boolean die = pointed && shown.button() == Button.LEAVE_BEHIND;
        boolean call = pointed && shown.button() == Button.REQUEST_SLEEP;
        List<PartyRow> rows = shown.rows();
        for (int i = 0; i < rowsShown; i++) renderRow(g, rows.get(i), rowsY + i * (ROW_H + ROW_GAP), die, call);
        if (rowsShown < rows.size()) {
            g.drawCenteredString(this.font, PartyText.of("more", rows.size() - rowsShown), this.width / 2,
                rowsY + rowsShown * (ROW_H + ROW_GAP) + 4, GREY);
        }
        y = messageY;
        for (Line line : message(die, call)) {
            for (FormattedCharSequence part : this.font.split(line.text(), this.width - 20)) {
                g.drawCenteredString(this.font, part, this.width / 2, y, line.colour());
                y += LINE;
            }
        }
    }

    private void renderRow(GuiGraphics g, PartyRow row, int y, boolean die, boolean call) {
        int w = Math.min(ROW_W, this.width - 20);
        int x = (this.width - w) / 2;
        boolean about = !row.state().ready();
        boolean dies = die && about;
        boolean called = call && about;
        g.fill(x, y, x + w, y + ROW_H, dies ? ROW_DIE_EDGE : called ? ROW_CALL_EDGE : ROW_EDGE);
        g.fill(x + 1, y + 1, x + w - 1, y + ROW_H - 1, dies ? ROW_DIE : called ? ROW_CALL : ROW);
        PlayerFaceRenderer.draw(g, skin(row), x + PAD, y + (ROW_H - FACE) / 2, FACE);
        int textY = y + (ROW_H - this.font.lineHeight) / 2 + 1;

        Component state = dies ? Component.literal("\u2620 ").append(PartyText.of("will_die"))
            : called ? PartyText.of("will_be_asked") : PartyText.of(stateKey(row));
        int stateColour = dies || called ? WHITE : row.state() == State.DEAD ? GREY : about ? RISK : OK;
        int right = x + w - PAD - this.font.width(state);
        g.drawString(this.font, state, right, textY, stateColour);

        Component tag = about ? tag(row) : null;
        if (tag != null) {
            int tagW = this.font.width(tag) + 6;
            int tagX = right - 6 - tagW;
            int colour = dies || called ? WHITE : tagColour(row.answer());
            g.renderOutline(tagX, y + 3, tagW, ROW_H - 6, colour);
            g.drawString(this.font, tag, tagX + 3, textY, colour);
            right = tagX;
        }
        int nameX = x + PAD + FACE + PAD;
        Component name = name(row).copy().withStyle(s -> s.withStrikethrough(dies));
        List<FormattedCharSequence> fit = this.font.split(name, Math.max(20, right - 6 - nameX));
        if (!fit.isEmpty()) g.drawString(this.font, fit.get(0), nameX, textY, WHITE);
    }

    private static String stateKey(PartyRow row) {
        return row.state() == State.AT_SPOT ? "state.at_" + row.place().name().toLowerCase(Locale.ROOT)
            : "state." + row.state().name().toLowerCase(Locale.ROOT);
    }

    @Nullable
    private static Component tag(PartyRow row) {
        return switch (row.answer()) {
            case NONE -> null;
            case SLEEP_ASKED -> PartyText.of("answer.sleep_asked");
            case ASKED -> PartyText.of("answer.asked", PartyText.clock(row.seconds()));
            case YES -> PartyText.of("answer.yes");
            case NO -> PartyText.of("answer.no");
        };
    }

    private static int tagColour(Answer answer) {
        return switch (answer) {
            case ASKED -> RISK;
            case YES -> BAD;
            default -> BLUE;
        };
    }

    private Component name(PartyRow row) {
        if (row.state() == State.JOINING) return PartyText.of("someone");
        return row.self() ? PartyText.of("you_row", row.name()) : Component.literal(row.name());
    }

    private PlayerSkin skin(PartyRow row) {
        ClientPacketListener connection = this.minecraft == null ? null : this.minecraft.getConnection();
        PlayerInfo info = connection == null ? null : connection.getPlayerInfo(row.id());
        return info == null ? DefaultPlayerSkin.get(row.id()) : info.getSkin();
    }

    // ------------------------------------------------------------------ the message under the list

    private record Line(Component text, int colour) {}

    private List<Line> message(boolean die, boolean call) {
        List<Component> notReady = names(r -> !r.state().ready());
        Component who = PartyText.names(notReady);
        if (die) return List.of(new Line(PartyText.of("message.will_die", who).copy().withStyle(ChatFormatting.BOLD), BAD), saved());
        if (call) return List.of(new Line(PartyText.of("message.ask", who, place()), BLUE));
        if (note != null) return List.of(new Line(note, RISK));
        String count = "." + PluralRules.category(ClientLanguage.selected(), notReady.size());
        return switch (shown.button()) {
            case REQUEST_SLEEP -> List.of(new Line(PartyText.of("message.not_ready" + count, who), RISK));
            case LEAVE_BEHIND -> List.of(new Line(PartyText.of("message.asked" + count, who, place()), RISK));
            case CANCEL -> List.of(new Line(PartyText.of("message.waiting",
                PartyText.names(names(r -> r.answer() == Answer.ASKED))), RISK));
            // A dead player holds nothing up, but isn't saved either.
            case SAVE_ALL, SAVING -> List.of(shown.rows().stream().anyMatch(r -> r.state() == State.DEAD)
                ? saved() : new Line(PartyText.of("message.everyone_safe"), OK));
        };
    }

    private Line saved() {
        List<Component> safe = new ArrayList<>(List.of(PartyText.of("you")));
        safe.addAll(names(r -> !r.self() && r.state().ready() && r.state() != State.DEAD));
        return new Line(safe.size() == 1 ? PartyText.of("message.only_you")
            : PartyText.of("message.saved", PartyText.names(safe)), OK);
    }

    private List<Component> names(Predicate<PartyRow> which) {
        return shown.rows().stream().filter(which)
            .map(r -> r.state() == State.JOINING ? PartyText.of("someone") : (Component) Component.literal(r.name())).toList();
    }

    /** What the first player who isn't ready has to get to. */
    private Component place() {
        return PartyText.place(shown.rows().stream().filter(r -> !r.state().ready()).map(PartyRow::place)
            .findFirst().orElse(PartyRow.Place.BED));
    }

    // ------------------------------------------------------------------ leaving it

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Escape is Stay Awake; nothing stops a save once it runs. */
    @Override
    public void onClose() {
        if (shown.button() == Button.SAVING) return;
        if (this.minecraft != null) this.minecraft.setScreen(null);
    }

    /** Closed or pushed aside without saving: that is Stay Awake. */
    @Override
    public void removed() {
        if (done || shown.button() == Button.SAVING) return;
        done = true;
        PartyPromptClient.closedByHost(shown.session());
        DungeonTrainNet.sendToServer(new PartyActionPacket(Action.STAY_AWAKE));
    }
}
