package games.brennan.dungeontrain.perks.effects.warlock.minion;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.adventureitemnames.api.NameComposer;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.difficulty.DifficultyApplier;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.PlayerMobRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.UseItemOnBlockEvent;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Summon Mob ({@link WarlockPerks#SUMMON_MOB}): placing a mob or player head, without sneaking, spends
 * the head and summons its owner as a minion. Runs after the clicked block has had its say, so chests
 * and doors still open, and after every guard that refuses the click outright.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MinionSummoning {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Holding use would otherwise spend a stack of heads in a second or two. */
    private static final int REUSE_TICKS = 20;
    /** Steve's place in PlayerMob's bundled skins: the face a plain player head wears. */
    private static final int STEVE_SKIN = 6;
    private static final int NAME_TRIES = 8;
    private static final Pattern TRANSLATION_KEY = Pattern.compile("[a-z_]+(\\.[a-z0-9_]+){2,}");
    private static final ResourceLocation MOB_NAMES = ResourceLocation.fromNamespaceAndPath("adventureitemnames", "mob_name");
    private static final ResourceLocation PLAYER_NAMES = ResourceLocation.fromNamespaceAndPath("adventureitemnames", "playermob_name");

    private MinionSummoning() {}

    @SubscribeEvent
    public static void onUseOnBlock(UseItemOnBlockEvent event) {
        if (event.getUsePhase() != UseItemOnBlockEvent.UsePhase.ITEM_AFTER_BLOCK) return;
        Player player = event.getPlayer();
        ItemStack head = event.getItemStack();
        if (player == null || player.isSecondaryUseActive() || player.isSpectator() || !player.mayBuild()) return;
        if (!MinionHeads.summons(head.getItem()) || event.getLevel().getDifficulty() == Difficulty.PEACEFUL) return;
        if (Perks.rank(player, WarlockPerks.SUMMON_MOB) <= 0) return;
        BlockPos at = new BlockPlaceContext(event.getUseOnContext()).getClickedPos();
        boolean witherBase = event.getLevel().getBlockState(at.below()).is(BlockTags.WITHER_SUMMON_BASE_BLOCKS);
        if (MinionHeads.buildsWither(head.getItem(), witherBase)) return;

        if (player instanceof ServerPlayer owner) {
            if (!summon(owner, head, event.getUseOnContext(), at)) return;
            Item item = head.getItem();
            head.consume(1, owner);
            owner.getCooldowns().addCooldown(item, REUSE_TICKS);
        }
        event.cancelWithResult(ItemInteractionResult.sidedSuccess(event.getLevel().isClientSide()));
    }

    /** Summons the head's owner at {@code at}; false when nothing could be summoned, and the head is kept. */
    private static boolean summon(ServerPlayer owner, ItemStack head, UseOnContext click, BlockPos at) {
        ServerLevel level = owner.serverLevel();
        Vec3 pos = worldSpot(level, at);
        Mob mob = null;
        try {
            mob = create(level, head, pos, owner);
            if (mob == null) return false;
            Minions.mark(mob, owner.getUUID());
            // listed before it joins: a marked mob that isn't on the list is turned away
            MinionKeeper.enlist(owner, mob);
            if (!level.addFreshEntity(mob)) {
                MinionKeeper.strike(owner, mob.getUUID());
                return false;
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[DT-Perks] summon-mob: {} could not be summoned for {}", head.getItem(), owner.getScoreboardName(), e);
            if (mob != null) {
                MinionKeeper.strike(owner, mob.getUUID());
                mob.discard();
            }
            return false;
        }
        MinionKeeper.trim(owner);
        level.sendParticles(ParticleTypes.WITCH, pos.x, pos.y + 1.0, pos.z, 24, 0.35, 0.6, 0.35, 0.0);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.EVOKER_PREPARE_SUMMON, SoundSource.PLAYERS, 0.6f, 1.4f);
        LOGGER.debug("[DT-Perks] summon-mob: {} summoned {} ({})", owner.getScoreboardName(),
            mob.getName().getString(), EntityType.getKey(mob.getType()));
        return true;
    }

    private static Mob create(ServerLevel level, ItemStack head, Vec3 pos, ServerPlayer owner) {
        Optional<EntityType<? extends Mob>> type = MinionHeads.mobOf(head.getItem());
        Mob mob = type.isPresent() ? type.get().create(level) : PlayerMobRegistry.PLAYER_MOB.create(level);
        if (mob == null) return null;
        mob.moveTo(pos.x, pos.y, pos.z, owner.getYRot() + 180f, 0f);
        mob.setYHeadRot(mob.getYRot());
        ResolvableProfile profile = head.get(DataComponents.PROFILE);
        String name = mob instanceof PlayerMobEntity ? MinionHeads.nameOf(profile).orElseGet(() -> rollName(mob, PLAYER_NAMES))
            : rollName(mob, MOB_NAMES);
        // named first: PlayerMob and Adventure Item Names both leave a mob that has a name alone
        mob.setCustomName(Component.literal(name));
        mob.setCustomNameVisible(true);
        SpawnGroupData group = mob instanceof Zombie ? new Zombie.ZombieGroupData(false, false) : null;
        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(BlockPos.containing(pos)), MobSpawnType.COMMAND, group);
        mob.setBaby(false);
        if (mob instanceof PlayerMobEntity player) dress(player, profile);
        rollGear(level, mob);
        return mob;
    }

    /** The head's skin on the PlayerMob; Steve until a name-only head's skin has been looked up. */
    private static void dress(PlayerMobEntity mob, ResolvableProfile profile) {
        mob.setSkinTextureUrl("");
        mob.setSkinSlim(false);
        mob.setSkinIndex(STEVE_SKIN);
        if (profile == null) return;
        Optional<MinionHeads.Skin> skin = MinionHeads.skinOf(mob.getServer(), profile);
        if (skin.isPresent()) {
            wear(mob, skin.get());
            return;
        }
        if (profile.isResolved()) return;
        profile.resolve().whenComplete((found, error) -> {
            if (error != null || found == null) return;
            mob.getServer().execute(() -> {
                if (mob.isAlive()) MinionHeads.skinOf(mob.getServer(), found).ifPresent(s -> wear(mob, s));
            });
        });
    }

    private static void wear(PlayerMobEntity mob, MinionHeads.Skin skin) {
        mob.setSkinTextureUrl(skin.url());
        mob.setSkinSlim(skin.slim());
    }

    /** The gear a carriage mob of this kind would roll at the train's current level; no potion effects. */
    private static void rollGear(ServerLevel level, Mob mob) {
        if (!DungeonTrainConfig.getDifficultyEnabled()) return;
        DifficultyApplier.StatScaling scaling = mob instanceof PlayerMobEntity ? DifficultyApplier.StatScaling.FULL
            : DungeonTrainConfig.getDifficultyScaleHostileGearPastCap() ? DifficultyApplier.StatScaling.PAST_MATERIAL_CAP
            : DifficultyApplier.StatScaling.NONE;
        DifficultyApplier.apply(mob, DifficultyProgression.maxTravelledCarriageIndex(level), mob.getRandom(), false, scaling);
    }

    /** A made-up name from Adventure Item Names; the mob's own kind if that fails. */
    private static String rollName(Mob mob, ResourceLocation chain) {
        try {
            for (int i = 0; i < NAME_TRIES; i++) {
                String name = NameComposer.composeChainPreview(chain, mob.getRandom());
                if (isName(name)) return name.strip();
            }
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("[DT-Perks] summon-mob: no name from {}: {}", chain, e.toString());
        }
        return mob.getType().getDescription().getString();
    }

    /** Some name lists borrow item names, and an item this version lacks comes out as its bare translation key. */
    static boolean isName(String name) {
        return name != null && !name.isBlank() && !TRANSLATION_KEY.matcher(name).find();
    }

    /** The middle of the block's floor in the world; a block on a carriage is stored far from where it is seen. */
    private static Vec3 worldSpot(ServerLevel level, BlockPos at) {
        Vec3 spot = Vec3.atBottomCenterOf(at);
        SubLevel carriage = Sable.HELPER.getContaining(level, at);
        return carriage == null ? spot : carriage.logicalPose().transformPosition(spot);
    }
}
