package dimblend.experience.compat.create;

import com.simibubi.create.api.stress.BlockStressValues;
import java.lang.reflect.Method;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * 为未向 Create {@link BlockStressValues#IMPACTS} 注册静态应力值、但在 BE 中按固定配置扣应力的
 * Create 附属机械补齐注册表项，使 Create 原生 {@code KineticStats} 能够按统一格式渲染应力需求（Batch 1231）。
 */
public final class AddonStressRegistration {

    public static final ResourceLocation AERO_HYDRAULIC_REGULATOR_ID =
            ResourceLocation.fromNamespaceAndPath("aeronautics_utility_objects", "hydraulic_regulator");

    private static final double DEFAULT_AERO_REGULATOR_IMPACT = 8.0D;
    private static boolean registered;

    private AddonStressRegistration() {
    }

    /** 幂等补齐已知仅在 BE 中覆盖 {@code calculateStressApplied()} 的附属机械。 */
    public static void registerMissingImpacts() {
        if (registered) {
            return;
        }
        registered = true;
        Block regulator = BuiltInRegistries.BLOCK.getOptional(AERO_HYDRAULIC_REGULATOR_ID).orElse(null);
        if (regulator != null && BlockStressValues.getImpact(regulator) <= 0.0D) {
            BlockStressValues.IMPACTS.register(regulator, AddonStressRegistration::readAeroRegulatorImpact);
        }
    }

    public static double readAeroRegulatorImpact() {
        Method m = AeroConfigApi.REGULATOR_STRESS_IMPACT;
        if (m == null) {
            return DEFAULT_AERO_REGULATOR_IMPACT;
        }
        try {
            Object raw = m.invoke(null);
            if (raw instanceof Number n && Double.isFinite(n.doubleValue()) && n.doubleValue() >= 0.0D) {
                return n.doubleValue();
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return DEFAULT_AERO_REGULATOR_IMPACT;
    }

    private static final class AeroConfigApi {
        static final Method REGULATOR_STRESS_IMPACT = resolve();

        @Nullable
        private static Method resolve() {
            try {
                Class<?> cfg = Class.forName(
                        "com.enxv.aerouniversaljoint.AeroUniversalJointConfig",
                        false,
                        AddonStressRegistration.class.getClassLoader());
                return cfg.getMethod("regulatorStressImpact");
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return null;
            }
        }
    }
}
