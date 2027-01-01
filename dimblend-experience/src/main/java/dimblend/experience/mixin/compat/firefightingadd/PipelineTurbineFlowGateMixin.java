package dimblend.experience.mixin.compat.firefightingadd;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mikoalopex.createfirefightingadd.content.kinetics.turbine.PipelineTurbineBlockEntity;
import dimblend.experience.compat.firefightingadd.PipelineTurbineFlowTracker;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 管道叶轮机压力门控（Batch 0101）：
 * 仅当 {@link PipelineTurbineFlowTracker} 确认该坐标处于允许流体（水/可燃燃料）的真实输液活跃状态时
 * 才放行读到的管压，并登记到活跃叶轮机集合以便本刻尾部严格零宽限对账；空管、缸满阻塞或输送粘稠/杂质流体时
 * 统一归零，让叶轮机立即卸载停机。
 */
@Mixin(targets = "com.mikoalopex.createfirefightingadd.content.kinetics.turbine.PipelineTurbineBlockEntity$TurbineFluidTransportBehaviour",
        remap = false)
public abstract class PipelineTurbineFlowGateMixin {

    @ModifyReturnValue(
            method = "readPipePressure(Lcom/mikoalopex/createfirefightingadd/content/kinetics/turbine/PipelineTurbineBlockEntity;)F",
            at = @At("RETURN"),
            require = 1,
            allow = 1,
            remap = false
    )
    private float dimblend$requireActiveAllowedFluidFlow(float original, PipelineTurbineBlockEntity turbine) {
        if (original <= 0.0f || turbine == null) {
            return 0.0f;
        }
        if (turbine.getLevel() instanceof ServerLevel serverLevel) {
            if (!PipelineTurbineFlowTracker.hasActiveAllowedFlow(serverLevel, turbine.getBlockPos())) {
                return 0.0f;
            }
            PipelineTurbineFlowTracker.trackActiveTurbine(serverLevel, turbine.getBlockPos());
        }
        return original;
    }
}
