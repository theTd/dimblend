package dimblend.experience.mixin.compat.simulated;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.infrastructure.config.AllConfigs;
import dimblend.experience.compat.simulated.AnalogTransmissionClampRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 模拟传动器（{@code simulated:analog_transmission}）超速钳制与预计超速预警（Batch 0101 / 0101b）：
 *
 * <ul>
 *   <li>当预计（未钳制）输出转速超过 Create 最大转速上限时，不再断开输出，而是按最大转速封顶输出；</li>
 *   <li>同时依据<strong>预计输出转速</strong>同步 {@code oversaturated} 标志，使原有的“转速过快 / 提醒降速”
 *       护目镜提示照常显示；</li>
 *   <li>满信号 15 的主动离合断开仍返回 0 并清除超速提示；上游停机/降速（含 {@code propagateMissingSource}
 *       未再触发 {@code propagateRotationTo} 的场景）在服务端 tick 尾部自动对齐并同步客户端。</li>
 * </ul>
 *
 * <p>走 {@code @Pseudo} 零编译期依赖，通过 public {@code getExtraKinetics()} 拿内部齿轮端，
 * 避免直接引用私有内部类 {@code AnalogTransmissionCogwheel}。</p>
 */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.analog_transmission.AnalogTransmissionBlockEntity",
        remap = false)
public abstract class AnalogTransmissionSpeedClampMixin {

    @Shadow(remap = false)
    private int signal;

    @Shadow(remap = false)
    private boolean oversaturated;

    @Shadow(remap = false)
    public abstract float getRotationModifier();

    @Shadow(remap = false)
    public abstract KineticBlockEntity getExtraKinetics();

    @Inject(
            method = "propagateRotationTo(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/core/BlockPos;ZZ)F",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1,
            remap = false
    )
    private void dimblend$clampInsteadOfDisconnect(KineticBlockEntity target, BlockState stateFrom, BlockState stateTo,
            BlockPos diff, boolean connectedViaAxes, boolean connectedViaCogs,
            CallbackInfoReturnable<Float> cir) {
        if (this.signal == 15) {
            dimblend$updateOversaturated(false);
            cir.setReturnValue(0.0f);
            return;
        }
        KineticBlockEntity wheel = this.getExtraKinetics();
        int maxSpeed = AllConfigs.server().kinetics.maxRotationSpeed.get();
        float wheelSpeed = wheel != null ? wheel.getTheoreticalSpeed() : 0.0f;
        boolean projectedOverspeed = AnalogTransmissionClampRules.isProjectedOverspeedForStepUp(
                wheelSpeed, this.signal, maxSpeed);
        if (target == wheel) {
            dimblend$updateOversaturated(projectedOverspeed);
            float raw = this.signal == 0 ? 1.0f : this.getRotationModifier();
            float shaftSpeed = ((KineticBlockEntity) (Object) this).getTheoreticalSpeed();
            cir.setReturnValue(AnalogTransmissionClampRules.clampBackEdgeModifier(
                    shaftSpeed, wheelSpeed, raw, this.signal, maxSpeed));
        } else if (target == (Object) this) {
            dimblend$updateOversaturated(projectedOverspeed);
            float raw = this.signal == 0 ? 1.0f : 1.0f / this.getRotationModifier();
            cir.setReturnValue(AnalogTransmissionClampRules.clampModifier(wheelSpeed, raw, maxSpeed));
        }
    }

    @Inject(
            method = "tick()V",
            at = @At("TAIL"),
            require = 1,
            allow = 1,
            remap = false
    )
    private void dimblend$reconcileProjectedOverspeed(CallbackInfo ci) {
        KineticBlockEntity self = (KineticBlockEntity) (Object) this;
        Level level = self.getLevel();
        if (level == null || level.isClientSide) {
            return;
        }
        KineticBlockEntity wheel = this.getExtraKinetics();
        float wheelSpeed = wheel != null ? wheel.getTheoreticalSpeed() : 0.0f;
        int maxSpeed = AllConfigs.server().kinetics.maxRotationSpeed.get();
        boolean projected = AnalogTransmissionClampRules.isProjectedOverspeedForStepUp(
                wheelSpeed, this.signal, maxSpeed);
        dimblend$updateOversaturated(projected);
    }

    @Unique
    private void dimblend$updateOversaturated(boolean projected) {
        if (this.oversaturated == projected) {
            return;
        }
        this.oversaturated = projected;
        KineticBlockEntity self = (KineticBlockEntity) (Object) this;
        Level level = self.getLevel();
        if (level != null && !level.isClientSide) {
            self.sendData();
        }
    }
}
