package dimblend.experience.compat.sable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * 行进列车上睡觉位置与相机跟随的纯坐标规则（2026-12-29，N1）。
 *
 * <p>原版 {@code LivingEntity#setPosToBed} 把实体放在 {@code (bedX + 0.5, bedY + 0.6875, bedZ + 0.5)}；
 * Sable 仅在入睡瞬间把它投影到世界坐标一次，之后 {@code isSleeping()} 跳过移动与实体吸附，
 * 导致列车开走后玩家与视角留在原地。每 tick 按 {@code subLevel.logicalPose()} 更新实体位置，
 * 客户端相机再按 {@code clientSubLevel.renderPose(partialTick)} 做帧内插值即可完全跟车。</p>
 */
public final class SableSleepTrackingRules {

    /** 原版 {@code LivingEntity#setPosToBed} 的床面局部 Y 偏移。 */
    public static final double BED_SURFACE_Y_OFFSET = 0.6875D;

    /** 床面锚点在子世界 plot 空间中的局部坐标。 */
    public static Vec3 bedAnchorLocal(BlockPos bedPos) {
        return new Vec3(bedPos.getX() + 0.5D, bedPos.getY() + BED_SURFACE_Y_OFFSET, bedPos.getZ() + 0.5D);
    }

    /** 含眼高偏移的局部相机锚点（沿车体局部 +Y 抬升，使倾斜车厢上眼位也随车旋转）。 */
    public static Vec3 bedCameraLocal(BlockPos bedPos, double eyeHeight) {
        double safeEye = Double.isFinite(eyeHeight) ? eyeHeight : 0.0D;
        return new Vec3(bedPos.getX() + 0.5D, bedPos.getY() + BED_SURFACE_Y_OFFSET + safeEye, bedPos.getZ() + 0.5D);
    }

    private SableSleepTrackingRules() {
    }
}
