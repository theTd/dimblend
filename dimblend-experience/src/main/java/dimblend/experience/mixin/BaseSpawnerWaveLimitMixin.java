package dimblend.experience.mixin;

import java.util.List;
import java.util.function.Predicate;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.util.Either;
import dimblend.experience.spawner.SpawnerRetireHelper;
import dimblend.experience.spawner.SpawnerWaveRules;
import dimblend.experience.spawner.SpawnerWaveState;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 刷怪笼「不做周边同类实体检查 + 生成 8 波后自毁 + 图腾特效」（2026-11-29）。
 *
 * <ul>
 *   <li><b>去周边检查</b>：{@code serverTick} 里那次
 *       {@code ServerLevel#getEntities(EntityTypeTest, AABB, Predicate)} 只用来数
 *       {@code maxNearbyEntities}（1.21.1 源码 136-153 行）。{@code @Redirect} 直接返回
 *       {@code List.of()} —— 连 9×9×9 的实体扫描一起省掉，比把上限改成 {@code Integer.MAX_VALUE} 干净。</li>
 *   <li><b>波次计数</b>：{@code tryAddFreshEntityWithPassengers} 返回 true（至少一只真的进了世界）
 *       就把本 tick 标记为"有产出的波次"，并 +1；计数持久化在 NBT
 *       {@link SpawnerWaveRules#NBT_KEY}（{@code load}/{@code save} 双端），旧存档缺省 0。</li>
 *   <li><b>自毁</b>：达到 {@link SpawnerWaveRules#WAVE_LIMIT} 波的那一波照常生成；下一 tick
 *       {@code serverTick} 开头取消刷怪，交给 {@link SpawnerRetireHelper} 清除刷怪笼并播放一次图腾特效。
 *       方块自毁失败时，后续 tick 继续尝试。</li>
 * </ul>
 *
 * <p>客户端通过 {@link SpawnerWaveState} 读取已完成波数；每次计数后沿用方块实体更新包同步。</p>
 */
@Mixin(BaseSpawner.class)
public abstract class BaseSpawnerWaveLimitMixin implements SpawnerWaveState {

    /** 已完成的产出波次数（持久化在 {@link SpawnerWaveRules#NBT_KEY}）。 */
    @Unique
    private int dimblend$spawnWaves;

    /** 本 tick 是否已经记过一个波次（同一 tick 多次成功加入只算一波）。 */
    @Unique
    private boolean dimblend$countedThisTick;

    @Unique
    private boolean dimblend$retireBurstPlayed;

    @Unique
    private boolean dimblend$retiring;

    @Override
    public int dimblend$spawnWaves() {
        return this.dimblend$spawnWaves;
    }

    @Inject(method = "load", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$loadSpawnWaves(Level level, BlockPos pos, CompoundTag tag, CallbackInfo ci) {
        this.dimblend$spawnWaves = tag.getInt(SpawnerWaveRules.NBT_KEY);
        this.dimblend$countedThisTick = false;
        this.dimblend$retireBurstPlayed = false;
    }

    @Inject(method = "save", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$saveSpawnWaves(CompoundTag tag, CallbackInfoReturnable<CompoundTag> cir) {
        tag.putInt(SpawnerWaveRules.NBT_KEY, this.dimblend$spawnWaves);
    }

    /** 达到阈值后取消刷怪，直到笼子清除。 */
    @Inject(method = "serverTick", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$retireBeforeNextWave(ServerLevel level, BlockPos pos, CallbackInfo ci) {
        if (SpawnerWaveRules.shouldSelfDestruct(this.dimblend$spawnWaves)) {
            ci.cancel();
            if (!this.dimblend$retiring) {
                this.dimblend$retireSpawner(level, pos);
            }
            return;
        }
        this.dimblend$countedThisTick = false;
    }

    /** 周边同类实体数量检查直接给空列表：绕过 {@code maxNearbyEntities} 并省掉 9×9×9 扫描。 */
    @Redirect(
            method = "serverTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;getEntities("
                            + "Lnet/minecraft/world/level/entity/EntityTypeTest;"
                            + "Lnet/minecraft/world/phys/AABB;"
                            + "Ljava/util/function/Predicate;)Ljava/util/List;"
            ),
            require = 1,
            allow = 1
    )
    private List<? extends Entity> dimblend$skipNearbyEntityCheck(ServerLevel level,
                                                                 EntityTypeTest<Entity, ?> typeTest,
                                                                 AABB area,
                                                                 Predicate<? super Entity> selector) {
        return List.of();
    }

    /** 成功把实体加入世界 → 本 tick 记一个波次。 */
    @WrapOperation(
            method = "serverTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;"
                            + "tryAddFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)Z"
            ),
            require = 1,
            allow = 1
    )
    private boolean dimblend$countSpawnWave(ServerLevel level, Entity entity, Operation<Boolean> original) {
        boolean added = Boolean.TRUE.equals(original.call(level, entity));
        if (added && !this.dimblend$countedThisTick) {
            this.dimblend$countedThisTick = true;
            this.dimblend$spawnWaves = SpawnerWaveRules.nextWaveCount(this.dimblend$spawnWaves, true);
            Either<BlockEntity, Entity> owner = ((BaseSpawner) (Object) this).getOwner();
            BlockEntity blockEntity = owner == null ? null : owner.left().orElse(null);
            if (blockEntity != null) {
                blockEntity.setChanged();
                BlockPos blockPos = blockEntity.getBlockPos();
                BlockState state = level.getBlockState(blockPos);
                level.sendBlockUpdated(blockPos, state, state, Block.UPDATE_CLIENTS);
            }
        }
        return added;
    }

    @Unique
    private void dimblend$retireSpawner(ServerLevel level, BlockPos pos) {
        this.dimblend$retiring = true;
        try {
            Either<BlockEntity, Entity> owner = ((BaseSpawner) (Object) this).getOwner();
            Entity entity = owner == null ? null : owner.right().orElse(null);
            SpawnerRetireHelper.Result result;
            if (entity != null) {
                result = SpawnerRetireHelper.retireEntitySpawner(level, pos, entity, this.dimblend$retireBurstPlayed);
            } else {
                BlockEntity blockOwner = owner == null ? null : owner.left().orElse(null);
                result = SpawnerRetireHelper.retireBlockSpawner(level, pos, blockOwner, this.dimblend$retireBurstPlayed);
            }
            this.dimblend$retireBurstPlayed = result.burstPlayed();
        } finally {
            this.dimblend$retiring = false;
        }
    }
}
