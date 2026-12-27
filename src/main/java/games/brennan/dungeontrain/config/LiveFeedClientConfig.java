package games.brennan.dungeontrain.config;

import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side Live Feed settings ({@code config/dungeontrain-live-client.toml}): how the streamer's
 * view is captured and encoded, and how a viewer's TVs decode it. None of this is fair-play
 * relevant — it is picture quality against CPU — so it lives apart from the governed configs.
 */
public final class LiveFeedClientConfig {

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue STREAMING_ENABLED;
    public static final ModConfigSpec.BooleanValue STREAM_GUI;
    public static final ModConfigSpec.BooleanValue STREAM_CHAT;
    public static final ModConfigSpec.BooleanValue STREAM_AUDIO;
    // Microphone (Live Eye mic): grouped here so other live settings merge around them.
    public static final ModConfigSpec.BooleanValue MIC_SUPPORT;
    public static final ModConfigSpec.ConfigValue<String> MIC_DEVICE;
    public static final ModConfigSpec.IntValue MIC_MIX_PERCENT;
    public static final ModConfigSpec.BooleanValue MIC_PUSH_TO_TALK;
    public static final ModConfigSpec.BooleanValue MIC_NOISE_GATE;
    public static final ModConfigSpec.EnumValue<NameTag> STREAM_NAME_TAG;
    public static final ModConfigSpec.EnumValue<WornTvStreams> WORN_TV_STREAMS;
    public static final ModConfigSpec.EnumValue<StreamerBoxStreams> STREAMER_BOX_STREAMS;
    public static final ModConfigSpec.EnumValue<LiveChatTranslation> LIVE_CHAT_TRANSLATION;

    /** Where a Live chat line's translation goes while the Live Translations reward is on; OFF shows lines as written. */
    public enum LiveChatTranslation { UNDER, REPLACE, FIRST, OFF }
    public static final ModConfigSpec.BooleanValue POPUPS_OVER_NAME_TAG;
    public static final ModConfigSpec.BooleanValue LIVE_CHAT;
    public static final ModConfigSpec.BooleanValue LIVE_MOMENT_ADVANCEMENTS;
    public static final ModConfigSpec.BooleanValue LIVE_MOMENT_PHOTOS;
    public static final ModConfigSpec.BooleanValue LIVE_MOMENT_BOOKS;
    public static final ModConfigSpec.BooleanValue TWITCH_SHOUTOUT_HINT;
    public static final ModConfigSpec.BooleanValue MIC_HINT;
    public static final ModConfigSpec.BooleanValue WORN_TV_ONCE;
    public static final ModConfigSpec.ConfigValue<java.util.List<? extends String>> STREAM_MUTED_NOTICE_SEEN;
    public static final ModConfigSpec.IntValue CAPTURE_WIDTH;
    public static final ModConfigSpec.IntValue CAPTURE_FPS;
    public static final ModConfigSpec.IntValue BITRATE_KBPS;
    public static final ModConfigSpec.BooleanValue SAVE_BANDWIDTH;
    public static final ModConfigSpec.EnumValue<CinematicShots> CINEMATIC_SHOTS;
    public static final ModConfigSpec.BooleanValue CINEMATIC_HARDWARE_CHECKED;
    public static final ModConfigSpec.BooleanValue CINEMATIC_OFF_FOR_HARDWARE;
    public static final ModConfigSpec.BooleanValue CONSTANT_BITRATE;
    public static final ModConfigSpec.EnumValue<PreviewPlacement> STREAM_PREVIEW_PLACEMENT;
    public static final ModConfigSpec.BooleanValue ADAPTIVE_QUALITY;
    public static final ModConfigSpec.IntValue LEARNED_UPLOAD_KBPS;
    public static final ModConfigSpec.IntValue SEGMENT_SECONDS;
    public static final ModConfigSpec.BooleanValue VIEWING_ENABLED;
    public static final ModConfigSpec.BooleanValue TVS_SPAWN_ON;
    public static final ModConfigSpec.IntValue VIEWER_WIDTH;
    public static final ModConfigSpec.BooleanValue HEAD_VIEWER_ENABLED;
    public static final ModConfigSpec.BooleanValue HEAD_VIEWER_NAMES;
    public static final ModConfigSpec.IntValue HEAD_VIEWER_WIDTH;
    public static final ModConfigSpec.IntValue HEAD_VIEWER_SIZE_WATCHING;
    public static final ModConfigSpec.IntValue HEAD_VIEWER_SIZE_STREAMING;

    /** Which of the streamer's names viewers see above the hotbar. */
    public enum NameTag { MINECRAFT, DISCORD, NONE }

    /**
     * Outside camera shots on the stream, in the row's cycle order: AUTO shows them while the game has
     * frame rate and tick speed to spare, HIGH shows more and adds the player's own view in the corner.
     */
    public enum CinematicShots { AUTO, HIGH, OFF }

    /** Where the Options Stream tab's viewer preview goes, in the row's cycle order. */
    public enum PreviewPlacement { PINNED_BELOW, UNDER_LIST, ABOVE_LIST, OFF }

    /** What a TV worn on the head shows while two streams are live, when the TV itself remembers no stream. */
    public enum WornTvStreams { BOTH, STREAM_1, STREAM_2 }

    /** What the streamer's own pinned box shows while someone else is live too: their stream, the other, both, or nothing. */
    public enum StreamerBoxStreams { OWN, OTHER, BOTH, NONE }

    /** The pinned feed's sizes, as fractions of {@code headViewerWidth}: two smaller, normal, one bigger. */
    static final float[] HEAD_VIEWER_SIZES = {0.5f, 0.75f, 1f, 1.5f};
    static final int NORMAL_SIZE = 2;
    /** The streamer's own box starts at the smallest: it covers their game. */
    static final int STREAMING_SIZE = 0;

    /** The Options → Stream video sizes, as broadcast widths: 360p, 480p, 540p, 720p, 1080p (all even). */
    static final List<Integer> CAPTURE_SIZES = List.of(640, 854, 960, 1280, 1920);
    static final int CAPTURE_WIDTH_MIN = 320;
    static final int CAPTURE_WIDTH_MAX = 1920;
    /** The game/mic balance's default: the voice at full, the game at half, so a voice is heard over the game. */
    static final int MIC_MIX_DEFAULT = 75;
    /** The Microphone option starts off: a streamer opts in before their mic can join a stream. */
    static final boolean MIC_SUPPORT_DEFAULT = false;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("liveFeed");
        STREAMING_ENABLED = b
            .comment("Allow this client to broadcast when you put the headpiece on. Off = the headpiece still burns away and takes the channel, but nothing is sent (the feed shows static).")
            .define("streamingEnabled", true);
        STREAM_GUI = b
            .comment("Show your HUD and menus (inventories, the pause menu, advancements) to viewers. Off = viewers see only the world and your hand. Screens you type into (the chat box, signs, books, anvils) and other mods' screens are never shown.")
            .define("streamGui", true);
        STREAM_CHAT = b
            .comment("Show the chat lines on your screen to viewers, whispers included. What you type is never shown. Always off in Kid mode, whatever this says.")
            .define("streamChat", true);
        STREAM_AUDIO = b
            .comment("Send in-game sounds with your stream: everything you hear from Minecraft and Dungeon Train, music included. Never voice chat or other apps. Your microphone is its own switch (micSupport). On by default; takes effect from your next stream.")
            .define("streamAudio", true);
        MIC_SUPPORT = b
            .comment("Your microphone on your stream: the one mic switch. The mic button by LIVE in your inventory and the Toggle Mic key flip this same setting, and the icon by LIVE shows it. Needs streamAudio. A stream starts with the mic as this is set; switched on during a stream that started without a mic, the stream gains a mic track and the voice joins it in about half a minute (once Kid-mode viewers have moved to the game-only track). Off by default.")
            .define("micSupport", MIC_SUPPORT_DEFAULT);
        MIC_DEVICE = b
            .comment("Which microphone to use, by the name your system gives it. Empty = the system default. A name that is no longer plugged in falls back to the default.")
            .define("micDevice", "");
        MIC_MIX_PERCENT = b
            .comment("Game sound versus your voice on the stream, while the mic is on. 0 = game only, 50 = both at full volume, 100 = your voice only. Moving off 50 turns the other one down. 75 by default (voice at full, game at half). Applies at once.")
            .defineInRange("micMixPercent", MIC_MIX_DEFAULT, 0, 100);
        MIC_PUSH_TO_TALK = b
            .comment("Push to talk: with the mic switched on, you are only heard while the Push to Talk key is held. Off = heard whenever the mic is on.")
            .define("micPushToTalk", false);
        MIC_NOISE_GATE = b
            .comment("Silence the microphone between words, so fans and breathing stay off the stream.")
            .define("micNoiseGate", true);
        STREAM_NAME_TAG = b
            .comment("Your name on the stream, bottom-middle above the hotbar: MINECRAFT, DISCORD (your linked Discord name; nothing if not linked) or NONE. Always NONE in Kid mode.")
            .defineEnum("streamNameTag", NameTag.MINECRAFT);
        POPUPS_OVER_NAME_TAG = b
            .comment("Advancement and other pop-ups show on top of your name tag on the stream. Off = your name tag stays on top, and the stream skips copying the pop-ups back over it.")
            .define("popupsOverNameTag", true);
        WORN_TV_STREAMS = b
            .comment("While two players are live, what a TV on your head shows: BOTH (one above the other), STREAM_1 or STREAM_2. A TV that remembers a stream (soloed in your inventory, or broken while tuned) shows that instead.")
            .defineEnum("wornTvStreams", WornTvStreams.BOTH);
        STREAMER_BOX_STREAMS = b
            .comment("While you stream and another player is live too, what your pinned box shows: OWN (your stream), OTHER (theirs), BOTH (yours above theirs) or NONE. Clicking the box in your inventory switches it until the stream ends. With nobody else live it shows your stream, unless NONE.")
            .defineEnum("streamerBoxStreams", StreamerBoxStreams.OWN);
        LIVE_CHAT = b
            .comment("Mirror the stream's Discord chat into your in-game chat while you stream or wear a TV (a worn TV is in the chat even with nobody live), and post what you type back to it. Off while you stream only hides the chat from you: everyone else can still talk. Always off in Kid mode, whatever this says.")
            .define("liveChat", true);
        LIVE_CHAT_TRANSLATION = b
            .comment("How a Live chat line translated into your language shows: REPLACE the original (hover its flag for the original, click it to flip), UNDER the original in grey, or FIRST with the original under it. OFF shows every line as written and asks for no translations.")
            // Renamed from liveChatTranslation: the old default, UNDER, was saved in every player's file, so a new default never reached them.
            .defineEnum("liveChatTranslationMode", LiveChatTranslation.REPLACE);
        LIVE_MOMENT_ADVANCEMENTS = b
            .comment("While you stream with the Live Eye, say in the stream's Live chat (Discord, Twitch, the website and TV wearers) when you earn an advancement. Always off in Kid mode.")
            .define("liveMomentAdvancements", true);
        LIVE_MOMENT_PHOTOS = b
            .comment("While you stream with the Live Eye, share each photo you take into the stream's Live chat (the picture on Discord and the website). Always off in Kid mode.")
            .define("liveMomentPhotos", true);
        LIVE_MOMENT_BOOKS = b
            .comment("While you stream with the Live Eye, share each book you sign into the stream's Live chat: its title and first lines. Always off in Kid mode.")
            .define("liveMomentBooks", true);
        TWITCH_SHOUTOUT_HINT = b
            .comment("When you go live without a Twitch saved, say in chat that dropping your Twitch username or URL there gets you a shout-out on the official Dungeon Train Twitch. Never shown once a Twitch is saved, or in Kid mode.")
            .define("twitchShoutoutHint", true);
        MIC_HINT = b
            .comment("When you go live with your microphone off (on a stream with sound), say in chat where to turn it on. Turned on mid-stream, the voice joins that stream.")
            .define("micHint", true);
        WORN_TV_ONCE = b
            .comment("Set once you have worn a TV on your head. Until then, a Live chat line sent while looking at a TV is followed by a tip to wear one. Managed automatically.")
            .define("wornTvOnce", false);
        STREAM_MUTED_NOTICE_SEEN = b
            .comment("Music mods you asked not to be told about again: the title-screen notice that their music and lyrics stay off your Live Eye stream. It shows again when a new one is installed. Managed automatically; empty it to see the notice again.")
            .defineListAllowEmpty("streamMutedNoticeSeen", () -> java.util.List.<String>of(), () -> "", o -> o instanceof String);
        CAPTURE_WIDTH = b
            .comment("Width of the broadcast picture in pixels (16:9). 1280 = 720p. Lower if encoding costs you frame rate.")
            .defineInRange("captureWidth", 1280, CAPTURE_WIDTH_MIN, CAPTURE_WIDTH_MAX);
        CAPTURE_FPS = b
            .comment("Frames per second sent to the encoder. The game keeps rendering at full speed; this only caps how often a frame is copied out.")
            .defineInRange("captureFps", 20, 5, 30);
        BITRATE_KBPS = b
            .comment("Video bitrate in kbit/s. 2500 is clean 720p; viewers download this much.")
            .defineInRange("bitrateKbps", 2500, 500, 8000);
        SAVE_BANDWIDTH = b
            .comment("Compress the stream harder on your own computer: a slower x264 preset at about half of bitrateKbps, for roughly the same picture with less upload. Costs CPU and so frame rate. Off by default; takes effect from your next stream.")
            .define("saveBandwidth", false);
        CINEMATIC_SHOTS = b
            .comment("Outside camera shots on your stream: while you are on a flatbed, a roof or beside an open wall, viewers sometimes see you from outside the train. Your own screen never changes. AUTO = only while the game has frame rate and tick speed to spare. HIGH = more shots, at a lower frame rate bar, with your own view in the corner. OFF = viewers always see your view. Shots stop when you fight, open a menu or the game slows down.")
            .defineEnum("cinematicShots", CinematicShots.AUTO);
        CINEMATIC_HARDWARE_CHECKED = b
            .comment("Written by the game: this computer has been checked once for cinematicShots. A weak computer gets cinematicShots set to OFF at that check.")
            .define("cinematicHardwareChecked", false);
        CINEMATIC_OFF_FOR_HARDWARE = b
            .comment("Written by the game: cinematicShots is OFF because the first check found this computer weak. Cleared when you change the setting yourself.")
            .define("cinematicOffForHardware", false);
        CONSTANT_BITRATE = b
            .comment("Send the stream at a constant bitrate, even while the picture is still, as Kick asks. Only for a stream that goes to Kick. Off = a still picture uses less upload, and encoding costs a little less CPU. On by default; takes effect from your next stream.")
            .define("constantBitrate", true);
        STREAM_PREVIEW_PLACEMENT = b
            .comment("Where the Options Stream tab shows its 'What viewers see' preview: PINNED_BELOW (fixed under the rows, which scroll), UNDER_LIST or ABOVE_LIST (inside the list, scrolling with it), or OFF (no preview, and no frame copies for it).")
            .defineEnum("streamPreviewPlacement", PreviewPlacement.PINNED_BELOW);
        ADAPTIVE_QUALITY = b
            .comment("Lower the stream's bitrate while your upload can't keep up, and raise it again when it can, so viewers don't see it stall. Never goes above bitrateKbps. Off = always send bitrateKbps.")
            .define("adaptiveQuality", true);
        LEARNED_UPLOAD_KBPS = b
            .comment("Your upload speed as measured on your last stream, kbit/s (0 = not measured yet). Written by the game: the next stream starts at a bitrate it can carry. Set to 0 to forget it.")
            .defineInRange("learnedUploadKbps", 0, 0, 1_000_000);
        SEGMENT_SECONDS = b
            .comment("Seconds of video per uploaded segment. Viewers run 1-2 segments behind. Longer = fewer uploads (cheaper), more delay.")
            .defineInRange("segmentSeconds", 10, 2, 30);
        VIEWING_ENABLED = b
            .comment("Decode the live feed on Live Feed antennas in your world. Off = those TVs show static.")
            .define("viewingEnabled", true);
        TVS_SPAWN_ON = b
            .comment("Let TVs on the train sometimes come already switched on. Off = every TV spawns off for everyone on the server while you are online (a click still turns one on). Ignored while viewingEnabled is off, which keeps them off too.")
            .define("tvsSpawnOn", true);
        VIEWER_WIDTH = b
            .comment("Width the feed is decoded at for your TVs (16:9). 640 is plenty for a block screen; higher costs CPU.")
            .defineInRange("viewerWidth", 640, 160, 1280);
        HEAD_VIEWER_ENABLED = b
            .comment("Pin the live feed to the top-right of your screen while you wear the camcorder or a TV. The Live Viewer hotkey flips this.")
            .define("headViewerEnabled", true);
        HEAD_VIEWER_NAMES = b
            .comment("Show who is live in a line under the pinned live feed while you watch (wearing a TV). Off = the feed alone.")
            .define("headViewerNames", true);
        HEAD_VIEWER_WIDTH = b
            .comment("Width of the pinned live feed at its normal size, in GUI pixels (16:9). Clicking the feed in the inventory or chat cycles half, three-quarter, normal and one-and-a-half of this.")
            .defineInRange("headViewerWidth", 160, 80, 480);
        HEAD_VIEWER_SIZE_WATCHING = b
            .comment("Pinned feed size while you watch (wearing a TV): 0 = half, 1 = three-quarter, 2 = normal, 3 = one-and-a-half. Set by clicking the feed in the inventory or chat.")
            .defineInRange("headViewerSizeWatching", NORMAL_SIZE, 0, HEAD_VIEWER_SIZES.length - 1);
        HEAD_VIEWER_SIZE_STREAMING = b
            .comment("Pinned feed size while you stream (wearing the camcorder) — smaller by default, since it covers your own view. Same scale as headViewerSizeWatching.")
            // A new key: the old "headViewerSizeStreaming" was saved as 1 for everyone, which the smaller default would never reach.
            .defineInRange("headViewerSizeWhileStreaming", STREAMING_SIZE, 0, HEAD_VIEWER_SIZES.length - 1);
        b.pop();
        SPEC = b.build();
    }

    private LiveFeedClientConfig() {}

    private static boolean loaded() {
        return SPEC.isLoaded();
    }

    public static boolean streamingEnabled() { return !loaded() || STREAMING_ENABLED.get(); }
    /** Evened here too: a hand-edited odd width would kill libx264's yuv420p output at start. */
    public static int captureWidth() { return loaded() ? evenCaptureWidth(CAPTURE_WIDTH.get()) : 1280; }
    public static int captureFps() { return loaded() ? CAPTURE_FPS.get() : 20; }
    public static int bitrateKbps() { return loaded() ? BITRATE_KBPS.get() : 2500; }
    public static int segmentSeconds() { return loaded() ? SEGMENT_SECONDS.get() : 10; }
    public static boolean viewingEnabled() { return !loaded() || VIEWING_ENABLED.get(); }
    /** Whether spawned TVs may come on: the switch as set, and never while viewing is off. */
    public static boolean tvsSpawnOn() { return viewingEnabled() && (!loaded() || TVS_SPAWN_ON.get()); }
    public static int viewerWidth() { return loaded() ? VIEWER_WIDTH.get() : 640; }
    public static boolean headViewerEnabled() { return !loaded() || HEAD_VIEWER_ENABLED.get(); }
    public static boolean headViewerNames() { return !loaded() || HEAD_VIEWER_NAMES.get(); }

    public static void setHeadViewerNames(boolean value) {
        if (!loaded() || HEAD_VIEWER_NAMES.get() == value) return;
        HEAD_VIEWER_NAMES.set(value);
        HEAD_VIEWER_NAMES.save();
    }
    public static int headViewerWidth() { return loaded() ? HEAD_VIEWER_WIDTH.get() : 160; }

    /**
     * Persist whether this client broadcasts when the headpiece goes on. Driven by the first-launch
     * consent card's Livestreaming switch and the Options row; idempotent, no-op pre-load.
     */
    public static void setStreamingEnabled(boolean value) {
        if (!loaded() || STREAMING_ENABLED.get() == value) return;
        STREAMING_ENABLED.set(value);
        STREAMING_ENABLED.save();
    }

    /**
     * Persist whether this client decodes the live feed onto TVs and the pinned viewer. Off = they
     * show static and no decoder runs (the idle watchdog stops one already running). Driven by the
     * Options row on the Stream and Performance tabs; idempotent, no-op pre-load.
     */
    public static void setViewingEnabled(boolean value) {
        if (!loaded() || VIEWING_ENABLED.get() == value) return;
        VIEWING_ENABLED.set(value);
        VIEWING_ENABLED.save();
    }

    /**
     * Persist whether spawned TVs may come on (see {@link #tvsSpawnOn}). Driven by the Live feed row's
     * three-way cycle; idempotent, no-op pre-load. The caller tells the server.
     */
    public static void setTvsSpawnOn(boolean value) {
        if (!loaded() || TVS_SPAWN_ON.get() == value) return;
        TVS_SPAWN_ON.set(value);
        TVS_SPAWN_ON.save();
    }

    /** Whether viewers see the HUD and the listed menus ({@code client.live.StreamableScreens}). */
    public static boolean streamGui() { return !loaded() || STREAM_GUI.get(); }

    /** The chat switch as set; {@code StreamCapture} still forces chat off in Kid mode. */
    public static boolean streamChat() { return !loaded() || STREAM_CHAT.get(); }

    /** Whether the stream carries in-game sounds (the microphone is {@link #micSupport}). On unless the player turns it off. */
    public static boolean streamAudio() { return !loaded() || STREAM_AUDIO.get(); }

    /** Whether the encoder trades CPU for upload (slower preset, lower bitrate). Off unless the player turns it on. */
    public static boolean saveBandwidth() { return loaded() && SAVE_BANDWIDTH.get(); }

    /** Outside camera shots on the stream. Auto unless the player, or the first-boot check, says otherwise. */
    public static CinematicShots cinematicShots() {
        return loaded() ? CINEMATIC_SHOTS.get() : CinematicShots.AUTO;
    }

    /** The player's own choice: also forgets that the first-boot check had turned it off. */
    public static void setCinematicShots(CinematicShots value) {
        if (!loaded()) return;
        if (CINEMATIC_OFF_FOR_HARDWARE.get()) {
            CINEMATIC_OFF_FOR_HARDWARE.set(false);
            CINEMATIC_OFF_FOR_HARDWARE.save();
        }
        if (CINEMATIC_SHOTS.get() == value) return;
        CINEMATIC_SHOTS.set(value);
        CINEMATIC_SHOTS.save();
    }

    /** Off because the first-boot check found this computer weak, and the player has not changed it since. */
    public static boolean cinematicOffForHardware() {
        return loaded() && CINEMATIC_OFF_FOR_HARDWARE.get() && CINEMATIC_SHOTS.get() == CinematicShots.OFF;
    }

    public static boolean cinematicHardwareChecked() {
        return !loaded() || CINEMATIC_HARDWARE_CHECKED.get();
    }

    /** The one-time first-boot verdict: remembers it was made, and turns the setting off on a weak computer. */
    public static void recordCinematicHardwareCheck(boolean weak) {
        if (!loaded() || CINEMATIC_HARDWARE_CHECKED.get()) return;
        // Only a setting still at its default is touched: a player who chose already keeps their choice.
        if (weak && CINEMATIC_SHOTS.get() == CinematicShots.AUTO) {
            CINEMATIC_SHOTS.set(CinematicShots.OFF);
            CINEMATIC_OFF_FOR_HARDWARE.set(true);
        }
        CINEMATIC_HARDWARE_CHECKED.set(true);
        CINEMATIC_HARDWARE_CHECKED.save();
    }
    /** Whether the encoder pads still pictures up to the bitrate. On unless the player turns it off. */
    public static boolean constantBitrate() { return !loaded() || CONSTANT_BITRATE.get(); }

    /** Where the Options Stream tab shows its viewer preview. Pinned below by default. */
    public static PreviewPlacement streamPreviewPlacement() {
        return loaded() ? STREAM_PREVIEW_PLACEMENT.get() : PreviewPlacement.PINNED_BELOW;
    }

    public static void setStreamPreviewPlacement(PreviewPlacement value) {
        if (!loaded() || STREAM_PREVIEW_PLACEMENT.get() == value) return;
        STREAM_PREVIEW_PLACEMENT.set(value);
        STREAM_PREVIEW_PLACEMENT.save();
    }

    public static boolean adaptiveQuality() { return !loaded() || ADAPTIVE_QUALITY.get(); }

    /** The upload speed remembered from the last stream, kbit/s; 0 when none. */
    public static int learnedUploadKbps() { return loaded() ? LEARNED_UPLOAD_KBPS.get() : 0; }

    /** Remembers the upload speed {@code kbps} a stream measured (ignored when not positive). */
    public static void setLearnedUploadKbps(int kbps) {
        if (!loaded() || kbps <= 0 || LEARNED_UPLOAD_KBPS.get() == kbps) return;
        LEARNED_UPLOAD_KBPS.set(Math.min(1_000_000, kbps));
        LEARNED_UPLOAD_KBPS.save();
    }

    public static void setSaveBandwidth(boolean value) {
        if (!loaded() || SAVE_BANDWIDTH.get() == value) return;
        SAVE_BANDWIDTH.set(value);
        SAVE_BANDWIDTH.save();
    }

    public static void setConstantBitrate(boolean value) {
        if (!loaded() || CONSTANT_BITRATE.get() == value) return;
        CONSTANT_BITRATE.set(value);
        CONSTANT_BITRATE.save();
    }

    public static void setStreamAudio(boolean value) {
        if (!loaded() || STREAM_AUDIO.get() == value) return;
        STREAM_AUDIO.set(value);
        STREAM_AUDIO.save();
    }

    // ---- microphone ----

    /**
     * The one mic switch: the Microphone option, which the mic button by LIVE and the Toggle Mic key
     * flip too ({@code LiveMic.set}). Off unless the player turns it on.
     */
    public static boolean micSupport() { return loaded() ? MIC_SUPPORT.get() : MIC_SUPPORT_DEFAULT; }

    public static void setMicSupport(boolean value) {
        if (!loaded() || MIC_SUPPORT.get() == value) return;
        MIC_SUPPORT.set(value);
        MIC_SUPPORT.save();
    }

    /** The chosen capture device's name; empty = the system default. */
    public static String micDevice() { return loaded() ? MIC_DEVICE.get() : ""; }

    public static void setMicDevice(String value) {
        String v = value == null ? "" : value;
        if (!loaded() || MIC_DEVICE.get().equals(v)) return;
        MIC_DEVICE.set(v);
        MIC_DEVICE.save();
    }

    /** The game-versus-mic balance on the stream: 0 = game only, 50 = both at full, 100 = mic only; 75 by default. */
    public static int micMixPercent() { return loaded() ? MIC_MIX_PERCENT.get() : MIC_MIX_DEFAULT; }

    public static void setMicMixPercent(int value) {
        int v = Math.max(0, Math.min(100, value));
        if (!loaded() || MIC_MIX_PERCENT.get() == v) return;
        MIC_MIX_PERCENT.set(v);
        MIC_MIX_PERCENT.save();
    }

    public static boolean micPushToTalk() { return loaded() && MIC_PUSH_TO_TALK.get(); }

    public static void setMicPushToTalk(boolean value) {
        if (!loaded() || MIC_PUSH_TO_TALK.get() == value) return;
        MIC_PUSH_TO_TALK.set(value);
        MIC_PUSH_TO_TALK.save();
    }

    public static boolean micNoiseGate() { return !loaded() || MIC_NOISE_GATE.get(); }

    /** The name tag as set; {@code StreamNameTag} still forces it off in Kid mode. */
    public static NameTag streamNameTag() { return loaded() ? STREAM_NAME_TAG.get() : NameTag.MINECRAFT; }

    public static void setStreamNameTag(NameTag value) {
        if (!loaded() || STREAM_NAME_TAG.get() == value) return;
        STREAM_NAME_TAG.set(value);
        STREAM_NAME_TAG.save();
    }

    /** What a worn TV with no remembered stream shows while two streams are live. */
    public static WornTvStreams wornTvStreams() { return loaded() ? WORN_TV_STREAMS.get() : WornTvStreams.BOTH; }

    public static void setWornTvStreams(WornTvStreams value) {
        if (!loaded() || WORN_TV_STREAMS.get() == value) return;
        WORN_TV_STREAMS.set(value);
        WORN_TV_STREAMS.save();
    }

    /** What the streamer's pinned box starts each stream showing. */
    public static StreamerBoxStreams streamerBoxStreams() { return loaded() ? STREAMER_BOX_STREAMS.get() : StreamerBoxStreams.OWN; }

    public static void setStreamerBoxStreams(StreamerBoxStreams value) {
        if (!loaded() || STREAMER_BOX_STREAMS.get() == value) return;
        STREAMER_BOX_STREAMS.set(value);
        STREAMER_BOX_STREAMS.save();
    }

    /** Pop-ups are copied back over the stream's name tag ({@code LiveToastRects}). On unless turned off. */
    public static boolean popupsOverNameTag() { return !loaded() || POPUPS_OVER_NAME_TAG.get(); }

    public static void setPopupsOverNameTag(boolean value) {
        if (!loaded() || POPUPS_OVER_NAME_TAG.get() == value) return;
        POPUPS_OVER_NAME_TAG.set(value);
        POPUPS_OVER_NAME_TAG.save();
    }

    public static void setStreamGui(boolean value) {
        if (!loaded() || STREAM_GUI.get() == value) return;
        STREAM_GUI.set(value);
        STREAM_GUI.save();
    }

    public static void setStreamChat(boolean value) {
        if (!loaded() || STREAM_CHAT.get() == value) return;
        STREAM_CHAT.set(value);
        STREAM_CHAT.save();
    }

    /** The shout-out reminder at stream start ({@code LiveStreamController}); only matters while no Twitch is saved. */
    public static boolean twitchShoutoutHint() { return !loaded() || TWITCH_SHOUTOUT_HINT.get(); }

    public static void setTwitchShoutoutHint(boolean value) {
        if (!loaded() || TWITCH_SHOUTOUT_HINT.get() == value) return;
        TWITCH_SHOUTOUT_HINT.set(value);
        TWITCH_SHOUTOUT_HINT.save();
    }

    /** Music mods whose stream-muted notice the player ticked "Don't show again" for. */
    public static java.util.Set<String> streamMutedNoticeSeen() {
        if (!loaded()) return java.util.Set.of();
        java.util.Set<String> out = new java.util.HashSet<>();
        for (Object o : STREAM_MUTED_NOTICE_SEEN.get()) if (o instanceof String id && !id.isBlank()) out.add(id);
        return java.util.Set.copyOf(out);
    }

    /** Remember {@code ids} as seen, keeping any already there. */
    public static void addStreamMutedNoticeSeen(java.util.Collection<String> ids) {
        if (!loaded() || ids.isEmpty()) return;
        java.util.TreeSet<String> merged = new java.util.TreeSet<>(streamMutedNoticeSeen());
        if (!merged.addAll(ids)) return;
        STREAM_MUTED_NOTICE_SEEN.set(java.util.List.copyOf(merged));
        STREAM_MUTED_NOTICE_SEEN.save();
    }

    /** The "your mic is off" reminder at stream start ({@code LiveMicHint}). */
    public static boolean micHint() { return !loaded() || MIC_HINT.get(); }

    public static void setMicHint(boolean value) {
        if (!loaded() || MIC_HINT.get() == value) return;
        MIC_HINT.set(value);
        MIC_HINT.save();
    }

    /** Whether this player has ever worn a TV on their head: the "wear a TV" tip ({@code LiveTvLook}) is then never shown. */
    public static boolean wornTv() { return loaded() && WORN_TV_ONCE.get(); }

    /** A TV is on the head: remembered for good. */
    public static void markWornTv() {
        if (!loaded() || WORN_TV_ONCE.get()) return;
        WORN_TV_ONCE.set(true);
        WORN_TV_ONCE.save();
    }

    /** The Discord live chat switch as set; {@code LiveChatBridge} still forces it off in Kid mode. */
    public static boolean liveChat() { return !loaded() || LIVE_CHAT.get(); }

    public static void setLiveChat(boolean value) {
        if (!loaded() || LIVE_CHAT.get() == value) return;
        LIVE_CHAT.set(value);
        LIVE_CHAT.save();
    }

    /** Where a translated Live chat line goes; UNDER until the config loads. */
    public static LiveChatTranslation liveChatTranslation() { return loaded() ? LIVE_CHAT_TRANSLATION.get() : LiveChatTranslation.REPLACE; }

    /** Whether Live chat lines are translated for this reader at all (any mode but OFF). */
    public static boolean liveChatTranslationOn() { return liveChatTranslation() != LiveChatTranslation.OFF; }

    public static void setLiveChatTranslation(LiveChatTranslation value) {
        if (!loaded() || LIVE_CHAT_TRANSLATION.get() == value) return;
        LIVE_CHAT_TRANSLATION.set(value);
        LIVE_CHAT_TRANSLATION.save();
    }

    /** Share advancements into Live chat while streaming; {@code LiveMoments} still forces it off in Kid mode. */
    public static boolean liveMomentAdvancements() { return !loaded() || LIVE_MOMENT_ADVANCEMENTS.get(); }

    /** Share photos into Live chat while streaming; {@code LiveMoments} still forces it off in Kid mode. */
    public static boolean liveMomentPhotos() { return !loaded() || LIVE_MOMENT_PHOTOS.get(); }

    /** Share signed books into Live chat while streaming; {@code LiveMoments} still forces it off in Kid mode. */
    public static boolean liveMomentBooks() { return !loaded() || LIVE_MOMENT_BOOKS.get(); }

    public static void setLiveMomentAdvancements(boolean value) { setBool(LIVE_MOMENT_ADVANCEMENTS, value); }

    public static void setLiveMomentPhotos(boolean value) { setBool(LIVE_MOMENT_PHOTOS, value); }

    public static void setLiveMomentBooks(boolean value) { setBool(LIVE_MOMENT_BOOKS, value); }

    private static void setBool(ModConfigSpec.BooleanValue v, boolean value) {
        if (!loaded() || v.get() == value) return;
        v.set(value);
        v.save();
    }

    /**
     * Persist the broadcast width (Options → Stream → Video size). Clamped and evened; the next
     * stream picks it up, and the preview follows it straight away.
     */
    public static void setCaptureWidth(int width) {
        int w = evenCaptureWidth(width);
        if (!loaded() || CAPTURE_WIDTH.get() == w) return;
        CAPTURE_WIDTH.set(w);
        CAPTURE_WIDTH.save();
    }

    /** {@code width} clamped to the allowed range and rounded down to even (yuv420p needs even dimensions). */
    static int evenCaptureWidth(int width) {
        int w = Math.max(CAPTURE_WIDTH_MIN, Math.min(CAPTURE_WIDTH_MAX, width));
        return w - w % 2;
    }

    /** The sizes the Options row offers: the presets, plus {@code current} if it was hand-set off them. */
    public static List<Integer> captureSizeValues(int current) {
        if (CAPTURE_SIZES.contains(current)) return CAPTURE_SIZES;
        List<Integer> values = new ArrayList<>(CAPTURE_SIZES);
        values.add(current);
        values.sort(null);
        return List.copyOf(values);
    }

    /** Hotkey: flip the pinned viewer and persist it. Returns the new value. */
    public static boolean toggleHeadViewer() {
        boolean next = !headViewerEnabled();
        setHeadViewerEnabled(next);
        return next;
    }

    /** Options row: show or hide the pinned viewer, the same switch as the hotkey; persisted. */
    public static void setHeadViewerEnabled(boolean value) {
        if (!loaded() || HEAD_VIEWER_ENABLED.get() == value) return;
        HEAD_VIEWER_ENABLED.set(value);
        HEAD_VIEWER_ENABLED.save();
    }

    /** The pinned feed's size index for the current mode. */
    public static int headViewerSize(boolean streaming) {
        if (!loaded()) return streaming ? STREAMING_SIZE : NORMAL_SIZE;
        return (streaming ? HEAD_VIEWER_SIZE_STREAMING : HEAD_VIEWER_SIZE_WATCHING).get();
    }

    /** The pinned feed is at its largest size: too big for two panes, so a second stream is not shown beside it. */
    public static boolean headViewerAtMaxSize(boolean streaming) {
        return headViewerSize(streaming) >= HEAD_VIEWER_SIZES.length - 1;
    }

    /** The pinned feed's width now, in GUI pixels. */
    public static int headViewerWidth(boolean streaming) {
        return sizeWidth(headViewerWidth(), headViewerSize(streaming));
    }

    /** Click in the inventory or chat: step this mode's size up, wrapping from the biggest to the smallest; persisted. */
    public static int cycleHeadViewerSize(boolean streaming) {
        int next = nextSize(headViewerSize(streaming));
        if (loaded()) {
            ModConfigSpec.IntValue v = streaming ? HEAD_VIEWER_SIZE_STREAMING : HEAD_VIEWER_SIZE_WATCHING;
            v.set(next);
            v.save();
        }
        return next;
    }

    /**
     * Options → Stream → Live viewer size (watching, or while streaming): the pinned feed's size in
     * that mode only. Clicking the feed in the inventory steps the same value. Persisted; no-op pre-load.
     */
    public static void setHeadViewerSize(boolean streaming, int index) {
        int i = clampSize(index);
        if (!loaded()) return;
        ModConfigSpec.IntValue v = streaming ? HEAD_VIEWER_SIZE_STREAMING : HEAD_VIEWER_SIZE_WATCHING;
        if (v.get() != i) {
            v.set(i);
            v.save();
        }
    }

    /** The pinned feed's size indexes, smallest first. */
    public static List<Integer> headViewerSizeIndexes() {
        return java.util.stream.IntStream.range(0, HEAD_VIEWER_SIZES.length).boxed().toList();
    }

    /** Size {@code index} as a percentage of the normal width: 50, 75, 100, 150. */
    public static int headViewerSizePercent(int index) {
        return Math.round(HEAD_VIEWER_SIZES[clampSize(index)] * 100);
    }

    static int clampSize(int index) {
        return Math.max(0, Math.min(HEAD_VIEWER_SIZES.length - 1, index));
    }

    public static int nextSize(int index) {
        return (Math.floorMod(index, HEAD_VIEWER_SIZES.length) + 1) % HEAD_VIEWER_SIZES.length;
    }

    /** {@code base} scaled to size {@code index}, rounded to an even width. */
    static int sizeWidth(int base, int index) {
        int i = clampSize(index);
        int w = Math.round(base * HEAD_VIEWER_SIZES[i]);
        return w % 2 == 0 ? w : w + 1;
    }

    /** 16:9 height for a width, rounded to an even number (yuv420p needs even dimensions). */
    public static int heightFor(int width) {
        int h = Math.round(width * 9f / 16f);
        return h % 2 == 0 ? h : h + 1;
    }
}
