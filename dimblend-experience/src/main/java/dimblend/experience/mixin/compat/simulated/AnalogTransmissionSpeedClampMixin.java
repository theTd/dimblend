package dimblend.experience.mixin.compat.simulated;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.infrastructure.config.AllConfigs;
import dimblend.experience.compat.simulated.AnalogTransmissionClampRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 模拟传动器（{@code simulated:analog_transmission}）超速钳制（Batch 0101）：
 * 输出转速试图超过 Create 最大转速上限时，不再置 {@code oversaturated = true} 并断开输出，
 * 而是按最大转速输出；满信号 15 的主动离合断开与护目镜描述均保持原样。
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
            this.oversaturated = false;
            cir.setReturnValue(0.0f);
            return;
        }
        KineticBlockEntity wheel = this.getExtraKinetics();
        int maxSpeed = AllConfigs.server().kinetics.maxRotationSpeed.get();
        if (target == wheel) {
            this.oversaturated = false;
            float raw = this.signal == 0 ? 1.0f : this.getRotationModifier();
            float inputSpeed = ((KineticBlockEntity) (Object) this).getTheoreticalSpeed();
            cir.setReturnValue(AnalogTransmissionClampRules.clampModifier(inputSpeed, raw, maxSpeed));
        } else if (target == (Object) this) {
            this.oversaturated = false;
            float raw = this.signal == 0 ? 1.0f : 1.0f / this.getRotationModifier();
            float inputSpeed = wheel != null ? wheel.getTheoreticalSpeed() : 0.0f;
            cir.setReturnValue(AnalogTransmissionClampRules.clampModifier(inputSpeed, raw, maxSpeed));
        }
    }
}
