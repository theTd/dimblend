package dimblend.experience.compat.tacz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.tacz.TaczGunshotAttractRules.Action;
import dimblend.experience.compat.tacz.TaczGunshotAttractRules.MobKind;
import dimblend.experience.compat.tacz.TaczGunshotAttractRules.StructureIndoorPolicy;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * Pure rules of the batch-1220 TaCZ gunshot mob reaction (Q8 = neutral_priority_safe_passive):
 * neutral-priority classification, neutral anger eligibility, passive scatter gate, hostile
 * attraction action decision, cooldown + per-tick budget gates. No world, no entities, no TaCZ classes.
 */
class TaczGunshotAttractRulesTest {

    /** 代表性生物的三分类入参（与调用方 instanceof 结果一一对应）。 */
    private static MobKind classOf(boolean neutral, boolean enemy, boolean pathfinder, boolean alive, boolean noAi,
                                   boolean boss, boolean baby, boolean tame, boolean playerGolem, boolean villager) {
        return TaczGunshotAttractRules.classify(neutral, enemy, pathfinder, alive, noAi, boss, baby,
                tame, playerGolem, villager);
    }

    private static MobKind healthy(boolean neutral, boolean enemy, boolean pathfinder) {
        return classOf(neutral, enemy, pathfinder, true, false, false, false, false, false, false);
    }

    @Test
    void constantsMatchTheAgreedBudget() {
        assertEquals(128.0D, TaczGunshotAttractRules.MAX_ATTRACT_RADIUS);
        assertEquals(TaczAmmoLoudnessRules.MAX_LOUDNESS_RADIUS, TaczGunshotAttractRules.MAX_ATTRACT_RADIUS);
        assertEquals(128.0D, TaczGunshotAttractRules.NEUTRAL_AGGRO_SEARCH_RADIUS);
        assertEquals(0.40D, TaczGunshotAttractRules.INNER_AGGRO_RATIO);
        assertEquals(24.0D, TaczGunshotAttractRules.INNER_AGGRO_MAX_RADIUS);
        assertEquals(10L, TaczGunshotAttractRules.SHOOTER_COOLDOWN_TICKS);
        assertEquals(20L, TaczGunshotAttractRules.GAME_EVENT_COOLDOWN_TICKS);
        assertEquals(4, TaczGunshotAttractRules.MAX_SCANS_PER_TICK);
        assertEquals(16, TaczGunshotAttractRules.MAX_MOBS_PER_SCAN);
        assertEquals(1.15D, TaczGunshotAttractRules.INVESTIGATE_SPEED);
        assertEquals(1.35D, TaczGunshotAttractRules.PASSIVE_FLEE_SPEED);
        assertEquals(8, TaczGunshotAttractRules.PASSIVE_FLEE_HORIZONTAL);
        assertEquals(4, TaczGunshotAttractRules.PASSIVE_FLEE_VERTICAL);
        assertEquals(8.0D, TaczGunshotAttractRules.PASSIVE_FLEE_FALLBACK_DISTANCE);
        assertNotNull(MobKind.valueOf("NEUTRAL"));
        assertNotNull(MobKind.valueOf("HOSTILE"));
        assertNotNull(MobKind.valueOf("PASSIVE"));
        assertNotNull(MobKind.valueOf("IGNORED"));
        assertNotNull(Action.valueOf("AGGRO"));
        assertNotNull(Action.valueOf("INVESTIGATE"));
        assertNotNull(Action.valueOf("SKIP"));
    }

    // ------------------------------------------------------------------
    // Q8 三分类：中立优先于敌对
    // ------------------------------------------------------------------

    @Test
    void endermanAndZombifiedPiglinAreNeutralNotHostile() {
        // 末影人（EnderMan extends Monster）+ 僵尸猪灵（ZombifiedPiglin extends Zombie）都是 Enemy + NeutralMob。
        assertEquals(MobKind.NEUTRAL, healthy(true, true, true), "末影人/僵尸猪灵：中立优先于敌对");
        // 普通敌对怪（僵尸/蜘蛛/苦力怕/猪灵）不是 NeutralMob → HOSTILE。
        assertEquals(MobKind.HOSTILE, healthy(false, true, true), "zombie/spider");
        // 其余 4 个原版 NeutralMob 实现类：蜜蜂/北极熊/狼/铁傀儡。
        assertEquals(MobKind.NEUTRAL, healthy(true, false, true), "bee / polar bear / wolf / iron golem");
        // 不实现 NeutralMob 的常见易混生物：蜘蛛/猪灵都归敌对吸引，不是中立。
        assertEquals(MobKind.HOSTILE, healthy(false, true, true), "piglin / spider are NOT NeutralMob");
    }

    @Test
    void hostileClassificationExcludesBabyBossNoAiAndDeadMobs() {
        assertEquals(MobKind.IGNORED, classOf(false, true, true, true, false, false, true, false, false, false),
                "baby zombie: hostile babies are not attracted");
        assertEquals(MobKind.IGNORED, classOf(false, true, true, true, false, true, false, false, false, false),
                "boss (wither/warden): ignored");
        assertEquals(MobKind.IGNORED, classOf(false, true, true, true, true, false, false, false, false, false),
                "NoAI: ignored");
        assertEquals(MobKind.IGNORED, classOf(false, true, true, false, false, false, false, false, false, false),
                "dead: ignored");
        // 中立生物即使幼年/死亡也归 NEUTRAL / IGNORED（幼年资格由 canAngerNeutral 另行排除）。
        assertEquals(MobKind.NEUTRAL, classOf(true, true, true, true, false, false, true, false, false, false),
                "baby neutral stays NEUTRAL (excluded by canAngerNeutral)");
        assertEquals(MobKind.IGNORED, classOf(true, true, true, false, false, false, false, false, false, false),
                "dead enderman is ignored");
    }

    @Test
    void passiveClassificationExcludesTamedPetsVillagersAndPlayerIronGolems() {
        // 牛/羊/猪/鸡/兔/鱼/蝙蝠：非 Enemy 非 NeutralMob 的 PathfinderMob → PASSIVE（幼年也可逃）。
        assertEquals(MobKind.PASSIVE, healthy(false, false, true), "cow / sheep / pig / chicken");
        assertEquals(MobKind.PASSIVE, classOf(false, false, true, true, false, false, true, false, false, false),
                "baby cow still flees");
        // 已驯服宠物（TamableAnimal#isTame：狼/猫/鹦鹉）不驱散。
        assertEquals(MobKind.IGNORED, classOf(false, false, true, true, false, false, false, true, false, false),
                "tamed pet (cat/parrot) is not scattered");
        // 已驯服的狼：先归 NEUTRAL，但其 tame 标志让 canAngerNeutral 也返回 false。
        assertEquals(MobKind.NEUTRAL, classOf(true, false, true, true, false, false, false, true, false, false),
                "tamed wolf is NeutralMob");
        // 村民/流浪商人（AbstractVillager）不驱散。
        assertEquals(MobKind.IGNORED, classOf(false, false, true, true, false, false, false, false, false, true),
                "villager is not scattered");
        // 玩家建造的铁傀儡：NeutralMob 且 isPlayerCreated → 不激怒。
        assertEquals(MobKind.NEUTRAL, classOf(true, false, true, true, false, false, false, false, true, false),
                "player-built iron golem is NeutralMob");
        // 非 PathfinderMob（末影龙等）→ IGNORED。
        assertEquals(MobKind.IGNORED, classOf(false, false, false, true, false, false, false, false, false, false));
        // Boss / NoAI / 死亡 → IGNORED。
        assertEquals(MobKind.IGNORED, classOf(false, false, true, true, false, true, false, false, false, false));
        assertEquals(MobKind.IGNORED, classOf(false, false, true, true, true, false, false, false, false, false));
        assertEquals(MobKind.IGNORED, classOf(false, false, true, false, false, false, false, false, false, false));
    }

    @Test
    void canAngerNeutralRequiresHealthyIdleUntamedNonPlayerGolemNeutral() {
        assertTrue(TaczGunshotAttractRules.canAngerNeutral(true, false, false, false, false, false),
                "wild wolf / bee / polar bear / village iron golem");
        assertFalse(TaczGunshotAttractRules.canAngerNeutral(false, false, false, false, false, false), "dead");
        assertFalse(TaczGunshotAttractRules.canAngerNeutral(true, true, false, false, false, false), "NoAI");
        assertFalse(TaczGunshotAttractRules.canAngerNeutral(true, false, true, false, false, false), "baby");
        assertFalse(TaczGunshotAttractRules.canAngerNeutral(true, false, false, true, false, false),
                "already hostile (getTarget != null or isAngryAt)");
        assertFalse(TaczGunshotAttractRules.canAngerNeutral(true, false, false, false, true, false), "tamed wolf");
        assertFalse(TaczGunshotAttractRules.canAngerNeutral(true, false, false, false, false, true),
                "player-built iron golem");
        // B1-R2 regression: loud-shot (>128) neutral path shares the stung-bee exclusion.
        assertTrue(TaczGunshotAttractRules.canAngerNeutral(true, false, false, false, false, false, false),
                "unstung bee eligible on loud-shot neutral path");
        assertFalse(TaczGunshotAttractRules.canAngerNeutral(true, false, false, false, false, false, true),
                "stung bee excluded on loud-shot neutral path");
    }

    @Test
    void neutralSearchRadiusIsOneHundredTwentyEightBlocksInclusive() {
        assertTrue(TaczGunshotAttractRules.withinNeutralSearchRadius(0.0D));
        assertTrue(TaczGunshotAttractRules.withinNeutralSearchRadius(64.0D));
        assertTrue(TaczGunshotAttractRules.withinNeutralSearchRadius(128.0D));
        assertFalse(TaczGunshotAttractRules.withinNeutralSearchRadius(128.0001D));
        assertFalse(TaczGunshotAttractRules.withinNeutralSearchRadius(-1.0D));
        assertFalse(TaczGunshotAttractRules.withinNeutralSearchRadius(Double.NaN));
    }

    @Test
    void closeRangeNeutralAggroRadiusIsTwoBlocksInclusiveForEveryGunshot() {
        assertEquals(2.0D, TaczGunshotAttractRules.CLOSE_RANGE_NEUTRAL_AGGRO_RADIUS);
        assertTrue(TaczGunshotAttractRules.withinCloseRangeNeutralAggro(0.0D));
        assertTrue(TaczGunshotAttractRules.withinCloseRangeNeutralAggro(1.5D));
        assertTrue(TaczGunshotAttractRules.withinCloseRangeNeutralAggro(1.99D));
        assertTrue(TaczGunshotAttractRules.withinCloseRangeNeutralAggro(2.0D));
        assertFalse(TaczGunshotAttractRules.withinCloseRangeNeutralAggro(2.0001D));
        assertFalse(TaczGunshotAttractRules.withinCloseRangeNeutralAggro(2.01D));
        assertFalse(TaczGunshotAttractRules.withinCloseRangeNeutralAggro(-0.1D));
        assertFalse(TaczGunshotAttractRules.withinCloseRangeNeutralAggro(Double.NaN));

        // Squared distance gate matches inclusive 2.0-block physical radius (B2/B3 regression).
        assertTrue(TaczGunshotAttractRules.withinCloseRangeNeutralAggroSq(0.0D));
        assertTrue(TaczGunshotAttractRules.withinCloseRangeNeutralAggroSq(1.99D * 1.99D));
        assertTrue(TaczGunshotAttractRules.withinCloseRangeNeutralAggroSq(4.0D));
        assertFalse(TaczGunshotAttractRules.withinCloseRangeNeutralAggroSq(2.0001D * 2.0001D));
        assertFalse(TaczGunshotAttractRules.withinCloseRangeNeutralAggroSq(2.01D * 2.01D));
        assertFalse(TaczGunshotAttractRules.withinCloseRangeNeutralAggroSq(-0.01D));
        assertFalse(TaczGunshotAttractRules.withinCloseRangeNeutralAggroSq(Double.NaN));
    }

    @Test
    void closeRangeBroadPhaseBoxStrictlyIncludesExactTwoBlockOverheadEntity() {
        // B3 regression: vanilla AABB#intersects uses strict inequalities (< / >).
        // An exact 4x4x4 box misses a mob standing at (0, +2.0, 0) whose minY == box.maxY.
        Vec3 shooterPos = Vec3.ZERO;
        AABB exactMobOverhead = new AABB(-0.3D, 2.0D, -0.3D, 0.3D, 3.8D, 0.3D);
        AABB unpaddedBox = AABB.ofSize(shooterPos, 4.0D, 4.0D, 4.0D);
        assertFalse(unpaddedBox.intersects(exactMobOverhead),
                "pre-fix sanity check: unpadded 4x4x4 box fails strict AABB overlap at (0, +2.0, 0)");

        double paddedHalf = TaczGunshotAttractRules.closeRangeBroadPhaseHalfExtent(
                TaczGunshotAttractRules.CLOSE_RANGE_NEUTRAL_AGGRO_RADIUS);
        assertTrue(paddedHalf > TaczGunshotAttractRules.CLOSE_RANGE_NEUTRAL_AGGRO_RADIUS);
        AABB paddedBox = AABB.ofSize(shooterPos, paddedHalf * 2.0D, paddedHalf * 2.0D, paddedHalf * 2.0D);
        assertTrue(paddedBox.intersects(exactMobOverhead),
                "padded broad-phase box strictly overlaps an entity standing at exact (0, +2.0, 0)");
        assertTrue(TaczGunshotAttractRules.withinCloseRangeNeutralAggroSq(
                new Vec3(0.0D, 2.0D, 0.0D).distanceToSqr(shooterPos)));
        assertFalse(TaczGunshotAttractRules.withinCloseRangeNeutralAggroSq(
                new Vec3(0.0D, 2.0001D, 0.0D).distanceToSqr(shooterPos)));
    }

    @Test
    void closeRangeNeutralEligibilityCoversNonNeutralMobRetaliatorsAndCombatCapableBabies() {
        // B1 regression: NeutralMob + non-NeutralMob retaliators (Panda/Llama/Dolphin/Spider/Piglin)
        // and combat-capable juveniles (e.g. baby Zombified Piglin, wild baby Wolf/Bee/Panda/Llama) are eligible.
        assertTrue(TaczGunshotAttractRules.canAngerCloseRangeNeutral(
                true, true, false, false, false, false, false, false),
                "adult neutral / non-NeutralMob retaliator / combat-capable juvenile");
        // Non-neutral passive or hostile mobs not in the neutral set -> excluded.
        assertFalse(TaczGunshotAttractRules.canAngerCloseRangeNeutral(
                false, true, false, false, false, false, false, false), "non-neutral mob");
        // Combat-incapable babies (baby PolarBear / baby Piglin) -> excluded.
        assertFalse(TaczGunshotAttractRules.canAngerCloseRangeNeutral(
                true, true, false, false, true, false, false, false), "combat-incapable baby");
        // Protections remain enforced: dead, NoAI, boss, tamed pet/llama, player iron golem, stung bee.
        assertFalse(TaczGunshotAttractRules.canAngerCloseRangeNeutral(
                true, false, false, false, false, false, false, false), "dead");
        assertFalse(TaczGunshotAttractRules.canAngerCloseRangeNeutral(
                true, true, true, false, false, false, false, false), "NoAI");
        assertFalse(TaczGunshotAttractRules.canAngerCloseRangeNeutral(
                true, true, false, true, false, false, false, false), "boss");
        assertFalse(TaczGunshotAttractRules.canAngerCloseRangeNeutral(
                true, true, false, false, false, true, false, false), "tamed pet or tamed llama");
        assertFalse(TaczGunshotAttractRules.canAngerCloseRangeNeutral(
                true, true, false, false, false, false, true, false), "player-created iron golem");
        assertFalse(TaczGunshotAttractRules.canAngerCloseRangeNeutral(
                true, true, false, false, false, false, false, true), "stung bee that cannot attack");
    }

    @Test
    void passiveScatterGateUsesTheEffectiveRadius() {
        assertTrue(TaczGunshotAttractRules.shouldScatter(0.0D, 43.0D));
        assertTrue(TaczGunshotAttractRules.shouldScatter(43.0D, 43.0D), "boundary inclusive");
        assertFalse(TaczGunshotAttractRules.shouldScatter(43.1D, 43.0D));
        assertTrue(TaczGunshotAttractRules.shouldScatter(128.0D, 128.0D));
        assertFalse(TaczGunshotAttractRules.shouldScatter(128.1D, 128.0D));
        assertFalse(TaczGunshotAttractRules.shouldScatter(1.0D, 0.0D));
        assertFalse(TaczGunshotAttractRules.shouldScatter(-0.1D, 43.0D));
        assertFalse(TaczGunshotAttractRules.shouldScatter(Double.NaN, 43.0D));
    }

    // ------------------------------------------------------------------
    // 敌对吸引：沿用 1219 的内圈锁定 / 外圈调查
    // ------------------------------------------------------------------

    @Test
    void innerAggroRadiusIsFortyPercentCappedAtTwentyFour() {
        // 64 -> min(25.6, 24) = 24
        assertEquals(24.0D, TaczGunshotAttractRules.innerAggroRadius(64.0D), 1.0E-9D);
        // 16 -> 6.4
        assertEquals(6.4D, TaczGunshotAttractRules.innerAggroRadius(16.0D), 1.0E-9D);
        // 60 -> exactly 24; 96 / 128 -> still 24 (cap)
        assertEquals(24.0D, TaczGunshotAttractRules.innerAggroRadius(60.0D), 1.0E-9D);
        assertEquals(24.0D, TaczGunshotAttractRules.innerAggroRadius(96.0D), 1.0E-9D);
        assertEquals(24.0D, TaczGunshotAttractRules.innerAggroRadius(128.0D), 1.0E-9D);
        // 20 -> 8; 43 (.45) -> 17.2; 1 -> 0.4 (no lower floor any more)
        assertEquals(8.0D, TaczGunshotAttractRules.innerAggroRadius(20.0D), 1.0E-9D);
        assertEquals(17.2D, TaczGunshotAttractRules.innerAggroRadius(43.0D), 1.0E-9D);
        assertEquals(0.4D, TaczGunshotAttractRules.innerAggroRadius(1.0D), 1.0E-9D);
        assertEquals(0.0D, TaczGunshotAttractRules.innerAggroRadius(0.0D), 1.0E-9D);
        assertEquals(0.0D, TaczGunshotAttractRules.innerAggroRadius(-5.0D), 1.0E-9D);
        assertEquals(0.0D, TaczGunshotAttractRules.innerAggroRadius(Double.NaN), 1.0E-9D);
    }

    @Test
    void perShooterScanCooldownGatesUntilTenTicksHavePassed() {
        assertTrue(TaczGunshotAttractRules.isScanReady(0L, 0L, false), "never scanned: first shot always scans");
        assertTrue(TaczGunshotAttractRules.isScanReady(100L, 0L, false), "hasScanned flag is authoritative");
        assertFalse(TaczGunshotAttractRules.isScanReady(100L, 100L, true), "same tick: cooldown");
        assertFalse(TaczGunshotAttractRules.isScanReady(109L, 100L, true), "9 ticks later: still cooling down");
        assertTrue(TaczGunshotAttractRules.isScanReady(110L, 100L, true), "10 ticks later: ready again");
        assertTrue(TaczGunshotAttractRules.isScanReady(111L, 100L, true));
    }

    @Test
    void globalScanBudgetAllowsFourScansPerServerTick() {
        assertTrue(TaczGunshotAttractRules.hasScanBudget(0));
        assertTrue(TaczGunshotAttractRules.hasScanBudget(1));
        assertTrue(TaczGunshotAttractRules.hasScanBudget(2));
        assertTrue(TaczGunshotAttractRules.hasScanBudget(3));
        assertFalse(TaczGunshotAttractRules.hasScanBudget(4));
        assertFalse(TaczGunshotAttractRules.hasScanBudget(5));
        assertFalse(TaczGunshotAttractRules.hasScanBudget(100));
    }

    @Test
    void gameEventVibrationCooldownGatesUntilTwentyTicksHavePassed() {
        assertTrue(TaczGunshotAttractRules.isGameEventReady(0L, 0L, false));
        assertFalse(TaczGunshotAttractRules.isGameEventReady(119L, 100L, true));
        assertTrue(TaczGunshotAttractRules.isGameEventReady(120L, 100L, true));
        assertTrue(TaczGunshotAttractRules.isGameEventReady(200L, 100L, true));
    }

    @Test
    void mayOverrideTargetNeverStealsAMobFromACloserLivingPlayer() {
        // No living target at all -> free to pick a target.
        assertTrue(TaczGunshotAttractRules.mayOverrideTarget(false, false, false, 0.0D, 10.0D));
        // Target is already the shooter -> never an "override" question (caller skips it anyway).
        assertTrue(TaczGunshotAttractRules.mayOverrideTarget(true, true, true, 3.0D, 10.0D));
        // Targeted player is strictly closer than the shooter -> never steal.
        assertFalse(TaczGunshotAttractRules.mayOverrideTarget(true, false, true, 5.0D, 10.0D));
        // Targeted player is the same distance or farther -> allowed to switch to the shooter.
        assertTrue(TaczGunshotAttractRules.mayOverrideTarget(true, false, true, 10.0D, 10.0D));
        assertTrue(TaczGunshotAttractRules.mayOverrideTarget(true, false, true, 15.0D, 10.0D));
        // Non-player target (golem, another mob) is never a protected player target.
        assertTrue(TaczGunshotAttractRules.mayOverrideTarget(true, false, false, 1.0D, 10.0D));
    }

    @Test
    void innerRingWithLineOfSightAggrosAndOuterRingInvestigates() {
        // Inner ring (24 for radius 64), LOS, idle -> AGGRO.
        assertEquals(Action.AGGRO, TaczGunshotAttractRules.decideAction(
                20.0D, 64.0D, true, true, false, false, false, Double.MAX_VALUE));
        // Exactly at the inner radius boundary still aggro (<=).
        assertEquals(Action.AGGRO, TaczGunshotAttractRules.decideAction(
                24.0D, 64.0D, true, true, false, false, false, Double.MAX_VALUE));
        // Just outside the inner ring (25) -> INVESTIGATE even with LOS.
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                25.0D, 64.0D, true, true, false, false, false, Double.MAX_VALUE));
        // Inner ring but no LOS -> INVESTIGATE.
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                20.0D, 64.0D, true, false, false, false, false, Double.MAX_VALUE));
        // Outer ring, idle -> INVESTIGATE.
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                63.9D, 64.0D, true, false, false, false, false, Double.MAX_VALUE));
        // Exactly at the outer radius boundary still reacts (<=).
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                64.0D, 64.0D, true, false, false, false, false, Double.MAX_VALUE));
    }

    @Test
    void loudShotsCapAtOneHundredTwentyEightBlocksAndKeepTheInnerRingAtTwentyFour() {
        // .50BMG (534) / rpg_rocket (2560) unsilenced -> effective radius 128, inner still min(128*0.4,24)=24.
        double radius = TaczAmmoLoudnessRules.effectiveRadius(2560, false);
        assertEquals(128.0D, radius);
        assertEquals(Action.AGGRO, TaczGunshotAttractRules.decideAction(
                20.0D, radius, true, true, false, false, false, Double.MAX_VALUE));
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                100.0D, radius, true, false, false, false, false, Double.MAX_VALUE));
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                128.0D, radius, true, false, false, false, false, Double.MAX_VALUE));
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                128.1D, radius, true, false, false, false, false, Double.MAX_VALUE));
    }

    @Test
    void beyondRadiusOrNaNIsAlwaysSkipped() {
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                64.1D, 64.0D, true, true, false, false, false, Double.MAX_VALUE));
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                500.0D, 64.0D, true, true, false, false, false, Double.MAX_VALUE));
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                Double.NaN, 64.0D, true, true, false, false, false, Double.MAX_VALUE));
    }

    @Test
    void mobAlreadyTargetingTheShooterOrABusyMobIsLeftAlone() {
        // Already chasing the shooter: nothing to (re)set.
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                5.0D, 64.0D, true, true, true, true, true, 5.0D));
        // Busy with a farther player: the closer shooter may take over inside the inner ring with LOS.
        assertEquals(Action.AGGRO, TaczGunshotAttractRules.decideAction(
                5.0D, 64.0D, true, true, true, false, true, 30.0D));
        // Busy with a closer player: never stolen, even point-blank with LOS.
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                5.0D, 64.0D, true, true, true, false, true, 3.0D));
        // Busy with a non-player target outside the inner ring: do not pull it away to investigate.
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                40.0D, 64.0D, true, false, true, false, false, 2.0D));
        // Busy with a non-player target inside the inner ring with LOS: may switch to the shooter.
        assertEquals(Action.AGGRO, TaczGunshotAttractRules.decideAction(
                10.0D, 64.0D, true, true, true, false, false, 2.0D));
    }

    @Test
    void silencerShrinksBothRings() {
        // .45 (43): silenced -> ceil(43*50%)=22, inner = min(22*0.4, 24) = 8.8.
        double radius = TaczAmmoLoudnessRules.effectiveRadius(43, true);
        assertEquals(22.0D, radius);
        assertEquals(8.8D, TaczGunshotAttractRules.innerAggroRadius(radius), 1.0E-9D);
        // 10 blocks away with LOS: outside the 8.8 inner ring -> investigate only.
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                10.0D, radius, true, true, false, false, false, Double.MAX_VALUE));
        // 8 blocks away with LOS -> aggro.
        assertEquals(Action.AGGRO, TaczGunshotAttractRules.decideAction(
                8.0D, radius, true, true, false, false, false, Double.MAX_VALUE));
        // 25 blocks away: out of the silenced radius -> skip.
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                25.0D, radius, true, true, false, false, false, Double.MAX_VALUE));

        // .308 (107): silenced -> 54, inner = min(54*0.4, 24) = 21.6.
        double rifle = TaczAmmoLoudnessRules.effectiveRadius(107, true);
        assertEquals(54.0D, rifle);
        assertEquals(21.6D, TaczGunshotAttractRules.innerAggroRadius(rifle), 1.0E-9D);
        assertEquals(Action.AGGRO, TaczGunshotAttractRules.decideAction(
                21.5D, rifle, true, true, false, false, false, Double.MAX_VALUE));
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                21.7D, rifle, true, true, false, false, false, Double.MAX_VALUE));
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                30.0D, rifle, true, false, false, false, false, Double.MAX_VALUE));
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                54.01D, rifle, true, false, false, false, false, Double.MAX_VALUE));
    }

    @Test
    void crossSpaceOrBrainDrivenMobsCanOnlyInvestigateNeverAggro() {
        // canAggro == false models (a) a mob in the other Sable coordinate space and
        // (b) brain-driven mobs (piglin/hoglin/zoglin/breeze) where Mob#setTarget is ignored.
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                5.0D, 64.0D, false, true, false, false, false, Double.MAX_VALUE));
        // Even point-blank with the caller passing lineOfSight=true, no AGGRO without canAggro.
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                1.0D, 64.0D, false, true, false, false, false, Double.MAX_VALUE));
        // A busy cross-space mob is not redirected either.
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                5.0D, 64.0D, false, true, true, false, false, 3.0D));
    }

    @Test
    void capMobCountBoundsPerScanWork() {
        assertEquals(0, TaczGunshotAttractRules.capMobCount(0));
        assertEquals(0, TaczGunshotAttractRules.capMobCount(-5));
        assertEquals(1, TaczGunshotAttractRules.capMobCount(1));
        assertEquals(16, TaczGunshotAttractRules.capMobCount(16));
        assertEquals(16, TaczGunshotAttractRules.capMobCount(17));
        assertEquals(16, TaczGunshotAttractRules.capMobCount(1000));
    }

    // ------------------------------------------------------------------
    // 批次 0102b：结构构件内外隔离 + 室内/开阔地屋顶判定 + 非阻塞契约
    // ------------------------------------------------------------------

    @Test
    void structureIsolationPolicyAAllowsSameStructureIndoorsAndBlocksCrossBoundary() {
        var policyA = StructureIndoorPolicy.ISOLATE_SAME_STRUCTURE;
        assertEquals(policyA, TaczGunshotAttractRules.DEFAULT_STRUCTURE_INDOOR_POLICY);

        // Policy A never skips the large-area scan outright (it isolates to same-structure mobs).
        assertFalse(TaczGunshotAttractRules.shouldSkipLargeAreaScan(policyA, true, true));
        assertFalse(TaczGunshotAttractRules.shouldSkipLargeAreaScan(policyA, true, false));
        assertFalse(TaczGunshotAttractRules.shouldSkipLargeAreaScan(policyA, false, true));
        assertFalse(TaczGunshotAttractRules.shouldSkipLargeAreaScan(policyA, false, false));
        assertFalse(TaczGunshotAttractRules.shouldSkipLargeAreaScan(null, true, true), "null falls back to Policy A");

        // 1. Shooter inside structure + indoors (e.g. Nether Fortress corridor, Stronghold room):
        //    only mobs sharing the same StructureStart react; outside and other-structure mobs are blocked.
        assertTrue(TaczGunshotAttractRules.allowsStructureReaction(policyA, true, true, true, true),
                "in-structure indoors -> same structure mob reacts");
        assertFalse(TaczGunshotAttractRules.allowsStructureReaction(policyA, true, true, true, false),
                "in-structure indoors -> different structure mob blocked");
        assertFalse(TaczGunshotAttractRules.allowsStructureReaction(policyA, true, true, false, false),
                "in-structure indoors -> outside wild mob blocked");
        assertFalse(TaczGunshotAttractRules.allowsStructureReaction(policyA, true, true, false, true),
                "defensive: mobInStructure=false never shares a structure");

        // 2. Shooter outside structure (open air OR wild cave/house):
        //    wild mobs react; structure mobs are NEVER pulled from outside.
        for (boolean shooterIndoors : new boolean[] {false, true}) {
            assertTrue(TaczGunshotAttractRules.allowsStructureReaction(policyA, false, shooterIndoors, false, false),
                    "outside shooter -> wild mob reacts");
            assertFalse(TaczGunshotAttractRules.allowsStructureReaction(policyA, false, shooterIndoors, true, false),
                    "outside shooter -> structure mob blocked");
            assertFalse(TaczGunshotAttractRules.allowsStructureReaction(policyA, false, shooterIndoors, true, true),
                    "outside shooter -> structure mob always blocked");
        }

        // 3. Shooter inside structure + open air (e.g. Nether Fortress open bridge, village street, roof):
        //    treated as open air for wild mobs & same-structure mobs, still blocks unrelated structures.
        assertTrue(TaczGunshotAttractRules.allowsStructureReaction(policyA, true, false, false, false),
                "open-air structure bridge -> outside mob reacts");
        assertTrue(TaczGunshotAttractRules.allowsStructureReaction(policyA, true, false, true, true),
                "open-air structure bridge -> same-structure mob reacts");
        assertFalse(TaczGunshotAttractRules.allowsStructureReaction(policyA, true, false, true, false),
                "open-air structure bridge -> unrelated other structure mob blocked");
    }

    @Test
    void structureIsolationPolicyBSuppressesAllLargeAreaReactionsWhenInsideStructureIndoors() {
        var policyB = StructureIndoorPolicy.SUPPRESS_ALL_IN_STRUCTURE_INDOORS;

        assertTrue(TaczGunshotAttractRules.shouldSkipLargeAreaScan(policyB, true, true),
                "Policy B skips scan completely in structure + indoors");
        assertFalse(TaczGunshotAttractRules.shouldSkipLargeAreaScan(policyB, true, false));
        assertFalse(TaczGunshotAttractRules.shouldSkipLargeAreaScan(policyB, false, true));
        assertFalse(TaczGunshotAttractRules.shouldSkipLargeAreaScan(policyB, false, false));

        // Indoors inside a structure blocks even same-structure mobs under Policy B.
        assertFalse(TaczGunshotAttractRules.allowsStructureReaction(policyB, true, true, true, true));
        assertFalse(TaczGunshotAttractRules.allowsStructureReaction(policyB, true, true, true, false));
        assertFalse(TaczGunshotAttractRules.allowsStructureReaction(policyB, true, true, false, false));

        // Outside structure and open-air structure match Policy A.
        assertTrue(TaczGunshotAttractRules.allowsStructureReaction(policyB, false, false, false, false));
        assertFalse(TaczGunshotAttractRules.allowsStructureReaction(policyB, false, false, true, false));
        assertTrue(TaczGunshotAttractRules.allowsStructureReaction(policyB, true, false, false, false));
        assertTrue(TaczGunshotAttractRules.allowsStructureReaction(policyB, true, false, true, true));
        assertFalse(TaczGunshotAttractRules.allowsStructureReaction(policyB, true, false, true, false));
    }

    @Test
    void roofScanMaxYAvoidsNetherBedrockCeilingWithoutBreakingOverworldOrNetherRoof() {
        assertEquals(16, TaczGunshotAttractRules.ROOF_SCAN_HEIGHT);
        assertEquals(5, TaczGunshotAttractRules.CEILING_BEDROCK_MARGIN);

        // Overworld (maxY=320, hasCeiling=false): scans full 16 blocks, capped at 319.
        assertEquals(81, TaczGunshotAttractRules.roofScanMaxY(66, 320, false, 384));
        assertEquals(319, TaczGunshotAttractRules.roofScanMaxY(315, 320, false, 384));
        assertEquals(319, TaczGunshotAttractRules.roofScanMaxY(320, 320, false, 384), "startY > maxY -> empty");

        // Nether (maxY=256, hasCeiling=true, logicalHeight=128): bedrock layer is 123..127 -> max scan y=122.
        assertEquals(87, TaczGunshotAttractRules.roofScanMaxY(72, 256, true, 128),
                "Nether fortress bridge y=70: scans 72..87 (open air)");
        assertEquals(122, TaczGunshotAttractRules.roofScanMaxY(115, 256, true, 128),
                "High Nether cavern clamped strictly below bedrock ceiling (123..127)");
        assertEquals(122, TaczGunshotAttractRules.roofScanMaxY(123, 256, true, 128),
                "Directly beneath bedrock ceiling yields empty range (startY > maxY)");
        // Player standing ON TOP of the Nether roof (y=128, eye y=129.62 -> startY=130 >= 128):
        assertEquals(145, TaczGunshotAttractRules.roofScanMaxY(130, 256, true, 128),
                "Above Nether roof scans normally for player-built roofs");
    }

    @Test
    void roofCandidateExcludesAirFoliageIgnoredStructureVoidAndThinDecorations() {
        assertFalse(TaczGunshotAttractRules.isRoofCandidate(true, false, false, false, true, true), "air");
        assertFalse(TaczGunshotAttractRules.isRoofCandidate(false, false, false, true, true, true), "leaves/wart canopy");
        assertFalse(TaczGunshotAttractRules.isRoofCandidate(false, true, true, false, true, true),
                "Sable world structure_void ignored");
        assertFalse(TaczGunshotAttractRules.isRoofCandidate(false, false, false, false, false, false),
                "fluids / fences / iron bars / glass panes / torches / chains");
        assertTrue(TaczGunshotAttractRules.isRoofCandidate(false, false, false, false, true, true),
                "full solid block / glass block");
        assertTrue(TaczGunshotAttractRules.isRoofCandidate(false, false, false, false, true, false),
                "bottom slab / pitched stair");
        assertTrue(TaczGunshotAttractRules.isRoofCandidate(false, false, false, false, false, true),
                "top slab / inverted stair / top trapdoor");
    }

    @Test
    void structureLocatorSourceIsStrictlyNonBlockingAndKeepsQ5ReactionsUnconditional() throws IOException {
        Path locatorPath = Path.of("src/main/java/dimblend/experience/compat/tacz/TaczGunshotStructureLocator.java");
        String locatorSrc = Files.readString(locatorPath, StandardCharsets.UTF_8);
        assertTrue(locatorSrc.contains(".getChunkNow("), "must use non-blocking ServerChunkCache#getChunkNow");
        assertTrue(locatorSrc.contains(".getPieces()"), "Q3 must inspect exact StructurePiece bounding boxes");
        assertTrue(locatorSrc.contains(".getBoundingBox().isInside("), "Q3 must use StructurePiece#getBoundingBox().isInside");
        assertFalse(locatorSrc.contains("getAllStructuresAt("), "§8.28 forbids blocking StructureManager#getAllStructuresAt");
        assertFalse(locatorSrc.contains("hasChunkAt("), "§8.28 forbids Level#hasChunkAt");
        assertFalse(locatorSrc.contains(".getChunk("), "§8.28 forbids blocking getChunk");

        // K3.2 R1 Defect 1 regression: Sable riders on the server hold world coordinates, not plot coordinates.
        // Local carriage roof lookup must resolve the vehicle via getTrackingOrVehicleSubLevel (+ intersecting
        // fallback for mid-jump) and map worldEye -> plot space via transformPositionInverse without an
        // identity-equality early return, scanning world column with ignoreStructureVoid=true and plot column
        // without the Nether bedrock ceiling clamp.
        assertTrue(locatorSrc.contains("getTrackingOrVehicleSubLevel("),
                "Sable carriage roof check must resolve tracking/vehicle sublevel");
        assertTrue(locatorSrc.contains("transformPositionInverse("),
                "Sable carriage roof check must transform world eye into plot space");
        assertTrue(locatorSrc.contains("getAllIntersecting("),
                "Sable carriage roof check must cover §8.67 mid-jump / overhanging sublevel roof");
        assertFalse(locatorSrc.contains("worldEyeBlock.equals("),
                "Must not early-return on worldEyeBlock.equals(localEyeBlock) and skip Sable carriage roof");
        assertTrue(locatorSrc.contains("hasRoofAbove(BlockPos.containing(worldEye).above(), true, true)"),
                "World column scan must ignore structure_void and apply dimension ceiling clamp");
        assertTrue(locatorSrc.contains("hasRoofAbove(plotEyeBlock.above(), false, false)"),
                "Sable plot carriage scan must not apply Nether bedrock ceiling clamp to void plot chunks");

        Path attractPath = Path.of("src/main/java/dimblend/experience/compat/tacz/TaczGunshotMobAttract.java");
        String attractSrc = Files.readString(attractPath, StandardCharsets.UTF_8);
        int handleIdx = attractSrc.indexOf("private static void handle(");
        assertTrue(handleIdx > 0, "handle method must exist");
        int closeRangeIdx = attractSrc.indexOf("angerCloseRangeNeutrals(", handleIdx);
        int gameEventIdx = attractSrc.indexOf("level.gameEvent(shooter, GameEvent.EXPLODE", handleIdx);
        int zeroLoudnessIdx = attractSrc.indexOf("scaledRawLoudness(rawLoudness, loudnessPercent) <= 0", handleIdx);
        int skipScanIdx = attractSrc.indexOf("structureContext.shouldSkipLargeAreaScan()", handleIdx);
        assertTrue(closeRangeIdx > handleIdx && gameEventIdx > closeRangeIdx,
                "Q5: 2-block close-range neutral aggro runs before GameEvent.EXPLODE");
        assertTrue(zeroLoudnessIdx > gameEventIdx && skipScanIdx > zeroLoudnessIdx,
                "Q5: GameEvent.EXPLODE runs unconditionally before 0% loudness and structure indoor skip");
    }
}