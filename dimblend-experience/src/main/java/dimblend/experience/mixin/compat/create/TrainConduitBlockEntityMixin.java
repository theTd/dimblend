package dimblend.experience.mixin.compat.create;

import java.util.List;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import dimblend.experience.compat.create.conduit.TrainConduitAccess;
import dimblend.experience.compat.create.conduit.TrainConduitRules;
import dimblend.experience.compat.create.conduit.TrainConduitStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 车载潮涌核心（2026-12-04）：<b>只有落在 Sable 子层级（plot）里的核心走本分支，
 * 地面核心一格都不改</b>。
 *
 * <p>为什么要覆盖原版重算：原版 {@code updateShape} 要求核心周围 3×3×3 全是
 * {@code isWaterAt}，载具上不可能成立；而且它的 {@code pos} 是 plot 坐标，
 * {@code applyEffects}/{@code updateDestroyTarget} 拿 plot 坐标做 AABB、距离和
 * {@code sendBlockUpdated} 都会指错地方。这里把「结构判定 + 水费 + 群体效果 + 索敌坐标」
 * 全部换掉，只保留原版的 hunting/ambient/粒子与渲染路径。</p>
 *
 * <p>注入点各自对应原版职责：</p>
 * <ul>
 *   <li>{@code serverTick} HEAD：每 tick 权威判定 + 整付 10 mB + 立即上效果/音效/同步；</li>
 *   <li>{@code updateShape} RETURN：服务端返回权威 active 并铺 42 格 geometry；
 *       客户端读同步 tag 的 active，<b>不读客户端水量</b>，也不伪造激活；</li>
 *   <li>{@code applyEffects} HEAD：改成全维度非旁观玩家（含未淋雨/远处玩家）后取消原版；</li>
 *   <li>{@code getDestroyRangeAABB} / {@code closerThan}：只把索敌中心从 plot 投影到世界坐标，
 *       仍用原版 8 格 + {@code isInWaterOrRain} 敌人筛选；</li>
 *   <li>{@code getUpdateTag} / {@code loadAdditional}：同步状态序号与 active/hunting；
 *       客户端按 42 格相对偏移重建 geometry，tag 缺席即清空车载状态。</li>
 * </ul>
 *
 * <p>全部 handler 为 private（静态目标配 private static），状态经
 * {@link TrainConduitAccess} 暴露给规则层与护目镜，mixin 包外不引用本类。</p>
 */
@Mixin(value = ConduitBlockEntity.class, remap = false)
public abstract class TrainConduitBlockEntityMixin implements TrainConduitAccess {

    @Shadow
    private boolean isActive;

    @Shadow
    private boolean isHunting;

    @Shadow
    @Final
    private List<BlockPos> effectBlocks;

    @Unique
    private TrainConduitStatus dimblend$trainStatus;

    @Unique
    private boolean dimblend$trainActive;

    @Unique
    private long dimblend$nextWaterTick;

    // ---------------------------------------------------------------- TrainConduitAccess

    @Override
    public TrainConduitStatus dimblend$trainStatus() {
        return this.dimblend$trainStatus;
    }

    @Override
    public boolean dimblend$trainActive() {
        return this.dimblend$trainActive;
    }

    @Override
    public boolean dimblend$trainHunting() {
        return this.isHunting;
    }

    @Override
    public long dimblend$nextWaterTick() {
        return this.dimblend$nextWaterTick;
    }

    @Override
    public void dimblend$setTrainStatus(TrainConduitStatus status) {
        this.dimblend$trainStatus = status;
    }

    @Override
    public void dimblend$setTrainActive(boolean active) {
        this.dimblend$trainActive = active;
        this.isActive = active;
    }

    @Override
    public void dimblend$setNextWaterTick(long tick) {
        this.dimblend$nextWaterTick = tick;
    }

    // ---------------------------------------------------------------- server tick

    @Inject(
            method = "serverTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/block/entity/ConduitBlockEntity;)V",
            at = @At("HEAD"), remap = false, require = 1, allow = 1)
    private static void dimblend$trainServerTick(Level level, BlockPos pos, BlockState state,
            ConduitBlockEntity blockEntity, CallbackInfo ci) {
        if (!TrainConduitRules.isTrainMode(level, pos)) {
            return;
        }
        TrainConduitRules.serverTick(level, pos, state, (TrainConduitAccess) blockEntity);
    }

    // ---------------------------------------------------------------- shape / geometry

    // javap：updateShape 有 2 条 return 边（水结构早退 false + 末尾判定），两个返回点都要改写。
    @Inject(
            method = "updateShape(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Ljava/util/List;)Z",
            at = @At("RETURN"), cancellable = true, remap = false, require = 2, allow = 2)
    private static void dimblend$trainShape(Level level, BlockPos pos, List<BlockPos> positions,
            CallbackInfoReturnable<Boolean> cir) {
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof TrainConduitAccess access)) {
            return;
        }
        // 地面核心（无同步 tag、也不在子层级）完全交给原版。
        if (access.dimblend$trainStatus() == null && !TrainConduitRules.isTrainMode(level, pos)) {
            return;
        }
        positions.clear();
        boolean active = access.dimblend$trainStatus() == TrainConduitStatus.ACTIVE && access.dimblend$trainActive();
        if (active) {
            TrainConduitRules.fillFramePositions(pos, positions);
        }
        cir.setReturnValue(active);
    }

    // ---------------------------------------------------------------- effects

    @Inject(
            method = "applyEffects(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Ljava/util/List;)V",
            at = @At("HEAD"), cancellable = true, remap = false, require = 1, allow = 1)
    private static void dimblend$trainEffects(Level level, BlockPos pos, List<BlockPos> positions,
            CallbackInfo ci) {
        if (!TrainConduitRules.isTrainMode(level, pos)) {
            return;
        }
        if (level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            TrainConduitRules.applyWorldEffect(serverLevel);
        }
        ci.cancel();
    }

    // ---------------------------------------------------------------- hunting coordinates

    @WrapOperation(
            method = {"updateDestroyTarget", "findDestroyTarget"},
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/entity/ConduitBlockEntity;"
                            + "getDestroyRangeAABB(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/AABB;"),
            remap = false, require = 2, allow = 2)
    private static AABB dimblend$trainDestroyRange(BlockPos pos, Operation<AABB> original,
            @Local(argsOnly = true) Level level) {
        if (!TrainConduitRules.isTrainMode(level, pos)) {
            return original.call(pos);
        }
        return TrainConduitRules.worldDestroyRange(level, pos);
    }

    @WrapOperation(
            method = "updateDestroyTarget",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/core/BlockPos;closerThan(Lnet/minecraft/core/Vec3i;D)Z"),
            remap = false, require = 1, allow = 1)
    private static boolean dimblend$trainCloserThan(BlockPos pos, Vec3i other, double distance,
            Operation<Boolean> original, @Local(argsOnly = true) Level level) {
        if (!TrainConduitRules.isTrainMode(level, pos)) {
            return original.call(pos, other, distance);
        }
        return TrainConduitRules.worldAnchor(level, pos).closerThan(other, distance);
    }

    // ---------------------------------------------------------------- sync

    @Inject(
            method = "getUpdateTag(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;",
            at = @At("RETURN"), remap = false, require = 1, allow = 1)
    private void dimblend$writeTrainTag(HolderLookup.Provider registries, CallbackInfoReturnable<CompoundTag> cir) {
        ConduitBlockEntity self = (ConduitBlockEntity) (Object) this;
        Level level = self.getLevel();
        if (level == null || !TrainConduitRules.isTrainMode(level, self.getBlockPos())) {
            return;
        }
        TrainConduitStatus status = this.dimblend$trainStatus;
        if (status == null) {
            return;
        }
        CompoundTag train = new CompoundTag();
        train.putInt(TrainConduitRules.TAG_STATUS, status.ordinal());
        train.putBoolean(TrainConduitRules.TAG_ACTIVE, this.dimblend$trainActive);
        train.putBoolean(TrainConduitRules.TAG_HUNTING, this.isHunting);
        cir.getReturnValue().put(TrainConduitRules.SYNC_TAG, train);
    }

    @Inject(
            method = "loadAdditional(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
            at = @At("TAIL"), remap = false, require = 1, allow = 1)
    private void dimblend$readTrainTag(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        if (!tag.contains(TrainConduitRules.SYNC_TAG)) {
            // tag 缺席 = 地面核心或已解体的载具：清掉车载状态，绝不留下"假激活"。
            this.dimblend$trainStatus = null;
            this.dimblend$trainActive = false;
            this.dimblend$nextWaterTick = 0L;
            this.effectBlocks.clear();
            return;
        }
        CompoundTag train = tag.getCompound(TrainConduitRules.SYNC_TAG);
        TrainConduitStatus status = TrainConduitStatus.fromOrdinal(train.getInt(TrainConduitRules.TAG_STATUS));
        boolean active = train.getBoolean(TrainConduitRules.TAG_ACTIVE);
        this.dimblend$trainStatus = status;
        this.dimblend$trainActive = active;
        this.isActive = active;
        this.isHunting = train.getBoolean(TrainConduitRules.TAG_HUNTING);
        this.effectBlocks.clear();
        if (active) {
            // 客户端靠这 42 个相对偏移让原版 ConduitRenderer 的 cage/eye/wind 与
            // nautilus 粒子正常跑——渲染器只读 effectBlocks，不需要客户端自己判水。
            TrainConduitRules.fillFramePositions(
                    ((BlockEntity) (Object) this).getBlockPos(), this.effectBlocks);
        }
    }
}
