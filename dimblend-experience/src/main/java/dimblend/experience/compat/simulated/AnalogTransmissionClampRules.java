package dimblend.experience.compat.simulated;

/**
 * 模拟传动器（{@code simulated:analog_transmission}）超速输出钳制与预计超速预警规则（Batch 0101 / 0101b）。
 *
 * <p>当理论输出转速超过 Create {@code maxRotationSpeed} 时，不再将传动比归零断开输出，
 * 而是返回精确的钳制传动比使实际输出严格封顶在 {@code ±maxRotationSpeed}；
 * 同时以<strong>预计（未钳制）输出转速</strong>为准判定是否超速，保留原有的“转速过快”护目镜降速提示。</p>
 */
public final class AnalogTransmissionClampRules {

    /** 容差，屏蔽减速侧（如 256 × 7/16 = 112 再乘 16/7）的 IEEE-754 浮点尾数误差。 */
    private static final double OVERSPEED_EPSILON = 1e-3D;
    private static final float CLAMPED_MATCH_TOLERANCE = 0.05f;

    private AnalogTransmissionClampRules() {
    }

    /**
     * 判定齿轮端经模拟传动器升速后，预计（未钳制）输出转速是否超过 Create 最大转速。
     *
     * <p>数学恒等性：模拟传动器在信号 {@code 1..14} 下的减速比为 {@code (15 - signal) / 16}，
     * 升速比为 {@code 16 / (15 - signal)}。若动力来自传动杆端（减速方向），
     * 齿轮端转速必然满足 {@code |wheelSpeed| <= maxSpeed * (15 - signal) / 16}，
     * 故用双精度判 {@code |wheelSpeed| * 16.0 / (15 - signal) > maxSpeed + 1e-3}
     * 既不会在减速侧误报，也能在升速侧精确识别预计超速。</p>
     *
     * @param wheelSpeed       内部齿轮端（{@code extraWheel}）当前理论转速
     * @param signal           模拟传动器当前红石信号（0..15）
     * @param maxRotationSpeed Create 服务端配置 {@code maxRotationSpeed}（默认 256）
     * @return 预计输出严格大于最大转速上限时返回 {@code true}；停机、信号 0 或 15 时返回 {@code false}
     */
    public static boolean isProjectedOverspeedForStepUp(float wheelSpeed, int signal, int maxRotationSpeed) {
        if (signal <= 0 || signal >= 15 || maxRotationSpeed <= 0 || !Float.isFinite(wheelSpeed)) {
            return false;
        }
        double absWheel = Math.abs((double) wheelSpeed);
        if (absWheel <= 0.0D) {
            return false;
        }
        double projected = absWheel * (16.0D / (double) (15 - signal));
        return projected > (double) maxRotationSpeed + OVERSPEED_EPSILON;
    }

    /**
     * 通用单步预计超速判定（基于原始未钳制传动比）。
     */
    public static boolean isProjectedOverspeed(float inputSpeed, float rawModifier, int maxRotationSpeed) {
        if (maxRotationSpeed <= 0 || !Float.isFinite(inputSpeed) || !Float.isFinite(rawModifier)) {
            return false;
        }
        if (inputSpeed == 0.0f || rawModifier == 0.0f) {
            return false;
        }
        return Math.abs((double) inputSpeed * (double) rawModifier) > (double) maxRotationSpeed + OVERSPEED_EPSILON;
    }

    /**
     * 按最大转速上限钳制单步传动比。
     *
     * @param inputSpeed       上游输入理论转速（可正可负，0 表示停机）
     * @param rawModifier      模拟传动器原本计算的传动比（如 {@code 1 / getRotationModifier()}）
     * @param maxRotationSpeed Create 服务端配置 {@code maxRotationSpeed}（默认 256）
     * @return 钳制后的传动比，保证 {@code |inputSpeed * result| <= maxRotationSpeed} 且保留符号
     */
    public static float clampModifier(float inputSpeed, float rawModifier, int maxRotationSpeed) {
        if (maxRotationSpeed <= 0 || !Float.isFinite(inputSpeed) || !Float.isFinite(rawModifier)) {
            return 0.0f;
        }
        float absInput = Math.abs(inputSpeed);
        if (absInput <= 0.0f || rawModifier == 0.0f) {
            return rawModifier;
        }
        float max = (float) maxRotationSpeed;
        if (Math.abs(inputSpeed * rawModifier) <= max) {
            return rawModifier;
        }
        float clamped = Math.copySign(max / absInput, rawModifier);
        while (Math.abs(inputSpeed * clamped) > max && clamped != 0.0f) {
            clamped = Math.nextAfter(clamped, 0.0f);
        }
        return clamped;
    }

    /**
     * 计算传动杆端回传到内部齿轮端（{@code target == extraWheel}）的传动比。
     *
     * <p>当齿轮端正以超速被钳制驱动传动杆端时，{@code RotationPropagator} 会对称回查
     * {@code shaft → extraWheel} 边的传导转速；若此处仍返回未钳制的原始减速比，
     * 会算出低于 {@code wheelSpeed} 的转速并反写覆盖上游齿轮端。
     * 当两侧同向且传动杆端正处于对应钳制转速时，返回精确互逆比 {@code wheelSpeed / shaftSpeed}
     * 保持网络稳定；其余情况按常规钳制减速比返回。</p>
     */
    public static float clampBackEdgeModifier(
            float shaftSpeed, float wheelSpeed, float rawDownModifier, int signal, int maxRotationSpeed) {
        if (signal >= 15 || maxRotationSpeed <= 0) {
            return 0.0f;
        }
        if (signal <= 0) {
            return clampModifier(shaftSpeed, 1.0f, maxRotationSpeed);
        }
        if (isProjectedOverspeedForStepUp(wheelSpeed, signal, maxRotationSpeed)
                && Float.isFinite(shaftSpeed) && shaftSpeed != 0.0f
                && Math.signum(shaftSpeed) == Math.signum(wheelSpeed)
                && rawDownModifier > 0.0f) {
            float clampedStepUp = clampModifier(wheelSpeed, 1.0f / rawDownModifier, maxRotationSpeed);
            float expectedClampedShaft = wheelSpeed * clampedStepUp;
            if (Math.abs(shaftSpeed - expectedClampedShaft) <= CLAMPED_MATCH_TOLERANCE) {
                float inverse = wheelSpeed / shaftSpeed;
                if (Float.isFinite(inverse) && Math.abs(shaftSpeed * inverse) <= (float) maxRotationSpeed) {
                    return inverse;
                }
            }
        }
        return clampModifier(shaftSpeed, rawDownModifier, maxRotationSpeed);
    }
}
