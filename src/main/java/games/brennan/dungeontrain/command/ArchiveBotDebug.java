package games.brennan.dungeontrain.command;

import games.brennan.dungeontrain.archivebot.ArchiveBotEntity;
import games.brennan.dungeontrain.registry.ModEntities;
import games.brennan.dungeontrain.ship.sable.SableEntityCarry;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.Comparator;
import java.util.List;

/**
 * {@code /dungeontrain debug archive-bots}: a dev view of Archive Bots, for testing without a GUI.
 * <ul>
 *   <li>{@code spawn}: one bot at your feet, tagged as carriage contents when you ride a carriage
 *       (so the train's sweep keeps it).</li>
 *   <li>{@code status}: every bot within 32 blocks: name, state, books held, carriage. Also logged.</li>
 *   <li>{@code interact}: right-click the nearest bot with whatever you hold, through the real
 *       interaction path.</li>
 * </ul>
 */
final class ArchiveBotDebug {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final double RANGE = 32;

    private ArchiveBotDebug() {}

    static int spawn(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        ArchiveBotEntity bot = ModEntities.ARCHIVE_BOT.get().create(level);
        if (bot == null) return 0;
        Vec3 at = source.getPosition();
        bot.moveTo(at.x, at.y, at.z, source.getRotation().y, 0f);
        String tag = null;
        if (source.getEntity() instanceof ServerPlayer player && SableEntityCarry.carrier(player) != null) {
            Integer pIdx = TrainCarriageAppender.lastCarriageIndex(player.getUUID());
            if (pIdx != null) {
                tag = CarriageContentsPlacer.contentsTagFor(pIdx);
                bot.addTag(tag);
            }
        }
        boolean added = level.addFreshEntity(bot);
        String note = tag == null ? "untagged" : tag;
        source.sendSuccess(() -> Component.literal("[DungeonTrain] archive-bots: spawned=" + added + " " + note)
            .withStyle(ChatFormatting.GREEN), true);
        LOGGER.info("[DungeonTrain] ArchiveBotDebug spawn added={} tag={} at {}", added, note, at);
        return added ? 1 : 0;
    }

    static int status(CommandSourceStack source) {
        List<ArchiveBotEntity> bots = nearby(source);
        for (ArchiveBotEntity bot : bots) {
            String line = String.format("%s id=%d state=%s books=%d hp=%.0f carriage=%s pos=%.1f,%.1f,%.1f tags=%s",
                bot.getName().getString(), bot.getId(), bot.state(), bot.heldBookCount(), bot.getHealth(),
                SableEntityCarry.carrierName(bot), bot.getX(), bot.getY(), bot.getZ(), bot.getTags());
            LOGGER.info("[DungeonTrain] ArchiveBotDebug status {}", line);
            source.sendSuccess(() -> Component.literal(line), false);
        }
        int count = bots.size();
        LOGGER.info("[DungeonTrain] ArchiveBotDebug status count={}", count);
        return count;
    }

    static int interact(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("[DungeonTrain] archive-bots interact: run as a player"));
            return 0;
        }
        List<ArchiveBotEntity> bots = nearby(source);
        if (bots.isEmpty()) {
            source.sendFailure(Component.literal("[DungeonTrain] archive-bots interact: no bot in range"));
            return 0;
        }
        ArchiveBotEntity bot = bots.get(0);
        String held = player.getMainHandItem().toString();
        var result = player.interactOn(bot, InteractionHand.MAIN_HAND);
        LOGGER.info("[DungeonTrain] ArchiveBotDebug interact held={} result={} state={} books={} handAfter={}",
            held, result, bot.state(), bot.heldBookCount(), player.getMainHandItem());
        source.sendSuccess(() -> Component.literal("[DungeonTrain] archive-bots interact: " + result), false);
        return 1;
    }

    private static List<ArchiveBotEntity> nearby(CommandSourceStack source) {
        Vec3 at = source.getPosition();
        return source.getLevel().getEntitiesOfClass(ArchiveBotEntity.class, AABB.ofSize(at, RANGE * 2, RANGE, RANGE * 2),
                ArchiveBotEntity::isAlive).stream()
            .sorted(Comparator.comparingDouble(b -> b.distanceToSqr(at))).toList();
    }
}
