package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 可控燃烧室音量钳制（2026-11-29）。
 */
class BurnerAudioRulesTest {

    private static final float EPS = 1.0E-5F;

    @Test
    void hotBurnerVolumeIsCappedAtOne() {
        // 红石拉满：heat = (61 + 1) * 1.1 = 67.1 → 原版音量 20.13
        float vanilla = 67.1F * 0.3F;
        assertEquals(BurnerAudioRules.MAX_VOLUME, BurnerAudioRules.clampVolume(vanilla), EPS,
                "高热不再把可闻半径放大到 300+ 格");
    }

    @Test
    void audibleRadiusStaysSixteenOnceVolumeExceedsOne() {
        // 原版 SoundEngine：最大可听距离 = max(volume, 1.0) * attenuation_distance(16)
        float attenuation = 16.0F;
        assertEquals(16.0F, Math.max(1.0F, BurnerAudioRules.clampVolume(20.1F)) * attenuation, EPS);
        assertEquals(16.0F, Math.max(1.0F, BurnerAudioRules.clampVolume(1.5F)) * attenuation, EPS,
                "点火音 1.5 也必须回落到 16 格");
    }

    @Test
    void heatGradientIsPreservedBelowOne() {
        // 低热：heat 1 → 0.3，原值（> 0.25）保持不变
        assertEquals(0.3F, BurnerAudioRules.clampVolume(1.0F * 0.3F), EPS);
        assertEquals(0.6F, BurnerAudioRules.clampVolume(2.0F * 0.3F), EPS);
        // 更冷的火焰不会低于 0.25（避免声音消失）
        assertEquals(BurnerAudioRules.MIN_VOLUME, BurnerAudioRules.clampVolume(0.0F), EPS);
        assertEquals(BurnerAudioRules.MIN_VOLUME, BurnerAudioRules.clampVolume(0.1F), EPS);
    }

    @Test
    void clampIsIdempotentAndMonotonic() {
        float[] inputs = {-3.0F, 0.0F, 0.25F, 0.3F, 0.9F, 1.0F, 1.5F, 20.13F, 1.0E4F};
        float previous = Float.NEGATIVE_INFINITY;
        for (float input : inputs) {
            float clamped = BurnerAudioRules.clampVolume(input);
            assertEquals(clamped, BurnerAudioRules.clampVolume(clamped), EPS, "幂等");
            assertTrue(clamped >= previous, "单调不减");
            assertTrue(clamped >= BurnerAudioRules.MIN_VOLUME && clamped <= BurnerAudioRules.MAX_VOLUME,
                    "始终落在区间内");
            previous = clamped;
        }
    }
}
