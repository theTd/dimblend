package dimblend.dragonchase.chase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

/**
 * §3.4（批次 1204）龙息幕墙的 held 状态机，全部不依赖世界：
 *
 * <ol>
 *   <li>"要不要留"只取决于 latch 真的成功 + 锁存代号非零；</li>
 *   <li>每个 held 幕墙按 (carriageId, token) 绑代，代号变化或归零即移除；</li>
 *   <li>追猎结束不清表（清表的唯一路径是锁存代号）；</li>
 *   <li>按 {@code ServerLevel} 实例隔离，单维卸载只清该维、停服清全部；</li>
 *   <li>每 tick 样点数恰为未触发 zone 的 2 倍，且八角形格表 + 均匀取样不会漏格/少发。</p>
 *
 * <p>世界相关的落地（真实 {@code ServerLevel}、发送粒子、与追猎状态机共存）由
 * {@code ChaseBreathCurtainGameTests} 钉住。
 */
class HeldBreathCurtainsTest {
    private static final double PLANE_X = 2048.5D;

    @Test
    void latchGateNeedsARealLatchAndAGenerationToken() {
        assertTrue(HeldBreathCurtains.holdsAfterLatch(true, 7L), "a real latch with a generation holds");
        assertFalse(HeldBreathCurtains.holdsAfterLatch(false, 7L),
                "no service / consist not found must not leave a wall behind");
        assertFalse(HeldBreathCurtains.holdsAfterLatch(true, 0L),
                "a latch without a generation would leave a wall nothing can ever release");
        assertFalse(HeldBreathCurtains.holdsAfterLatch(false, 0L));
    }

    @Test
    void everyTriggeredZoneOfAnAlreadyLatchedConsistIsHeld() {
        UUID carriage = UUID.randomUUID();
        HeldBreathCurtains.Table table = new HeldBreathCurtains.Table();
        HeldBreathCurtains.Curtain first = new HeldBreathCurtains.Curtain(100.0D, carriage, 5L);
        HeldBreathCurtains.Curtain second = new HeldBreathCurtains.Curtain(140.0D, carriage, 5L);
        table.add(first);
        table.add(second);

        // latch() answers true on an already-latched consist as well, so a second breath that
        // overlaps the same consist keeps its own wall — all bound to the same live generation.
        assertFalse(table.retain(id -> 5L), "the same generation keeps every held wall");
        assertEquals(List.of(first, second), table.entries());
        assertEquals(2, table.size());
    }

    @Test
    void redstoneReleaseDropsEveryCurtainOfTheConsist() {
        UUID released = UUID.randomUUID();
        UUID untouched = UUID.randomUUID();
        HeldBreathCurtains.Table table = new HeldBreathCurtains.Table();
        table.add(new HeldBreathCurtains.Curtain(100.0D, released, 5L));
        table.add(new HeldBreathCurtains.Curtain(140.0D, released, 5L));
        HeldBreathCurtains.Curtain other = new HeldBreathCurtains.Curtain(200.0D, untouched, 9L);
        table.add(other);

        // A raw redstone change drops the whole consist's ender latch: the service now answers 0.
        assertTrue(table.retain(id -> id.equals(released) ? 0L : 9L),
                "the released consist's walls must go");
        assertEquals(1, table.size(), "only the other consist's wall survives");
        assertEquals(other, table.entries().get(0));
    }

    @Test
    void relatchWithANewTokenAtTheSamePlaneDoesNotInheritTheOldWall() {
        UUID carriage = UUID.randomUUID();
        HeldBreathCurtains.Table table = new HeldBreathCurtains.Table();
        table.add(new HeldBreathCurtains.Curtain(PLANE_X, carriage, 1L));

        assertTrue(table.retain(id -> 2L),
                "a re-latch under a new generation must drop the old generation's wall");
        assertTrue(table.isEmpty());

        HeldBreathCurtains.Curtain fresh = new HeldBreathCurtains.Curtain(PLANE_X, carriage, 2L);
        table.add(fresh);
        assertFalse(table.retain(id -> 2L));
        assertEquals(List.of(fresh), table.entries(),
                "same plane X as the old wall, but only the new generation's entry may exist");
        assertEquals(1, table.size(), "the old wall is not resurrected next to the new one");
    }

    @Test
    void heldWallsLiveUntilTheLatchDiesNotUntilTheChaseEnds() {
        HeldBreathCurtains.Table table = new HeldBreathCurtains.Table();
        HeldBreathCurtains.Curtain held = new HeldBreathCurtains.Curtain(PLANE_X, UUID.randomUUID(), 5L);
        table.add(held);

        // ChaseDirector#clearCombat / DragonChaseSavedData#forgetChase never call into this class.
        // Simulate a chase that failed long ago: every tick only compares the latch token, and a
        // stable generation keeps the wall forever.
        for (int tick = 0; tick < 400; tick++) {
            assertFalse(table.retain(id -> 5L), "tick " + tick);
        }
        assertEquals(List.of(held), table.entries());
    }

    @Test
    void levelUnloadClearsOnlyThatLevelAndServerStopClearsAll() {
        HeldBreathCurtains.Tables<Object> tables = new HeldBreathCurtains.Tables<>();
        Object overworld = new Object();
        Object rotating = new Object();
        tables.add(overworld, new HeldBreathCurtains.Curtain(PLANE_X, UUID.randomUUID(), 3L));
        tables.add(rotating, new HeldBreathCurtains.Curtain(PLANE_X + 64.0D, UUID.randomUUID(), 3L));
        assertEquals(2, tables.levelCount());

        // LevelEvent.Unload: only the unloaded dimension's table goes.
        tables.remove(overworld);
        assertNull(tables.peek(overworld));
        assertNotNull(tables.peek(rotating));
        assertEquals(1, tables.peek(rotating).size());

        // ServerStoppedEvent: everything goes.
        tables.clear();
        assertEquals(0, tables.levelCount());
        assertNull(tables.peek(rotating));
    }

    @Test
    void equalLookingLevelKeysStayIsolatedByIdentity() {
        HeldBreathCurtains.Tables<Object> tables = new HeldBreathCurtains.Tables<>();
        Object first = new String("dimblend:rotating");
        Object second = new String("dimblend:rotating");
        assertEquals(first, second, "the probe keys must look equal but stay distinct instances");

        tables.add(first, new HeldBreathCurtains.Curtain(PLANE_X, UUID.randomUUID(), 4L));
        tables.add(second, new HeldBreathCurtains.Curtain(PLANE_X, UUID.randomUUID(), 4L));
        assertEquals(2, tables.levelCount());
        assertEquals(1, tables.peek(first).size());
        assertEquals(1, tables.peek(second).size());
        tables.remove(first);
        assertEquals(1, tables.levelCount(), "removing one instance must not remove the other");
    }

    @Test
    void particleCountIsTwiceTheLiveZoneCount() {
        assertEquals(28, ChaseMath.BREATH_VISUAL_PARTICLES_PER_TICK * 2,
                "the live zone's density is 14, the requirement doubles it");
        assertEquals(28, HeldBreathCurtains.PARTICLES_PER_TICK);
    }

    @Test
    void samplingNeverUnderEmits() {
        for (long seed = 0L; seed < 64L; seed++) {
            RandomSource random = RandomSource.create(seed);
            assertEquals(HeldBreathCurtains.PARTICLES_PER_TICK,
                    HeldBreathCurtains.sampleCurtain(PLANE_X, random).size(),
                    "seed " + seed + ": the cell table removes rejection, so every tick is full");
        }
    }

    @Test
    void samplesStayInsideThePlaneSlabAndTheOctagon() {
        RandomSource random = RandomSource.create(1204L);
        List<HeldBreathCurtains.Point> points = HeldBreathCurtains.sampleCurtain(PLANE_X, random);
        for (HeldBreathCurtains.Point point : points) {
            assertTrue(Math.abs(point.x() - PLANE_X) <= ChaseMath.BREATH_VISUAL_HALF_THICKNESS,
                    "every sample stays inside the thin plane slab, x " + point.x());
            int dy = (int) Math.floor(point.y() - ChaseMath.BREATH_VISUAL_MIN_Y);
            int dz = (int) Math.floor(point.z());
            assertTrue(ChaseMath.inBreathCurtain(dz, dy),
                    "sample (" + dz + ", " + dy + ") at " + point + " must sit in the carved octagon");
        }
    }

    @Test
    void uniformSamplingCoversEveryAllowedCell() {
        Set<Integer> expected = new HashSet<>();
        int dzSpan = (int) ChaseMath.BREATH_VISUAL_HALF_WIDTH;
        int dySpan = (int) (ChaseMath.BREATH_VISUAL_MAX_Y - ChaseMath.BREATH_VISUAL_MIN_Y) + 1;
        for (int dy = 0; dy < dySpan; dy++) {
            for (int dz = -dzSpan; dz <= dzSpan; dz++) {
                if (ChaseMath.inBreathCurtain(dz, dy)) {
                    expected.add(cellKey(dz, dy));
                }
            }
        }
        assertTrue(expected.size() > 200, "the carved cross-section spans many cells, got " + expected.size());

        RandomSource random = RandomSource.create(20261204L);
        Map<Integer, Integer> hits = new HashMap<>();
        int draws = 0;
        // 40x the cell count: a uniform sampler misses a specific cell with ~e^-40 probability.
        for (int call = 0; call < (expected.size() * 40 + HeldBreathCurtains.PARTICLES_PER_TICK - 1)
                / HeldBreathCurtains.PARTICLES_PER_TICK; call++) {
            for (HeldBreathCurtains.Point point : HeldBreathCurtains.sampleCurtain(PLANE_X, random)) {
                int dz = (int) Math.floor(point.z());
                int dy = (int) Math.floor(point.y() - ChaseMath.BREATH_VISUAL_MIN_Y);
                hits.merge(cellKey(dz, dy), 1, Integer::sum);
                draws++;
            }
        }
        assertEquals(expected, hits.keySet(),
                "the pre-enumerated table must be exactly the carved octagon (no missed cell, no"
                        + " cell outside ChaseMath.inBreathCurtain)");
        int mean = draws / expected.size();
        for (Map.Entry<Integer, Integer> entry : hits.entrySet()) {
            assertTrue(entry.getValue() <= mean * 3,
                    "cell " + entry.getKey() + " got " + entry.getValue() + " hits, mean " + mean
                            + ": sampling must be uniform over the cells, not row-biased");
        }
    }

    private static int cellKey(int dz, int dy) {
        return dz * 64 + dy;
    }
}
