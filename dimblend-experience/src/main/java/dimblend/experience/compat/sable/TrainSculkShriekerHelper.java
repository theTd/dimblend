package dimblend.experience.compat.sable;

import dimblend.experience.compat.create.TrainSculkAttribution;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.SpawnUtil;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/**
 * 批次 1229 N7/N8 运行时辅助：
 * <ul>
 *   <li>把 40~128 格外由列车声源触发的尖啸音效、黑暗效果与监守者低吼同步给车上归属/同编组乘客；</li>
 *   <li>当玩家在列车上（或附近存在 Sable 列车）满足条件召唤监守者时，严格避开全部列车水平投影与
 *       车底/车顶包围盒，只在列车周围实心地面上破土召唤监守者。</li>
 * </ul>
 */
public final class TrainSculkShriekerHelper {

    private static final int NEAR_SHRIEKER_ATTEMPTS = 32;

    private TrainSculkShriekerHelper() {
    }

    /** 远程列车触发尖啸时，给超出原版 64 格范围的归属与同编组乘客补发尖啸音效。 */
    public static void relayShriekSound(ServerLevel level, BlockPos shriekerPos, @Nullable UUID playerId) {
        if (level == null || shriekerPos == null || playerId == null) {
            return;
        }
        Vec3 shriekerWorld = TrainSculkAttribution.projectPosToWorld(level, shriekerPos);
        for (ServerPlayer recipient : resolveRecipients(level, playerId)) {
            Vec3 playerWorld = TrainSculkAttribution.projectPlayerToWorld(level, recipient);
            double dist = playerWorld.distanceTo(shriekerWorld);
            if (TrainSculkShriekerRules.needsRemoteShriekSound(dist)) {
                sendDirectSound(recipient, SoundEvents.SCULK_SHRIEKER_SHRIEK, SoundSource.BLOCKS,
                        1.6F, 0.75F, level.random.nextLong());
            }
        }
    }

    /** 远程列车触发尖啸回应时，给超出原版 40/80 格范围的归属与同编组乘客补发黑暗与低吼音效。 */
    public static void relayRespondEffects(
            ServerLevel level, BlockPos shriekerPos, int warningLevel,
            @Nullable UUID playerId, boolean fromTrain) {
        if (!fromTrain || level == null || shriekerPos == null || playerId == null || warningLevel <= 0) {
            return;
        }
        Vec3 shriekerWorld = TrainSculkAttribution.projectPosToWorld(level, shriekerPos);
        SoundEvent replySound = replySoundForLevel(warningLevel);
        for (ServerPlayer recipient : resolveRecipients(level, playerId)) {
            if (!recipient.isAlive() || recipient.isSpectator()) {
                continue;
            }
            Vec3 playerWorld = TrainSculkAttribution.projectPlayerToWorld(level, recipient);
            double dist = playerWorld.distanceTo(shriekerWorld);
            if (TrainSculkShriekerRules.needsRemoteDarkness(dist)) {
                MobEffectInstance existing = recipient.getEffect(MobEffects.DARKNESS);
                if (existing == null || existing.getDuration() < TrainSculkShriekerRules.DARKNESS_REFRESH_THRESHOLD_TICKS) {
                    recipient.addEffect(new MobEffectInstance(
                            MobEffects.DARKNESS, TrainSculkShriekerRules.DARKNESS_DURATION_TICKS, 0, false, false));
                }
            }
            if (replySound != null && TrainSculkShriekerRules.needsRemoteReplySound(dist)) {
                sendDirectSound(recipient, replySound, SoundSource.HOSTILE,
                        2.5F, 1.0F, level.random.nextLong());
            }
        }
    }

    /**
     * 当存在 Sable 列车环境时接管监守者生成：
     * <ul>
     *   <li>返回 {@link Optional#empty()}：无 Sable 或附近无任何列车，交回原版生成；</li>
     *   <li>返回 {@code Optional.of(true)}：已在列车周围安全地面成功生成监守者；</li>
     *   <li>返回 {@code Optional.of(false)}：存在列车但周围无合法实心地面，拒绝在车底/车上强行生成。</li>
     * </ul>
     */
    public static Optional<Boolean> trySummonWardenSafely(
            ServerLevel level, BlockPos shriekerPos, @Nullable UUID playerId, boolean fromTrain) {
        if (level == null || shriekerPos == null || !ModList.get().isLoaded("sable")) {
            return Optional.empty();
        }
        try {
            return SableWardenSpawner.trySummon(level, shriekerPos, playerId, fromTrain);
        } catch (RuntimeException | LinkageError ignored) {
            return TrainSculkShriekerRules.fallbackOnSpawnerFailure(fromTrain);
        }
    }

    @Nullable
    private static SoundEvent replySoundForLevel(int warningLevel) {
        return switch (warningLevel) {
            case 1 -> SoundEvents.WARDEN_NEARBY_CLOSE;
            case 2 -> SoundEvents.WARDEN_NEARBY_CLOSER;
            case 3 -> SoundEvents.WARDEN_NEARBY_CLOSEST;
            case 4 -> SoundEvents.WARDEN_LISTENING_ANGRY;
            default -> null;
        };
    }

    private static void sendDirectSound(
            ServerPlayer player, SoundEvent sound, SoundSource source, float volume, float pitch, long seed) {
        player.connection.send(new ClientboundSoundPacket(
                Holder.direct(sound), source,
                player.getX(), player.getY(), player.getZ(),
                volume, pitch, seed));
    }

    private static Set<ServerPlayer> resolveRecipients(ServerLevel level, UUID primaryId) {
        Set<ServerPlayer> result = new LinkedHashSet<>();
        ServerPlayer primary = level.getServer().getPlayerList().getPlayer(primaryId);
        if (primary != null && primary.serverLevel() == level && primary.isAlive() && !primary.isSpectator()) {
            result.add(primary);
            if (ModList.get().isLoaded("sable")) {
                result.addAll(SableWardenSpawner.consistMates(level, primary));
            }
        }
        return result;
    }

    private static final class SableWardenSpawner {

        private static List<ServerPlayer> consistMates(ServerLevel level, ServerPlayer player) {
            dev.ryanhcode.sable.sublevel.ServerSubLevel sub = playerSubLevel(level, player);
            if (sub == null) {
                return List.of();
            }
            return TrainSculkAttribution.collectConsistPlayers(level, sub);
        }

        private static Optional<Boolean> trySummon(
                ServerLevel level, BlockPos shriekerPos, @Nullable UUID playerId, boolean fromTrain) {
            List<AABB> expandedTrainBoxes = collectAllExpandedTrainBoxes(level);
            if (expandedTrainBoxes.isEmpty()) {
                return Optional.empty();
            }
            ServerPlayer player = playerId == null ? null : level.getServer().getPlayerList().getPlayer(playerId);
            if (player != null && player.serverLevel() != level) {
                player = null;
            }
            dev.ryanhcode.sable.sublevel.ServerSubLevel playerSub =
                    player == null ? null : playerSubLevel(level, player);
            boolean playerAboard = playerSub != null || (player != null && TrainSculkAttribution.isPlayerOnTrain(level, player));

            // 既不是车上触发、附近也没有任何列车贴近尖啸器：放行原版生成
            Vec3 shriekerWorld = TrainSculkAttribution.projectPosToWorld(level, shriekerPos);
            boolean trainNearShrieker = false;
            for (AABB box : expandedTrainBoxes) {
                if (box.inflate(10.0D, 8.0D, 10.0D).contains(shriekerWorld)) {
                    trainNearShrieker = true;
                    break;
                }
            }
            if (!playerAboard && !fromTrain && !trainNearShrieker) {
                return Optional.empty();
            }

            // 已确认与列车相关：此后任何异常均闭环返回 Optional.of(false)，绝不回退原版无排斥召唤。
            try {
                // 按玩家决策页口径：监守者始终在尖啸器附近实心地面钻出，同时严格避开全部列车禁区
                // （绝不卡进车底或刷在列车上）。若尖啸器本身在列车 plot 网格内，先投影到主世界坐标作为搜索原点。
                BlockPos searchOrigin = TrainSculkShriekerRules.resolveSummonSearchOrigin(
                        isInPlotGrid(level, shriekerPos), shriekerPos, shriekerWorld);
                if (trySpawnNearPosExcludingTrains(level, searchOrigin, 5, NEAR_SHRIEKER_ATTEMPTS, expandedTrainBoxes)
                        || trySpawnNearPosExcludingTrains(level, searchOrigin, 10, 48, expandedTrainBoxes)) {
                    return Optional.of(true);
                }
            } catch (RuntimeException | LinkageError ignored) {
                return Optional.of(false);
            }

            // 尖啸器周边全是悬空/无合法地面（或完全被车体遮挡）：宁可本次不生成，绝不卡进车底或刷上列车
            return Optional.of(false);
        }

        private static boolean trySpawnNearPosExcludingTrains(
                ServerLevel level, BlockPos origin, int rangeXz, int attempts, List<AABB> expandedTrainBoxes) {
            for (int attempt = 0; attempt < attempts; attempt++) {
                int dx = Mth.randomBetweenInclusive(level.random, -rangeXz, rangeXz);
                int dz = Mth.randomBetweenInclusive(level.random, -rangeXz, rangeXz);
                int x = origin.getX() + dx;
                int z = origin.getZ() + dz;
                if (trySpawnInColumn(level, x, z, origin.getY() + 6, origin.getY() - 6, expandedTrainBoxes)) {
                    return true;
                }
            }
            return false;
        }

        private static boolean trySpawnInColumn(
                ServerLevel level, int x, int z, int topY, int bottomY, List<AABB> expandedTrainBoxes) {
            int cx = x >> 4;
            int cz = z >> 4;
            if (level.getChunkSource().getChunkNow(cx, cz) == null) {
                return false;
            }
            if (dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.isInPlotGrid(level, cx, cz)) {
                return false;
            }
            int clampedTop = Math.min(topY, level.getMaxBuildHeight() - 4);
            int clampedBottom = Math.max(bottomY, level.getMinBuildHeight() + 1);
            BlockPos.MutableBlockPos feet = new BlockPos.MutableBlockPos();
            BlockPos.MutableBlockPos below = new BlockPos.MutableBlockPos();
            for (int y = clampedTop; y >= clampedBottom; y--) {
                feet.set(x, y, z);
                below.set(x, y - 1, z);
                if (!level.getWorldBorder().isWithinBounds(feet)) {
                    return false;
                }
                if (!TrainSculkShriekerRules.isClearOfAllTrains(x, y, z, expandedTrainBoxes)) {
                    return false;
                }
                BlockState belowState = level.getBlockState(below);
                BlockState feetState = level.getBlockState(feet);
                if (!SpawnUtil.Strategy.ON_TOP_OF_COLLIDER.canSpawnOn(level, below, belowState, feet, feetState)) {
                    continue;
                }
                if (!feetState.getFluidState().isEmpty()) {
                    continue;
                }
                BlockPos head1 = feet.above();
                BlockPos head2 = feet.above(2);
                if (!level.getBlockState(head1).getCollisionShape(level, head1).isEmpty()
                        || !level.getBlockState(head2).getCollisionShape(level, head2).isEmpty()) {
                    continue;
                }
                Warden warden = EntityType.WARDEN.create(level, null, feet.immutable(), MobSpawnType.TRIGGERED, false, false);
                if (warden != null) {
                    if (warden.checkSpawnRules(level, MobSpawnType.TRIGGERED)
                            && warden.checkSpawnObstruction(level)) {
                        level.addFreshEntityWithPassengers(warden);
                        return true;
                    }
                    warden.discard();
                }
            }
            return false;
        }

        private static List<AABB> collectAllExpandedTrainBoxes(ServerLevel level) {
            dev.ryanhcode.sable.api.sublevel.SubLevelContainer container =
                    dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
            if (container == null) {
                return List.of();
            }
            List<AABB> boxes = new ArrayList<>();
            for (dev.ryanhcode.sable.sublevel.SubLevel sub : container.getAllSubLevels()) {
                if (!(sub instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel serverSub)
                        || serverSub.isRemoved() || serverSub.getLevel() != level) {
                    continue;
                }
                dev.ryanhcode.sable.companion.math.BoundingBox3dc bb = serverSub.boundingBox();
                if (bb == null) {
                    continue;
                }
                AABB worldBb = new AABB(bb.minX(), bb.minY(), bb.minZ(), bb.maxX(), bb.maxY(), bb.maxZ());
                boxes.add(TrainSculkShriekerRules.expandTrainExclusion(worldBb));
            }
            return boxes;
        }

        @Nullable
        private static dev.ryanhcode.sable.sublevel.ServerSubLevel playerSubLevel(
                ServerLevel level, ServerPlayer player) {
            dev.ryanhcode.sable.companion.SubLevelAccess attached =
                    dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player);
            if (attached instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel serverSub && !serverSub.isRemoved()) {
                return serverSub;
            }
            Object containing = dev.ryanhcode.sable.Sable.HELPER.getContaining(level, player.blockPosition());
            if (containing instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel serverSub && !serverSub.isRemoved()) {
                return serverSub;
            }
            return null;
        }

        private static boolean isInPlotGrid(ServerLevel level, BlockPos pos) {
            return dev.ryanhcode.sable.companion.SableCompanion.INSTANCE
                    .isInPlotGrid(level, pos.getX() >> 4, pos.getZ() >> 4);
        }
    }
}
