package dimblend.experience.compat.simurail;

import dev.ryanhcode.sable.api.physics.force.ForceGroup;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dimblend.experience.DimBlend;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Simulated 结构图解按组读取点冲量。行进扰动由本模组施加，轴力由 Simurail 施加，
 * 后两组只调用 {@code QueuedForceGroup#recordPointForce}，不能再次累计冲量。
 *
 * <p>仅在 simurail 在场时注册（simurail 硬性依赖 sable；与 E8 mixin 的加载条件一致，
 * 保证 mixin 生效时分组必已注册）。</p>
 */
public final class TrainForceGroups {

    public static final DeferredRegister<ForceGroup> FORCE_GROUPS =
            DeferredRegister.create(ForceGroups.REGISTRY_KEY, DimBlend.MODID);

    /** E8 车架随机横向力。 */
    public static final DeferredHolder<ForceGroup, ForceGroup> LATERAL_FORCE =
            FORCE_GROUPS.register("lateral_force", () -> new ForceGroup(
                    Component.translatable("force_group." + DimBlend.MODID + ".lateral_force"),
                    null, 0xD94F9A, true));

    public static final DeferredHolder<ForceGroup, ForceGroup> BOGEY_DRIVE =
            FORCE_GROUPS.register("bogey_drive", () -> new ForceGroup(
                    Component.translatable("force_group." + DimBlend.MODID + ".bogey_drive"),
                    null, 0x20834F, true));

    public static final DeferredHolder<ForceGroup, ForceGroup> BOGEY_BRAKE =
            FORCE_GROUPS.register("bogey_brake", () -> new ForceGroup(
                    Component.translatable("force_group." + DimBlend.MODID + ".bogey_brake"),
                    null, 0xBA2437, true));

    private TrainForceGroups() {
    }
}
