package dimblend.blocks.power.isotope;

/**
 * 同位素发电机嗡鸣的纯函数规则：距离滞回（16/19 格）、目标音量与每 tick 平滑步进。
 *
 * <p>与光剑嗡鸣（{@code SaberHumRules}）同一套电平口径，但省掉滑条/双持：只要发电机在附近
 * 处于运行状态（{@code ACTIVE == true}）就给出固定目标音量 {@link #HUM_VOLUME}。</p>
 *
 * <h2>为什么「要不要播」只认 {@link #targetVolume}</h2>
 * <p>起播门槛与音量共用同一次浮点计算：{@code targetVolume(...) > 0} 才保留/起播，避免出现
 * 「判据说该播、目标增益却是 0」导致的每 tick 起一条又立刻淡出的抖动。</p>
 */
public final class IsotopeGeneratorHumRules {
    /** 起播半径（格），与 {@code sounds.json} 的 {@code attenuation_distance: 16} 对齐。 */
    public static final double START_RADIUS = 16.0D;
    /** 起播半径平方（{@code 16²}）。 */
    public static final double START_RADIUS_SQ = START_RADIUS * START_RADIUS;
    /** 停播半径（格）：比起播半径多 3 格滞回带。 */
    public static final double STOP_RADIUS = 19.0D;
    /** 停播半径平方（{@code 19²}）。 */
    public static final double STOP_RADIUS_SQ = STOP_RADIUS * STOP_RADIUS;
    /** 扫描半径（格）：取停播半径向上取整，保证滞回带内的已跟踪声源也在每轮扫描视野里。 */
    public static final int SCAN_RADIUS = (int) Math.ceil(STOP_RADIUS);
    /** 运行中发电机的目标音量（实例增益，0..1）。 */
    public static final float HUM_VOLUME = 0.55F;
    /** 淡入口径：每 tick 抬升 {@code FADE_IN_STEP × 目标音量}（从 0 起约 5 tick 到位）。 */
    public static final float FADE_IN_STEP = 0.20F;
    /** 淡出口径：每 tick 衰减到当前的 {@code 1 − FADE_OUT_STEP}。 */
    public static final float FADE_OUT_STEP = 0.25F;
    /** 静音门限：降到这个值以下就 {@code stop()}，不在 SoundEngine 里留无声循环通道。 */
    public static final float SILENCE_THRESHOLD = 0.002F;

    private IsotopeGeneratorHumRules() {
    }

    /**
     * 音频输出这一刻是否真的能出声：{@code MASTER} 与 {@code BLOCKS} 两条滑条都 &gt; 0。
     * 任一条为 0（或 NaN）时引擎侧不会保留通道，必须整批硬停并清缓存。
     */
    public static boolean isAudioOutputAudible(float masterVolume, float blocksVolume) {
        return masterVolume > 0.0F && blocksVolume > 0.0F;
    }

    /** 目标实例音量：仅当声源方块此刻处于 {@code ACTIVE} 且未在淡出时取 {@link #HUM_VOLUME}，否则 0。 */
    public static float targetVolume(boolean activeAndAudible) {
        return activeAndAudible ? HUM_VOLUME : 0.0F;
    }

    /**
     * 该声源这一 tick 是否应「保持已有嗡鸣」或「新起一条嗡鸣」：
     * 目标音量为 0 直接否；已跟踪用停播半径（19 格），未跟踪用起播半径（16 格）。
     */
    public static boolean shouldKeepOrStart(boolean currentlyTracked, double distanceSq, boolean activeAndAudible) {
        if (targetVolume(activeAndAudible) <= 0.0F) {
            return false;
        }
        if (Double.isNaN(distanceSq)) {
            return false;
        }
        return distanceSq <= (currentlyTracked ? STOP_RADIUS_SQ : START_RADIUS_SQ);
    }

    /**
     * 单 tick 音量推进：向 {@code target} 平滑逼近，不越过目标、不越界。
     * 淡入每 tick 抬 {@code 0.20 × target}；淡出每 tick 衰减到当前的 {@code 1 − 0.25}
     * （以 {@link #SILENCE_THRESHOLD} 为下限的几何收敛，不会穿到负值）。
     */
    public static float stepVolume(float current, float target) {
        float from = clamp01(Float.isFinite(current) ? current : 0.0F);
        float to = clamp01(Float.isFinite(target) ? target : 0.0F);
        if (to > from) {
            float step = Math.max(FADE_IN_STEP * to, Float.MIN_VALUE);
            return Math.min(to, from + step);
        }
        if (to < from) {
            return Math.max(to, from - FADE_OUT_STEP * Math.max(from, SILENCE_THRESHOLD));
        }
        return from;
    }

    private static float clamp01(float value) {
        if (value < 0.0F) {
            return 0.0F;
        }
        return Math.min(value, 1.0F);
    }
}