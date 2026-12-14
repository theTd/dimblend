package dimblend.experience.mixin.compat.simurail;

import com.crystaelix.simurail.content.automatic_coupler.AutomaticCouplerBlockEntity;
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintHandle;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The same connection ID used by Sable's dependency traversal, without loading an absent partner. */
@Mixin(AutomaticCouplerBlockEntity.class)
public interface AutomaticCouplerPartnerAccessor {
    @Accessor(value = "partnerSubLevelID", remap = false)
    UUID dimblend$getPartnerSubLevelId();

    /** 当前伙伴的坐标；null = 未连挂。充能对账用它判「是否真的断钩」。 */
    @Accessor(value = "partnerPos", remap = false)
    BlockPos dimblend$getPartnerPos();

    /**
     * 这条车钩此刻持有的 Sable 物理约束（{@code protected GenericConstraintHandle joint}）。
     *
     * <p>「是否真的挂着」的权威事实：{@code sable$physicsTick} 只在两端都加载、轴向一致时
     * 创建它，断钩时 {@code removeJoint()} 置空；它<b>不进存档</b>，所以重载后要等一次
     * 物理 tick 才恢复——这正是"活着的连挂"该有的语义。</p>
     *
     * <p><b>只有一个持有者。</b>创建方先看 {@code partner.joint == null} 再决定建不建，
     * 所以一端有 joint 时另一端必为 null。判"整车是否挂钩"必须两端都看，
     * 见 {@code RewardWagonTicker#hasLiveCoupling}。</p>
     */
    @Accessor(value = "joint", remap = false)
    GenericConstraintHandle dimblend$getJoint();
}
