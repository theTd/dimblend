package dimblend.experience.reward;

import dimblend.experience.advancement.guide.GuideTriggerHandler;
import dimblend.experience.advancement.guide.GuideTriggerRules;
import dimblend.experience.compat.create.TrainSculkAttribution;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 深暗「奖励车厢？」（Guide (8)）：监听奖励车厢（{@link RewardWagonContent#SOUND_TRAP}）上的
 * 幽匿感测体激活，按深暗区域门控授予对应触发玩家（无明确触发玩家时按规则兜底 24 格内最近深暗区玩家）。
 */
public final class RewardWagonTrapGuide {

    private RewardWagonTrapGuide() {
    }

    public static void onSculkSensorActivated(@Nullable Entity entity, Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel serverLevel)
                || !RewardWagonEvents.available()
                || !RewardWagonBuilder.inDimension(serverLevel)) {
            return;
        }
        try {
            if (!RewardWagonEvents.insideWagon(serverLevel, pos)) {
                return;
            }
            ServerPlayer direct = resolveDirectPlayer(entity);
            if (direct != null) {
                GuideTriggerHandler.grantDeeperRewardWagonTrap(direct);
                return;
            }
            if (!GuideTriggerRules.REWARD_WAGON_TRAP_ALLOW_NEARBY_FALLBACK) {
                return;
            }
            Vec3 worldCenter = TrainSculkAttribution.projectPosToWorld(serverLevel, pos);
            double maxDistSq = GuideTriggerRules.REWARD_WAGON_TRAP_FALLBACK_RADIUS
                    * GuideTriggerRules.REWARD_WAGON_TRAP_FALLBACK_RADIUS;
            ServerPlayer nearest = null;
            double nearestDistSq = maxDistSq;
            for (ServerPlayer player : serverLevel.players()) {
                if (!player.isAlive() || player.isSpectator()
                        || !GuideTriggerHandler.isInDeeperLane(serverLevel, player.blockPosition())) {
                    continue;
                }
                Vec3 playerWorld = TrainSculkAttribution.projectPlayerToWorld(serverLevel, player);
                double dSq = playerWorld.distanceToSqr(worldCenter);
                if (dSq <= nearestDistSq) {
                    nearestDistSq = dSq;
                    nearest = player;
                }
            }
            if (nearest != null) {
                GuideTriggerHandler.grantDeeperRewardWagonTrap(nearest);
            }
        } catch (RuntimeException | LinkageError ignored) {
            // 可选模组缺席或子世界已卸载时安静忽略
        }
    }

    @Nullable
    static ServerPlayer resolveDirectPlayer(@Nullable Entity entity) {
        if (entity instanceof ServerPlayer player) {
            return player;
        }
        if (entity instanceof Projectile projectile && projectile.getOwner() instanceof ServerPlayer owner) {
            return owner;
        }
        if (entity instanceof TraceableEntity traceable && traceable.getOwner() instanceof ServerPlayer owner) {
            return owner;
        }
        return null;
    }
}
