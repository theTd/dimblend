package dimblend.experience.compat.simulated;

/**
 * 模拟传动器（{@code simulated:analog_transmission}）超速输出钳制规则（Batch 0101）。
 *
 * <p>当理论输出转速超过 Create {@code maxRotationSpeed} 时，不再将传动比归零断开输出，
 * 而是返回精确的钳制传动比，使输出转速严格等于 {@code ±maxRotationSpeed} 且不会因 IEEE-754
 * 浮点舍入略微越界触发 Create {@code RotationPropagator} 破坏方块。</p>
 */
public final class AnalogTransmissionClampRules {

    private AnalogTransmissionClampRules() {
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
}
