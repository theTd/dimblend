package dimblend.experience.mixin.compat.simurail;

import com.crystaelix.simurail.api.math.Frame3d;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyAxle;
import com.crystaelix.simurail.content.track.TrackSegment;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 只读访问 {@code PhysicsBogeyAxle} 的轨道接触字段（批次 1205 · 条目 16）。
 *
 * <p>字段名与类型按运行 jar {@code simurail-1.21.1-0.0.0-a+ecd2dd3.jar} 的
 * {@code javap -p} 核实：{@code protected TrackSegment trackSegment}、
 * {@code protected Pose3dc trackSubLevelPose}、
 * {@code protected final Frame3d trackAxleFrame}、
 * {@code protected final Frame3d globalTrackFrame}。四个都是 protected，
 * 没有公共 getter，所以只开这四个访问器，不猜 {@code isOnTrack}/{@code TrackNode} 之类的 API。</p>
 *
 * <p>本接口只在 mixin 包内被 {@link PhysicsBogeyZeroHoldMixin} 引用（AGENTS.md 的
 * mixin 包纪律：包内非注册类不得被包外引用）。注册由整合者写入
 * {@code dimblend_experience.mixins.json} 的 simurail 组。</p>
 */
@Mixin(PhysicsBogeyAxle.class)
public interface PhysicsBogeyAxleTrackAccessor {

    /** 该轴当前贴着的轨道段；离轨时为 {@code null}。 */
    @Accessor(value = "trackSegment", remap = false)
    TrackSegment dimblend$trackSegment();

    /** 该轴接触时所用轨道子层级的位姿；主世界静轨是 {@code SimurailMath.POSE_I}。 */
    @Accessor(value = "trackSubLevelPose", remap = false)
    Pose3dc dimblend$trackSubLevelPose();

    /** 轨道子层级局部坐标下的车轴帧（{@code position}/{@code vertical} 供段内判据）。 */
    @Accessor(value = "trackAxleFrame", remap = false)
    Frame3d dimblend$trackAxleFrame();

    /** 已变换到世界坐标的轨面帧（{@code position} 是轨面点）。 */
    @Accessor(value = "globalTrackFrame", remap = false)
    Frame3d dimblend$globalTrackFrame();
}
