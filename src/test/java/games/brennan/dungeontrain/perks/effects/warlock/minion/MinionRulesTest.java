package games.brennan.dungeontrain.perks.effects.warlock.minion;

import games.brennan.playermob.entity.goal.WeaponAwareAttackGoal;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.ZombieAttackGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinionRulesTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void eachMobHeadSummonsItsMob() {
        assertEquals(EntityType.ZOMBIE, MinionHeads.mobOf(Items.ZOMBIE_HEAD).orElseThrow());
        assertEquals(EntityType.SKELETON, MinionHeads.mobOf(Items.SKELETON_SKULL).orElseThrow());
        assertEquals(EntityType.WITHER_SKELETON, MinionHeads.mobOf(Items.WITHER_SKELETON_SKULL).orElseThrow());
        assertEquals(EntityType.CREEPER, MinionHeads.mobOf(Items.CREEPER_HEAD).orElseThrow());
        assertEquals(EntityType.PIGLIN, MinionHeads.mobOf(Items.PIGLIN_HEAD).orElseThrow());
    }

    @Test
    void playerHeadsSummonAndDragonHeadsDont() {
        assertTrue(MinionHeads.summons(Items.PLAYER_HEAD));
        assertTrue(MinionHeads.mobOf(Items.PLAYER_HEAD).isEmpty());
        assertFalse(MinionHeads.summons(Items.DRAGON_HEAD));
        assertFalse(MinionHeads.summons(Items.STONE));
    }

    @Test
    void onlyAWitherSkullOnSoulSandIsLeftForTheWither() {
        assertTrue(MinionHeads.buildsWither(Items.WITHER_SKELETON_SKULL, true));
        assertFalse(MinionHeads.buildsWither(Items.WITHER_SKELETON_SKULL, false));
        assertFalse(MinionHeads.buildsWither(Items.SKELETON_SKULL, true));
    }

    @Test
    void aMinionKeepsFightingAndLosesWandering() {
        assertTrue(MinionBrain.keeps(FloatGoal.class));
        assertTrue(MinionBrain.keeps(MeleeAttackGoal.class));
        assertTrue(MinionBrain.keeps(ZombieAttackGoal.class), "a melee attack");
        assertTrue(MinionBrain.keeps(WeaponAwareAttackGoal.class));
        assertFalse(MinionBrain.keeps(RandomStrollGoal.class));
        assertFalse(MinionBrain.keeps(WaterAvoidingRandomStrollGoal.class));
        assertFalse(MinionBrain.keeps(NearestAttackableTargetGoal.class));
    }

    @Test
    void sidesMatchOnlyWhenBothHaveTheSameOwner() {
        UUID a = new UUID(0, 1), b = new UUID(0, 2);
        assertTrue(Minions.sameSide(a, new UUID(0, 1)));
        assertFalse(Minions.sameSide(a, b));
        assertFalse(Minions.sameSide((UUID) null, (UUID) null), "two wild mobs are on no side");
    }

    @Test
    void aBareTranslationKeyIsNotAName() {
        assertFalse(MinionSummoning.isName("item.minecraft.lime_harness"));
        assertFalse(MinionSummoning.isName("Sir block.minecraft.dried_ghast"));
        assertFalse(MinionSummoning.isName("  "));
        assertFalse(MinionSummoning.isName(null));
        assertTrue(MinionSummoning.isName("Dultball"));
        assertTrue(MinionSummoning.isName("Mr. Crumbs, the Brave"));
    }
}
