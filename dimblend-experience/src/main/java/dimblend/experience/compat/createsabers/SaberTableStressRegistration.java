package dimblend.experience.compat.createsabers;

import com.simibubi.create.api.stress.BlockStressValues;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;

/**
 * 给 {@code create_sabers:saber_table} 注册 Create 应力影响（批次 1220 R3-B）。
 *
 * <p>零编译期依赖取方块：{@code BuiltInRegistries.BLOCK.getOptional("create_sabers:saber_table")}；
 * 必须在注册表冻结后（{@code FMLCommonSetupEvent#enqueueWork}）调用，确保 create_sabers 的方块
 * 已经登记。{@code BlockStressValues.IMPACTS}（Create 6.0.10 {@code SimpleRegistry<Block, DoubleSupplier>}）
 * 的语义是「1 RPM 的基础 impact」，注册 {@link SaberTableKineticRules#BASE_STRESS_IMPACT_PER_RPM}
 * 后实际应力随转速线性放大：256 RPM 时 16384 SU。</p>
 *
 * <p>本类只在 {@code DimBlend#commonSetup} 同时确认 {@code create_sabers} 与 {@code create} 在场后
 * 才被调用（类加载即触发 Create 的 {@code BlockStressValues} 类初始化）。</p>
 */
public final class SaberTableStressRegistration {

    public static final ResourceLocation SABER_TABLE_ID =
            ResourceLocation.fromNamespaceAndPath("create_sabers", "saber_table");

    private static boolean registered;

    /** 幂等注册；方块不存在（版本改名/缺 mod）时安静跳过并返回 false。 */
    public static boolean register() {
        if (registered) {
            return true;
        }
        Block saberTable = BuiltInRegistries.BLOCK.getOptional(SABER_TABLE_ID).orElse(null);
        if (saberTable == null) {
            return false;
        }
        BlockStressValues.IMPACTS.register(saberTable, () -> SaberTableKineticRules.BASE_STRESS_IMPACT_PER_RPM);
        registered = true;
        return true;
    }

    private SaberTableStressRegistration() {
    }
}