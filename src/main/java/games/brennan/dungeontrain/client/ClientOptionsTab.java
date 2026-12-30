package games.brennan.dungeontrain.client;

import java.util.ArrayList;
import java.util.List;

/**
 * The tabs {@link DungeonTrainClientOptionsScreen} files its rows under, and which one the
 * player is currently looking at.
 *
 * <p>Same split-by-subject shape as the editor menu's {@link games.brennan.dungeontrain.client.menu.EditorMenuTab},
 * for the same reason: eleven rows in one list is a wall. The division is by <em>what the row acts
 * on</em>:</p>
 *
 * <ul>
 *   <li>{@link #GENERAL} — the client and the player: content rating, chat lines, the hotkey,
 *       the backpack button, translation.</li>
 *   <li>{@link #ACCOUNT} — the player's linked Discord account: link it, and which posts @-ping them
 *       there (their death report, their photos, their milestones).</li>
 *   <li>{@link #BACKUPS} — the restore points Dungeon Backup keeps of the player's builds and
 *       progress: where, how many, clear them, and whether to confirm build re-uploads.</li>
 *   <li>{@link #TRAIN} — the ride itself: engine volume, whether custom train content loads, and
 *       the ride-photo settings.</li>
 *   <li>{@link #STREAM} — the Live Feed: whether wearing the Live Eye broadcasts, and whether
 *       viewers see the HUD and chat — with a preview of what they would see.</li>
 *   <li>{@link #EDITOR} — the three display-scale channels the in-world editor menus and HUD
 *       render at, plus where each of the four editor menus (X/V/C/Z) draws itself.</li>
 *   <li>{@link #MODS} — Dungeon Train's switches for other mods: JEI, TrashSlot and its keys, the Weapon
 *       Master key, the Ragdoll key, the biome mods' creative tabs,
 *       other mods' advancements, Scribble's book buttons, then a button to each bundled mod's own
 *       settings screen.</li>
 *   <li>{@link #PERFORMANCE} — the low-memory and low-storage warnings, the Live Feed switches that cost frame rate
 *       (watching, broadcasting, broadcast size — the Stream tab's own rows), then the lag tips the
 *       death screen's bug-report card offers, checked against this player's setup, each with a button to where the setting lives.</li>
 *   <li>{@link #SEARCH} — last, and with no rows of its own: finds the other tabs' ({@code SettingsSearchTab}).</li>
 * </ul>
 *
 * <p>Kept free of Minecraft types on purpose. Three rows are conditional — {@link Row#POLITICAL_FILTER}
 * on Chinese clients, {@link Row#TRANSLATE} when a translation target resolves, and
 * {@link Row#CATCH_UP_BURST} except on a multiplayer client — and the screen packs
 * rows two-across, so any one appearing re-pairs everything after it in its tab. That pairing is
 * the part most likely to break silently and the part a headless test can actually reach, which it
 * cannot do through live widgets.</p>
 */
public enum ClientOptionsTab {

    GENERAL("general"),
    ACCOUNT("account"),
    BACKUPS("backups"),
    TRAIN("train"),
    STREAM("stream"),
    EDITOR("editor"),
    MODS("mods"),
    PERFORMANCE("performance"),
    SEARCH("search");

    /** How the lang key of a row's search tags ends. */
    public static final String TAGS_SUFFIX = ".tags";

    private final String key;

    ClientOptionsTab(String key) {
        this.key = key;
    }

    /** Translation key for this tab's label on the navigation bar. */
    public String titleKey() {
        return "gui.dungeontrain.options.tab." + key;
    }

    /**
     * Opens on General: it holds the rows a player is most often hunting for, and the other two are
     * for people who already know what they came to change.
     *
     * <p>Client-only state, so it lives here as a static — the same shape as
     * {@link games.brennan.dungeontrain.client.menu.EditorMenuTab#active()}. It deliberately persists
     * across closing and reopening the screen: someone adjusting editor scales should not be sent
     * back to General every time they reopen Options.</p>
     */
    private static ClientOptionsTab active = GENERAL;

    public static ClientOptionsTab active() {
        return active;
    }

    /** The tab named {@code name}, or null: a chat link's segment ({@code LiveOptionsCommand}). */
    @org.jetbrains.annotations.Nullable
    public static ClientOptionsTab tabNamed(String name) {
        for (ClientOptionsTab tab : values()) {
            if (tab.name().equals(name)) return tab;
        }
        return null;
    }

    /** The row named {@code name}, or null: a chat link's segment ({@code LiveOptionsCommand}). */
    @org.jetbrains.annotations.Nullable
    public static Row rowNamed(String name) {
        for (Row row : Row.values()) {
            if (row.name().equals(name)) return row;
        }
        return null;
    }

    public static void select(ClientOptionsTab tab) {
        if (tab != null) active = tab;
    }

    /**
     * The tab to open for a link to {@code row}: {@code remembered} when it holds the row, else the
     * first tab that does. A row no tab holds (a conditional row this client lacks) leaves
     * {@code remembered}. Without this a link opened on whichever tab the player used last, and its
     * row was nowhere in sight.
     */
    public static ClientOptionsTab tabShowing(Row row, ClientOptionsTab remembered,
                                              java.util.function.BiPredicate<ClientOptionsTab, Row> holds) {
        if (row == null || (remembered != null && holds.test(remembered, row))) return remembered;
        for (ClientOptionsTab tab : values()) {
            if (holds.test(tab, row)) return tab;
        }
        return remembered;
    }

    /** One row of the options screen — identity only; the screen decides what widget renders it. */
    public enum Row {
        // --- General ---
        /**
         * The difficulty every new run starts on, remembered locally. In a singleplayer run, changing it
         * asks whether to save it for the next run or abandon this one — see
         * {@code DifficultyChangeConfirmScreen}.
         */
        DIFFICULTY("gui.dungeontrain.options.difficulty"),
        CONTENT_MODE("gui.dungeontrain.options.content_mode"),
        /** Chat with the developer, both ways — the consent card's Developer chat switch (Adult only). */
        DEV_CHAT("gui.dungeontrain.options.dev_chat"),
        /** Your photos and deaths on Discord and the socials — the consent card's Public posts switch. */
        SHOW_NAME("gui.dungeontrain.options.show_name"),
        /** Opens Credits with the Edit dialog up on the player's own line (CreditsScreen#openingOwnEdit). */
        CREDITED_NAME("gui.dungeontrain.options.credited_name"),
        /** A message when a bug the player reported is fixed; the relay keeps the choice ({@code BugFixNotesState}). */
        BUG_FIX_MESSAGES("gui.dungeontrain.options.bug_fix_messages"),
        /** Chinese-language clients only — absent, not merely inert, everywhere else. */
        POLITICAL_FILTER("gui.dungeontrain.political_filter.option"),
        BOOK_AUTHOR_CHAT("gui.dungeontrain.options.book_author_chat"),
        /** Your own pets can't be hurt by you — see {@code OwnPetProtectionEvents}. */
        PROTECT_OWN_PETS("gui.dungeontrain.options.protect_own_pets"),
        /** Low blocks on the train drop you into a crawl. See {@code SubLevelPoseFit}. Synced to the server. */
        TRAIN_CRAWL("gui.dungeontrain.options.train_crawl"),
        /** Other players may find your tribute room on their trains — see {@code TributeRoomShareClient}. */
        SHARE_TRIBUTE_ROOM("gui.dungeontrain.options.share_tribute_room"),
        /** The wait on the red buttons that end a run or lose items. */
        CONFIRM_COUNTDOWNS("gui.dungeontrain.options.confirm_countdowns"),
        /** "Dungeon Train X is out" chat line when a release lands mid-session. */
        UPDATE_NOTICE_CHAT("gui.dungeontrain.options.update_notice_chat"),
        /** The changelog in place of the loading screen's story — see {@code loadingnews.LoadingChangelog}. */
        LOADING_CHANGELOG("gui.dungeontrain.options.loading_changelog"),
        /** How fast the loading screen's stories and updates play — see {@code LoadingTextSpeed}. */
        LOADING_TEXT_SPEED("gui.dungeontrain.options.loading_text_speed"),
        /** Chat countdown before community events — see {@code EventCountdownTicker}. Synced to the server. */
        EVENT_REMINDERS("gui.dungeontrain.options.event_reminders"),
        /** Once-a-session "give Minecraft more memory" boot card + chat line — see {@code LowMemoryNotice}. */
        LOW_MEMORY_NOTICE_CHAT("gui.dungeontrain.options.low_memory_notice_chat"),
        /** Which "your drive is nearly full" warnings show; the chat line's [x] opens this row — see {@code LowDiskSpaceWarning}. */
        LOW_DISK_WARNING("gui.dungeontrain.options.low_disk_warning"),
        /** Minecraft's and other mods' tabs on the advancements screen — hidden by default, see {@code AdvancementTabGate}. */
        OTHER_ADVANCEMENT_TABS("gui.dungeontrain.options.other_advancement_tabs"),
        /** The earned card for advancements outside Dungeon Train's tabs — hidden by default, see {@code AdvancementTabGate}. */
        OTHER_ADVANCEMENT_CARDS("gui.dungeontrain.options.other_advancement_cards"),
        /** What the main menu shows behind its buttons: the logo over live stream / photos, photos only, or as it was. */
        MENU_BACKDROP("gui.dungeontrain.options.menu_backdrop"),
        CINEMATIC_HOTKEY("gui.dungeontrain.options.cinematic_hotkey"),
        DEATH_RECORDING("gui.dungeontrain.options.death_recording"),
        /** The top-left developer read-out — dev builds only, see {@code VersionHudOverlay}. */
        DEV_HUD("gui.dungeontrain.options.dev_hud"),
        /** Whether Edible Backpacks draws its open/close button on the inventory screen. */
        BACKPACK_BUTTON("gui.dungeontrain.options.backpack_button"),
        /** When Edible Backpacks collects ground pickups: off, while the panels are open, or always. */
        BACKPACK_AUTO_COLLECT("gui.dungeontrain.options.backpack_auto_collect"),
        /** Scribble's save/load-book-to-file buttons on the book screen — off by default, see {@code ScribbleBookButtonsToggle}. */
        BOOK_FILE_BUTTONS("gui.dungeontrain.options.book_file_buttons"),
        /** Scribble's insert-page button on the book screen — off by default. */
        BOOK_INSERT_PAGE_BUTTON("gui.dungeontrain.options.book_insert_page_button"),
        /** Supporter perk: Copy on the book-reading screen. Locked (greyed) below $10 AUD given — see {@code BookCopyButton}. */
        BOOK_COPY_BUTTON("gui.dungeontrain.options.book_copy_button"),
        /** Opens the AI Policy page. Unconditional — every client can reach it. */
        AI_POLICY("gui.dungeontrain.options.ai_policy"),
        /** Only when {@code TranslationTarget.resolveForClient()} names a language to edit. */
        TRANSLATE("gui.dungeontrain.options.translate"),
        /** Opens the reading-languages page (community books in more than one language). Unconditional. */
        BOOK_LANGUAGES("gui.dungeontrain.options.book_languages"),

        // --- Account ---
        /**
         * Stands for the whole Discord-account block: the screen expands it into the link state plus,
         * once linked, one toggle per kind of ping. What it shows comes from the relay at draw time
         * ({@code DiscordAccountState}), so it cannot be fixed enum rows of its own.
         */
        DISCORD_ACCOUNT(null),
        /**
         * Stands for the whole Twitch-account block the same way: link state, then the restream and
         * title opt-ins once linked ({@code TwitchAccountState}). Hidden in Kid mode.
         */
        TWITCH_ACCOUNT(null),
        /**
         * Show "Playing Dungeon Train" and where you are on your Discord profile, through the Discord app on
         * this computer — see {@code client.discord.DiscordRichPresence}. Off by default; hidden in Kid mode
         * by the screen at draw time.
         */
        DISCORD_STATUS("gui.dungeontrain.options.discord_status"),
        /** The "Your own Discord server" heading over {@link #TRIBUTE_WEBHOOK}. Hidden in Kid mode. */
        ACCOUNT_SECTION_SOCIALS("gui.dungeontrain.options.section.socials"),
        PUBLIC_POSTS("gui.dungeontrain.options.public_posts"),
        /** One line per platform, with its Streams and Posts switches ({@code SocialPlatform}). */
        SOCIAL_PLATFORMS(null),
        ACCOUNT_SECTION_OWN_DISCORD("gui.dungeontrain.options.section.own_discord"),
        /**
         * The player's own Discord webhook: every photo they pay Tribute to also posts there. Opens
         * {@code TributeWebhookScreen}; the row never shows the link itself. Hidden in Kid mode.
         */
        TRIBUTE_WEBHOOK("gui.dungeontrain.options.tribute_webhook"),

        // --- Backups (widgets built by Dungeon Backup's BackupOptionsWidgets) ---
        /** Where restore points of builds and progress are written. */
        BACKUPS("gui.dungeontrain.options.backups"),
        /** How many archives to keep per mod version. */
        BACKUPS_PER_VERSION("gui.dungeontrain.options.backups_per_version"),
        /** Deletes every archive, in the instance and outside it. Shows the size on disk. */
        CLEAR_BACKUPS("gui.dungeontrain.options.clear_backups"),
        /** Whether to be asked before builds the build server has lost are sent back up. */
        CONFIRM_BUILD_RESTORE("gui.dungeontrain.options.confirm_build_restore"),

        // --- Train ---
        TRAIN_VOLUME("gui.dungeontrain.options.train_volume"),
        WIND_VOLUME("gui.dungeontrain.options.wind_volume"),
        /** How strongly the wind's on-screen streaks draw: OFF, then tiers 1 to 6. */
        WIND_EFFECTS("gui.dungeontrain.options.wind_effects"),
        CUSTOM_CONTENT("gui.dungeontrain.options.custom_content"),
        SNAPSHOT_MAX_RES("gui.dungeontrain.options.snapshot_max_res"),
        SNAPSHOT_CHAT_LOG("gui.dungeontrain.options.snapshot_chat_log"),
        /**
         * How fast an end of the train may extend once it has fallen behind. One global value
         * in the COMMON config, so it is present at the title screen as well as in a world, and
         * setting it in either place sets it for every world. Absent only on a multiplayer
         * client, where the value belongs to the server and our write would change nothing the
         * player can see — the row is absent rather than a control that lies about what it did.
         */
        CATCH_UP_BURST("gui.dungeontrain.options.catch_up_burst"),
        /**
         * Smaller saves: terrain no player changed is left off the disk ({@code UntouchedChunkSaves}). A
         * common-config value like {@link #CATCH_UP_BURST}, so absent on a multiplayer client for the same
         * reason. Off by default.
         */
        DROP_UNTOUCHED_WORLD_GEN("gui.dungeontrain.options.drop_untouched_world_gen"),
        /**
         * How the 3D Engine Star's stars are arranged ({@code client/enginestar/EngineStarLayouts}): this
         * player's view only. Shown only in a world where perks are on, so it never hints at them elsewhere.
         */
        STAR_LAYOUT("gui.dungeontrain.options.star_layout"),
        /**
         * How a cosmic apple shows the perks: the sky, the 3D star or the 2D menu, the same choice as
         * {@code /perks <view>} ({@code event/PerkViewSync}). Shown only in a world where perks are on, first
         * of the perk rows.
         */
        PERK_VIEW("gui.dungeontrain.options.perk_view"),
        /**
         * One Perks effect or one effect per perk ({@code client/perks/PerksEffectClient}): this player's
         * view only. Shown only in a world where perks are on, just before Star layout.
         */
        PERK_EFFECTS("gui.dungeontrain.options.perk_effects"),
        /**
         * The perk sky's edge: moving sparks, or one still line, which is faster. This player's view only.
         * Shown only in a world where perks are on, between Perk effects and Star layout.
         */
        SKY_EDGE("gui.dungeontrain.options.sky_edge"),

        // --- Stream (the screen adds the viewer preview under these rows) ---
        /** Broadcast when the live headpiece goes on — the consent card's Livestreaming switch. */
        LIVESTREAM("gui.dungeontrain.options.livestream"),
        STREAM_PLATFORMS("gui.dungeontrain.options.stream_platforms"),
        /** Download FFmpeg, which the Live Eye streams with and TVs play with; inactive once it is there. */
        FFMPEG("gui.dungeontrain.options.ffmpeg"),
        /** Whether viewers see the HUD and open menus. Everyone. */
        STREAM_GUI("gui.dungeontrain.options.stream_gui"),
        /** Whether viewers see chat. Locked off in Kid mode. */
        STREAM_CHAT("gui.dungeontrain.options.stream_chat"),
        /** Whether the stream carries the game's sound. Off by default. */
        STREAM_AUDIO("gui.dungeontrain.options.stream_audio"),
        /** Whether the mic may join streams (it still starts each stream off). */
        MIC_SUPPORT("gui.dungeontrain.options.mic_support"),
        /** The "your mic is off" line at stream start ({@code LiveMicHint}). */
        MIC_HINT("gui.dungeontrain.options.mic_hint"),
        /** Which capture device the mic uses. */
        MIC_DEVICE("gui.dungeontrain.options.mic_device"),
        /** How loud live streams play from TVs; also on Music &amp; Sounds. */
        STREAM_VOLUME("gui.dungeontrain.options.stream_volume"),
        /** Game sound versus voice in the stream's mix, one slider (0 = game only, 100 = mic only); also on Music &amp; Sounds. */
        MIC_MIX("gui.dungeontrain.options.mic_mix"),
        /** Always on (while switched on) or push to talk. */
        MIC_MODE("gui.dungeontrain.options.mic_mode"),
        /** Which name viewers see above the hotbar. Locked to none in Kid mode. */
        STREAM_NAME_TAG("gui.dungeontrain.options.stream_name_tag"),
        /** Pop-ups drawn back over the stream's name tag. Also on Performance, as a per-frame cost. */
        STREAM_POPUPS_OVER_TAG("gui.dungeontrain.options.stream_popups_over_tag"),
        /** The stream's Discord chat in your chat, and yours back to it. Locked off in Kid mode. */
        LIVE_CHAT("gui.dungeontrain.options.live_chat"),
        /** Where a translated Live chat line goes (Live Translations reward). Greyed in Kid mode. */
        LIVE_CHAT_TRANSLATION("gui.dungeontrain.options.live_chat_translation"),
        /** While streaming, say advancements earned in Live chat. Locked off in Kid mode. */
        LIVE_MOMENT_ADVANCEMENTS("gui.dungeontrain.options.live_moment_advancements"),
        /** While streaming, share photos taken into Live chat. Locked off in Kid mode. */
        LIVE_MOMENT_PHOTOS("gui.dungeontrain.options.live_moment_photos"),
        /** While streaming, share books signed into Live chat. Locked off in Kid mode. */
        LIVE_MOMENT_BOOKS("gui.dungeontrain.options.live_moment_books"),
        /** The "drop your Twitch in chat for a shout-out" line at stream start, while no Twitch is saved. */
        TWITCH_HINT("gui.dungeontrain.options.twitch_hint"),
        /** Whether this client decodes live feeds onto TVs and the pinned viewer. Also on Performance. */
        LIVE_FEED_VIEWING("gui.dungeontrain.options.live_feed_viewing"),
        /** What a worn TV shows while two streams are live: both, or one of them. */
        WORN_TV_STREAMS("gui.dungeontrain.options.worn_tv_streams"),
        /** What the streamer's own box shows while someone else is live too: theirs, the other, both or none. */
        STREAMER_BOX_STREAMS("gui.dungeontrain.options.streamer_box_streams"),
        /** Whether TVs play a stream's sound at all. On by default. */
        TV_STREAM_SOUND("gui.dungeontrain.options.tv_stream_sound"),
        /** Whether the TVs placed on the train play sound (a worn or held TV always may). On by default; inert while TV stream sound is off. */
        TV_SOUND_ON_TRAIN("gui.dungeontrain.options.tv_sound_on_train"),
        /** The streamers this viewer muted on TVs, each with an Unmute button (its own page). */
        MUTED_STREAMERS("gui.dungeontrain.options.muted_streamers"),
        /** The broadcast's picture size; the preview shows it. */
        STREAM_SIZE("gui.dungeontrain.options.stream_size"),
        /** Slower, smaller encoding: less upload for frame rate. Off by default; also on Performance. */
        STREAM_SAVE_BANDWIDTH("gui.dungeontrain.options.stream_save_bandwidth"),
        /**
         * Outside camera shots on the stream: Auto (while the game runs well), High or Off. Auto by
         * default; a weak computer is set to Off once, at first boot. Also on Performance.
         */
        STREAM_CINEMATIC("gui.dungeontrain.options.stream_cinematic"),
        /** A constant bitrate, still pictures included, as Kick asks. On by default; also on Performance. */
        STREAM_STEADY_UPLOAD("gui.dungeontrain.options.stream_steady_upload"),
        /** Whether the tab shows its viewer preview; off also stops the preview's frame copies. On by default. */
        STREAM_PREVIEW("gui.dungeontrain.options.stream_preview"),
        /** Whether the live feed is pinned top-right at all: the same switch as the Live Viewer hotkey. */
        HEAD_VIEWER("gui.dungeontrain.options.head_viewer"),
        /** The live feed pinned top-right on the HUD while you watch. */
        HEAD_VIEWER_SIZE("gui.dungeontrain.options.head_viewer_size"),
        /** Who is live, in a line under each pane of that pinned feed. On by default. */
        HEAD_VIEWER_NAMES("gui.dungeontrain.options.head_viewer_names"),
        /** The same pinned feed while you stream; the preview outlines it. */
        HEAD_VIEWER_SIZE_STREAMING("gui.dungeontrain.options.head_viewer_size_streaming"),
        // The Stream tab's section titles (HEADINGS): a caption only, no hint or control.
        STREAM_SECTION_BROADCAST("gui.dungeontrain.options.section.broadcast"),
        STREAM_SECTION_SOUND("gui.dungeontrain.options.section.stream_sound"),
        STREAM_SECTION_MIC("gui.dungeontrain.options.section.microphone"),
        STREAM_SECTION_PICTURE("gui.dungeontrain.options.section.picture"),
        STREAM_SECTION_CHAT("gui.dungeontrain.options.section.live_chat"),
        STREAM_SECTION_WATCHING("gui.dungeontrain.options.section.watching"),

        // --- Editor ---
        SCALE_ALL("gui.dungeontrain.editor_settings.all_displays"),
        SCALE_WORLDSPACE("gui.dungeontrain.editor_settings.worldspace"),
        SCALE_HUD("gui.dungeontrain.editor_settings.hud"),
        MENU_SPACE_COMMAND("gui.dungeontrain.editor_settings.command_menu"),
        MENU_SPACE_TEMPLATE_BLOCKS("gui.dungeontrain.editor_settings.template_blocks_menu"),
        MENU_SPACE_CONTAINER_CONTENTS("gui.dungeontrain.editor_settings.container_contents_menu"),
        MENU_SPACE_BLOCK_VARIANT("gui.dungeontrain.editor_settings.block_variant_menu"),
        /** Whether BetterNether's creative tabs are drawn and searchable. On by default. */
        BETTER_NETHER_TABS("gui.dungeontrain.editor_settings.better_nether_tabs"),
        /** Whether the other biome mods' own creative tabs are drawn. Off by default. */
        CREATIVE_MOD_BLOCK_TABS("gui.dungeontrain.editor_settings.mod_block_tabs"),
        /** Whether those tabs' contents are listed in the creative search. Off by default. */
        CREATIVE_MOD_BLOCKS_IN_SEARCH("gui.dungeontrain.editor_settings.mod_blocks_in_search"),

        // --- Mods ---
        /** Whether Just Enough Items is shown. Off by default; greyed out without JEI installed. */
        JEI("gui.dungeontrain.options.jei"),
        /** TrashSlot's slot on the inventory screens. Off (hidden) by default; see {@code compat.TrashSlotToggle}. */
        TRASH_SLOT("gui.dungeontrain.options.trash_slot"),
        /** Opens Controls at TrashSlot's four keys, which DT ships unassigned; see {@link ModKeysLink}. */
        TRASH_SLOT_KEYS("gui.dungeontrain.options.trash_slot_keys"),
        /** Opens Controls at YDM's Weapon Master settings key, which DT ships unassigned; see {@link ModKeysLink}. */
        WEAPON_MASTER_KEY("gui.dungeontrain.options.weapon_master_key"),
        /** Sable: Ragdolls' self-ragdoll key. Off (unassigned) by default; see {@link RagdollKeybindDefault}. */
        RAGDOLL_KEY("gui.dungeontrain.options.ragdoll_key"),
        /** Stands for the "Mod settings" list: one button per installed mod with a settings screen ({@link ModSettingsButtons}). */
        MOD_SETTINGS(null),

        // --- Performance ---
        /**
         * The perk sky drawn with less work: its edge moves in steps. This player's view only, off by default.
         * Shown only in a world where perks are on, just before the tips.
         */
        FASTER_SKY("gui.dungeontrain.options.faster_sky"),
        /**
         * AUTO / ON / OFF: whether Dungeon Train lowers Distant Horizons when the game runs slow
         * ({@code client.dhperf.DhPerformanceController}). Only with Distant Horizons installed.
         */
        DH_PERFORMANCE("gui.dungeontrain.options.dh_performance"),
        /**
         * Stands for the whole tip list: the screen expands it into an intro line plus one row per
         * {@link games.brennan.dungeontrain.client.bugresponse.LagTips} tip that applies right now.
         * The tips are decided per setup at build time, so they cannot be enum rows of their own.
         */
        PERFORMANCE_TIPS(null);

        /** The lang key of this row's name, or null for a row the screen expands into several. */
        private final String captionKey;

        Row(String captionKey) {
            this.captionKey = captionKey;
        }

        /**
         * The lang key of the name shown beside this row's icon. {@code <key>.hint} is the one-line grey
         * description under it; the screen decides the tooltip. Null for {@link #DISCORD_ACCOUNT} and
         * {@link #PERFORMANCE_TIPS}, which stand for several rows.
         */
        public String captionKey() {
            return captionKey;
        }

        /**
         * The lang key of this row's hidden search tags, comma separated: other words a player might look
         * for it by. Null for a section title, and for the lag tips, which are found line by line.
         */
        @org.jetbrains.annotations.Nullable
        public String tagsKey() {
            if (this == PERFORMANCE_TIPS || isHeading(this)) return null;
            String base = captionKey != null ? captionKey : "gui.dungeontrain.options.block." + name().toLowerCase(java.util.Locale.ROOT);
            return base + TAGS_SUFFIX;
        }
    }

    /**
     * The rows in this tab, in render order, for a client with the given two conditional rows.
     *
     * <p>Every tab is non-empty in all four combinations — no combination of flags can produce a tab
     * that opens onto nothing.</p>
     */
    /**
     * Rows that must begin a fresh line rather than pairing with whatever precedes them.
     *
     * <p>Rows are packed two-across in list order, so without this the first row of a group lands
     * beside the last row of the previous one and the group stops reading as a group. Only the
     * LEADER is named — the rest of the group pairs among themselves as usual.</p>
     */
    private static final java.util.Set<Row> GROUP_LEADERS =
            java.util.EnumSet.of(Row.AI_POLICY, Row.BETTER_NETHER_TABS, Row.BOOK_FILE_BUTTONS);

    /**
     * Rows that are captions rather than settings: no widget to operate, and always a line to
     * themselves.
     */
    private static final java.util.Set<Row> HEADINGS = java.util.EnumSet.of(Row.STREAM_SECTION_BROADCAST,
            Row.STREAM_SECTION_SOUND, Row.STREAM_SECTION_MIC, Row.STREAM_SECTION_PICTURE, Row.STREAM_SECTION_CHAT, Row.STREAM_SECTION_WATCHING,
            Row.ACCOUNT_SECTION_SOCIALS, Row.ACCOUNT_SECTION_OWN_DISCORD);

    /** Whether {@code row} is a caption rather than a setting. */
    public static boolean isHeading(Row row) {
        return HEADINGS.contains(row);
    }

    /** Whether {@code row} begins a visual group. See {@link #GROUP_LEADERS}. */
    public static boolean startsGroup(Row row) {
        return GROUP_LEADERS.contains(row);
    }

    /**
     * {@code rows} with {@link Row#FFMPEG} moved to the very top, above the first heading: the Stream
     * tab while this client has no FFmpeg, so the button that fixes it is the first thing seen.
     */
    public static List<Row> ffmpegFirst(List<Row> rows) {
        if (!rows.contains(Row.FFMPEG)) return rows;
        List<Row> out = new ArrayList<>(rows.size());
        out.add(Row.FFMPEG);
        for (Row row : rows) {
            if (row != Row.FFMPEG) out.add(row);
        }
        return out;
    }

    /** The smallest share of the Stream tab a pinned preview keeps, and its floor in GUI pixels. */
    static final float PINNED_PREVIEW_SHARE = 0.4f;
    static final int PINNED_PREVIEW_MIN = 60;

    /**
     * The Stream list's height with the preview pinned below it: its rows' height when they fit and still
     * leave the preview its share of {@code tabH}, else what the preview leaves (the rows then scroll).
     */
    public static int pinnedListHeight(int tabH, int rowsH) {
        int previewMin = Math.max(Math.round(tabH * PINNED_PREVIEW_SHARE), PINNED_PREVIEW_MIN);
        return Math.max(0, Math.min(rowsH, tabH - previewMin));
    }

    /** As a release build sees them: no dev-only rows. */
    public static List<Row> rowsFor(ClientOptionsTab tab, boolean chineseLocale, boolean hasTranslateTarget,
                                    boolean trainSettingsWritable) {
        return rowsFor(tab, chineseLocale, hasTranslateTarget, trainSettingsWritable, false);
    }

    public static List<Row> rowsFor(ClientOptionsTab tab, boolean chineseLocale, boolean hasTranslateTarget,
                                    boolean trainSettingsWritable, boolean devBuild) {
        return rowsFor(tab, chineseLocale, hasTranslateTarget, trainSettingsWritable, devBuild, false);
    }

    /** {@code perksOn}: this world has perks on, which brings the Train tab's perk rows and Performance's Faster sky. */
    public static List<Row> rowsFor(ClientOptionsTab tab, boolean chineseLocale, boolean hasTranslateTarget,
                                    boolean trainSettingsWritable, boolean devBuild, boolean perksOn) {
        return rowsFor(tab, chineseLocale, hasTranslateTarget, trainSettingsWritable, devBuild, perksOn, false);
    }

    /** {@code creative}: the player is in Creative, which brings the Mods tab's creative-inventory rows. */
    public static List<Row> rowsFor(ClientOptionsTab tab, boolean chineseLocale, boolean hasTranslateTarget,
                                    boolean trainSettingsWritable, boolean devBuild, boolean perksOn,
                                    boolean creative) {
        return rowsFor(tab, chineseLocale, hasTranslateTarget, trainSettingsWritable, devBuild, perksOn, creative, false);
    }

    /** {@code distantHorizons}: Distant Horizons is installed, which brings Performance's row for it. */
    public static List<Row> rowsFor(ClientOptionsTab tab, boolean chineseLocale, boolean hasTranslateTarget,
                                    boolean trainSettingsWritable, boolean devBuild, boolean perksOn,
                                    boolean creative, boolean distantHorizons) {
        List<Row> rows = new ArrayList<>();
        switch (tab) {
            case GENERAL -> {
                // First: the one setting here that changes the game itself, not the client around it.
                rows.add(Row.DIFFICULTY);
                rows.add(Row.CONTENT_MODE);
                if (chineseLocale) {
                    rows.add(Row.POLITICAL_FILTER);
                }
                // The consent card's Developer chat switch, next to the content mode it defaults
                // from. Its Livestreaming switch lives on the Stream tab.
                rows.add(Row.DEV_CHAT);
                rows.add(Row.BOOK_AUTHOR_CHAT);
                rows.add(Row.SHARE_TRIBUTE_ROOM);
                rows.add(Row.UPDATE_NOTICE_CHAT);
                rows.add(Row.LOADING_CHANGELOG);
                rows.add(Row.LOADING_TEXT_SPEED);
                rows.add(Row.EVENT_REMINDERS);
                rows.add(Row.PROTECT_OWN_PETS);
                rows.add(Row.TRAIN_CRAWL);
                rows.add(Row.CONFIRM_COUNTDOWNS);
                rows.add(Row.MENU_BACKDROP);
                // Beside the other cinematic switch: saving the death cinematic as a video (opt-in).
                // Before it, so the dev-only Dev HUD keeps following the cinematic hotkey.
                rows.add(Row.DEATH_RECORDING);
                rows.add(Row.CINEMATIC_HOTKEY);
                // Release builds never draw the dev HUD, so the row is absent there, not inert.
                if (devBuild) {
                    rows.add(Row.DEV_HUD);
                }
                rows.add(Row.BACKPACK_BUTTON);
                rows.add(Row.BACKPACK_AUTO_COLLECT);
                rows.add(Row.BOOK_COPY_BUTTON);
                // The two rows that open a page rather than change a setting, led by the
                // unconditional one so they pair on a line of their own — put TRANSLATE in the
                // lead and the pair breaks apart on the release en_us clients where it is absent.
                rows.add(Row.AI_POLICY);
                if (hasTranslateTarget) {
                    rows.add(Row.TRANSLATE);
                }
                // Last, so it never splits the pair above: without TRANSLATE it pairs with AI_POLICY
                // (both open a page), with it it sits on a line of its own.
                rows.add(Row.BOOK_LANGUAGES);
            }
            case ACCOUNT -> {
                // First, and outside the Discord block: it is about the player's own name, linked or
                // not, and must not wait on the Discord status check.
                rows.add(Row.SHOW_NAME);
                rows.add(Row.CREDITED_NAME);
                rows.add(Row.BUG_FIX_MESSAGES);
                rows.add(Row.DISCORD_ACCOUNT);
                rows.add(Row.DISCORD_STATUS);
                rows.add(Row.TWITCH_ACCOUNT);
                // Where the player's streams, photos and deaths may go: the master switch, then each platform.
                rows.add(Row.ACCOUNT_SECTION_SOCIALS);
                rows.add(Row.PUBLIC_POSTS);
                rows.add(Row.SOCIAL_PLATFORMS);
                rows.add(Row.ACCOUNT_SECTION_OWN_DISCORD);
                rows.add(Row.TRIBUTE_WEBHOOK);
            }
            case BACKUPS -> {
                // Its own tab: the block outgrew a heading on General once it had four rows and
                // a sibling mod (Dungeon Backup) owning three of them.
                rows.add(Row.BACKUPS);
                // Adjacent so the width packer pairs the two short backup rows on one line.
                rows.add(Row.BACKUPS_PER_VERSION);
                rows.add(Row.CLEAR_BACKUPS);
                // Beside the backups because that is where its second tier comes from: the card this
                // turns on is the only place a backup-only build can be kept out of a restore.
                rows.add(Row.CONFIRM_BUILD_RESTORE);
            }
            case TRAIN -> {
                // The short-captioned rows lead so they pair on one line (the two volumes, then the wind
                // effects and the chat log); the two whose captions need a full-width row follow. Packing is sequential — it will
                // not reach past a wide row to find a partner — so adjacency here is what puts them side by side.
                rows.add(Row.TRAIN_VOLUME);
                rows.add(Row.WIND_VOLUME);
                rows.add(Row.WIND_EFFECTS);
                rows.add(Row.SNAPSHOT_CHAT_LOG);
                rows.add(Row.CUSTOM_CONTENT);
                rows.add(Row.SNAPSHOT_MAX_RES);
                // Conditional (absent on a multiplayer client), so it goes LAST: a row that
                // appears and disappears re-pairs everything after it in the tab (see the class
                // javadoc), and nothing follows it here.
                if (trainSettingsWritable) {
                    rows.add(Row.CATCH_UP_BURST);
                }
                // Also conditional (perks-on worlds only), so also last, after the other one.
                if (perksOn) {
                    rows.add(Row.PERK_VIEW);
                    rows.add(Row.PERK_EFFECTS);
                    rows.add(Row.SKY_EDGE);
                    rows.add(Row.STAR_LAYOUT);
                }
            }
            case STREAM -> {
                // Titled sections: what goes out, the mic, the picture, the chat around it, then watching others.
                rows.add(Row.STREAM_SECTION_BROADCAST);
                rows.add(Row.LIVESTREAM);
                rows.add(Row.STREAM_PLATFORMS);
                rows.add(Row.STREAM_GUI);
                rows.add(Row.STREAM_CHAT);
                rows.add(Row.STREAM_NAME_TAG);
                rows.add(Row.STREAM_POPUPS_OVER_TAG);
                // Last in the section, right above the sound rows.
                rows.add(Row.STREAM_AUDIO);
                // The two sound sliders, the same pair as on vanilla's Music & Sounds screen.
                rows.add(Row.STREAM_SECTION_SOUND);
                rows.add(Row.STREAM_VOLUME);
                rows.add(Row.MIC_MIX);
                rows.add(Row.STREAM_SECTION_MIC);
                rows.add(Row.MIC_SUPPORT);
                rows.add(Row.MIC_DEVICE);
                rows.add(Row.MIC_MODE);
                rows.add(Row.MIC_HINT);
                rows.add(Row.STREAM_SECTION_PICTURE);
                rows.add(Row.STREAM_SIZE);
                rows.add(Row.STREAM_SAVE_BANDWIDTH);
                rows.add(Row.STREAM_CINEMATIC);
                rows.add(Row.STREAM_STEADY_UPLOAD);
                rows.add(Row.STREAM_PREVIEW);
                rows.add(Row.STREAM_SECTION_CHAT);
                rows.add(Row.LIVE_CHAT);
                rows.add(Row.LIVE_CHAT_TRANSLATION);
                rows.add(Row.LIVE_MOMENT_ADVANCEMENTS);
                rows.add(Row.LIVE_MOMENT_PHOTOS);
                rows.add(Row.LIVE_MOMENT_BOOKS);
                rows.add(Row.TWITCH_HINT);
                rows.add(Row.STREAM_SECTION_WATCHING);
                rows.add(Row.LIVE_FEED_VIEWING);
                rows.add(Row.WORN_TV_STREAMS);
                rows.add(Row.STREAMER_BOX_STREAMS);
                // TV stream sound and its placed-TV sub-switch: a pair, so the rows after keep their pairing.
                rows.add(Row.TV_STREAM_SOUND);
                rows.add(Row.TV_SOUND_ON_TRAIN);
                rows.add(Row.MUTED_STREAMERS);
                rows.add(Row.HEAD_VIEWER);
                rows.add(Row.HEAD_VIEWER_SIZE);
                rows.add(Row.HEAD_VIEWER_NAMES);
                rows.add(Row.HEAD_VIEWER_SIZE_STREAMING);
                // Out of the way once installed; ffmpegFirst lifts it to the top while it is missing.
                rows.add(Row.FFMPEG);
            }
            case EDITOR -> {
                rows.add(Row.SCALE_ALL);
                rows.add(Row.SCALE_WORLDSPACE);
                rows.add(Row.SCALE_HUD);
                rows.add(Row.MENU_SPACE_COMMAND);
                rows.add(Row.MENU_SPACE_TEMPLATE_BLOCKS);
                rows.add(Row.MENU_SPACE_CONTAINER_CONTENTS);
                rows.add(Row.MENU_SPACE_BLOCK_VARIANT);
            }
            case MODS -> {
                // Every switch Dungeon Train has for another mod, grouped by mod. The creative-tab and
                // Scribble groups are GROUP_LEADERS, so each starts a fresh line.
                rows.add(Row.JEI);
                rows.add(Row.TRASH_SLOT);
                rows.add(Row.TRASH_SLOT_KEYS);
                rows.add(Row.WEAPON_MASTER_KEY);
                rows.add(Row.RAGDOLL_KEY);
                // The biome mods' creative tabs (also in the editor's X menu): only in Creative,
                // the one mode with a creative inventory to change.
                if (creative) {
                    rows.add(Row.BETTER_NETHER_TABS);
                    rows.add(Row.CREATIVE_MOD_BLOCK_TABS);
                    rows.add(Row.CREATIVE_MOD_BLOCKS_IN_SEARCH);
                }
                rows.add(Row.OTHER_ADVANCEMENT_TABS);
                rows.add(Row.OTHER_ADVANCEMENT_CARDS);
                // Scribble's three book-screen extras.
                rows.add(Row.BOOK_FILE_BUTTONS);
                rows.add(Row.BOOK_INSERT_PAGE_BUTTON);
                // Last: expands into one button per installed mod with its own settings screen.
                rows.add(Row.MOD_SETTINGS);
            }
            case PERFORMANCE -> {
                // The two machine NOTICES (memory, storage) sit above the tips: they are about this
                // machine's setup, not about the client or the player, so they read as part of this
                // tab's subject.
                rows.add(Row.LOW_MEMORY_NOTICE_CHAT);
                rows.add(Row.LOW_DISK_WARNING);
                // The Live Feed's frame-rate costs, the same rows as on the Stream tab: what a
                // player who came here to stop lag would otherwise have to know to look for there.
                // Watching (decoder) and broadcasting (encoder) pair on one line; the size, the
                // pop-ups-over-name copy and the constant bitrate follow.
                rows.add(Row.LIVE_FEED_VIEWING);
                rows.add(Row.LIVESTREAM);
                rows.add(Row.STREAM_SIZE);
                rows.add(Row.STREAM_SAVE_BANDWIDTH);
                rows.add(Row.STREAM_CINEMATIC);
                rows.add(Row.STREAM_POPUPS_OVER_TAG);
                rows.add(Row.STREAM_STEADY_UPLOAD);
                // Conditional (absent on a multiplayer client), so it comes after every paired row:
                // only the perks-on row and the tips, which are not paired, follow it.
                if (trainSettingsWritable) {
                    rows.add(Row.DROP_UNTOUCHED_WORLD_GEN);
                }
                if (perksOn) {
                    rows.add(Row.FASTER_SKY);
                }
                // Conditional like the two above, and last of them: right over the tips, whose first
                // line is about Distant Horizons whenever it is installed.
                if (distantHorizons) {
                    rows.add(Row.DH_PERFORMANCE);
                }
                rows.add(Row.PERFORMANCE_TIPS);
            }
            // Only finds the rows above.
            case SEARCH -> { }
        }
        return List.copyOf(rows);
    }
}
