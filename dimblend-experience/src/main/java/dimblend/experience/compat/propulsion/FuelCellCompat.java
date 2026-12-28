package dimblend.experience.compat.propulsion;

import com.jesz.createdieselgenerators.CDGRegistries;
import com.jesz.createdieselgenerators.fuel_type.FuelType;
import dimblend.experience.Config;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.ModList;

/**
 * 燃料电池与外部模组（CDG 燃料表 / CCA 配置 / dimblend 配置）的胶水层（2026-12-28，Item 7）。
 *
 * <p>CDG 与 CCA 类型引用分别隔离在 {@link CdgLookup} / {@link CcaValues} 嵌套类里，
 * 且调用点都包在 try/catch(Throwable) 内——模组缺席或配置未加载时回退安全默认值，
 * 不会让 createpropulsion 单独在场时类加载失败。</p>
 */
public final class FuelCellCompat {

    public static final ResourceLocation CORAL_FLUID_ID = ResourceLocation.parse("createpropulsion:coral");
    public static final ResourceLocation CORAL_GENERATOR_ID =
            ResourceLocation.parse("createpropulsion:coral_generator");

    public static boolean cdgLoaded() {
        return ModList.get().isLoaded("createdieselgenerators");
    }

    public static boolean ccaLoaded() {
        return ModList.get().isLoaded("createaddition");
    }

    /** 流体注册名是否为已废弃的珊瑚流体（不依赖 Level，读档阶段即可安全判定）。 */
    public static boolean isCoralFluid(Fluid fluid) {
        if (fluid == null || fluid == Fluids.EMPTY) {
            return false;
        }
        return CORAL_FLUID_ID.equals(BuiltInRegistries.FLUID.getKey(fluid));
    }

    /** 只有 CDG {@code FuelType} 表里带合法组合式属性的流体才可进油箱；珊瑚流体恒拒绝。 */
    public static boolean isValidFuel(Level level, Fluid fluid) {
        if (level == null || fluid == null || fluid == Fluids.EMPTY) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.FLUID.getKey(fluid);
        if (id == null || CORAL_FLUID_ID.equals(id)) {
            return false;
        }
        if (!cdgLoaded()) {
            return false;
        }
        try {
            return CdgLookup.values(level, fluid) != null;
        } catch (Throwable cdgMissingOrUnloaded) {
            return false;
        }
    }

    /** 当前流体作为燃料电池燃料的每秒产电（非法燃料返回 0）。 */
    public static double fePerSec(Level level, Fluid fluid) {
        if (level == null || fluid == null || fluid == Fluids.EMPTY) {
            return 0.0D;
        }
        if (CORAL_FLUID_ID.equals(BuiltInRegistries.FLUID.getKey(fluid)) || !cdgLoaded()) {
            return 0.0D;
        }
        FuelValues values;
        try {
            values = CdgLookup.values(level, fluid);
        } catch (Throwable cdgMissingOrUnloaded) {
            return 0.0D;
        }
        if (values == null) {
            return 0.0D;
        }
        double[] cca = ccaValues();
        double extraLoss = extraLoss();
        return FuelCellRules.fePerSec(cca[0], cca[1], cca[2], extraLoss, values.strength(), values.speed(),
                FuelCellRules.formulaMode);
    }

    /** 当前 {@code fuel_cell_extra_loss}（配置未加载时回退默认 0.8）。 */
    public static double extraLoss() {
        try {
            return Config.isLoaded() ? Config.FUEL_CELL_EXTRA_LOSS.get() : FuelCellRules.DEFAULT_EXTRA_LOSS;
        } catch (Throwable unloaded) {
            return FuelCellRules.DEFAULT_EXTRA_LOSS;
        }
    }

    /** CCA 实时值 {feAtMaxRpm, maxStress, efficiency}，不可用时回退安全默认值。 */
    public static double[] ccaValues() {
        try {
            double[] live = CcaValues.live();
            if (live != null) {
                return live;
            }
        } catch (Throwable ccaMissingOrUnloaded) {
            // fall through
        }
        return new double[] {FuelCellRules.DEFAULT_FE_AT_MAX_RPM, FuelCellRules.DEFAULT_MAX_STRESS,
                FuelCellRules.DEFAULT_EFFICIENCY};
    }

    public record FuelValues(float strength, float speed, float burn) {
    }

    /** CDG 引用隔离点：仅当 {@code createdieselgenerators} 在场且已同步燃料表时加载。 */
    private static final class CdgLookup {

        private static FuelValues values(Level level, Fluid fluid) {
            var lookup = level.registryAccess().lookup(CDGRegistries.FUEL_TYPE).orElse(null);
            if (lookup == null) {
                return null;
            }
            FuelType type = FuelType.getTypeFor(lookup, fluid);
            if (type == null || type == FuelType.EMPTY || type.modular() == null) {
                return null;
            }
            float strength = type.modular().strength();
            float speed = type.modular().speed();
            float burn = type.modular().burn();
            if (!(strength > 0.0F) || !(speed > 0.0F) || !(burn > 0.0F)) {
                return null;
            }
            return new FuelValues(strength, speed, burn);
        }

        private CdgLookup() {
        }
    }

    /** CCA 引用隔离点：仅当 {@code createaddition} 在场且 COMMON 配置已加载时加载。 */
    private static final class CcaValues {

        private static double[] live() {
            if (!ccaLoaded()) {
                return null;
            }
            var spec = com.mrh0.createaddition.config.CommonConfig.COMMON_CONFIG;
            if (spec == null || !spec.isLoaded()) {
                return null;
            }
            double feAtMaxRpm = com.mrh0.createaddition.config.CommonConfig.FE_RPM.get();
            double maxStress = com.mrh0.createaddition.config.CommonConfig.MAX_STRESS.get();
            double efficiency = com.mrh0.createaddition.config.CommonConfig.ALTERNATOR_EFFICIENCY.get();
            if (!(feAtMaxRpm > 0.0D) || !(maxStress > 0.0D) || !(efficiency > 0.0D)) {
                return null;
            }
            return new double[] {feAtMaxRpm, maxStress, efficiency};
        }

        private CcaValues() {
        }
    }

    private FuelCellCompat() {
    }
}