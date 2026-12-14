package dimblend.experience.compat.createsabers;

/**
 * Create Sabers 光剑常亮嗡鸣的<b>纯函数</b>规则（q2_hum = {@code R16_SLIDER}，默认滑条 30%）。
 *
 * <p>本类刻意不含任何 Minecraft / 客户端类型：{@code SaberHumClient}（客户端 tick 扫描）
 * 与 {@code SaberHumSound}（{@code AbstractTickableSoundInstance}）都从这里取判据与音量曲线，
 * 于是 U 形滞回、双持加成与淡入淡出全部可以在单测里逐条钉死，不需要起游戏。</p>
 *
 * <h2>电平口径（为什么是 0.55）</h2>
 * <p>母带后的 {@code saber_hum.ogg} 是 −18.0 LUFS。按默认滑条 0.30 与 {@link #HUM_GAIN_SCALE}
 * = 0.55 得到实例增益 {@code 0.30 × 0.55 = 0.165}，即游戏内约 −33.6 LUFS，正好比
 * {@code create_sabers} 点火声 {@code on.ogg} 的有效电平（−25.2 LUFS）低约 8 dB——
 * 嗡鸣能听出来，但不会盖住点火与挥砍。</p>
 *
 * <h2>距离口径</h2>
 * <p>起播半径 16 格（与 {@code sounds.json} 的 {@code attenuation_distance: 16} 对齐），
 * 停播半径 19 格：中间 3 格是滞回带，玩家在边界来回走不会每 tick 开/关一条循环声。</p>
 *
 * <h2>为什么「要不要播」只认 {@link #targetVolume}</h2>
 * <p>早先的写法是开关里判 {@code configVolume > 0.0D}（double），增益里判
 * {@code (float) configVolume}——两者在 {@code 0 &lt; volume &lt; Float.MIN_VALUE} 的缝隙里
 * 会给出「应当播放、但目标增益是 0」的互相矛盾结论，结果是每 tick 起一条、下一 tick 淡出、
 * 再下一 tick 又起一条的抖动。现在唯一门槛就是 {@code targetVolume(...) > 0.0F}，
 * 起播与增益共用同一次浮点计算，不存在第二个口径。</p>
 */
public final class SaberHumRules {

    /** 起播半径（格）。 */
    public static final double START_RADIUS = 16.0D;
    /** 起播半径平方（{@code 16²}）。 */
    public static final double START_RADIUS_SQ = START_RADIUS * START_RADIUS;
    /** 停播半径（格）：比起播半径多 3 格滞回。 */
    public static final double STOP_RADIUS = 19.0D;
    /** 停播半径平方（{@code 19²}）。 */
    public static final double STOP_RADIUS_SQ = STOP_RADIUS * STOP_RADIUS;
    /** 双持两把光剑时的音量倍率。 */
    public static final float DUAL_WIELD_MULTIPLIER = 1.2F;
    /** 滑条 → 实例增益的标定系数（见类注释电平口径）。 */
    public static final float HUM_GAIN_SCALE = 0.55F;
    /** 淡入口径：每 tick 抬升 {@code FADE_IN_STEP × 目标音量}（从 0 起约 5 tick 到位）。 */
    public static final float FADE_IN_STEP = 0.20F;
    /** 淡出口径：每 tick 衰减到当前的 {@code 1 − FADE_OUT_STEP}。 */
    public static final float FADE_OUT_STEP = 0.25F;
    /** 静音门限：音量降到这个值以下就 {@code stop()}，不在 SoundEngine 里留一条无声循环通道。 */
    public static final float SILENCE_THRESHOLD = 0.002F;

    /**
     * 音频输出这一刻是否真的能出声：{@code MASTER} 与 {@code PLAYERS} 两条滑条都 &gt; 0。
     *
     * <p>两个方向都要判，因为它们在 {@code SoundEngine} 里走的是两条完全不同的路：
     * {@code MASTER = 0} 时 {@code listener.getGain() == 0}，{@code SoundEngine#play} 直接
     * 跳过注册（{@code "master volume was zero"}），实例既不在 {@code instanceToChannel}
     * 也不在 {@code tickingSounds}；{@code PLAYERS = 0} 时实例进了引擎，但下一次
     * {@code tickNonPaused} 会把通道停掉并从 {@code instanceToChannel} 里摘掉，
     * 只留下 {@code tickingSounds} 里的僵尸条目。两种情况下我们缓存的 {@code ACTIVE}
     * 都会变成「看着在播、其实没通道」，所以静音时必须整批硬停并清缓存。</p>
     *
     * <p>{@code NaN}（老版本配置文件里的坏值）按不可听处理：{@code NaN > 0} 为 {@code false}。</p>
     */
    public static boolean isAudioOutputAudible(float masterVolume, float playersVolume) {
        return masterVolume > 0.0F && playersVolume > 0.0F;
    }

    /**
     * 该玩家这一 tick 是否应该「保持已有嗡鸣」或「新起一条嗡鸣」。
     *
     * @param currentlyTracked 我们已经为这个玩家持有一条未停止的实例
     * @param distanceSq       到本地玩家的距离平方；本地玩家自己传 {@code 0}
     * @param litHands         亮起的光剑手数（0/1/2）
     * @param enabled          配置开关
     * @param configVolume     配置滑条（0.0 - 1.0）
     */
    public static boolean shouldKeepOrStart(boolean currentlyTracked, double distanceSq, int litHands,
            boolean enabled, double configVolume) {
        // 唯一门槛：与 SaberHumSound 每 tick 用的 targetVolume 同一条计算。
        if (targetVolume(litHands, enabled, configVolume) <= 0.0F) {
            return false;
        }
        if (Double.isNaN(distanceSq)) {
            return false;
        }
        // 已跟踪 → 用更远的停播半径；未跟踪 → 只有进入起播半径才起播（3 格滞回带）。
        return distanceSq <= (currentlyTracked ? STOP_RADIUS_SQ : START_RADIUS_SQ);
    }

    /**
     * 目标实例音量（{@code 0} = 应当淡出并停止）。
     *
     * <p>关闭、没有亮剑、滑条为 0 一律返回 {@code 0f}；双持乘 {@link #DUAL_WIELD_MULTIPLIER}，
     * 结果夹到 {@code [0, 1]}（{@code SoundEngine} 的通道音量本身也是这个上限）。</p>
     *
     * <p>注意这里<b>不</b>设最小起播音量：滑条拧到 0.001 时目标就是 {@code 0.00055}，
     * 不会被抬到 0.001。{@code SaberHumSound} 从 0 起播，靠
     * {@code AbstractTickableSoundInstance#canStartSilent() == true} 绕过
     * {@code SoundEngine#play} 的「音量为 0 就丢弃」分支（{@code SoundEngine.java:454}）。</p>
     */
    public static float targetVolume(int litHands, boolean enabled, double configVolume) {
        if (!enabled || litHands <= 0 || !(configVolume > 0.0D)) {
            return 0.0F;
        }
        float base = (float) configVolume * HUM_GAIN_SCALE;
        if (litHands >= 2) {
            base *= DUAL_WIELD_MULTIPLIER;
        }
        return clamp01(base);
    }

    /**
     * 单 tick 的音量推进：向 {@code target} 平滑逼近，绝不越过目标、绝不越界。
     *
     * <p>淡入每 tick 抬 {@code FADE_IN_STEP × target}（从 0 起 5 tick 到位）；
     * 淡出每 tick 衰减到当前的 {@code 1 − FADE_OUT_STEP}（几何收敛，不会穿到负值）。
     * 默认滑条下 0.165 → {@link #SILENCE_THRESHOLD} 约需 15 tick（0.75 s），
     * 比硬切更贴合收刀手感，且由 {@code SaberHumSound#tick} 在到达门限时停表。</p>
     *
     * <p>步长有 {@link Float#MIN_VALUE} 兜底：目标小到次正规数时
     * {@code FADE_IN_STEP * to} 会下溢成 0，那样 {@code from + step == from}，
     * 循环声会永远停在 0 音量上「假装在播」。加了下限以后，任何 {@code to > 0}
     * 都保证一个 tick 内严格走上去，且 {@code 0.0005} 这类小目标仍是 5 tick 收敛。</p>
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

    private SaberHumRules() {
    }
}
