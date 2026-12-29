package dimblend.experience.mixin.compat.simurail;

import com.crystaelix.simurail.api.math.Frame3d;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.experience.compat.simurail.ConsistBrakeStrength;
import dimblend.experience.compat.simurail.MinimumSpeedBridge;
import dimblend.experience.compat.simurail.PhysicsBogeyBrakeHoldRules;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 制动保持的<b>车轴力层</b>：施闸且未豁免时，全速域切断驱动力的来源项（批次 1205 · 条目 15）。
 *
 * <p>旧口径是"施闸且速度 &lt; 1 m/s 才断驱动"。它永远等不到：刹车力
 * {@code clamp(speed,-1,1)} 在 &gt; 1 m/s 已经饱和成常数，而驱动项是
 * {@code min(|diff|,|target|) * stress * 0.5}（目标速度附近近似 {@code 4×(T−v)}），
 * 普通车把信号压到 1/15 后均衡速度可能一直停在 &gt; 1 m/s，于是"进入刹车模式仍被外部输入
 * 动力推着走"（R5 §3.2）。现在只要 {@code brakeStrength > 0} 且非豁免就断，与速度无关。</p>
 *
 * <p>只改<b>施力调用点的实参</b>，不动 {@code calculateStressApplied()} 本体：Create 的
 * {@code KineticNetwork#add} 会把该返回值缓存进 {@code members}，只有 split/merge 才重算；
 * 全局改返回值不会即时生效，还会污染探头/护目镜读数。把这次的 {@code stress} 实参置 0
 * 让 {@code driveMag = 0}。过门/龙追期间另在两条施力路径限制 {@code brakeForce}，
 * 使每根轴最多消耗车体高于保底速度的 +X 动量，轨道反冲仍使用同一份冲量。</p>
 *
 * <p>实现选点（运行 jar {@code simurail-1.21.1-0.0.0-a+ecd2dd3.jar} 的 {@code javap -p -c} 核实）：
 * 两条施力路径 {@code updateTrackForces}/{@code updateWorldForces} 里各只有<b>一处</b>
 * {@code invokevirtual PhysicsBogeyBlockEntity.calculateStressApplied()F}，
 * 唯一落点就是 {@code driveMag}。{@code original.call(...)} 仍调用一次以保留原行为，
 * 只在需要切断时返回 0。</p>
 *
 * <p>判据与 {@code PhysicsBogeyZeroHoldMixin} 同源（{@link PhysicsBogeyBrakeHoldRules}
 * +{@link MinimumSpeedBridge} 豁免）。单测只覆盖规则本体；本混入必须实机看车才算验证。</p>
 */
@Mixin(PhysicsBogeyAxle.class)
public abstract class PhysicsBogeyAxleBrakeHoldMixin {

    @Unique
    private static final String TRACK_FORCES =
            "updateTrackForces(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;Ldev/ryanhcode/sable/api/physics/handle/RigidBodyHandle;D)V";
    @Unique
    private static final String WORLD_FORCES =
            "updateWorldForces(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;Ldev/ryanhcode/sable/api/physics/handle/RigidBodyHandle;D)V";
    @Unique
    private static final String STRESS_CALL =
            "Lcom/crystaelix/simurail/content/bogey/PhysicsBogeyBlockEntity;calculateStressApplied()F";

    @Shadow(remap = false) @Final private Frame3d globalTrackFrame;
    @Shadow(remap = false) @Final private Frame3d globalAxleFrame;

    // ecd2dd3 loads the completed brakeForce once, immediately before driveForce - brakeForce.
    // These slots include the native brake signal, config factor, contact mass and friction.
    @ModifyVariable(method = TRACK_FORCES, at = @At("LOAD"), index = 15, remap = false, require = 1, allow = 1)
    private double dimblend$limitTrackBrake(double brakeForce, ServerSubLevel subLevel,
                                            RigidBodyHandle handle, double timeStep) {
        return dimblend$limitBrake(brakeForce, globalTrackFrame.direction.x, subLevel, handle, timeStep);
    }

    @ModifyVariable(method = WORLD_FORCES, at = @At("LOAD"), index = 28, remap = false, require = 1, allow = 1)
    private double dimblend$limitWorldBrake(double brakeForce, ServerSubLevel subLevel,
                                            RigidBodyHandle handle, double timeStep) {
        return dimblend$limitBrake(brakeForce, globalAxleFrame.direction.x, subLevel, handle, timeStep);
    }

    @Unique
    private double dimblend$limitBrake(double force, double directionX, ServerSubLevel subLevel,
                                       RigidBodyHandle handle, double timeStep) {
        if (force * directionX <= 0.0) {
            return force;
        }
        double floor = MinimumSpeedBridge.brakeFloor(subLevel.getLevel(), subLevel.getUniqueId());
        if (floor == 0.0) {
            return force;
        }
        double vx = handle.getLinearVelocity(new Vector3d()).x;
        return PhysicsBogeyBrakeHoldRules.limitBrakeForce(force, directionX,
                subLevel.getMassTracker().getInverseMass(), timeStep, vx, floor);
    }

    /**
     * MixinExtras 的形参顺序是「被包裹调用的目标形参 → {@code Operation} → 捕获的外层方法形参」，
     * 所以 {@code Operation<Float> original} 必须紧跟接收者 {@code bogey}，不能放到最后：
     * 放到最后时 Mixin 会把 {@code ServerSubLevel} 当成 {@code Operation} 的槽位，首次加载
     * 直接抛 {@code InvalidInjectionException}。
     *
     * <p>{@code handle}/{@code timeStep} 保持与已验证版本相同的完整外层签名形状（MixinExtras 的
     * 捕获参数按顺序匹配），但新口径<b>不再读</b>速度：判据只看制动强度与豁免。</p>
     */
    @WrapOperation(
            method = TRACK_FORCES,
            at = @At(value = "INVOKE", target = STRESS_CALL),
            require = 1,
            allow = 1)
    private float dimblend$cutTrackDrive(PhysicsBogeyBlockEntity bogey, Operation<Float> original,
                                         ServerSubLevel subLevel, RigidBodyHandle handle, double timeStep) {
        return dimblend$driveStress(bogey, subLevel, original.call(bogey));
    }

    @WrapOperation(
            method = WORLD_FORCES,
            at = @At(value = "INVOKE", target = STRESS_CALL),
            require = 1,
            allow = 1)
    private float dimblend$cutWorldDrive(PhysicsBogeyBlockEntity bogey, Operation<Float> original,
                                         ServerSubLevel subLevel, RigidBodyHandle handle, double timeStep) {
        return dimblend$driveStress(bogey, subLevel, original.call(bogey));
    }

    @Unique
    private float dimblend$driveStress(PhysicsBogeyBlockEntity bogey, ServerSubLevel subLevel,
                                       float originalStress) {
        if (bogey == null || subLevel == null) {
            return originalStress;
        }
        ServerLevel serverLevel = subLevel.getLevel();
        boolean exempt = MinimumSpeedBridge.isExemptFromBrakeHold(serverLevel, subLevel.getUniqueId());
        double effectiveBrake = ConsistBrakeStrength.effectiveForSubLevel(
                serverLevel, subLevel, bogey.getBrakeStrength());
        if (!PhysicsBogeyBrakeHoldRules.shouldCutDrive(effectiveBrake, exempt)) {
            return originalStress;
        }
        return 0.0F;
    }
}
