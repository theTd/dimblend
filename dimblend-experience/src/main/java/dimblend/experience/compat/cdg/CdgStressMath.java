package dimblend.experience.compat.cdg;

/**
 * B13 柴油机护目镜「最大 / 实际」应力量口径（Item 29，纯函数，零依赖）。
 *
 * <p>护目镜容量块从单行「应力量」拆成两行：最大应力量（额定转速下的出力上限）与
 * 实际应力量（当前同步转速下的实时出力）。两者都是「容量 × 转速」在 SU 量纲上的
 * 换算，只是转速取数不同：</p>
 * <ul>
 * <li><b>容量</b>（SU/RPM，与当前转速无关）：普通/组合式取
 * {@code GeneratingKineticBlockEntity#calculateAddedStressCapacity()}
 * （<code>upgrade.getCapacity(fuelCapacity × height × fuelSpeed) / max(0.01, upgrade.getSpeed(fuelSpeed) × throttle)</code>，
 * 组合式已在方法内乘 {@code getHeight()}）；巨型取
 * {@code upgrade.getCapacity(getFuelCapacity(), be)}。</li>
 * <li><b>最大</b> = |容量 × 额定转速|，额定 =
 * {@code upgrade.getSpeed(fuelSpeed, be) × getThrottle()}（含涡轮倍率，throttle 由
 * B11 双端锁 1）。</li>
 * <li><b>实际</b> = |容量 × 当前同步转速|；普通/组合式读
 * {@code KineticBlockEntity#getSpeed()}（overStressed / 过载闩锁停转时为 0），
 * 巨型读轴 {@code PoweredEngineShaftBlockEntity#getSpeed()}。</li>
 * </ul>
 *
 * <p>口径核对（CDG 1.3.15 柴油燃料：普通 96 rpm/6144、组合式 96 rpm/8192、
 * 巨型 224 rpm/16384）：容量分别为 64 / 8192÷96×段数 / 16384÷224 SU/RPM；
 * 最大 6144 / 8192×段数 / 16384；点火 16 rpm 的实际 1024 / 1365×段数 / 1170。
 * 稳态（到额定且无波动）两行相同，爬梯/波动/闩锁期分开。普通机的数字是 CDG 原始数据，
 * 本模组实际取单台组合式的一半（柴油 48 rpm/4096，见 {@link CdgSmallEngineBalance}）。</p>
 */
public final class CdgStressMath {

    /**
     * 最大应力量 = |容量(SU/RPM) × 额定转速|。
     *
     * <p>显式按额定转速算，<b>不</b>读 {@code getGeneratedSpeed()}——后者在客户端被
     * 爬梯/波动 mixin 透传、在服务端被改写，且 D6 的读数替换先例说明它随时可能被
     * 别的 mixin 改口径；额定值是"这台机器的天花板"，必须来自升级件与 throttle。</p>
     */
    public static float maxStress(float capacity, float ratedSpeed) {
        return Math.abs(capacity * ratedSpeed);
    }

    /**
     * 实际应力量 = |容量(SU/RPM) × 当前同步转速|。
     *
     * <p>speed 取 {@code getSpeed()}（不是 {@code getTheoreticalSpeed()}）：网络过载
     * 或过载闩锁/引信期轴已停转，{@code getSpeed()} 归 0 → 实际显示 {@code 0 su}；
     * 负向转速（输出取反）取绝对值，与正向同等出力。</p>
     */
    public static float actualStress(float capacity, float speed) {
        return Math.abs(capacity * speed);
    }

    private CdgStressMath() {
    }
}
