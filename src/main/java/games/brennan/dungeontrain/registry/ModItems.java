package games.brennan.dungeontrain.registry;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.photo.WornPhotographItem;
import games.brennan.dungeontrain.compat.vista.LiveBroadcastSource;
import games.brennan.dungeontrain.item.KnockbackSlimeItem;
import games.brennan.dungeontrain.item.LiveCassetteItem;
import games.brennan.dungeontrain.item.LiveHeadpieceItem;
import games.brennan.dungeontrain.item.VariantClipboardItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.mehvahdjukaar.vista.VistaMod;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Mod-side item registry. Wires up custom items via the mod-event bus during
 * construction.
 *
 * <p>Currently registers only {@link VariantClipboardItem}, the per-cell
 * variant snippet produced by the block-variant menu's Copy button. Prefab
 * tab entries are vanilla {@code BlockItem} stacks with discriminator NBT
 * (see {@link games.brennan.dungeontrain.event.PrefabUseHandler}) — no
 * mod-side item needed for those.</p>
 *
 * <p>The variant clipboard is hooked into the Creative inventory's
 * TOOLS_AND_UTILITIES tab via {@link BuildCreativeModeTabContentsEvent} so
 * authors can grab a blank clipboard for testing.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ModItems {

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(DungeonTrain.MOD_ID);

    public static final DeferredItem<Item> VARIANT_CLIPBOARD = ITEMS.register(
        "variant_clipboard",
        () -> new VariantClipboardItem(new Item.Properties().stacksTo(1))
    );

    /**
     * Editor-only placeholder. Never appears in survival inventories — at
     * chest spawn time {@code ContainerContentsRoller.rollItemStack}
     * intercepts entries with this item id and substitutes a stamped vanilla
     * {@code WRITTEN_BOOK} rolled from
     * {@link games.brennan.dungeontrain.narrative.RandomBookRegistry}.
     */
    public static final DeferredItem<Item> RANDOM_BOOK = ITEMS.register(
        "random_book",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    /**
     * Editor-only placeholder, sibling to {@link #RANDOM_BOOK}. Never appears
     * in survival inventories — at chest spawn time {@code
     * ContainerContentsRoller.rollItemStack} intercepts entries with this item
     * id and substitutes a written book drawn <b>exclusively from
     * player-written community books</b>
     * ({@link games.brennan.dungeontrain.narrative.SharedBookPool}). When the
     * shared pool is disabled/empty/offline it falls back to a hardcoded local
     * book from
     * {@link games.brennan.dungeontrain.narrative.RandomBookRegistry} so the
     * slot is never wasted.
     */
    /**
     * Edible loot finds, three tiers of active perk points for this life
     * ({@link games.brennan.dungeontrain.item.CosmicAppleItem}); deeper carriages hold the rarer ones
     * ({@link games.brennan.dungeontrain.perks.CosmicAppleDrops}).
     */
    public static final DeferredItem<Item> COSMIC_APPLE = ITEMS.register(
        "cosmic_apple",
        () -> new games.brennan.dungeontrain.item.CosmicAppleItem(new Item.Properties().stacksTo(8), 1)
    );
    public static final DeferredItem<Item> CELESTIAL_BITE = ITEMS.register(
        "celestial_bite",
        () -> new games.brennan.dungeontrain.item.CosmicAppleItem(
            new Item.Properties().stacksTo(8).rarity(Rarity.RARE), 5)
    );
    public static final DeferredItem<Item> VIOLET_CORE = ITEMS.register(
        "violet_core",
        () -> new games.brennan.dungeontrain.item.CosmicAppleItem(
            new Item.Properties().stacksTo(8).rarity(Rarity.EPIC), 10)
    );

    public static final DeferredItem<Item> RANDOM_PLAYERBOOK = ITEMS.register(
        "random_playerbook",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    /**
     * Editor-only placeholder for a community photo. Substituted at chest spawn time for an
     * Exposure photograph taken by another player (see {@code compat.photo.SharedPhotos#rollFound});
     * the slot rolls empty when no approved photo is available.
     */
    /**
     * The Live Feed broadcast headpiece — wear it to take over the single live stream; it burns
     * away on equip (see {@code event.LiveFeedEvents}, {@code item.LiveHeadpieceItem}).
     */
    public static final DeferredItem<Item> LIVE_HEADPIECE = ITEMS.register(
        "live_headpiece",
        () -> new LiveHeadpieceItem(new Item.Properties().stacksTo(1).rarity(Rarity.RARE))
    );

    /**
     * A Vista cassette already tuned to the Live Feed ({@code item.LiveCassetteItem}): its default
     * {@code vista:linked_feed} component is the feed id, so any TV it goes into shows the stream.
     * Only a TV ever holds one ({@code mixin.vista.TVBlockMixin} auto-tune); it is never a player's
     * item — see {@code event.UnobtainableLiveItems}.
     */
    public static final DeferredItem<Item> LIVE_CASSETTE = ITEMS.register(
        "live_cassette",
        () -> new LiveCassetteItem(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)
            .component(VistaMod.LINKED_FEED_COMPONENT.get(), LiveBroadcastSource.MAIN_FEED_UUID))
    );

    /**
     * The same cassette tuned to the Live Feed's second stream (the Two Streams reward): a TV holding it
     * shows the second player who is live, or the first stream while there is no second. A right-click on
     * a TV cycles off / Stream 1 / Stream 2 ({@code mixin.vista.TVBlockMixin}). Never a player's item either.
     */
    /** The cassette a tribute room's TV is tuned with; never a player's item. */
    public static final DeferredItem<Item> TRIBUTE_CASSETTE = ITEMS.register(
        "tribute_cassette",
        () -> new games.brennan.dungeontrain.item.TributeTvCassetteItem(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)
            .component(VistaMod.LINKED_FEED_COMPONENT.get(), games.brennan.dungeontrain.compat.vista.TributeTvBroadcast.FEED_UUID))
    );

    public static final DeferredItem<Item> LIVE_CASSETTE_2 = ITEMS.register(
        "live_cassette_2",
        () -> new LiveCassetteItem(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)
            .component(VistaMod.LINKED_FEED_COMPONENT.get(), LiveBroadcastSource.SECOND_FEED_UUID), true)
    );

    /**
     * Editor-only placeholder: at chest spawn time {@code ContainerContentsRoller.rollItemStack}
     * rolls it into a {@link #LIVE_HEADPIECE} a few times per thousand and a player book otherwise,
     * so a slot that names it is never empty. Not in any creative tab, and never a player's item —
     * see {@code event.UnobtainableLiveItems}.
     */
    public static final DeferredItem<Item> RANDOM_LIVE_HEADPIECE = ITEMS.register(
        "random_live_headpiece",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    public static final DeferredItem<Item> RANDOM_PLAYERPHOTO = ITEMS.register(
        "random_playerphoto",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    /**
     * Editor-only placeholder for someone else's photo album. Substituted at chest spawn time for a
     * read-only album another player filled (see {@code compat.photo.album.FoundAlbums#rollFound}),
     * which burns once it has been looked through; with none to hand out, the slot holds the finder's
     * own album ({@link #YOUR_PHOTOALBUM}) instead.
     */
    public static final DeferredItem<Item> RANDOM_PLAYERPHOTOALBUM = ITEMS.register(
        "random_playerphotoalbum",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    /**
     * The finder's own photo album. Stays as this item in the chest and becomes the holder's album
     * — the one album they have, same pages everywhere — the moment it is taken in hand (see
     * {@code compat.photo.album.PlayerAlbums#onEquipmentChange}).
     */
    public static final DeferredItem<Item> YOUR_PHOTOALBUM = ITEMS.register(
        "your_photoalbum",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    /**
     * What {@link #RANDOM_PLAYERPHOTO} becomes: Exposure's photograph, on paper that wears as the
     * photo's views run out ({@link games.brennan.dungeontrain.compat.photo.WornPhotographItem}).
     */
    public static final DeferredItem<Item> FOUND_PHOTOGRAPH = ITEMS.register(
        "found_photograph",
        () -> new WornPhotographItem(new Item.Properties().stacksTo(1))
    );

    /**
     * Editor-only placeholder, third sibling to {@link #RANDOM_BOOK} and
     * {@link #RANDOM_PLAYERBOOK}. Substituted at chest spawn time for a
     * LEADERBOARD book — a ranked list of the top players in one category,
     * fetched from the relay
     * ({@link games.brennan.dungeontrain.narrative.LeaderboardPool}).
     *
     * <p>Placing this deliberately in the editor is the way to guarantee one;
     * in ordinary loot they also turn up as a share of
     * {@link #RANDOM_BOOK} rolls, which is what makes them feel like one of
     * the random books rather than a separate find. Either way the actual
     * board is chosen when a player first holds the stack — see
     * {@link games.brennan.dungeontrain.narrative.LeaderboardBookPendingTag}.
     * With no relay, the slot keeps the ordinary random book it baked as a
     * fallback, so it is never wasted.</p>
     */
    public static final DeferredItem<Item> RANDOM_LEADERBOARD_BOOK = ITEMS.register(
        "random_leaderboard_book",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    /**
     * Editor-only placeholder, sibling to {@link #RANDOM_LEADERBOARD_BOOK}. Substituted at chest
     * spawn time for a FAULTHURST STAT BOOK — a one-page note, signed by the mod's watching
     * narrator, naming one real number from the reader's current run
     * ({@link games.brennan.dungeontrain.narrative.RunStatBookFactory}).
     *
     * <p>Placing this deliberately in the editor guarantees one; in ordinary loot they also turn up
     * as a share of {@link #RANDOM_BOOK} rolls, which is what makes them feel like one of the random
     * books rather than a separate find.</p>
     *
     * <p>Unlike the leaderboard book this needs nothing fetched — the run it reports on is always
     * there — so the container bakes a real, readable, signed note immediately. What it cannot know
     * is the READER, so the number is filled in when the book first reaches a hand and kept current
     * until it is opened; see
     * {@link games.brennan.dungeontrain.narrative.RunStatBookTag}.</p>
     */
    public static final DeferredItem<Item> RANDOM_STAT_BOOK = ITEMS.register(
        "random_stat_book",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    /**
     * Editor-only placeholder for "a random potion of any kind". Substituted at chest spawn
     * time by {@code ContainerContentsRoller.bakeRandomPotion} for a real drinkable / splash /
     * lingering bottle drawn from the shared potion tier table. The entry's
     * {@code scaleWithDistance} toggle decides whether the tier follows carriages travelled or
     * the pick is flat across every tier. Stacks normally so an entry's count spawns that many.
     *
     * <p>These three placeholders are the ONLY way loot randomises a potion. A plain
     * {@code minecraft:potion} entry (drinkable / splash / lingering) spawns exactly the potion
     * it stores — a Water Bottle stays a Water Bottle, an Awkward Potion stays awkward, and an
     * entry with no stored potion is vanilla's "Uncraftable Potion".</p>
     */
    public static final DeferredItem<Item> RANDOM_POTION = ITEMS.register(
        "random_potion",
        () -> new Item(new Item.Properties())
    );

    /** Beneficial-only sibling of {@link #RANDOM_POTION}, drawn from the good-potion tier table. */
    public static final DeferredItem<Item> RANDOM_GOOD_POTION = ITEMS.register(
        "random_good_potion",
        () -> new Item(new Item.Properties())
    );

    /** Harmful twin of {@link #RANDOM_GOOD_POTION}, drawn from the bad-potion tier table. */
    public static final DeferredItem<Item> RANDOM_BAD_POTION = ITEMS.register(
        "random_bad_potion",
        () -> new Item(new Item.Properties())
    );

    /**
     * Editor-only placeholder for "any pottery sherd". Substituted at chest spawn time by
     * {@code editor.RandomVariantLoot#bakeSherd} for a real sherd from the
     * {@code minecraft:decorated_pot_sherds} tag; the entry's count is kept.
     */
    public static final DeferredItem<Item> RANDOM_POTTERY_SHERD = ITEMS.register(
        "random_pottery_sherd",
        () -> new Item(new Item.Properties())
    );

    /**
     * Editor-only placeholder for "a goat horn of any sound". Substituted at chest spawn time by
     * {@code editor.RandomVariantLoot#bakeGoatHorn} for a goat horn with a random instrument from
     * the {@code minecraft:goat_horns} tag.
     */
    public static final DeferredItem<Item> RANDOM_GOAT_HORN = ITEMS.register(
        "random_goat_horn",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    /**
     * Loot placeholder for "a random Dungeon Totem". Substituted at chest spawn time by
     * {@code ContainerContentsRoller} for one totem drawn from {@code editor.RandomTotemTable}'s
     * weights; each totem in a multi-count roll is picked on its own. DT's loot carries this wherever
     * it used to carry the vanilla Totem of Undying, except ominous vaults, which keep the vanilla one.
     * Falls back to the vanilla totem when no Dungeon Totem is registered.
     */
    public static final DeferredItem<Item> RANDOM_TOTEM = ITEMS.register(
        "random_totem",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    /**
     * The loot-facing book, and the only one of these five that ordinary loot tables place: a
     * coin-flip between the two above. Half the time the slot becomes a tall
     * {@link #RANDOM_LEADERBOARD_BOOK} — a ranked board of the whole server — and half the time a
     * one-page {@link #RANDOM_STAT_BOOK}, Faulthurst's note about the reader's own current run.
     *
     * <p>Two shapes of the same idea: here is a number about you, and here is what it means. Shipping
     * them as ONE loot entry is what makes a chest able to offer either without the loot tables
     * having to carry both and halve each one's weight — and it is why a player never learns which
     * kind a given chest holds until they open it.</p>
     *
     * <p>The flip is deterministic on the same seed inputs as every other roll, so a chest at a given
     * world seed always makes the same choice. When the leaderboard side cannot be baked (it needs a
     * carrier book from the local random-book pool) the slot falls back to the stat note rather than
     * going to waste — see {@code ContainerContentsRoller.bakeStatsBook}.</p>
     *
     * <p>The two siblings stay registered: placing one of THEM in the editor is how an author
     * guarantees a specific kind, where this one deliberately refuses to promise.</p>
     */
    public static final DeferredItem<Item> STATS_BOOK = ITEMS.register(
        "stats_book",
        () -> new Item(new Item.Properties().stacksTo(1))
    );

    /**
     * Single-use slimeball that hits like Knockback X and is spent on the hit
     * ({@link KnockbackSlimeItem}). Found in the slimes carriage's loot ({@code prefabs/loot/slimes.json}); no recipe.
     */
    /**
     * The key to a green vault ({@code block.VaultGreen}), the third vault type beside vanilla's trial
     * and ominous ones. A vault's key is its config's {@code key_item}, so vanilla checks and takes
     * this one like any other; {@code editor.VaultLoot#GREEN_KEY} names it.
     */
    public static final DeferredItem<Item> DUNGEON_TRIAL_KEY = ITEMS.register(
        "dungeon_trial_key",
        () -> new Item(new Item.Properties().rarity(Rarity.UNCOMMON))
    );

    /**
     * The key to a tribute vault ({@code block.VaultTribute}): the vault opens without one, and pays twice
     * as much with it ({@code tribute.TributeVaultPayout}). {@code editor.VaultLoot#TRIBUTE_KEY} names it.
     */
    public static final DeferredItem<Item> TRIBUTE_KEY = ITEMS.register(
        "tribute_key",
        () -> new Item(new Item.Properties().rarity(Rarity.UNCOMMON))
    );

    public static final DeferredItem<Item> KNOCKBACK_SLIME = ITEMS.register(
        "knockback_slime",
        () -> new KnockbackSlimeItem(new Item.Properties().stacksTo(16).rarity(Rarity.UNCOMMON))
    );

    /**
     * A Piglin Brute that spawns holding Piglin Proliferation's Buckler (golden axe in the main hand, as
     * vanilla), so its charge attack runs. Ordinary brute eggs spawn without one
     * ({@link games.brennan.dungeontrain.event.BruteBucklerSpawnRule}); this egg's {@code ENTITY_DATA} is
     * applied after that rule, and the editor captures it into a carriage cell as the mob's NBT
     * ({@link games.brennan.dungeontrain.editor.SpawnEggMobNbt}). Creative/editor only.
     */
    public static final DeferredItem<Item> BUCKLER_PIGLIN_BRUTE_SPAWN_EGG = ITEMS.register(
        "buckler_piglin_brute_spawn_egg",
        () -> new DeferredSpawnEggItem(() -> EntityType.PIGLIN_BRUTE, 0x592A10, 0xC9A46A,
            new Item.Properties().component(DataComponents.ENTITY_DATA, CustomData.of(bucklerBruteNbt())))
    );

    /**
     * The Riding Trader (consignment trader) spawn egg. A trader spawned from it rolls its own name and
     * coat from its UUID, like one seated by the train. Shown in the vanilla Spawn Eggs tab.
     */
    public static final DeferredItem<Item> RIDING_TRADER_SPAWN_EGG = ITEMS.register(
        "riding_trader_spawn_egg",
        () -> new DeferredSpawnEggItem(ModEntities.BROKER, 0x2E2340, 0xD8C07A, new Item.Properties())
    );

    /** The Archive Bot spawn egg: how editors place one (bots never spawn on their own). */
    public static final DeferredItem<Item> ARCHIVE_BOT_SPAWN_EGG = ITEMS.register(
        "archive_bot_spawn_egg",
        () -> new DeferredSpawnEggItem(ModEntities.ARCHIVE_BOT, 0xD9CDB0, 0x3F6B4A, new Item.Properties())
    );

    private static CompoundTag bucklerBruteNbt() {
        CompoundTag nbt = new CompoundTag();
        nbt.putString("id", "minecraft:piglin_brute");
        ListTag hands = new ListTag();
        hands.add(itemNbt("minecraft:golden_axe"));
        hands.add(itemNbt("piglinproliferation:buckler"));
        nbt.put("HandItems", hands);
        // The Buckler is mob-only (DisabledModContent#MOB_ONLY_ITEMS): the axe drops as vanilla, the Buckler never.
        ListTag dropChances = new ListTag();
        dropChances.add(FloatTag.valueOf(0.085F));
        dropChances.add(FloatTag.valueOf(0.0F));
        nbt.put("HandDropChances", dropChances);
        return nbt;
    }

    private static CompoundTag itemNbt(String id) {
        CompoundTag item = new CompoundTag();
        item.putString("id", id);
        item.putInt("count", 1);
        return item;
    }

    private ModItems() {}

    /** Call from the mod constructor to attach the {@link DeferredRegister} to the mod-event bus. */
    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
    }

    /**
     * Add the variant clipboard to the Creative inventory's TOOLS_AND_UTILITIES
     * tab. The narrative-side {@link #RANDOM_BOOK} placeholder lives in the
     * mod's own NARRATIVE tab (see {@link ModCreativeTabs#NARRATIVE}), not
     * here — narrative authoring deserves its own grouping rather than being
     * mixed in with editor tools.
     */
    @SubscribeEvent
    public static void onBuildCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(VARIANT_CLIPBOARD.get());
        } else if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            event.accept(DUNGEON_TRIAL_KEY.get());
        } else if (event.getTabKey() == CreativeModeTabs.COMBAT) {
            event.accept(KNOCKBACK_SLIME.get());
        } else if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(BUCKLER_PIGLIN_BRUTE_SPAWN_EGG.get());
            event.accept(RIDING_TRADER_SPAWN_EGG.get());
            event.accept(ARCHIVE_BOT_SPAWN_EGG.get());
        }
    }
}
