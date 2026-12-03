package games.brennan.dungeontrain.command;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.market.MarketEscrows;
import games.brennan.dungeontrain.market.MarketPlayerData;
import games.brennan.dungeontrain.market.MarketResult;
import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.trader.consign.EmeraldPrice;
import games.brennan.dungeontrain.market.MarketWire;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * {@code /dungeontrain debug market …}: drives every consignment market flow without the trader or
 * his screens (dev testing only; replies are developer text, not player text). Each answer is also
 * logged at INFO for RCON-driven runs.
 *
 * <pre>
 *   status                      ledger, escrows, delivered tokens
 *   quote                       the cut for the held item
 *   sell-ask &lt;emeralds&gt; &lt;open&gt;  list the held item for that many emeralds (open = quote's open)
 *   sell-book &lt;open&gt; &lt;text&gt;     list the held item with written terms
 *   browse [page]   box   collect
 *   listing &lt;id&gt;   buy &lt;id&gt;   offer &lt;id&gt; (held item)   cancel &lt;id&gt;
 *   visit open|close   accept &lt;offerId&gt;   reject &lt;offerId&gt;   withdraw &lt;offerId&gt;   report &lt;id&gt;
 * </pre>
 */
final class MarketDebug {

    private static final Logger LOGGER = LogUtils.getLogger();

    private MarketDebug() {}

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("market")
            .then(Commands.literal("status").executes(MarketDebug::status))
            .then(Commands.literal("quote").executes(ctx -> run(ctx, p -> MarketService.quote(p, held(p)))))
            .then(Commands.literal("sell-ask")
                .then(Commands.argument("emeralds", IntegerArgumentType.integer(1, 64))
                    .then(Commands.argument("open", IntegerArgumentType.integer(0, 9))
                        .executes(ctx -> run(ctx, p -> MarketService.sell(p, takeHeld(p),
                            List.of(new ItemStack(Items.EMERALD, IntegerArgumentType.getInteger(ctx, "emeralds"))),
                            0, null, IntegerArgumentType.getInteger(ctx, "open")))))))
            .then(Commands.literal("sell-price")
                .then(Commands.argument("emeralds", IntegerArgumentType.integer(1, EmeraldPrice.MAX))
                    .then(Commands.argument("open", IntegerArgumentType.integer(0, 9))
                        .executes(ctx -> run(ctx, p -> MarketService.sell(p, takeHeld(p), List.of(),
                            IntegerArgumentType.getInteger(ctx, "emeralds"), null, IntegerArgumentType.getInteger(ctx, "open")))))))
            .then(Commands.literal("sell-book")
                .then(Commands.argument("open", IntegerArgumentType.integer(0, 9))
                    .then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(ctx -> run(ctx, p -> MarketService.sell(p, takeHeld(p), List.of(), 0,
                            StringArgumentType.getString(ctx, "text"), IntegerArgumentType.getInteger(ctx, "open")))))))
            .then(Commands.literal("browse").executes(ctx -> run(ctx, p -> MarketService.browse(p, 0, "")))
                .then(Commands.argument("page", IntegerArgumentType.integer(0, 1000))
                    .executes(ctx -> run(ctx, p -> MarketService.browse(p, IntegerArgumentType.getInteger(ctx, "page"), "")))))
            .then(Commands.literal("box").executes(ctx -> run(ctx, MarketService::box)))
            .then(Commands.literal("collect").executes(ctx -> run(ctx, p -> MarketService.collect(p, List.of()))))
            .then(idCommand("listing", MarketService::listing))
            .then(idCommand("cancel", MarketService::cancel))
            .then(idCommand("report", (p, id) -> MarketService.report(p, id, "spam")))
            .then(idCommand("accept", MarketService::accept))
            .then(idCommand("reject", MarketService::reject))
            .then(idCommand("withdraw", MarketService::withdrawOffer))
            .then(idCommand("offer", (p, id) -> MarketService.offer(p, id, List.of(takeHeld(p)))))
            .then(Commands.literal("buy").then(Commands.argument("id", StringArgumentType.word())
                .executes(MarketDebug::buy)))
            .then(Commands.literal("visit")
                .then(Commands.literal("open").executes(ctx -> run(ctx, MarketService::openVisit)))
                .then(Commands.literal("close").executes(ctx -> run(ctx, MarketService::closeVisit))));
    }

    private interface IdCall {
        CompletableFuture<MarketResult> call(ServerPlayer player, String id);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> idCommand(String name, IdCall call) {
        return Commands.literal(name).then(Commands.argument("id", StringArgumentType.word())
            .executes(ctx -> run(ctx, p -> call.call(p, StringArgumentType.getString(ctx, "id")))));
    }

    private static int run(CommandContext<CommandSourceStack> ctx,
                           Function<ServerPlayer, CompletableFuture<MarketResult>> call) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer player = src.getPlayerOrException();
        call.apply(player).thenAccept(r -> reply(src, r));
        return 1;
    }

    private static void reply(CommandSourceStack src, MarketResult r) {
        String text = r.ok() ? "ok " + r.data() : "failed: " + r.error();
        LOGGER.info("[DungeonTrain] market debug: {}", text);
        src.sendSystemMessage(Component.literal("[market] " + (text.length() > 1500 ? text.substring(0, 1500) + "…" : text)));
    }

    private static ItemStack held(ServerPlayer p) {
        return p.getMainHandItem().copy();
    }

    private static ItemStack takeHeld(ServerPlayer p) {
        ItemStack stack = p.getMainHandItem().copy();
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        return stack;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        MarketPlayerData d = MarketEscrows.data(p);
        String text = "enabled=" + MarketService.enabled() + " open=" + MarketService.isOpen()
            + " openForYou=" + MarketService.isOpenFor(p)
            + " escrows=" + d.escrows().size() + " delivered=" + d.delivered().size()
            + " seq=" + d.seq() + " visit=" + MarketService.hasOpenVisit(p);
        LOGGER.info("[DungeonTrain] market debug: {}", text);
        ctx.getSource().sendSystemMessage(Component.literal("[market] " + text));
        return 1;
    }

    /** Pay a listing's exact ask out of the inventory: look it up, take the matching stacks, buy. */
    private static int buy(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer player = src.getPlayerOrException();
        String id = StringArgumentType.getString(ctx, "id");
        MarketService.listing(player, id).thenAccept(r -> {
            int price = r.ok() && r.data().has("price") && r.data().get("price").isJsonPrimitive()
                ? r.data().get("price").getAsInt() : 0;
            boolean hasAsk = r.ok() && r.data().has("ask") && r.data().get("ask").isJsonArray();
            if (!r.ok() || (!hasAsk && price == 0)) {
                reply(src, r.ok() ? MarketResult.failure("no_exact_ask") : r);
                return;
            }
            // The item rows, then the price as the slots show it (exact stacks of emeralds and blocks).
            List<JsonElement> rows = new ArrayList<>();
            if (hasAsk) r.data().getAsJsonArray("ask").forEach(rows::add);
            rows.addAll(EmeraldPrice.rows(EmeraldPrice.clamp(price)));
            List<ItemStack> payment = takeAsk(player, rows);
            if (payment == null) {
                reply(src, MarketResult.failure("you don't have the asked items"));
                return;
            }
            MarketService.buy(player, id, payment).thenAccept(b -> reply(src, b));
        });
        return 1;
    }

    /** Take stacks matching each ask row (item, components, count) from the inventory, or null. */
    private static List<ItemStack> takeAsk(ServerPlayer player, Iterable<JsonElement> ask) {
        List<ItemStack> taken = new ArrayList<>();
        for (JsonElement e : ask) {
            JsonObject row = e.getAsJsonObject();
            ItemStack got = takeMatching(player, row);
            if (got.isEmpty()) {
                taken.forEach(s -> player.getInventory().add(s));
                return null;
            }
            taken.add(got);
        }
        return taken;
    }

    private static ItemStack takeMatching(ServerPlayer player, JsonObject row) {
        ResourceLocation id = ResourceLocation.tryParse(row.get("id").getAsString());
        int count = row.get("count").getAsInt();
        String hash = row.get("hash").getAsString();
        for (ItemStack s : player.getInventory().items) {
            if (s.isEmpty() || s.getCount() < count) continue;
            if (!BuiltInRegistries.ITEM.getKey(s.getItem()).equals(id)) continue;
            if (!MarketWire.componentHash(s, player.registryAccess()).equals(hash)) continue;
            return s.split(count);
        }
        return ItemStack.EMPTY;
    }
}
