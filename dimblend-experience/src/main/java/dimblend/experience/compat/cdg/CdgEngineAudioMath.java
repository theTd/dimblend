package dimblend.experience.compat.cdg;

/**
 * 三款 CDG 柴油机运转音的转速 → 音高换算（纯函数，双端安全，不引用任何客户端类）。
 *
 * <p>「沉稳重机档」（用户拍板 0.55–1.15）：</p>
 * <pre>
 * ratio = clamp(|实际转速| / max(额定转速, 1), 0, 1)
 * tone  = clamp(燃油 sound_pitch × 升级倍率, 0.7, 1.5)
 * gain  = 0.70 + 0.30 × (tone − 0.7) / 0.8
 * pitch = 0.55 + 0.60 × ratio × gain
 * </pre>
 *
 * <p>tone 的两端是 CDG 1.3.15 的实际极值：植物油/乙醇 0.7，汽油 1.0 × 涡轮 1.5。燃油与涡轮只缩放
 * 上升幅度，不抬高起点，所以任何组合都从 0.55 附近起步，额定时落在 0.97（植物油）到
 * 1.15（汽油 + 涡轮）。柴油额定约 1.02，80% 转速约 0.92，波动听得出来。</p>
 *
 * <p>下限 0.55 高于原版 {@code SoundEngine} 的 0.5 硬下限；上游巨型机的 {@code / 2} 会让音高
 * 长期贴在 0.5，这里不再使用。</p>
 */
public final class CdgEngineAudioMath {

    public static final float MIN_PITCH = 0.55F;
    public static final float MAX_PITCH = 1.15F;
    /** 实际转速不高于此值视为停转：不播放、不续播。 */
    public static final float SILENT_SPEED = 0.01F;

    private static final float TONE_LOW = 0.7F;
    private static final float TONE_HIGH = 1.5F;
    private static final float MIN_GAIN = 0.7F;

    private CdgEngineAudioMath() {
    }

    /** 轴是否真的在转（NaN / 无穷大视为停转）。 */
    public static boolean isTurning(float actualSpeed) {
        return Float.isFinite(actualSpeed) && Math.abs(actualSpeed) > SILENT_SPEED;
    }

    /** 实际转速占额定转速的比例，恒在 [0, 1]；额定值无效（≤1 或 NaN）时按 1 rpm 计。 */
    public static float speedRatio(float actualSpeed, float ratedSpeed) {
        if (!isTurning(actualSpeed)) {
            return 0.0F;
        }
        float rated = Math.abs(ratedSpeed);
        return Math.min(Math.abs(actualSpeed) / (rated > 1.0F ? rated : 1.0F), 1.0F);
    }

    /** 运转音音高，恒在 [{@link #MIN_PITCH}, {@link #MAX_PITCH}]。 */
    public static float pitch(float actualSpeed, float ratedSpeed, float fuelPitch, float upgradePitch) {
        float tone = fuelPitch * upgradePitch;
        if (Float.isNaN(tone)) {
            tone = 1.0F;
        }
        tone = Math.max(TONE_LOW, Math.min(TONE_HIGH, tone));
        float gain = MIN_GAIN + (1.0F - MIN_GAIN) * (tone - TONE_LOW) / (TONE_HIGH - TONE_LOW);
        float pitch = MIN_PITCH + (MAX_PITCH - MIN_PITCH) * speedRatio(actualSpeed, ratedSpeed) * gain;
        return Math.min(pitch, MAX_PITCH);
    }
}
