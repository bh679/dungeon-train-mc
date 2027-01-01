package games.brennan.dungeontrain.client.live;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.chat.ChatClick;
import games.brennan.dungeontrain.chat.LiveChatTexts;
import games.brennan.dungeontrain.client.ChatClickActions;
import games.brennan.dungeontrain.client.ChatClickTokens;
import games.brennan.dungeontrain.client.snapshot.RideSnapshotDirector;
import games.brennan.dungeontrain.client.snapshot.SnapshotFraming;
import games.brennan.dungeontrain.client.snapshot.SnapshotTag;
import games.brennan.dungeontrain.mixin.client.ChatComponentAccessor;
import games.brennan.dungeontrain.net.relay.LiveFeedClient;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.ChatLine;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Honour;
import net.minecraft.ChatFormatting;
import net.minecraft.client.GuiMessageTag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MessageSignature;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;
import java.util.function.Predicate;

/**
 * A flower (or a mushroom, or a tree's sapling) for someone who died in the Live chat: plant one with a TV
 * or Live Eye on and the chat asks "Who do you plant this for?", with everyone whose death it told in the last five minutes ({@link LiveRecentDeaths})
 * as a button. One click, one name, and the relay tells the whole room ("Alice offered an Allium to pay respects to
 * Steve"), this player included; each client prints it in its own language ({@link #line}).
 *
 * <p>Only the newest question stands: a new flower takes the last one out of chat, and so does answering it. The
 * buttons carry a {@link ChatClickTokens} token, so a copy from anyone else does nothing. Client thread only.</p>
 */
public final class LiveHonourChat {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** The buttons' action ({@link ChatClick}): {@code live-honour/<button>/<token>}. */
    static final String CLICK_ACTION = "live-honour";
    private static final String KEY = "chat.dungeontrain.live_honour.";
    /** How many of each the lang files hold; the relay picks one of each ({@code live-chat-honour.js}, same order). */
    static final int VERBS = LiveChatTexts.VERBS;
    static final int PHRASES = LiveChatTexts.PHRASES;
    /** How many ways a death line can invite a flower ({@link #withHint}). */
    static final int HINTS = 5;

    private static final LiveRecentDeaths DEATHS = new LiveRecentDeaths();
    /** Signs the question so it can be found in chat again; never a relay line's. */
    private static final LiveChatSignatures SIGNATURES = new LiveChatSignatures();

    /** The question standing in chat: which flower, and the deaths its buttons are for ({@code firstButton} on). */
    private record Question(ResourceLocation flower, List<LiveRecentDeaths.Entry> names, long firstButton, MessageSignature signature) {}

    @Nullable private static Question open;
    private static long nextButton = 1;

    private LiveHonourChat() {}

    /** Wire the buttons ({@code DungeonTrainClient.clientSetup}). */
    public static void registerClicks() {
        ChatClickActions.register(CLICK_ACTION, LiveHonourChat::onClick);
    }

    /** The room told of a death as line {@code seq}. */
    static void onDeath(long seq, String name) {
        DEATHS.add(seq, name, System.currentTimeMillis());
    }

    /** A moderator took line {@code seq} down. */
    static void onDeleted(long seq) {
        DEATHS.remove(seq);
    }

    /** Out of the room, or its lines start over: no seq kept here means anything now. */
    static void forget() {
        DEATHS.clear();
        closeQuestion();
    }

    /** This player planted {@code flower}. */
    public static void onPlanted(ResourceLocation flower) {
        Minecraft mc = Minecraft.getInstance();
        if (!LiveChatBridge.connected() || mc.getUser() == null || !BuiltInRegistries.BLOCK.containsKey(flower)) return;
        List<LiveRecentDeaths.Entry> names = DEATHS.recent(mc.getUser().getName(), System.currentTimeMillis());
        closeQuestion();
        if (names.isEmpty()) return;
        long now = System.currentTimeMillis();
        long first = nextButton;
        nextButton += names.size();
        MutableComponent line = Component.translatable(KEY + "prompt").withStyle(ChatFormatting.GOLD);
        for (int i = 0; i < names.size(); i++) {
            line.append(Component.literal(" ")).append(nameButton(names.get(i), first + i, now));
        }
        open = new Question(flower, names, first, SIGNATURES.sign(first));
        mc.gui.getChat().addMessage(line, open.signature(), mc.isSingleplayer() ? GuiMessageTag.systemSinglePlayer() : GuiMessageTag.system());
    }

    /** The button works for as long as the death takes flowers, however long ago it was. */
    private static MutableComponent nameButton(LiveRecentDeaths.Entry death, long button, long now) {
        String name = death.name();
        String token = ChatClickTokens.mint(CLICK_ACTION, button, death.openForMs(now));
        return Component.literal("[" + name + "]").withStyle(s -> s.withColor(ChatFormatting.GREEN)
            .withClickEvent(ChatClick.event(CLICK_ACTION, Long.toString(button), token))
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable(KEY + "hover", name))));
    }

    private static void onClick(List<String> args) {
        long button = buttonOf(args);
        Question q = open;
        int i = q == null ? -1 : (int) Math.max(-1, Math.min(Integer.MAX_VALUE, button - q.firstButton()));
        // A question no longer open has left the chat, so only a copy of a button gets here without one.
        if (button <= 0 || i < 0 || i >= q.names().size()) return;
        long now = System.currentTimeMillis();
        LiveRecentDeaths.Entry death = q.names().get(i);
        if (death.openForMs(now) <= 0) {
            // The other names may still be open: their buttons stay.
            if (q.names().stream().allMatch(d -> d.openForMs(now) <= 0)) closeQuestion();
            sayFailed(Failure.TOO_LATE, death.name());
            return;
        }
        if (!ChatClickTokens.consume(CLICK_ACTION, button, args.get(1)) || !LiveChatBridge.connected()) {
            closeQuestion();
            sayFailed(Failure.OTHER, death.name());
            return;
        }
        closeQuestion();
        send(q.flower(), death, true);
    }

    /** {@code [button, token]} → the button, or -1 for any other shape. Pure. */
    static long buttonOf(List<String> args) {
        if (args.size() != 2 || args.get(1).isEmpty()) return -1;
        try {
            return Math.max(-1, Long.parseLong(args.get(0)));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Why a tribute was not told, and the lang line that says so. */
    enum Failure {
        TOO_LATE("failed.too_late"), ALREADY("failed.already"), NO_ANSWER("failed.no_answer"),
        /** The relay gives no reason (a mute, a ban, the word filter, an older relay): neither do we. */
        OTHER("failed");

        final String key;

        Failure(String key) {
            this.key = KEY + key;
        }
    }

    /** What the relay's refusal means to the player. Pure. */
    static Failure failureOf(LiveFeedClient.Result r) {
        if (r.status() == 0 || r.status() >= 500) return Failure.NO_ANSWER;
        return switch (r.str("reason")) {
            case "gone" -> Failure.TOO_LATE;
            case "already" -> Failure.ALREADY;
            default -> Failure.OTHER;
        };
    }

    /** The relay has forgotten this player is in the room (its restart, or hours since they joined). Pure. */
    static boolean forgotten(LiveFeedClient.Result r) {
        return "not_joined".equals(r.str("reason"));
    }

    /** {@code mayRejoin}: join the room again and send once more when the relay has forgotten this player. */
    private static void send(ResourceLocation flower, LiveRecentDeaths.Entry death, boolean mayRejoin) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getUser() == null) return;
        String key = BuiltInRegistries.BLOCK.get(flower).getDescriptionId();
        String english = LiveDeathAnnounce.inEnglish(mc, Component.translatable(key));
        LiveFeedClient.chatHonour(LiveChatBridge.currentBase(), mc.getUser().getProfileId(), mc.getUser().getName(),
                death.name(), death.seq(), english, key, LiveChatBridge.room(), LiveLife.ranked())
            .thenAcceptAsync(r -> {
                if (r.ok() && "true".equals(r.str("posted"))) {
                    DEATHS.remove(death.seq());
                    RideSnapshotDirector.cue(SnapshotTag.TRIBUTE, "paid respects", SnapshotFraming.NONE);
                    return;
                }
                if (mayRejoin && forgotten(r)) {
                    LiveChatBridge.rejoin(mc).thenAcceptAsync(j -> send(flower, death, false), mc);
                    return;
                }
                LOGGER.info("[DungeonTrain] live chat: the flower for {} was not told (status {}, reason '{}')",
                    death.name(), r.status(), r.str("reason"));
                Failure why = failureOf(r);
                if (why == Failure.TOO_LATE || why == Failure.ALREADY) DEATHS.remove(death.seq()); // never offered again
                sayFailed(why, death.name());
            }, mc);
    }

    private static void sayFailed(Failure why, String name) {
        Minecraft.getInstance().gui.getChat().addMessage(Component.translatable(why.key, name).withStyle(ChatFormatting.GRAY));
    }

    /** Take the standing question out of chat (not vanilla's "deleted" marker: nothing was said) and void its buttons. */
    private static void closeQuestion() {
        ChatClickTokens.clear(CLICK_ACTION);
        Question q = open;
        open = null;
        Minecraft mc = Minecraft.getInstance();
        if (q == null || mc.gui == null) return;
        ChatComponent chat = mc.gui.getChat();
        ChatComponentAccessor lines = (ChatComponentAccessor) chat;
        if (lines.dungeontrain$getAllMessages().removeIf(m -> q.signature().equals(m.signature()))) {
            lines.dungeontrain$refreshTrimmedMessages();
        }
    }

    /** The tribute in this reader's language, or the relay's English when it uses words this build hasn't got. */
    static Component line(ChatLine line) {
        MutableComponent body = line.honour() == null ? null : sentence(line.honour(), Language.getInstance()::has);
        return LiveChatRules.systemLine((body != null ? body : Component.literal(line.content())).withStyle(ChatFormatting.GRAY));
    }

    /**
     * A death line with the invitation after it: "Steve drowned while watching the stream. Plant a flower to honour
     * them". {@code pick} (any number) chooses the wording, each its own lang line.
     */
    static Component withHint(Component death, int pick) {
        return Component.translatable(KEY + "hint." + Math.floorMod(pick, HINTS), death).withStyle(ChatFormatting.GRAY);
    }

    /** "Alice planted a Poppy to honour Steve": the opening holds the flower and the ending, each its own lang line. */
    @Nullable
    static MutableComponent sentence(Honour h, Predicate<String> known) {
        Component flower = h.flowerKey() != null && known.test(h.flowerKey())
            ? Component.translatable(h.flowerKey()) : Component.literal(h.flower());
        return LiveChatTexts.tribute(h, flower, flower.getString());
    }
}
