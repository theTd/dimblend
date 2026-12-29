package dimblend.experience.mixin.compat.simurail;

import com.crystaelix.simurail.api.math.Frame3d;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.track.StraightTrackSegment;
import com.crystaelix.simurail.content.track.TrackSegment;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dimblend.experience.compat.simurail.ConsistBrakeStrength;
import dimblend.experience.compat.simurail.MinimumSpeedBridge;
import dimblend.experience.compat.simurail.PhysicsBogeyBrakeHoldRules;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 刹车停稳只清<b>世界 X 线速度</b>，而且只在 z=0 主线的水平 ±X 直轨上生效
 * （批次 1205 · 条目 16，答案 answers.md §9："仅对位于 z=0 的 x 轴向轨道上的物理转向架生效，其余完全不管"）。
 *
 * <p>旧实现每个物理步把 {@code vx/vy/vz/wx/wy/wz} 六个自由度全部取反。那会同时抹掉偏航
 * （{@code ANGULAR_Y}）、横向回中（{@code LINEAR_Z}）和 ±2.5° 微侧倾回正（{@code ANGULAR_X}），
 * 于是 {@code ChassisRailLock} 想把车头/车身拉正时被钉住，停车后车体歪在弯道或微侧倾窗口里
 * （R5 §4.2）。新实现只抵消 vx，角速度与 vy/vz 全部放行。</p>
 *
 * <p>为什么不能无条件按"车体纵轴"清：Z 向侧线、道岔、弯道都是既有玩法，字面 X-only 会在那些
 * 场景清错轴；用户已经明确接受"只在这条主线上生效、其余完全不管"，所以判定链收在
 * {@link PhysicsBogeyBrakeHoldRules#shouldZeroHold}（纯函数，单测覆盖全部几何分支）。</p>
 *
 * <p>注入点是 {@code sable$physicsTick} 的 TAIL：{@code updateAxles} 里两条
 * {@code axle.updateTrack(...)} 已经跑完，{@code getAxle(true/false)} 拿到的是本 tick 新鲜
 * 的 {@code trackSegment}/{@code trackSubLevelPose}/{@code trackAxleFrame}/{@code globalTrackFrame}。
 * 字段读取走 {@link PhysicsBogeyAxleTrackAccessor}（运行 jar {@code javap -p} 核实过）。</p>
 *
 * <p>单测只覆盖规则本体；物理步清零必须实机看车才算验证完（AGENTS.md 的 mixin 纪律）。</p>
 */
@Mixin(PhysicsBogeyBlockEntity.class)
public abstract class PhysicsBogeyZeroHoldMixin {

    @Inject(method = "sable$physicsTick", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$holdAtZero(ServerSubLevel subLevel, RigidBodyHandle handle, double timeStep,
            CallbackInfo ci) {
        if (subLevel == null || handle == null) {
            return;
        }
        PhysicsBogeyBlockEntity self = (PhysicsBogeyBlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        Vector3dc linear = handle.getLinearVelocity();
        if (linear == null) {
            return;
        }
        boolean exempt = MinimumSpeedBridge.isExemptFromBrakeHold(serverLevel, subLevel.getUniqueId());
        double effectiveBrake = ConsistBrakeStrength.effectiveForSubLevel(
                serverLevel, subLevel, self.getBrakeStrength());
        if (!PhysicsBogeyBrakeHoldRules.shouldHold(effectiveBrake, exempt, linear.length())) {
            return;
        }
        boolean inverted = self.isInverted();
        if (!PhysicsBogeyBrakeHoldRules.shouldZeroHold(
                self.getOptions().enabled,
                dimblend$sample(self.getAxle(true), inverted),
                dimblend$sample(self.getAxle(false), inverted))) {
            return;
        }
        if (linear.x() == 0.0D) {
            // 世界 X 已经是 0：没有可抵消的量，别在物理步尾部做无意义写入。
            return;
        }
        handle.addLinearAndAngularVelocity(
                PhysicsBogeyBrakeHoldRules.zeroHoldLinearDelta(linear), new Vector3d());
    }

    /**
     * 把一个车轴的轨道接触状态摘成纯规则可读的取样。缺段/缺帧/缺位姿一律返回 {@code null}
     * （= 不满足"新鲜有效"），规则层直接拒绝该载具。
     */
    @Unique
    private static PhysicsBogeyBrakeHoldRules.AxleSample dimblend$sample(PhysicsBogeyAxle axle, boolean inverted) {
        if (axle == null) {
            return null;
        }
        PhysicsBogeyAxleTrackAccessor accessor = (PhysicsBogeyAxleTrackAccessor) (Object) axle;
        TrackSegment segment = accessor.dimblend$trackSegment();
        Pose3dc pose = accessor.dimblend$trackSubLevelPose();
        Frame3d trackAxleFrame = accessor.dimblend$trackAxleFrame();
        Frame3d globalTrackFrame = accessor.dimblend$globalTrackFrame();
        if (segment == null || pose == null || trackAxleFrame == null || globalTrackFrame == null) {
            return null;
        }
        // SimuRail 自己的段内判据；与 updateTrack 里的调用同形，判据只有它一份。
        boolean inSegmentRange = segment.inSegmentRange(
                trackAxleFrame.position, trackAxleFrame.vertical, inverted);
        return new PhysicsBogeyBrakeHoldRules.AxleSample(
                segment instanceof StraightTrackSegment,
                inSegmentRange,
                segment.start(),
                segment.end(),
                new PhysicsBogeyBrakeHoldRules.PoseSample(
                        pose.position(), pose.orientation(), pose.rotationPoint(), pose.scale()),
                globalTrackFrame.position);
    }
}
