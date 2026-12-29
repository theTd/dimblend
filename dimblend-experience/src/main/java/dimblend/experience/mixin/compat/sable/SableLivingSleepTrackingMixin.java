package dimblend.experience.mixin.compat.sable;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.experience.compat.sable.SableSleepTrackingRules;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 行进的 Sable 列车上睡觉时，每 tick 把睡觉实体位置同步到床的最新世界投影点（2026-12-29，N1）。
 *
 * <p>同时覆盖服务端（区块加载、碰撞箱、起身落点、其他玩家视角）与客户端（{@code xo/yo/zo} 与
 * {@code x/y/z} 连续步进，避免第三人称/其他玩家看到身体滞留原地）。</p>
 */
@Mixin(LivingEntity.class)
public abstract class SableLivingSleepTrackingMixin {

    @Inject(method = "tick", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$followMovingBed(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!self.isSleeping()) {
            return;
        }
        Optional<BlockPos> sleepingPos = self.getSleepingPos();
        if (sleepingPos.isEmpty()) {
            return;
        }
        BlockPos bedPos = sleepingPos.get();
        SubLevel subLevel = Sable.HELPER.getContaining(self.level(), bedPos);
        if (subLevel == null || subLevel.isRemoved()) {
            return;
        }
        Vec3 worldPos = subLevel.logicalPose().transformPosition(SableSleepTrackingRules.bedAnchorLocal(bedPos));
        if (worldPos != null && Double.isFinite(worldPos.x) && Double.isFinite(worldPos.y)
                && Double.isFinite(worldPos.z)) {
            self.setPos(worldPos.x, worldPos.y, worldPos.z);
            self.setDeltaMovement(Vec3.ZERO);
        }
    }
}
