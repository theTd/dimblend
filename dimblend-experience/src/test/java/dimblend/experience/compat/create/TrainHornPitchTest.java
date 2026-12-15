package dimblend.experience.compat.create;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simibubi.create.content.decoration.steamWhistle.WhistleBlock.WhistleSize;
import org.junit.jupiter.api.Test;

/**
 * 列车汽笛音高刻度纯数学（2026-10-26 改版、2026-12-14 扳手方向反向）：扳手循环（递减，
 * 0.0 后回 2.0）、尺寸档位边界（低音大、高音小：0.0–0.6 大 / 0.7–1.3 中 / 1.4–2.0 小）、
 * 播放音高 2^(v−1)（0/1/2 → 0.5/1.0/2.0）。
 * 刻度以整数十分位存储（0..20），断言全部按整数刻度做，不引入浮点漂移。
 */
class TrainHornPitchTest {

    @Test
    void wrenchCycleSubtractsOneTenthAndWrapsAtBottom() {
        // 用户口径（2026-12-14）：默认 1.0 起递减，1.0 → 0.9 → … → 0.0 → 2.0 → 1.9 → … → 1.1 → 1.0
        assertEquals(9, TrainHorn.cycleTenths(10));
        assertEquals(19, TrainHorn.cycleTenths(20));
        assertEquals(0, TrainHorn.cycleTenths(1));
        // 用户口径：0.0 之后回到 2.0（最低音之后回到最高音继续往下拧）
        assertEquals(20, TrainHorn.cycleTenths(0));
        // 全程单调 −0.1，只有 0 → 20 一个跃升点
        for (int tenths = TrainHorn.PITCH_TENTHS_MIN + 1; tenths <= TrainHorn.PITCH_TENTHS_MAX; tenths++) {
            assertEquals(tenths - 1, TrainHorn.cycleTenths(tenths), "tenths=" + tenths);
        }
        // 21 次点击回到原值（0..20 共 21 档）
        int tenths = TrainHorn.PITCH_TENTHS_DEFAULT;
        for (int i = 0; i < TrainHorn.PITCH_TENTHS_MAX + 1; i++) {
            tenths = TrainHorn.cycleTenths(tenths);
        }
        assertEquals(TrainHorn.PITCH_TENTHS_DEFAULT, tenths);
    }

    @Test
    void wrenchCycleWalksTheWholeScaleDownwardThroughOneWrap() {
        // 从 1.0 一路拧 21 格：前 10 格降到 0.0，第 11 格回绕到 2.0，之后继续降到 1.1 再回 1.0
        int tenths = TrainHorn.PITCH_TENTHS_DEFAULT;
        int[] expected = {9, 8, 7, 6, 5, 4, 3, 2, 1, 0, 20, 19, 18, 17, 16, 15, 14, 13, 12, 11, 10};
        for (int step = 0; step < expected.length; step++) {
            tenths = TrainHorn.cycleTenths(tenths);
            assertEquals(expected[step], tenths, "step=" + step);
        }
    }

    @Test
    void wrenchCycleFromDefaultVisitsMediumLargeSmallMediumSizes() {
        // 从默认 1.0 一路拧到 0.0（10 格）、回绕到 2.0、再拧回 1.0（10 格）
        int tenths = TrainHorn.PITCH_TENTHS_DEFAULT;
        assertEquals("1.0", TrainHorn.pitchText(tenths));
        assertEquals(1.0F, TrainHorn.heardPitch(tenths), 1.0E-6F);
        assertEquals(WhistleSize.MEDIUM, TrainHorn.sizeForTenths(tenths), "1.0 must be MEDIUM");
        for (int i = 0; i < 10; i++) {
            tenths = TrainHorn.cycleTenths(tenths);
        }
        assertEquals(0, tenths);
        assertEquals("0.0", TrainHorn.pitchText(tenths));
        assertEquals(0.5F, TrainHorn.heardPitch(tenths), 1.0E-6F);
        assertEquals(WhistleSize.LARGE, TrainHorn.sizeForTenths(tenths), "0.0 (low pitch) must be LARGE");
        tenths = TrainHorn.cycleTenths(tenths);
        assertEquals(20, tenths);
        assertEquals("2.0", TrainHorn.pitchText(tenths));
        assertEquals(2.0F, TrainHorn.heardPitch(tenths), 1.0E-6F);
        assertEquals(WhistleSize.SMALL, TrainHorn.sizeForTenths(tenths), "2.0 (high pitch) must be SMALL");
        for (int i = 0; i < 10; i++) {
            tenths = TrainHorn.cycleTenths(tenths);
        }
        assertEquals(TrainHorn.PITCH_TENTHS_DEFAULT, tenths);
        assertEquals("1.0", TrainHorn.pitchText(tenths));
        assertEquals(WhistleSize.MEDIUM, TrainHorn.sizeForTenths(tenths), "return to 1.0 must be MEDIUM");
    }

    @Test
    void sizeBandsFollowUserThresholdsAtEveryBoundary() {
        // 低音用大尺寸：v 0.0–0.6 → LARGE
        for (int tenths = 0; tenths <= 6; tenths++) {
            assertEquals(WhistleSize.LARGE, TrainHorn.sizeForTenths(tenths), "tenths=" + tenths);
        }
        // v 0.7–1.3 → MEDIUM
        for (int tenths = 7; tenths <= 13; tenths++) {
            assertEquals(WhistleSize.MEDIUM, TrainHorn.sizeForTenths(tenths), "tenths=" + tenths);
        }
        // 高音用小尺寸：v 1.4–2.0 → SMALL
        for (int tenths = 14; tenths <= 20; tenths++) {
            assertEquals(WhistleSize.SMALL, TrainHorn.sizeForTenths(tenths), "tenths=" + tenths);
        }
        // 两个边界对（0.6/0.7、1.3/1.4）单独钉死，防档位边界漂移
        assertEquals(WhistleSize.LARGE, TrainHorn.sizeForTenths(6));
        assertEquals(WhistleSize.MEDIUM, TrainHorn.sizeForTenths(7));
        assertEquals(WhistleSize.MEDIUM, TrainHorn.sizeForTenths(13));
        assertEquals(WhistleSize.SMALL, TrainHorn.sizeForTenths(14));
        // 进入特殊模式的默认 v = 1.0 落在 MEDIUM
        assertEquals(WhistleSize.MEDIUM, TrainHorn.sizeForTenths(TrainHorn.PITCH_TENTHS_DEFAULT));
    }

    @Test
    void heardPitchIsAnOctaveAroundTheOriginal() {
        assertEquals(0.5F, TrainHorn.heardPitch(0), 1.0E-6F);
        assertEquals(1.0F, TrainHorn.heardPitch(10), 1.0E-6F);
        assertEquals(2.0F, TrainHorn.heardPitch(20), 1.0E-6F);
        // 半程参考点：v=0.5 → 2^-0.5，v=1.5 → 2^0.5
        assertEquals((float) Math.pow(2.0D, -0.5D), TrainHorn.heardPitch(5), 1.0E-6F);
        assertEquals((float) Math.pow(2.0D, 0.5D), TrainHorn.heardPitch(15), 1.0E-6F);
        // 全程单调递增，且落在引擎 clamp [0.5, 2.0] 内（SoundEngine.calculatePitch）
        float previous = Float.NEGATIVE_INFINITY;
        for (int tenths = TrainHorn.PITCH_TENTHS_MIN; tenths <= TrainHorn.PITCH_TENTHS_MAX; tenths++) {
            float pitch = TrainHorn.heardPitch(tenths);
            assertTrue(pitch >= 0.5F && pitch <= 2.0F, "pitch out of clamp at tenths=" + tenths + ": " + pitch);
            assertTrue(pitch > previous, "pitch must rise with tenths at " + tenths + ": " + pitch);
            previous = pitch;
        }
    }

    @Test
    void pitchTextShowsOneDecimalWithoutFloatingPointNoise() {
        assertEquals("0.0", TrainHorn.pitchText(0));
        assertEquals("0.5", TrainHorn.pitchText(5));
        assertEquals("1.0", TrainHorn.pitchText(10));
        assertEquals("1.2", TrainHorn.pitchText(12));
        assertEquals("1.9", TrainHorn.pitchText(19));
        assertEquals("2.0", TrainHorn.pitchText(20));
        for (int tenths = 0; tenths <= 20; tenths++) {
            assertEquals(tenths / 10 + "." + tenths % 10, TrainHorn.pitchText(tenths), "tenths=" + tenths);
            assertEquals(tenths / 10.0D, TrainHorn.pitchValue(tenths), 1.0E-9D, "tenths=" + tenths);
        }
    }

    @Test
    void outOfRangeTenthsAreClampedBeforeAnyMapping() {
        assertEquals(0, TrainHorn.clampTenths(-3));
        assertEquals(20, TrainHorn.clampTenths(31));
        assertEquals(WhistleSize.LARGE, TrainHorn.sizeForTenths(-1));
        assertEquals(WhistleSize.SMALL, TrainHorn.sizeForTenths(99));
        assertEquals(0.5F, TrainHorn.heardPitch(-1), 1.0E-6F);
        assertEquals(2.0F, TrainHorn.heardPitch(99), 1.0E-6F);
        // 越界先在钳制后循环：99 钳到 20 再减一格 → 19；-5 钳到 0（下限）再回绕 → 20
        assertEquals(19, TrainHorn.cycleTenths(99));
        assertEquals(20, TrainHorn.cycleTenths(-5));
    }
}
