package games.brennan.dungeontrain.client.hack;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.chat.ChatClick;
import games.brennan.dungeontrain.client.ChatClickActions;
import games.brennan.dungeontrain.client.ChatClickTokens;
import games.brennan.dungeontrain.hack.HackPolicyLink;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.HackReportPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.slf4j.Logger;

import java.util.List;

/**
 * "This item looks like it came from a hack: [item]. Report it within an hour of its first use and you can most
 * likely keep it. [Report] [Report with info] [Not now] [Hack policy]": the chat prompt the server asks for
 * ({@code net.HackPromptPacket}, from {@code hack.HackReports#offer}) when the game spots a hacked item on the
 * player. Modelled on {@code client.perf.LagReportPrompt}: {@link ChatClick} buttons carrying a
 * {@link ChatClickTokens} token, so there is no command to type and a copied line does nothing.
 *
 * <p>[Report] sends the report for that slot at once. [Report with info] opens {@code /reporthack} with
 * "Hacked item" picked ({@link HackReportHandoff}), so the player can add what happened.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class HackReportPrompt {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String CLICK_ACTION = "hack-report";
    static final String STEP_SEND = "send";
    static final String STEP_INFO = "info";
    static final String STEP_DECLINE = "decline";
    private static final long TOKEN_TTL_MS = 30L * 60L * 1000L;

    /** Prompt id → slot; ids count up per session so an old line's buttons never answer a new prompt. */
    private static int lastId;
    private static int pendingId = -1;
    private static int pendingSlot = -1;

    private HackReportPrompt() {}

    /** Print the prompt for inventory {@code slot} (server asked). */
    public static void show(int slot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        var inv = mc.player.getInventory();
        if (slot < 0 || slot >= inv.getContainerSize()) return;
        ItemStack stack = inv.getItem(slot);
        if (stack.isEmpty()) return;
        int id = ++lastId;
        pendingId = id;
        pendingSlot = slot;
        mc.gui.getChat().addMessage(promptLine(id, stack));
    }

    /** Wire the buttons ({@code DungeonTrainClient.clientSetup}). */
    public static void registerClicks() {
        ChatClickActions.register(CLICK_ACTION, args -> {
            if (args.size() != 3) return;
            String step = args.get(0);
            int id;
            try {
                id = Integer.parseInt(args.get(1));
            } catch (NumberFormatException ex) {
                return;
            }
            if (id < 1 || id != pendingId || !ChatClickTokens.consume(CLICK_ACTION, id, args.get(2))) {
                note("chat.dungeontrain.hack_report.expired");
                return;
            }
            respond(step);
        });
    }

    private static void respond(String step) {
        Minecraft mc = Minecraft.getInstance();
        int slot = pendingSlot;
        pendingId = -1;
        ChatClickTokens.clear(CLICK_ACTION);
        switch (step) {
            case STEP_SEND -> {
                DungeonTrainNet.sendToServer(new HackReportPacket("item", "", "prompt", slot));
                LOGGER.info("[DungeonTrain] Hack prompt: reported slot {}", slot);
            }
            case STEP_INFO -> {
                HackReportHandoff.arm(slot, System.currentTimeMillis());
                mc.setScreen(null);
                if (mc.player != null) mc.player.connection.sendCommand("reporthack");
            }
            default -> note("chat.dungeontrain.hack_report.declined");
        }
    }

    private static void note(String key) {
        Minecraft.getInstance().gui.getChat().addMessage(Component.translatable(key).withStyle(ChatFormatting.GRAY));
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        pendingId = -1;
        pendingSlot = -1;
        ChatClickTokens.clear(CLICK_ACTION);
        HackReportHandoff.clear();
    }

    static Component promptLine(int id, ItemStack stack) {
        String token = ChatClickTokens.mint(CLICK_ACTION, id, TOKEN_TTL_MS);
        String idArg = Integer.toString(id);
        MutableComponent line = Component.translatable("chat.dungeontrain.hack_report.prompt", stack.getDisplayName())
            .withStyle(ChatFormatting.YELLOW);
        line.append("\n").append(Component.translatable("chat.dungeontrain.hack_report.grace")
            .withStyle(ChatFormatting.GRAY));
        line.append("\n");
        line.append(button("chat.dungeontrain.hack_report.send", ChatClick.event(CLICK_ACTION, STEP_SEND, idArg, token), ChatFormatting.GREEN));
        line.append(" ");
        line.append(button("chat.dungeontrain.hack_report.send_info", ChatClick.event(CLICK_ACTION, STEP_INFO, idArg, token), ChatFormatting.AQUA));
        line.append(" ");
        line.append(button("chat.dungeontrain.hack_report.decline", ChatClick.event(CLICK_ACTION, STEP_DECLINE, idArg, token), ChatFormatting.GRAY));
        line.append(" ").append(HackPolicyLink.link());
        return line;
    }

    private static Component button(String key, ClickEvent click, ChatFormatting colour) {
        return Component.literal("[").append(Component.translatable(key)).append("]")
            .withStyle(s -> s.withColor(colour).withBold(true)
                .withClickEvent(click)
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable(key + ".tip"))));
    }

    /** For tests: the steps a button may carry. */
    static List<String> steps() {
        return List.of(STEP_SEND, STEP_INFO, STEP_DECLINE);
    }
}
