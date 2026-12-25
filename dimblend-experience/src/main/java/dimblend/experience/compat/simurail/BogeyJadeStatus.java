package dimblend.experience.compat.simurail;

import java.util.Locale;
import java.util.Objects;

/**
 * 物理转向架（{@code simurail:physics_bogey}）Jade 状态行的纯判定。
 *
 * <p>本类<b>零 Minecraft / Simurail / Jade / Sable 依赖</b>：服务端快照（{@link BogeyJadeStatusSync}）
 * 与客户端兜底（{@code PhysicsBogeyJadeProvider}）只负责把各自的原始信号折算成 {@link Input}，
 * 优先级与文案 key 一律走这一份纯函数，避免两端各写一套 if 链后漂移。</p>
 *
 * <p>优先级（{@link #MIN_SPEED_HIGHEST_PRIORITY} = {@code true}，批次 1225 B6 决策：用户原话
 * 「最低速度即使刹车也会推动 要不将这一条的权重推到最高 只要启动了就显示 低转速甚至刹车 只要被推了就显示」）：</p>
 * <ol>
 *   <li>被不明力量推动中？—— <b>最高优先级</b>：只要转向架已启用且正在被执行最低速推着走就显示，
 *       压过过载刹车、主动刹车、被动刹车、驱动中（前进/后退）与闲置</li>
 *   <li>过载刹车中！（手动切换刹车解除）</li>
 *   <li>主动刹车中</li>
 *   <li>被动刹车中</li>
 *   <li>驱动中-前进 / 驱动中-后退</li>
 *   <li>闲置中 -.-</li>
 * </ol>
 *
 * <p>转向架被停用（{@code PhysicsBogeyOptions#enabled == false}）时恒为 {@link #IDLE}：
 * Simurail 的 {@code PhysicsBogeyAxle} 对停用转向架直接提前返回，红石、锁存与驱动都不施力。</p>
 */
public enum BogeyJadeStatus {

    /** 锁存满刹（无人值守 8 秒锁存或末影龙追逐末影刹车，二者共用同一张锁存表）。 */
    OVERLOAD_BRAKE("overload_brake"),
    /** 本转向架自身的红石刹车（{@code BRAKING} 有信号 / {@code BRAKING_INVERTED} 信号未满）。 */
    ACTIVE_BRAKE("active_brake"),
    /** 本架没收到刹车信号，但同一作用域（整列联挂编组 / 同一子层级）里有别的转向架正在刹车。 */
    PASSIVE_BRAKE("passive_brake"),
    /** 有动力输入，且输入方向使车架沿 {@code facing} 方向前进。 */
    DRIVING_FORWARD("driving_forward"),
    /** 有动力输入，且输入方向使车架逆 {@code facing} 方向后退。 */
    DRIVING_BACKWARD("driving_backward"),
    /** 速度不足导致被执行最低速（{@code MinimumSpeedState} 的「正在被推」集合）。 */
    MIN_SPEED_PUSH("min_speed_push"),
    /** 以上皆否。 */
    IDLE("idle");

    private static final BogeyJadeStatus[] VALUES = values();

    /** Jade 文案 key 前缀，完整 key = 前缀 + {@link #key()}。 */
    public static final String KEY_PREFIX = "jade.dimblend_experience.bogey.status.";

    /**
     * 「被动刹车中」的作用域：{@code true} = 整列联挂编组（经自动车钩伙伴聚类，
     * 见 {@link TrainDeadmanMath#cluster}）；{@code false} = 只看同一 Sable 子层级（同一节车厢）。
     */
    public static final boolean PASSIVE_BRAKE_WHOLE_CONSIST = true;

    /**
     * 「被不明力量推动中？」为最高优先级的决策开关，批次 1225 B6 用户原话锁定为 {@code true}：
     * 已启用（{@code enabled}）的转向架只要 {@link Input#minSpeedPushing()} 为真就显示
     * {@link #MIN_SPEED_PUSH}，排在过载刹车、主动刹车、被动刹车、驱动中（前进/后退）与闲置之前。
     * 原因：最低速推动即使踩着刹车、低转速甚至停转也照样把转向架推着走——只要被推了就显示。
     * 翻为 {@code false} 时退回最低优先级（只在无刹车、无驱动输入时显示）。停用转向架恒为
     * {@link #IDLE}，不受本开关影响。
     */
    public static final boolean MIN_SPEED_HIGHEST_PRIORITY = true;

    /** 驱动方向判定的速度死区（RPM）：{@code |getSpeed()| <= 1e-4} 视作无动力输入。 */
    public static final float DRIVE_SPEED_EPSILON = 1e-4F;

    /**
     * 与 Simurail {@code PhysicsBogeyControlMode} 同名的纯枚举（只有刹车相关语义，不引用 Simurail 类型）。
     * 顺序与上游一致，但映射只按 {@link #name()} 走 {@link #controlModeOf(String)}，不依赖 ordinal。
     */
    public enum ControlMode {
        /** 红石信号即刹车强度。 */
        BRAKING,
        /** 红石信号越强刹车越弱（满信号 = 不刹）。 */
        BRAKING_INVERTED,
        /** 红石信号是驱动强度，不是刹车（不产生主动刹车）。 */
        STRENGTH,
        /** 红石信号是反相驱动强度，不是刹车（不产生主动刹车）。 */
        STRENGTH_INVERTED
    }

    /**
     * 参与判定的原始事实（都已由调用方从服务端或客户端字段折算成纯值）。
     *
     * @param enabled            {@code PhysicsBogeyOptions#enabled}
     * @param overloadLatched    锁存满刹（服务端 {@code TrainDeadmanBrake.isLatched} / 客户端 {@code ClientDeadmanLatch}）
     * @param activeRedstoneBrake 本架原始红石刹车（{@link #activeRedstoneBrake(ControlMode, double)}）
     * @param passiveOtherBrake  作用域内存在<b>其它</b>正在刹车的转向架（不含本架）
     * @param driveDirection     驱动方向：正 = 沿 facing 前进，负 = 逆 facing 后退，0 = 无动力输入
     *                           （{@link #driveDirection(boolean, float, int, ControlMode, double)}）
     * @param minSpeedPushing    正在被执行最低速（{@code MinimumSpeedState.isActivelyPushing}）
     */
    public record Input(
            boolean enabled,
            boolean overloadLatched,
            boolean activeRedstoneBrake,
            boolean passiveOtherBrake,
            int driveDirection,
            boolean minSpeedPushing) {

        public Input {
            driveDirection = Integer.compare(driveDirection, 0);
        }
    }

    private final String key;

    BogeyJadeStatus(String key) {
        this.key = key;
    }

    /** 文案 key 的末段（小写下划线），同时也是 Jade 设置里的 uid 末段。 */
    public String key() {
        return key;
    }

    /** 翻译键：{@code jade.dimblend_experience.bogey.status.<key>}。 */
    public String translationKey() {
        return KEY_PREFIX + key;
    }

    /** 网络包里的紧凑 id（ordinal，1 字节）。 */
    public byte id() {
        return (byte) ordinal();
    }

    /** 由 {@link #id()} 还原；越界返回 {@code null}（解码侧跳过该条）。 */
    public static BogeyJadeStatus byId(int id) {
        return id >= 0 && id < VALUES.length ? VALUES[id] : null;
    }

    /**
     * Simurail {@code PhysicsBogeyControlMode} 的枚举名 → 纯 {@link ControlMode}。
     * 空值或未知名字回落到 {@link ControlMode#BRAKING}（上游 {@code PhysicsBogeyOptions} 的默认模式）。
     */
    public static ControlMode controlModeOf(String simurailModeName) {
        if (simurailModeName == null) {
            return ControlMode.BRAKING;
        }
        return switch (simurailModeName) {
            case "BRAKING_INVERTED" -> ControlMode.BRAKING_INVERTED;
            case "STRENGTH" -> ControlMode.STRENGTH;
            case "STRENGTH_INVERTED" -> ControlMode.STRENGTH_INVERTED;
            default -> ControlMode.BRAKING;
        };
    }

    /**
     * 「本架被通入红石信号而处于刹车」判据（对齐 Simurail {@code PhysicsBogeyBlockEntity#getBrakeStrength}）：
     * {@code BRAKING} 看强度 &gt; 0、{@code BRAKING_INVERTED} 看强度 &lt; 1；
     * {@code STRENGTH*} 模式下红石是驱动强度，不算刹车。
     *
     * <p>服务端读的是被 {@code PhysicsBogeyBrakeSignalCapMixin} 压过上限的
     * {@code getControlStrength()}：上限只会把正信号压小（不会把正信号变成 0），所以
     * 「&gt; 0 / &lt; 1」的正反判据不变；NaN 视作无信号。</p>
     */
    public static boolean activeRedstoneBrake(ControlMode mode, double controlStrength) {
        if (mode == null || Double.isNaN(controlStrength)) {
            return false;
        }
        double strength = Math.clamp(controlStrength, 0.0D, 1.0D);
        return switch (mode) {
            case BRAKING -> strength > 0.0D;
            case BRAKING_INVERTED -> strength < 1.0D;
            case STRENGTH, STRENGTH_INVERTED -> false;
        };
    }

    /**
     * 该控制模式下转向架当前是否有真实驱动力（对齐 Simurail {@code PhysicsBogeyBlockEntity#calculateStressApplied}）：
     * {@code STRENGTH} 的应力按 {@code getControlStrength()} 缩放、{@code STRENGTH_INVERTED} 按
     * {@code 1 - getControlStrength()} 缩放，有效强度为 0 时即便 {@code getSpeed() != 0}，
     * {@code PhysicsBogeyAxle} 也不施加任何驱动力；{@code BRAKING*} 模式的应力与红石强度无关，恒有驱动力。
     *
     * <p>与其他方法同口径：强度夹紧到 {@code [0, 1]}，NaN 视作无有效强度（{@code STRENGTH*} 返回
     * {@code false}）；{@code mode == null} 回落默认 {@link ControlMode#BRAKING}。</p>
     */
    public static boolean hasDriveForce(ControlMode mode, double controlStrength) {
        ControlMode effective = mode == null ? ControlMode.BRAKING : mode;
        if (effective == ControlMode.BRAKING || effective == ControlMode.BRAKING_INVERTED) {
            return true;
        }
        if (Double.isNaN(controlStrength)) {
            return false;
        }
        double strength = Math.clamp(controlStrength, 0.0D, 1.0D);
        return effective == ControlMode.STRENGTH ? strength > 0.0D : strength < 1.0D;
    }

    /**
     * 驱动方向：+1 = 有动力输入且使车架沿 {@code facing} 前进，-1 = 使车架后退，0 = 无动力输入。
     *
     * <p>符号依据（Simurail 源码核实）：
     * {@code PhysicsBogeyAxle#updateTrackForces} 第 500 行
     * {@code targetSpeed = bogey.getSpeed() * axleTargetSpeedFactor * bogey.getFacing().getAxisDirection().getStep()}，
     * 驱动力沿 {@code bogeyTrackFrame.direction}（与 {@code bogeyAxleFrame.direction} 同向）施加，
     * 而 {@code axleFrame} 默认方向 +X 经 {@code pivotPose} 的 {@code getJointOrientation()} 映射后
     * 正是 {@code bogey.getFacing()} 的轴向（EAST→+X、WEST→−X、SOUTH→+Z、NORTH→−Z）。
     * {@code getAxisDirection().getStep()} 对 EAST/SOUTH 为 +1、WEST/NORTH 为 −1，
     * 所以 {@code speed * step > 0} 即沿 facing 前进。{@code getSpeed()} 在过载或 tick 冻结时返回 0。</p>
     *
     * <p>三参重载等价于 {@code BRAKING} 模式（红石不决定驱动力），保留给只关心转速/朝向的调用方与既有单测。</p>
     *
     * @param enabled        {@code options.enabled}
     * @param speed          {@code PhysicsBogeyBlockEntity#getSpeed()}（Create 动力转速，RPM，带符号）
     * @param facingAxisStep {@code getFacing().getAxisDirection().getStep()}（±1）
     */
    public static int driveDirection(boolean enabled, float speed, int facingAxisStep) {
        return driveDirection(enabled, speed, facingAxisStep, ControlMode.BRAKING, 0.0D);
    }

    /**
     * 带控制模式与强度的驱动方向：先按 {@link #hasDriveForce(ControlMode, double)} 判是否有真实驱动力
     * （{@code STRENGTH} 强度 0 / {@code STRENGTH_INVERTED} 满强度时转速再高也返回 0），再按转速符号定方向。
     *
     * @param mode            {@code PhysicsBogeyOptions#controlMode} 折算出的纯枚举（null = {@code BRAKING}）
     * @param controlStrength {@code PhysicsBogeyBlockEntity#getControlStrength()}（0..1）
     */
    public static int driveDirection(boolean enabled, float speed, int facingAxisStep,
                                     ControlMode mode, double controlStrength) {
        if (!hasDriveForce(mode, controlStrength)) {
            return 0;
        }
        if (!enabled || facingAxisStep == 0 || Float.isNaN(speed)) {
            return 0;
        }
        double target = (double) speed * (double) facingAxisStep;
        if (target > DRIVE_SPEED_EPSILON) {
            return 1;
        }
        if (target < -DRIVE_SPEED_EPSILON) {
            return -1;
        }
        return 0;
    }

    /** 按现行权重（{@link #MIN_SPEED_HIGHEST_PRIORITY}）判定。 */
    public static BogeyJadeStatus resolve(Input input) {
        Objects.requireNonNull(input, "input");
        if (!input.enabled()) {
            return IDLE;
        }
        if (MIN_SPEED_HIGHEST_PRIORITY && input.minSpeedPushing()) {
            // 最高优先级：只要启动且被最低速推着走，过载/红石刹车/被动刹车/驱动/闲置一律让位
            return MIN_SPEED_PUSH;
        }
        if (input.overloadLatched()) {
            return OVERLOAD_BRAKE;
        }
        if (input.activeRedstoneBrake()) {
            return ACTIVE_BRAKE;
        }
        if (input.passiveOtherBrake()) {
            return PASSIVE_BRAKE;
        }
        if (input.driveDirection() > 0) {
            return DRIVING_FORWARD;
        }
        if (input.driveDirection() < 0) {
            return DRIVING_BACKWARD;
        }
        if (input.minSpeedPushing()) {
            return MIN_SPEED_PUSH;
        }
        return IDLE;
    }

    /** 稳定字符串（测试失败信息友好），形如 {@code active_brake}。 */
    @Override
    public String toString() {
        return key().toLowerCase(Locale.ROOT);
    }
}