package dimblend.experience.compat.createsabers;

/**
 * 军刀台（{@code create_sabers:saber_table}，create_sabers 2.0.1）动力规则的纯函数口径（批次 1220 R3-B）。
 *
 * <p>需求原话：「saber table 添加最小需求转速256rpm 应力消耗16384su」。</p>
 * <ul>
 *   <li><b>最小需求转速 256 RPM（硬门槛）</b>：Create 的 {@code IRotate#getMinimumRequiredSpeedLevel()}
 *       只有 0/10/30/100 四档、且 {@code KineticBlockEntity#isSpeedRequirementFulfilled()} 默认只影响
 *       提示文案，不会阻断军刀台 {@code tick()} 里 {@code craftProgress} 的推进。真正门槛由
 *       {@code SaberTableBlockEntityMixin} 把 {@code tick()} 内的 {@code getSpeed()} 调用点
 *       在 {@link #meetsMinimumSpeed(float)} 为假时改写为 0 实现——{@code craftProgress} 的增量
 *       变成 {@code clamp(0, 0, 64) / 64 / processingTime = 0}，进度原地冻结（不清零、不倒退），
 *       {@code super.tick()} 与动力学网络同步、settle 动画、配方解析照常运行。</li>
 *   <li><b>应力消耗 16384 SU</b>：Create 的 {@code BlockStressValues.IMPACTS} 语义是「1 RPM 时的基础
 *       impact」，{@code KineticNetwork#getActualStressOf(be) = impact × |RPM|}（{@code KineticNetwork.java:169-175}）。
 *       impact 注册为 {@link #BASE_STRESS_IMPACT_PER_RPM} = 64.0 SU/RPM，于是 256 RPM 时实际应力
 *       恰为 {@code 64 × 256 = 16384 SU}（即 {@link #STRESS_AT_MIN_RPM}）；128 RPM 时 8192 SU、
 *       64 RPM 时 4096 SU，0 RPM 时 0 SU。军刀台自身原先没有任何应力注册（全 JAR 无
 *       {@code BlockStressValues} 引用），因此护目镜原先什么也不显示；注册后
 *       {@code KineticBlockEntity#addToGoggleTooltip} 会自动出现
 *       「Stress Impact: &lt;n&gt; su at current speed」行。</li>
 * </ul>
 *
 * <p>256 RPM 正好等于整合包 {@code create-server.toml} 的 {@code maxRotationSpeed=256}：≥256 等价于
 * 必须正好跑在 256 RPM；超过 256 会被 Create 的 {@code RotationPropagator} 超速拆方块（上游行为，未改）。</p>
 */
public final class SaberTableKineticRules {

    /** 军刀台开始推进合成所需的最低转速（RPM，取绝对值比较）。 */
    public static final float MIN_REQUIRED_RPM = 256.0F;

    /** 护目镜 / 悬浮提示里展示用的整数转速文案参数（避免 float 格式化成 "256.0"）。 */
    public static final int MIN_REQUIRED_RPM_DISPLAY = 256;

    /** 1 RPM 对应的基础应力影响（SU/RPM）；256 RPM × 64 = 16384 SU。 */
    public static final double BASE_STRESS_IMPACT_PER_RPM = 64.0D;

    /** 门槛转速 256 RPM 时的实际应力（SU）：64 × 256 = 16384。 */
    public static final double STRESS_AT_MIN_RPM = MIN_REQUIRED_RPM * BASE_STRESS_IMPACT_PER_RPM;

    /** 最低转速提示的翻译键（zh_cn / zh_tw / en_us 三语同键，参数为 {@link #MIN_REQUIRED_RPM_DISPLAY}）。 */
    public static final String MIN_SPEED_TOOLTIP_KEY = "tooltip.dimblend_experience.saber_table.min_speed";

    /** {@code |speed| >= 256 RPM} 才算满足最低转速门槛（负转速是反向旋转，取绝对值）。 */
    public static boolean meetsMinimumSpeed(float speed) {
        return Math.abs(speed) >= MIN_REQUIRED_RPM;
    }

    /**
     * 是否需要红色「转速不足」提示：正在转（非 0）但低于 256 RPM。
     *
     * <p>0 RPM 不算（静止时 Create 默认不报转速不足，护目镜区只作灰色门槛说明），
     * 超载时 {@code KineticBlockEntity#getSpeed()} 本身归 0，也不会误报。</p>
     */
    public static boolean shouldWarnLowSpeed(float speed) {
        return speed != 0.0F && !meetsMinimumSpeed(speed);
    }

    /** 给定转速下的实际应力（SU）：{@code |speed| × 64}，与 Create 的 linear impact 口径一致。 */
    public static double stressAtSpeed(float speed) {
        return Math.abs((double) speed) * BASE_STRESS_IMPACT_PER_RPM;
    }

    private SaberTableKineticRules() {
    }
}