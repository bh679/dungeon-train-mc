package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.builder.BuilderPhotoPaths.Kind;
import games.brennan.dungeontrain.builder.relay.BuilderRelayReconcile;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The words in a build's signs, lecterns and chests must reach moderation with no world loaded. */
final class BlockTextWithoutWorldTest {

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = VanillaRegistries.createLookup();
    }

    @Test
    @DisplayName("a restore sends every line a world capture reads off the same blocks")
    void restoreMatchesTheLiveScan() {
        BlockEntity[] build = {sign(), lectern(), chest(), barrel()};
        StringBuilder live = new StringBuilder();
        for (BlockEntity be : build) CarriageTextScan.appendBlockEntity(be, live);
        assertEquals(Set.of("front one", "front styled", "back four", "Book title", "signed page",
                "named gem", "draft page"), lines(live.toString()));

        for (Kind kind : List.of(Kind.PORTAL_ROOM, Kind.BUILDING)) {
            CompoundTag template = CarriageSnapshotTemplate.toTemplateTag(snapshot(build));
            assertEquals(lines(live.toString()),
                    lines(CarriageSnapshotTemplate.textOf(BuilderRelayReconcile.snapshotForRestore(kind, template))),
                    kind.name());
        }
    }

    @Test
    @DisplayName("a named chest and the items packed inside a shulker box are read too")
    void readsNamedChestAndShulkerContents() {
        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(named(Items.STONE, "packed away"))));
        ChestBlockEntity chest = chest();
        chest.setItem(1, shulker);
        CompoundTag snapshot = snapshot(chest);
        blockTag(snapshot).putString("CustomName", "{\"text\":\"my chest\"}");

        assertEquals(Set.of("my chest", "packed away", "named gem"), lines(CarriageSnapshotTemplate.textOf(snapshot)));
    }

    @Test
    @DisplayName("a sign's filtered copy is not sent beside the words it was made from")
    void skipsFilteredCopies() throws Exception {
        assertEquals("said", scan("{front_text:{messages:['\"said\"','\"\"'],filtered_messages:['\"####\"','\"\"']}}"));
    }

    @Test
    @DisplayName("words that will not parse go out as they are; a tag of the wrong shape is no text")
    void malformed() throws Exception {
        assertEquals("not json {", scan("{back_text:{messages:['not json {']}}"));
        assertEquals("", scan("{front_text:3,back_text:{messages:7},Items:\"x\",Book:[]}"));
    }

    @Test
    @DisplayName("a build with nothing written in it has no text")
    void unwrittenBuildHasNoText() {
        SignBlockEntity blank = new SignBlockEntity(BlockPos.ZERO, Blocks.OAK_SIGN.defaultBlockState());
        ChestBlockEntity plain = new ChestBlockEntity(BlockPos.ZERO, Blocks.CHEST.defaultBlockState());
        plain.setItem(0, new ItemStack(Items.STONE));
        CompoundTag loot = snapshot(new ChestBlockEntity(BlockPos.ZERO, Blocks.CHEST.defaultBlockState()));
        blockTag(loot).putString("LootTable", "dungeontrain:carriage");

        assertEquals("", CarriageSnapshotTemplate.textOf(snapshot(blank, plain)));
        assertEquals("", CarriageSnapshotTemplate.textOf(loot));
    }

    private static String scan(String nbt) throws Exception {
        StringBuilder sb = new StringBuilder();
        CarriageTextScan.appendTag(TagParser.parseTag(nbt), sb);
        return sb.toString();
    }

    private static Set<String> lines(String text) {
        return Set.copyOf(text.lines().toList());
    }

    private static CompoundTag blockTag(CompoundTag snapshot) {
        return snapshot.getList("cells", Tag.TAG_COMPOUND).getCompound(0).getCompound("b");
    }

    /** Loaded from NBT: a sign's setters want a level. */
    private static SignBlockEntity sign() {
        SignText front = new SignText().setMessage(0, Component.literal("front one"))
                .setMessage(2, Component.literal("front ").append(Component.literal("styled").withStyle(s -> s.withBold(true))));
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:sign");
        tag.put("front_text", side(front));
        tag.put("back_text", side(new SignText().setMessage(3, Component.literal("back four"))));
        return (SignBlockEntity) BlockEntity.loadStatic(
                BlockPos.ZERO, Blocks.OAK_SIGN.defaultBlockState(), tag, registries);
    }

    private static Tag side(SignText text) {
        return SignText.DIRECT_CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), text).getOrThrow();
    }

    private static LecternBlockEntity lectern() {
        LecternBlockEntity lectern = new LecternBlockEntity(BlockPos.ZERO, Blocks.LECTERN.defaultBlockState());
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough("Book title"),
                "author", 0, List.of(Filterable.passThrough(Component.literal("signed page"))), true));
        lectern.setBook(book);
        return lectern;
    }

    private static ChestBlockEntity chest() {
        ChestBlockEntity chest = new ChestBlockEntity(BlockPos.ZERO, Blocks.CHEST.defaultBlockState());
        chest.setItem(0, new ItemStack(Items.STONE));
        chest.setItem(5, named(Items.DIAMOND, "named gem"));
        return chest;
    }

    private static BarrelBlockEntity barrel() {
        BarrelBlockEntity barrel = new BarrelBlockEntity(BlockPos.ZERO, Blocks.BARREL.defaultBlockState());
        ItemStack quill = new ItemStack(Items.WRITABLE_BOOK);
        quill.set(DataComponents.WRITABLE_BOOK_CONTENT,
                new WritableBookContent(List.of(Filterable.passThrough("draft page"))));
        barrel.setItem(3, quill);
        return barrel;
    }

    private static ItemStack named(Item item, String name) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static CompoundTag snapshot(BlockEntity... entities) {
        ListTag cells = new ListTag();
        for (BlockEntity be : entities) {
            CompoundTag cell = new CompoundTag();
            cell.put("p", new IntArrayTag(new int[]{cells.size(), 0, 0}));
            cell.put("s", NbtUtils.writeBlockState(be.getBlockState()));
            cell.put("b", be.saveWithFullMetadata(registries));
            cells.add(cell);
        }
        CompoundTag root = new CompoundTag();
        root.putInt("l", cells.size());
        root.putInt("h", 1);
        root.putInt("w", 1);
        root.put("cells", cells);
        return root;
    }
}
