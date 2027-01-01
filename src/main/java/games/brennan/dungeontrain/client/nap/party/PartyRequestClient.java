package games.brennan.dungeontrain.client.nap.party;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.party.PartyAnswerPacket;
import games.brennan.dungeontrain.net.party.PartyRequestPacket;
import games.brennan.dungeontrain.net.party.PartyRequestPacket.Kind;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * What a guest is asked while the host saves. News goes in chat; the question itself is pinned above chat,
 * counting down, until it is answered or over, so it can't scroll away or fade. Its two buttons work while
 * chat is open. Client thread.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PartyRequestClient {

    private static final int WHITE = 0xFFFFFFFF, OK = 0xFF6FE36F, RISK = 0xFFFFC857, BAD = 0xFFFF6B6B, GREY = 0xFFA0A0A0;
    private static final int BACK = 0xD0000000, YES = 0xFFD42222, YES_HOT = 0xFFFF2E2E, NO = 0xFF5A5A5A, NO_HOT = 0xFF7C7C7C;
    private static final int MARGIN = 4, PAD = 6, LINE = 11, BUTTON_H = 16, BUTTON_PAD = 8, MAX_W = 260;
    /** Vanilla's chat ends this far above the bottom. */
    private static final int CHAT_BOTTOM = 40;

    private record Line(Component text, int colour) {}

    private record Rect(int x, int y, int w, int h) {
        boolean has(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    /** The question or the answer to it, while the host waits. */
    @Nullable private static PartyRequestPacket pinned;
    private static long deadline;
    @Nullable private static Rect yes;
    @Nullable private static Rect no;

    private PartyRequestClient() {}

    public static void on(PartyRequestPacket packet) {
        Component host = Component.literal(packet.hostName());
        switch (packet.kind()) {
            case SLEEP -> say(ChatFormatting.GOLD, "request.sleep", host, PartyText.place(packet.place()));
            case ASK, SAID_YES -> {
                pinned = packet;
                deadline = Util.getMillis() + packet.seconds() * 1000L;
                return;
            }
            case SAID_NO -> say(ChatFormatting.WHITE, "request.said_no", host);
            case NOW_SAFE -> say(ChatFormatting.GREEN, "request.now_safe");
            case SOMEONE_SAID_NO -> say(ChatFormatting.WHITE, "request.someone_said_no", Component.literal(packet.who()));
            case CANCELLED -> say(ChatFormatting.WHITE, "request.cancelled", host);
            case STAYED_AWAKE -> say(ChatFormatting.WHITE, "request.stayed_awake", host);
        }
        pinned = null;
    }

    private static void say(ChatFormatting colour, String key, Object... args) {
        Minecraft.getInstance().gui.getChat().addMessage(PartyText.of(key, args).copy().withStyle(colour));
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        pinned = null;
    }

    private static List<Line> lines(PartyRequestPacket packet, boolean chatOpen) {
        Component place = PartyText.place(packet.place());
        String clock = PartyText.clock((int) Math.max(0L, (deadline - Util.getMillis() + 999L) / 1000L));
        List<Line> out = new ArrayList<>();
        if (packet.kind() == Kind.SAID_YES) {
            out.add(new Line(PartyText.of("ask.said_yes"), WHITE));
            out.add(new Line(PartyText.of("ask.get_safe", place), OK));
            out.add(new Line(Component.literal(clock), RISK));
            return out;
        }
        out.add(new Line(PartyText.of("ask.wants", packet.hostName()), RISK));
        out.add(new Line(PartyText.of("ask.will_die"), BAD));
        out.add(new Line(PartyText.of("ask.get_safe", place), OK));
        out.add(new Line(PartyText.of("ask.question", packet.hostName(), clock), WHITE));
        if (!chatOpen) out.add(new Line(PartyText.of("ask.open_chat"), GREY));
        return out;
    }

    @SubscribeEvent
    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CHAT,
            ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "party_request"), (g, delta) -> render(g));
    }

    private static void render(GuiGraphics g) {
        PartyRequestPacket packet = pinned;
        yes = null;
        no = null;
        Minecraft mc = Minecraft.getInstance();
        if (packet == null || mc.player == null || !mc.player.isAlive()) return;
        boolean chatOpen = mc.screen instanceof ChatScreen;
        Font font = mc.font;
        int inner = Math.min(MAX_W, g.guiWidth() - 2 * MARGIN - 2 * PAD);
        List<FormattedCharSequence> text = new ArrayList<>();
        List<Integer> colours = new ArrayList<>();
        int widest = 0;
        for (Line line : lines(packet, chatOpen)) {
            for (FormattedCharSequence part : font.split(line.text(), inner)) {
                text.add(part);
                colours.add(line.colour());
                widest = Math.max(widest, font.width(part));
            }
        }
        boolean buttons = packet.kind() == Kind.ASK;
        Component yesLabel = PartyText.of("ask.yes");
        Component noLabel = CommonComponents.GUI_NO;
        int yesW = font.width(yesLabel) + 2 * BUTTON_PAD;
        int noW = font.width(noLabel) + 2 * BUTTON_PAD;
        if (buttons) widest = Math.max(widest, yesW + PAD + noW);
        int h = PAD + text.size() * LINE + (buttons ? BUTTON_H + 2 : 0) + PAD - 2;
        ChatComponent chat = mc.gui.getChat();
        int chatTop = g.guiHeight() - CHAT_BOTTOM - Mth.ceil(chat.getHeight() * chat.getScale());
        int y = Mth.clamp(chatTop - MARGIN - h, MARGIN, Math.max(MARGIN, g.guiHeight() - h));
        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 100.0F);
        g.fill(MARGIN, y, MARGIN + widest + 2 * PAD, y + h, BACK);
        int lineY = y + PAD;
        for (int i = 0; i < text.size(); i++) {
            g.drawString(font, text.get(i), MARGIN + PAD, lineY, colours.get(i));
            lineY += LINE;
        }
        if (buttons) {
            Rect yesAt = new Rect(MARGIN + PAD, lineY, yesW, BUTTON_H);
            Rect noAt = new Rect(MARGIN + PAD + yesW + PAD, lineY, noW, BUTTON_H);
            double mx = chatOpen ? mc.mouseHandler.xpos() * g.guiWidth() / mc.getWindow().getScreenWidth() : -1;
            double my = chatOpen ? mc.mouseHandler.ypos() * g.guiHeight() / mc.getWindow().getScreenHeight() : -1;
            button(g, font, yesLabel, yesAt, yesAt.has(mx, my) ? YES_HOT : YES);
            button(g, font, noLabel, noAt, noAt.has(mx, my) ? NO_HOT : NO);
            yes = yesAt;
            no = noAt;
        }
        g.pose().popPose();
    }

    private static void button(GuiGraphics g, Font font, Component label, Rect at, int colour) {
        g.fill(at.x(), at.y(), at.x() + at.w(), at.y() + at.h(), 0xFF000000);
        g.fill(at.x() + 1, at.y() + 1, at.x() + at.w() - 1, at.y() + at.h() - 1, colour);
        g.drawCenteredString(font, label, at.x() + at.w() / 2, at.y() + (at.h() - 8) / 2, WHITE);
    }

    @SubscribeEvent
    public static void onClick(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!(event.getScreen() instanceof ChatScreen) || event.getButton() != 0 || pinned == null) return;
        boolean onYes = yes != null && yes.has(event.getMouseX(), event.getMouseY());
        boolean onNo = no != null && no.has(event.getMouseX(), event.getMouseY());
        if (!onYes && !onNo) return;
        event.setCanceled(true);
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        DungeonTrainNet.sendToServer(new PartyAnswerPacket(onYes));
    }
}
