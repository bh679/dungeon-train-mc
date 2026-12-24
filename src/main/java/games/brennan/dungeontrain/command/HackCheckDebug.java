package games.brennan.dungeontrain.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.LaunchFileRecord;
import games.brennan.dungeontrain.compat.DisposableCamera;
import games.brennan.dungeontrain.hack.HackReports;
import games.brennan.dungeontrain.hack.HackVerified;
import games.brennan.dungeontrain.provenance.HackCheck;
import games.brennan.dungeontrain.provenance.HackRule;
import games.brennan.dungeontrain.provenance.HackSweep;
import games.brennan.dungeontrain.provenance.HackedFlagSink;
import games.brennan.dungeontrain.provenance.HackedFlagSweep;
import games.brennan.dungeontrain.provenance.HackedItem;
import games.brennan.dungeontrain.provenance.HackedItemDetectedEvent;
import games.brennan.dungeontrain.provenance.PerkEnchantAllowance;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import org.slf4j.Logger;

import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code /dungeontrain debug hack-check}: a self-test of hacked-item detection on sample items, run
 * from RCON or chat on dev builds. It checks the rule on the 2026 god-gear set and honest perk gear,
 * drives a real anvil to show the perk allowance carries (and a hacked book is not laundered), checks
 * the enchanting table and anvil hooks are woven in, and runs the sweep's check with a throwaway flag
 * sink to see the detection event fire, inside a shulker box, a bundle in a box and the ender chest too, and checks
 * items DT has taken out of the game are hacked while kept ones, the library rooms' instant slides and the
 * disposable camera are not. It also checks which anvil jobs raise later costs ({@link AnvilCostDebug}). Every line is logged at INFO with PASS / FAIL.
 */
final class HackCheckDebug {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final AtomicBoolean LISTENING = new AtomicBoolean();
    private static final AtomicInteger EVENTS = new AtomicInteger();

    private HackCheckDebug() {}

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("hack-check")
            .requires(src -> DungeonTrain.isDevBuild())
            .executes(ctx -> run(ctx.getSource()));
    }

    private static int run(CommandSourceStack source) {
        ServerLevel level = source.getServer().overworld();
        int failures = 0;
        failures += expect(source, "Prot 120 unbreakable chestplate", hacked(godChestplate(level)), "hacked absurd");
        failures += expect(source, "Sharpness 15 sword", hacked(sword(level, Enchantments.SHARPNESS, 15)), "hacked");
        failures += expect(source, "Sharpness 5 sword", hacked(sword(level, Enchantments.SHARPNESS, 5)), "clean");
        ItemStack perkSword = sword(level, Enchantments.SHARPNESS, 9);
        PerkEnchantAllowance.write(perkSword, Map.of("minecraft:sharpness", 9), Map.of("minecraft:sharpness", 5));
        failures += expect(source, "Sharpness 9 with perk allowance", hacked(perkSword), "clean");

        ServerPlayer fake = FakePlayerFactory.getMinecraft(level);
        ItemStack laundered = anvil(fake, new ItemStack(Items.DIAMOND_SWORD), book(level, Enchantments.SHARPNESS, 9, false));
        failures += expect(source, "anvil: Sharpness 9 book (no allowance) on clean sword", hacked(laundered), "hacked");
        ItemStack carried = anvil(fake, new ItemStack(Items.DIAMOND_SWORD), book(level, Enchantments.SHARPNESS, 9, true));
        failures += expect(source, "anvil: Sharpness 9 perk book on clean sword", hacked(carried), "clean");

        failures += expect(source, "anvil hook woven", woven(AnvilMenu.class) ? "yes" : "no", "yes");
        failures += expect(source, "enchanting table hook woven", woven(EnchantmentMenu.class) ? "yes" : "no", "yes");

        failures += AnvilCostDebug.checks(source, fake, book(level, Enchantments.EFFICIENCY, 1, false));
        failures += disabledItems(source, level);
        failures += flagChecks(source, fake);
        failures += trades(source, level, perkSword);
        failures += expect(source, "mod files scanned but not noted at launch", String.join(", ", LaunchFileRecord.unnoted()), "");

        failures += sweepCheck(source, fake, godChestplate(level));
        failures += deepChecks(source, fake, level);
        send(source, "[DungeonTrain] hack-check done: failures=" + failures,
            failures == 0 ? ChatFormatting.AQUA : ChatFormatting.RED);
        return failures;
    }

    /** The sweep's check with a throwaway sink: flags once, posts one event, then leaves it alone. */
    private static int sweepCheck(CommandSourceStack source, ServerPlayer holder, ItemStack stack) {
        if (LISTENING.compareAndSet(false, true)) {
            NeoForge.EVENT_BUS.addListener(HackedItemDetectedEvent.class, e -> EVENTS.incrementAndGet());
        }
        Set<ItemStack> flagged = Collections.newSetFromMap(new IdentityHashMap<>());
        HackSweep.FlagSink sink = new HackSweep.FlagSink() {
            @Override
            public boolean isHacked(ItemStack s) {
                return flagged.contains(s);
            }

            @Override
            public Optional<String> markHacked(ItemStack s, String reason) {
                flagged.add(s);
                return Optional.of("0123456789abcdef0123456789abcdef");
            }
        };
        int before = EVENTS.get();
        HackSweep.check(sink, holder, stack);
        HackSweep.check(sink, holder, stack);
        int fired = EVENTS.get() - before;
        return expect(source, "sweep: events for one item checked twice", String.valueOf(fired), "1");
    }

    /** Items DT has taken out of the game are hacked; kept ones, BetterNether's, DT-placed slides and obelisks and the disposable camera aren't. */
    private static int disabledItems(CommandSourceStack source, ServerLevel level) {
        int failures = 0;
        failures += expect(source, "Buckler", judged("piglinproliferation:buckler"), "hacked");
        failures += expect(source, "BetterEnd Aeternium sword", judged("betterend:aeternium_sword"), "hacked");
        failures += expect(source, "BetterEnd Thallasium ingot", judged("betterend:thallasium_ingot"), "hacked");
        failures += expect(source, "BetterEnd Aeternium helmet", judged("betterend:aeternium_helmet"), "hacked");
        failures += expect(source, "BetterNether Cincinnasite sword (never flagged)", judged("betternether:cincinnasite_sword"), "clean");
        failures += expect(source, "Respawn Obelisk (obelisk rooms)", judged("betterend:respawn_obelisk"), "clean");
        failures += expect(source, "Vista mirror (once in loot)", judged("vista:mirror"), "clean");
        failures += expect(source, "Infusion Pedestal (once craftable)", judged("betterend:infusion_pedestal"), "clean");
        failures += expect(source, "BetterNether Cincinnasite ingot (kept)", judged("betternether:cincinnasite_ingot"), "clean");
        failures += expect(source, "Deeper Darker Warden helmet", judged("deeperdarker:warden_helmet"), "hacked");
        failures += expect(source, "plain instant camera", judged("exposure_polaroid:instant_camera"), "hacked");
        failures += expect(source, "BetterNether nether ruby (kept)", judged("betternether:nether_ruby"), "clean");
        failures += expect(source, "instant slide (library rooms)", judged("exposure_polaroid:instant_color_slide"), "clean");
        failures += expect(source, "disposable camera", hacked(DisposableCamera.create()), "clean");
        failures += expect(source, "Sharpness 5 Aeternium sword", swordOf(level, "betterend:aeternium_sword"), "hacked");
        return failures;
    }

    /** A flag an item no longer deserves comes off; an item nobody holds yet is its finder's own. */
    private static int flagChecks(CommandSourceStack source, ServerPlayer finder) {
        int failures = 0;
        ItemStack mirror = item("vista:mirror");
        HackedItem.markHacked(mirror, "not_in_game", finder.getUUID());
        ItemStack box = shulker(mirror.copy());
        HackedFlagSweep.recogniseDeep(mirror, finder.getUUID());
        HackedFlagSweep.recogniseDeep(box, finder.getUUID());
        failures += expect(source, "mirror flagged before: flag comes off", HackedItem.isHacked(mirror) ? "flagged" : "clean", "clean");
        failures += expect(source, "mirror flagged before, in a shulker box: flag comes off",
            HackedItem.isHacked(boxItems(box).get(0)) ? "flagged" : "clean", "clean");
        ItemStack gear = item("betterend:aeternium_sword");
        HackedItem.markHacked(gear, "not_in_game", finder.getUUID());
        HackedFlagSweep.recogniseDeep(gear, finder.getUUID());
        failures += expect(source, "Aeternium sword: flag stays", HackedItem.isHacked(gear) ? "flagged" : "clean", "flagged");

        ItemStack mine = item("betterend:thallasium_ingot");
        HackedFlagSink.INSTANCE.markHacked(mine, "not_in_game", finder.getUUID());
        ItemStack theirs = item("betterend:thallasium_ingot");
        HackedFlagSink.INSTANCE.markHacked(theirs, "not_in_game", new UUID(0, 1));
        failures += expect(source, "same item on two players", HackReports.incidentKey(mine).equals(HackReports.incidentKey(theirs))
            ? "one case" : "two cases", "two cases");
        return failures;
    }

    /** A villager buys clean, perk-made and verified gear, and refuses hacked gear, boxed gear included. */
    private static int trades(CommandSourceStack source, ServerLevel level, ItemStack perkSword) {
        int failures = 0;
        ItemStack flagged = new ItemStack(Items.DIAMOND_SWORD);
        HackedItem.markHacked(flagged, "manual");
        ItemStack verified = flagged.copy();
        HackVerified.mark(verified, 1);
        failures += trade(source, level, "clean diamond sword", new ItemStack(Items.DIAMOND_SWORD), true);
        failures += trade(source, level, "flagged diamond sword", flagged, false);
        failures += trade(source, level, "verified diamond sword", verified, true);
        failures += trade(source, level, "perk Sharpness 9 sword", perkSword, true);
        failures += trade(source, level, "Sharpness 15 sword, not flagged yet", sword(level, Enchantments.SHARPNESS, 15), false);
        failures += trade(source, level, "shulker box", new ItemStack(Items.SHULKER_BOX), true);
        failures += trade(source, level, "shulker box holding a flagged sword", shulker(flagged), false);
        failures += trade(source, level, "mirror", item("vista:mirror"), true);
        return failures;
    }

    private static int trade(CommandSourceStack source, ServerLevel level, String what, ItemStack stack, boolean buys) {
        String got = HackTradeDebug.offered(level, stack);
        boolean refused = "refused".equals(got);
        return expect(source, "villager, " + what + " (" + got + ")", refused ? "refused" : "bought", buys ? "bought" : "refused");
    }

    /** The verdict on one {@code id}, or "missing" when no such item is installed. */
    private static String judged(String id) {
        ItemStack stack = item(id);
        return stack.isEmpty() ? "missing" : hacked(stack);
    }

    private static ItemStack item(String id) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).map(ItemStack::new).orElse(ItemStack.EMPTY);
    }

    private static String swordOf(ServerLevel level, String id) {
        ItemStack stack = item(id);
        if (stack.isEmpty()) return "missing";
        stack.enchant(enchant(level, Enchantments.SHARPNESS), 5);
        return hacked(stack);
    }

    private static final String TEST_MARK = "dungeontrain_hack_check_test";

    /** A throwaway sink that marks the item's own data, so the mark survives the copies a box walk makes. */
    private static final HackSweep.FlagSink DATA_SINK = new HackSweep.FlagSink() {
        @Override
        public boolean isHacked(ItemStack s) {
            CustomData d = s.get(DataComponents.CUSTOM_DATA);
            return d != null && d.copyTag().getBoolean(TEST_MARK);
        }

        @Override
        public Optional<String> markHacked(ItemStack s, String reason) {
            CustomData.update(DataComponents.CUSTOM_DATA, s, t -> t.putBoolean(TEST_MARK, true));
            return Optional.of("0123456789abcdef0123456789abcdef");
        }
    };

    /** The sweep reaches inside containers: a shulker box, a bundle in a box, a box in the ender chest. */
    private static int deepChecks(CommandSourceStack source, ServerPlayer holder, ServerLevel level) {
        int failures = 0;
        ItemStack box = shulker(new ItemStack(Items.DIRT, 64), godChestplate(level));
        int before = EVENTS.get();
        HackSweep.checkDeep(DATA_SINK, holder, box);
        HackSweep.checkDeep(DATA_SINK, holder, box);
        failures += expect(source, "sweep: hacked item inside a shulker box flagged in the box",
            flags(boxItems(box)), "clean,hacked");
        failures += expect(source, "sweep: events for a boxed item swept twice", String.valueOf(EVENTS.get() - before), "1");

        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(sword(level, Enchantments.SHARPNESS, 15))));
        ItemStack outer = shulker(bundle);
        HackSweep.checkDeep(DATA_SINK, holder, outer);
        ItemStack inner = boxItems(outer).get(0).get(DataComponents.BUNDLE_CONTENTS).itemsCopy().iterator().next();
        failures += expect(source, "sweep: hacked item in a bundle in a shulker box", flags(List.of(inner)), "hacked");

        var echest = holder.getEnderChestInventory();
        ItemStack saved = echest.getItem(0);
        try {
            echest.setItem(0, shulker(sword(level, Enchantments.SHARPNESS, 15)));
            HackSweep.checkDeep(DATA_SINK, holder, echest.getItem(0));
            failures += expect(source, "sweep: hacked item in a shulker box in the ender chest",
                flags(boxItems(echest.getItem(0))), "hacked");
        } finally {
            echest.setItem(0, saved);
        }

        ItemStack clean = shulker(new ItemStack(Items.DIAMOND_SWORD));
        ItemContainerContents was = clean.get(DataComponents.CONTAINER);
        HackSweep.checkDeep(DATA_SINK, holder, clean);
        failures += expect(source, "sweep: clean shulker box left as it was",
            was == clean.get(DataComponents.CONTAINER) ? "untouched" : "rewritten", "untouched");
        return failures;
    }

    private static ItemStack shulker(ItemStack... items) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(items)));
        return box;
    }

    private static List<ItemStack> boxItems(ItemStack box) {
        List<ItemStack> out = new java.util.ArrayList<>();
        box.get(DataComponents.CONTAINER).nonEmptyItemsCopy().forEach(out::add);
        return out;
    }

    private static String flags(List<ItemStack> items) {
        return String.join(",", items.stream().map(i -> DATA_SINK.isHacked(i) ? "hacked" : "clean").toList());
    }

    private static String hacked(ItemStack stack) {
        Optional<HackRule.Verdict> v = HackCheck.verdict(stack);
        if (v.isEmpty()) return "clean";
        return v.get().absurd() ? "hacked absurd" : "hacked";
    }

    private static boolean woven(Class<?> menu) {
        return Arrays.stream(menu.getDeclaredMethods()).anyMatch(m -> m.getName().contains("stampPerkAllowance"));
    }

    private static ItemStack anvil(ServerPlayer player, ItemStack left, ItemStack right) {
        AnvilMenu menu = new AnvilMenu(0, player.getInventory());
        menu.getSlot(0).set(left);
        menu.getSlot(1).set(right);
        menu.createResult();
        return menu.getSlot(2).getItem().copy();
    }

    private static Holder<Enchantment> enchant(ServerLevel level, ResourceKey<Enchantment> key) {
        return level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(key);
    }

    private static ItemStack sword(ServerLevel level, ResourceKey<Enchantment> key, int lvl) {
        ItemStack stack = new ItemStack(Items.NETHERITE_SWORD);
        stack.enchant(enchant(level, key), lvl);
        return stack;
    }

    private static ItemStack godChestplate(ServerLevel level) {
        ItemStack stack = new ItemStack(Items.NETHERITE_CHESTPLATE);
        stack.enchant(enchant(level, Enchantments.PROTECTION), 120);
        stack.set(DataComponents.UNBREAKABLE, new Unbreakable(true));
        return stack;
    }

    private static ItemStack book(ServerLevel level, ResourceKey<Enchantment> key, int lvl, boolean perkMade) {
        ItemStack stack = new ItemStack(Items.ENCHANTED_BOOK);
        ItemEnchantments.Mutable stored = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        stored.set(enchant(level, key), lvl);
        stack.set(DataComponents.STORED_ENCHANTMENTS, stored.toImmutable());
        if (perkMade) {
            String id = key.location().toString();
            PerkEnchantAllowance.write(stack, Map.of(id, lvl), Map.of(id, 5));
        }
        return stack;
    }

    static int expect(CommandSourceStack source, String what, String got, String want) {
        boolean ok = want.equals(got);
        send(source, "[DungeonTrain] hack-check " + (ok ? "PASS" : "FAIL") + " " + what + ": " + got
            + (ok ? "" : " (want " + want + ")"), ok ? ChatFormatting.GREEN : ChatFormatting.RED);
        return ok ? 0 : 1;
    }

    private static void send(CommandSourceStack source, String line, ChatFormatting colour) {
        LOGGER.info(line);
        source.sendSuccess(() -> Component.literal(line).withStyle(colour), false);
    }
}
