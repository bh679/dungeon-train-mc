package games.brennan.dungeontrain.client;

import games.brennan.dungeonperks.perks.registry.PerkItems;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.SettingsRowList.Icon;
import games.brennan.dungeontrain.registry.ModItems;
import games.brennan.dungeontrain.client.social.SocialPlatform;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * The icon each row of {@link DungeonTrainClientOptionsScreen} wears, so a tab can be scanned by
 * picture before it is read.
 *
 * <p>Every one is a vanilla item, a vanilla GUI sprite or a sprite the mod already ships — nothing
 * new to draw, and the same two draw paths ({@code renderItem} / {@code blitSprite}) the X menu and
 * the pause-menu icon row already use. The choices are the obvious object for each setting (a book
 * for the book line, a bundle for the backpack button, a minecart for the train's catch-up), and any
 * of them can be swapped here without touching the screen.</p>
 *
 * <p>Kept apart from {@link ClientOptionsTab} on purpose: that enum stays free of Minecraft types so
 * its row lists can be tested headlessly.</p>
 */
@OnlyIn(Dist.CLIENT)
final class ClientOptionsIcons {

    // Vanilla GUI sprites and their natural sizes (they are not all 16px).
    private static final Icon NEWS = Icon.sprite(ResourceLocation.withDefaultNamespace("icon/news"), 14);
    private static final Icon LANGUAGE = Icon.sprite(ResourceLocation.withDefaultNamespace("icon/language"), 15);
    private static final Icon ACCESSIBILITY = Icon.sprite(ResourceLocation.withDefaultNamespace("icon/accessibility"), 15);
    private static final Icon SEARCH = Icon.sprite(ResourceLocation.withDefaultNamespace("icon/search"), 12);
    private static final Icon FREE_PLAY = Icon.sprite(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "icon/free_play"), 16);
    private static final Icon FILTER = Icon.sprite(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "icon/filter"), 16);

    /** The Discord link row on the Account tab. */
    static final Icon DISCORD_LINK = Icon.sprite(ResourceLocation.withDefaultNamespace("icon/invite"), 14);
    /** The master "all pings" switch and each kind of ping. */
    static final Icon PING = Icon.item(Items.BELL);
    /** The Twitch link row and its two opt-ins on the Account tab. */
    static final Icon TWITCH = Icon.item(Items.PURPLE_DYE);
    /** How a donation is announced. */
    static final Icon DONATION = Icon.item(Items.EMERALD);
    /** Whether the announcement tags the player's Discord. */
    static final Icon DONATION_TAG = Icon.item(Items.NAME_TAG);

    private ClientOptionsIcons() {}

    /** The icon for one row. Rows the screen expands into several ({@code DISCORD_ACCOUNT}, {@code PERFORMANCE_TIPS}) have none. */
    static Icon of(ClientOptionsTab.Row row) {
        return switch (row) {
            case DIFFICULTY -> Icon.item(Items.IRON_SWORD);
            case CONTENT_MODE -> Icon.item(Items.CAKE);
            case DEV_CHAT -> Icon.item(Items.WRITABLE_BOOK);
            case PUBLIC_POSTS -> Icon.item(Items.PAINTING);
            case SHOW_NAME -> Icon.item(Items.NAME_TAG);
            case CREDITED_NAME -> Icon.item(Items.WRITABLE_BOOK);
            case BUG_FIX_MESSAGES -> Icon.item(Items.BELL);
            case POLITICAL_FILTER -> Icon.item(Items.BARRIER);
            case BOOK_AUTHOR_CHAT -> Icon.item(Items.BOOK);
            case PROTECT_OWN_PETS -> Icon.item(Items.BONE);
            case TRAIN_CRAWL -> Icon.item(Items.OAK_TRAPDOOR);
            case SHARE_TRIBUTE_ROOM -> Icon.item(Items.PLAYER_HEAD);
            case CONFIRM_COUNTDOWNS -> Icon.item(Items.LEATHER_BOOTS);
            case UPDATE_NOTICE_CHAT -> NEWS;
            case LOADING_CHANGELOG, LOADING_TEXT_SPEED -> NEWS;
            case EVENT_REMINDERS -> Icon.item(Items.BELL);
            case LOW_MEMORY_NOTICE_CHAT -> Icon.item(Items.REDSTONE);
            case LOW_DISK_WARNING -> Icon.item(Items.CHEST);
            case OTHER_ADVANCEMENT_TABS -> Icon.item(Items.EXPERIENCE_BOTTLE);
            case OTHER_ADVANCEMENT_CARDS -> Icon.item(Items.PAPER);
            case MENU_BACKDROP -> Icon.item(Items.ITEM_FRAME);
            case CINEMATIC_HOTKEY -> Icon.item(Items.SPYGLASS);
            case DEATH_RECORDING -> Icon.item(Items.SKELETON_SKULL);
            case DEV_HUD -> Icon.item(Items.CLOCK);
            case BACKPACK_BUTTON -> Icon.item(games.brennan.ediblebackpacks.registry.ModItems.EDIBLE_BACKPACK.get());
            case BACKPACK_AUTO_COLLECT -> Icon.item(Items.HOPPER);
            case BOOK_FILE_BUTTONS -> Icon.item(Items.KNOWLEDGE_BOOK);
            case BOOK_INSERT_PAGE_BUTTON -> Icon.item(Items.PAPER);
            case BOOK_COPY_BUTTON -> Icon.item(Items.WRITABLE_BOOK);
            case AI_POLICY -> Icon.item(Items.PAPER); // the same paper AiPolicyIconButton carries
            case TRANSLATE -> LANGUAGE;
            case BOOK_LANGUAGES -> Icon.item(Items.BOOKSHELF);

            case BACKUPS -> Icon.item(Items.CHEST);
            case BACKUPS_PER_VERSION -> Icon.item(Items.HOPPER);
            case CLEAR_BACKUPS -> Icon.item(Items.LAVA_BUCKET);
            case CONFIRM_BUILD_RESTORE -> Icon.item(Items.WRITABLE_BOOK);

            case TRAIN_VOLUME -> Icon.item(Items.NOTE_BLOCK);
            case WIND_VOLUME -> Icon.item(Items.FEATHER);
            case WIND_EFFECTS -> Icon.item(Items.WIND_CHARGE);
            case CUSTOM_CONTENT -> FREE_PLAY;
            case SNAPSHOT_MAX_RES -> Icon.item(Items.PAINTING);
            case SNAPSHOT_CHAT_LOG -> Icon.item(Items.PAPER);
            case CATCH_UP_BURST -> Icon.item(Items.MINECART);
            case DROP_UNTOUCHED_WORLD_GEN -> Icon.item(Items.GRASS_BLOCK);
            case STAR_LAYOUT -> Icon.item(Items.NETHER_STAR);
            case FASTER_SKY -> Icon.item(Items.SUGAR);
            case DH_PERFORMANCE -> Icon.item(Items.SPYGLASS);
            case SKY_EDGE -> Icon.item(Items.WHITE_STAINED_GLASS_PANE);
            case PERK_VIEW -> Icon.item(PerkItems.CELESTIAL_BITE.get());
            case PERK_EFFECTS -> Icon.item(PerkItems.COSMIC_APPLE.get());

            case LIVESTREAM -> Icon.item(ModItems.LIVE_HEADPIECE.get());
            case STREAM_PLATFORMS -> new SocialPlatformRow.Mark(SocialPlatform.TWITCH);
            case FFMPEG -> Icon.item(Items.HOPPER);
            case STREAM_GUI -> Icon.item(Items.ITEM_FRAME);
            case STREAM_CHAT -> Icon.item(Items.OAK_SIGN);
            case STREAM_AUDIO -> Icon.item(Items.JUKEBOX);
            case MIC_SUPPORT -> Icon.item(Items.LIGHTNING_ROD);
            case MIC_DEVICE -> Icon.item(Items.NOTE_BLOCK);
            case STREAM_VOLUME -> Icon.item(Items.MUSIC_DISC_13);
            case MIC_MIX -> Icon.item(Items.GOAT_HORN);
            case MIC_MODE -> Icon.item(Items.STONE_BUTTON);
            case MIC_HINT -> Icon.item(Items.TRIPWIRE_HOOK);
            case STREAM_NAME_TAG -> Icon.item(Items.NAME_TAG);
            case STREAM_POPUPS_OVER_TAG -> Icon.item(Items.KNOWLEDGE_BOOK);
            case LIVE_CHAT -> Icon.item(Items.BELL);
            case LIVE_CHAT_TRANSLATION -> Icon.item(Items.BOOK);
            case LIVE_MOMENT_ADVANCEMENTS -> Icon.item(Items.GOLDEN_APPLE);
            case LIVE_MOMENT_PHOTOS -> Icon.item(Items.PAINTING);
            case LIVE_MOMENT_BOOKS -> Icon.item(Items.WRITABLE_BOOK);
            case TWITCH_HINT -> TWITCH;
            case LIVE_FEED_VIEWING -> Icon.item(Items.ENDER_EYE);
            case WORN_TV_STREAMS -> Icon.item(Items.SPYGLASS);
            case STREAMER_BOX_STREAMS -> Icon.item(Items.ITEM_FRAME);
            case TV_STREAM_SOUND -> Icon.item(Items.JUKEBOX);
            case TV_SOUND_ON_TRAIN -> Icon.item(Items.RAIL);
            case MUTED_STREAMERS -> Icon.item(Items.NOTE_BLOCK);
            case STREAM_SIZE -> Icon.item(Items.MAP);
            case STREAM_SAVE_BANDWIDTH -> Icon.item(Items.PISTON);
            case STREAM_CINEMATIC -> Icon.item(Items.SPYGLASS);
            case STREAM_STEADY_UPLOAD -> Icon.item(Items.REPEATER);
            case STREAM_PREVIEW -> Icon.item(Items.GLOW_ITEM_FRAME);
            case HEAD_VIEWER -> Icon.item(Items.PLAYER_HEAD);
            case HEAD_VIEWER_SIZE -> Icon.item(Items.GLASS);
            case HEAD_VIEWER_NAMES -> Icon.item(Items.NAME_TAG);
            case HEAD_VIEWER_SIZE_STREAMING -> Icon.item(Items.TINTED_GLASS);
            // Section titles are drawn as captions; they have no icon.
            case STREAM_SECTION_BROADCAST, STREAM_SECTION_SOUND, STREAM_SECTION_MIC, STREAM_SECTION_PICTURE, STREAM_SECTION_CHAT,
                 STREAM_SECTION_WATCHING, ACCOUNT_SECTION_SOCIALS, ACCOUNT_SECTION_OWN_DISCORD -> throw new IllegalArgumentException(row + " is a heading");

            case SCALE_ALL -> ACCESSIBILITY;
            case SCALE_WORLDSPACE -> Icon.item(Items.FILLED_MAP);
            case SCALE_HUD -> Icon.item(Items.COMPASS);
            case MENU_SPACE_COMMAND -> Icon.item(Items.LECTERN);
            case MENU_SPACE_TEMPLATE_BLOCKS -> Icon.item(Items.BOOKSHELF);
            case MENU_SPACE_CONTAINER_CONTENTS -> Icon.item(Items.ENDER_CHEST);
            case MENU_SPACE_BLOCK_VARIANT -> Icon.item(Items.CRAFTING_TABLE);
            case BETTER_NETHER_TABS, CREATIVE_MOD_BLOCK_TABS -> FILTER;
            case CREATIVE_MOD_BLOCKS_IN_SEARCH -> SEARCH;
            // JEI is a recipe book.
            case TRASH_SLOT -> Icon.item(Items.CAULDRON);
            case TRASH_SLOT_KEYS -> Icon.item(Items.BARRIER);
            case WEAPON_MASTER_KEY -> Icon.item(Items.IRON_SWORD);
            case RAGDOLL_KEY -> Icon.item(Items.ARMOR_STAND);
            case JEI -> Icon.item(Items.KNOWLEDGE_BOOK);

            case DISCORD_STATUS -> DISCORD_LINK;
            // Tributes are paid in emeralds.
            case TRIBUTE_WEBHOOK -> Icon.item(Items.EMERALD);

            case DISCORD_ACCOUNT, TWITCH_ACCOUNT, SOCIAL_PLATFORMS, PERFORMANCE_TIPS, MOD_SETTINGS ->
                    throw new IllegalArgumentException(row + " is expanded into several rows and has no icon of its own");
        };
    }
}
