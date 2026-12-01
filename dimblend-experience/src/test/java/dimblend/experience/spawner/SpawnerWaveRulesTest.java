package dimblend.experience.spawner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 刷怪笼 8 波自毁口径（2026-11-29）。
 */
class SpawnerWaveRulesTest {

    @Test
    void waveLimitIsEight() {
        assertEquals(8, SpawnerWaveRules.WAVE_LIMIT);
    }

    @Test
    void onlyTicksWithActualSpawnsCountAsAWave() {
        assertEquals(1, SpawnerWaveRules.nextWaveCount(0, true), "有产出 → +1");
        assertEquals(0, SpawnerWaveRules.nextWaveCount(0, false), "一只没加进去 → 不计波");
        assertEquals(3, SpawnerWaveRules.nextWaveCount(3, false));
    }

    @Test
    void selfDestructsOnOrAfterTheEighthWave() {
        assertFalse(SpawnerWaveRules.shouldSelfDestruct(0));
        assertFalse(SpawnerWaveRules.shouldSelfDestruct(7), "第 7 波之后还该继续生成");
        assertTrue(SpawnerWaveRules.shouldSelfDestruct(8), "第 8 波完成即到阈值");
        assertTrue(SpawnerWaveRules.shouldSelfDestruct(9), "旧存档里计数更高的也要收掉");
    }

    @Test
    void remainingWavesStayWithinTheWaveLimit() {
        assertEquals(8, SpawnerWaveRules.remainingWaves(-1));
        assertEquals(8, SpawnerWaveRules.remainingWaves(0));
        assertEquals(7, SpawnerWaveRules.remainingWaves(1));
        assertEquals(1, SpawnerWaveRules.remainingWaves(7));
        assertEquals(0, SpawnerWaveRules.remainingWaves(8));
        assertEquals(0, SpawnerWaveRules.remainingWaves(10));
    }

    @Test
    void remainingWavesAreVisibleWithANearbyPlayerAndWavesLeft() {
        assertTrue(SpawnerWaveRules.shouldShowRemainingWaves(true, 0));
        assertTrue(SpawnerWaveRules.shouldShowRemainingWaves(true, 7));
        assertFalse(SpawnerWaveRules.shouldShowRemainingWaves(false, 7));
        assertFalse(SpawnerWaveRules.shouldShowRemainingWaves(true, 8));
    }

    @Test
    void retirementSoundVolumeIsHalved() {
        assertEquals(0.5F, TotemBurst.SOUND_VOLUME);
    }

    @Test
    void countingEightWavesEndsTheSpawner() {
        int waves = 0;
        int produced = 0;
        // 交替：有产出/无产出的 tick 混在一起，最终只有 8 个产出 tick 被计数
        for (int tick = 0; tick < 20; tick++) {
            boolean spawnedThisTick = tick % 2 == 0;
            if (spawnedThisTick) {
                produced++;
            }
            waves = SpawnerWaveRules.nextWaveCount(waves, spawnedThisTick);
            if (SpawnerWaveRules.shouldSelfDestruct(waves)) {
                break;
            }
        }
        assertEquals(8, produced);
        assertEquals(8, waves);
        assertTrue(SpawnerWaveRules.shouldSelfDestruct(waves));
    }

    @Test
    void nbtKeyIsStableForSaveCompatibility() {
        // 旧存档没有这个键 → getInt 返回 0，等价于"还没生成过波次"；键名改了会静默重置计数
        assertEquals("DimblendSpawnWaves", SpawnerWaveRules.NBT_KEY);
    }
}
