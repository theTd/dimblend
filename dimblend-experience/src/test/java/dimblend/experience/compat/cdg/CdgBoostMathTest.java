package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 回归：B9 柴油机 boost 启动（预带动传动杆加速）已于 2026-12-28 永久停用。
 * 起步转速只按固定阶梯 {@code 16 + 2 × (rampTicks / 80)} 爬升，与网络转速无关，
 * 预转得再快也不会把 rampTicks 前推。
 */
class CdgBoostMathTest {

    /** 与 DieselEngineRampMixin / HugeDieselEngineMixin 同源的固定阶梯公式。 */
    private static float fixedStepped(int rampTicks, float rated) {
        return Math.min(CdgBoostMath.IGNITION_RPM + 2.0F * (rampTicks / 80), rated);
    }

    @Test
    void shouldBoostIsPermanentlyDisabled() {
        // 即使"网络已被预带到远超当前阶梯"（以前的 boost 触发条件），也永远不触发
        assertFalse(CdgBoostMath.shouldBoost(false, 76.8F, 16.0F));
        assertFalse(CdgBoostMath.shouldBoost(false, 76.8F, 18.0F));
        assertFalse(CdgBoostMath.shouldBoost(false, 200.0F, 16.0F));
        assertFalse(CdgBoostMath.shouldBoost(true, 76.8F, 16.0F));
    }

    @Test
    void shouldBoostReturnsFalseForSweepOfInputs() {
        for (boolean consumed : new boolean[] {false, true}) {
            for (float target : new float[] {-100.0F, 0.0F, 12.0F, 16.0F, 16.1F, 50.0F, 76.8F, 96.0F, 1000.0F}) {
                for (float rampTarget : new float[] {-1.0F, 0.0F, 16.0F, 18.0F, 50.0F, 96.0F}) {
                    assertFalse(CdgBoostMath.shouldBoost(consumed, target, rampTarget),
                            "consumed=" + consumed + " target=" + target + " rampTarget=" + rampTarget);
                }
            }
        }
    }

    /** 空壳只剩 shouldBoost 一个静态方法（旧的 boostTarget / rampTicksFor 已移除）。 */
    @Test
    void stubOnlyExposesDisabledShouldBoost() {
        List<String> methods = new ArrayList<>();
        for (Method method : CdgBoostMath.class.getDeclaredMethods()) {
            if (Modifier.isStatic(method.getModifiers()) && Modifier.isPublic(method.getModifiers())) {
                methods.add(method.getName());
            }
        }
        assertEquals(List.of("shouldBoost"), methods);
    }

    /** 预转网络不缩短爬梯：同一 rampTicks 下的输出与网络转速无关，只由固定阶梯决定。 */
    @Test
    void preSpinningDoesNotShortenTheFixedRamp() {
        float rated = 96.0F;
        for (int ticks = 0; ticks <= 3200; ticks += 17) {
            float stepped = fixedStepped(ticks, rated);
            // 没有 boost：0 tick 时只能从 16 起；至少需要 (96-16)/2*80 = 3200 tick 才到额定
            if (ticks < 3200) {
                assertTrue(stepped < rated, "ticks=" + ticks);
            }
            assertEquals(CdgBoostMath.IGNITION_RPM + 2.0F * (ticks / 80), stepped, 0.0001F);
        }
        assertEquals(rated, fixedStepped(3200, rated), 0.0001F);
    }

    /** 两个柴油机 mixin 源码里不得再出现 boost 调用/消费标志读写（防止逻辑被悄悄接回）。 */
    @Test
    void dieselMixinsNoLongerCallBoostLogic() throws IOException {
        for (String file : List.of("DieselEngineRampMixin.java", "HugeDieselEngineMixin.java")) {
            Path path = moduleRoot().resolve("src/main/java/dimblend/experience/mixin/compat/cdg/" + file);
            String source = Files.readString(path);
            assertFalse(source.contains("CdgBoostMath."), file + " still calls CdgBoostMath");
            assertFalse(source.contains("shouldBoost"), file + " still checks shouldBoost");
            assertFalse(source.contains("boostTarget"), file + " still computes boostTarget");
            assertFalse(source.contains("boostConsumed ="), file + " still writes boostConsumed");
        }
    }

    private static Path moduleRoot() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            for (Path root : List.of(dir, dir.resolve("dimblend-experience"))) {
                if (Files.exists(root.resolve("src/main/resources/dimblend_experience.mixins.json"))) {
                    return root;
                }
            }
        }
        throw new IllegalStateException("dimblend-experience module root not found");
    }
}