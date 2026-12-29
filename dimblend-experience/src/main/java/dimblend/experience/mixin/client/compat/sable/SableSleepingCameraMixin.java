package dimblend.experience.mixin.client.compat.sable;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.experience.compat.sable.SableSleepTrackingRules;
import java.util.Optional;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 行进的 Sable 列车上睡觉时，相机帧内插值紧跟床位运动（2026-12-29，N1）。
 *
 * <p>优先级 1200（晚于 Sable 自身的 {@code CameraMixin}），在 {@code Camera#setup}
 * 调用 {@code setPosition(DDD)} 之后、第一人称/第三人称偏移之前把相机锚点直接设为
 * {@code clientSubLevel.renderPose(partialTick)} 变换后的世界床眼位。因为立即消费返回的
 * 可变 {@code Pose3dc} 并直接调用 {@code setPosition(DDD)}，不触发 20Hz 阶梯抖动。</p>
 */
@Mixin(value = Camera.class, priority = 1200)
public abstract class SableSleepingCameraMixin {

    @Shadow
    private float eyeHeight;

    @Shadow
    private float eyeHeightOld;

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Inject(
            method = "setup",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/Camera;setPosition(DDD)V",
                    shift = At.Shift.AFTER),
            require = 1,
            allow = 1)
    private void dimblend$trackSleepingBedCamera(BlockGetter level, Entity entity, boolean detached,
            boolean thirdPersonReverse, float partialTick, CallbackInfo ci) {
        if (!(entity instanceof LivingEntity living) || !living.isSleeping()) {
            return;
        }
        Optional<BlockPos> sleepingPos = living.getSleepingPos();
        if (sleepingPos.isEmpty()) {
            return;
        }
        BlockPos bedPos = sleepingPos.get();
        SubLevel subLevel = Sable.HELPER.getContaining(entity.level(), bedPos);
        if (!(subLevel instanceof ClientSubLevel clientSub) || clientSub.isRemoved()) {
            return;
        }
        double eye = Mth.lerp(partialTick, this.eyeHeightOld, this.eyeHeight);
        Pose3dc renderPose = clientSub.renderPose(partialTick);
        if (renderPose == null) {
            return;
        }
        Vec3 worldEye = renderPose.transformPosition(SableSleepTrackingRules.bedCameraLocal(bedPos, eye));
        if (worldEye != null && Double.isFinite(worldEye.x) && Double.isFinite(worldEye.y)
                && Double.isFinite(worldEye.z)) {
            this.setPosition(worldEye.x, worldEye.y, worldEye.z);
        }
    }
}
