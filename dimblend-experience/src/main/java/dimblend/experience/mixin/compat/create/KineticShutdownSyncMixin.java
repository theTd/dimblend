package dimblend.experience.mixin.compat.create;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.world.level.Level;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Create 动力网络停机漏同步修复（create-1.21.1-6.0.10）。
 *
 * <p><b>根因</b>：{@code GeneratingKineticBlockEntity#tick} 先跑 {@code super.tick()}（每 61 tick 一次
 * {@code validateKinetics}），再处理 {@code reActivateSource}。发电机刚停、校验恰好落在同一 tick 时，
 * {@code validateKinetics} 只把根节点的 {@code speed} 裸写成 0；随后 {@code updateGeneratedRotation}
 * 看到 0 == 0，跳过 {@code applyNewSpeed}，下游整网既不清速也不发包：客户端一直空转，
 * 服务端靠各成员自己的校验逐格清零（{@code removeSource} 先清速度，后面的
 * {@code detachKinetics} 因速度为 0 直接返回，所以也不发包）。</p>
 *
 * <p>字节码（javap -c）：{@code validateKinetics} 内只有 1 处 {@code PUTFIELD speed}（offset 105）。
 * 不碰同方法里的 {@code Level.getBlockEntity}——Simulated 已经 redirect 了它。</p>
 */
@Mixin(KineticBlockEntity.class)
public abstract class KineticShutdownSyncMixin {

    /**
     * 根节点停机：按 {@code applyNewSpeed(prev, 0)} 的原生顺序补齐收尾。
     * {@code detachKinetics} 必须在写 0 之前调用，否则 {@code RotationPropagator.handleRemoved} 直接返回。
     */
    @WrapOperation(
            method = "validateKinetics()V",
            at = @At(
                    value = "FIELD",
                    target = "Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;speed:F",
                    opcode = Opcodes.PUTFIELD),
            require = 1, allow = 1)
    private void dimblend$shutDownWholeNetwork(KineticBlockEntity instance, float newSpeed,
            Operation<Void> original) {
        Level level = instance.getLevel();
        float prevSpeed = instance.getTheoreticalSpeed();
        if (level == null || level.isClientSide || prevSpeed == 0.0F) {
            original.call(instance, newSpeed);
            return;
        }
        instance.detachKinetics();
        original.call(instance, 0.0F);
        instance.setNetwork(null);
        instance.onSpeedChanged(prevSpeed);
        instance.sendData();
    }

    /**
     * 兜底：校验把本节点清零（含两条 {@code removeSource()} 分支）就必须发包。
     * 比较理论转速而不是 {@code getSpeed()}：后者在过载时恒 0，会漏掉过载网络的清零。
     * 与上面的 {@code sendData} 重复无害——它只把坐标放进区块本 tick 的变更集合，仍是一个包；
     * 转速没有归零时不发包，稳态零流量。
     */
    @WrapMethod(method = "validateKinetics()V", require = 1, allow = 1)
    private void dimblend$syncWhenValidationStops(Operation<Void> original) {
        KineticBlockEntity self = (KineticBlockEntity) (Object) this;
        float prevSpeed = self.getTheoreticalSpeed();
        original.call();
        Level level = self.getLevel();
        if (level != null && !level.isClientSide && prevSpeed != 0.0F && self.getTheoreticalSpeed() == 0.0F) {
            self.sendData();
        }
    }
}
