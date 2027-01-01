package dimblend.experience.mixin.compat.firefightingadd;

import com.mikoalopex.createfirefightingadd.content.kinetics.turbine.PipelineTurbineBlockEntity;
import dimblend.experience.compat.firefightingadd.PipelineTurbineReconcileAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * 为 {@link PipelineTurbineBlockEntity} 暴露受控的零流对账入口（Batch 0101）：
 * 当叶轮机早于源头 {@code FluidNetwork} 完成同刻 tick、而后者在本刻实际输液为 0 时，
 * 由 {@code PipelineTurbineFlowTracker} 在本刻 {@code LevelTickEvent.Post} 立刻把输出清零。
 */
@Mixin(value = PipelineTurbineBlockEntity.class, remap = false)
public abstract class PipelineTurbineReconcileMixin implements PipelineTurbineReconcileAccess {

    @Shadow
    private void updateFromPipePressure(float pressure) {
        throw new AssertionError();
    }

    @Override
    public void dimblend$reconcileZeroFlow() {
        this.updateFromPipePressure(0.0f);
    }
}
