package dimblend.experience.mixin;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.util.Either;
import dimblend.experience.spawner.SpawnerWaveRules;
import dimblend.experience.spawner.TotemBurst;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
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
 *       {@code serverTick} 开头先播 {@link TotemBurst}，再按 owner 分派：方块实体走
 *       {@code level.destroyBlock(pos, false)}（碎块粒子+破坏音、不掉方块不掉经验），
 *       漏斗矿车刷怪笼走 {@code discard()} 并补掉一个原版矿车物品。随后 {@code ci.cancel()} 结束本 tick。</li>
 * </ul>
 *
 * <p>纯规则在 {@link SpawnerWaveRules}（普通包），mixin 包内只有这个 mixin 类。</p>
 */
@Mixin(BaseSpawner.class)
public abstract class BaseSpawnerWaveLimitMixin {

    /** 已完成的产出波次数（持久化在 {@link SpawnerWaveRules#NBT_KEY}）。 */
    @Unique
    private int dimblend$spawnWaves;

    /** 本 tick 是否已经记过一个波次（同一 tick 多次成功加入只算一波）。 */
    @Unique
    private boolean dimblend$countedThisTick;

    @Inject(method = "load", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$loadSpawnWaves(Level level, BlockPos pos, CompoundTag tag, CallbackInfo ci) {
        this.dimblend$spawnWaves = tag.getInt(SpawnerWaveRules.NBT_KEY);
        this.dimblend$countedThisTick = false;
    }

    @Inject(method = "save", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$saveSpawnWaves(CompoundTag tag, CallbackInfoReturnable<CompoundTag> cir) {
        tag.putInt(SpawnerWaveRules.NBT_KEY, this.dimblend$spawnWaves);
    }

    /** 已到阈值：先播图腾特效再销毁，然后结束本 tick（不再生成、不再写计时）。 */
    @Inject(method = "serverTick", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$retireBeforeNextWave(ServerLevel level, BlockPos pos, CallbackInfo ci) {
        if (SpawnerWaveRules.shouldSelfDestruct(this.dimblend$spawnWaves)) {
            this.dimblend$retireSpawner(level, pos);
            ci.cancel();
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
    private static List<? extends Entity> dimblend$skipNearbyEntityCheck(ServerLevel level,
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
        }
        return added;
    }

    /**
     * 按 owner 销毁：方块实体 → 破坏方块（不掉落）；漏斗矿车 → 丢弃矿车并补一个原版矿车物品。
     */
    @Unique
    private void dimblend$retireSpawner(ServerLevel level, BlockPos pos) {
        TotemBurst.play(level, pos);
        Either<BlockEntity, Entity> owner = ((BaseSpawner) (Object) this).getOwner();
        if (owner != null) {
            Optional<BlockEntity> blockOwner = owner.left();
            if (blockOwner.isPresent()) {
                BlockEntity blockEntity = blockOwner.get();
                level.destroyBlock(blockEntity.getBlockPos(), false);
                return;
            }
            Optional<Entity> entityOwner = owner.right();
            if (entityOwner.isPresent()) {
                Entity entity = entityOwner.get();
                BlockPos where = entity.blockPosition();
                TotemBurst.play(level, where);
                Block.popResource(level, where, new ItemStack(Items.MINECART));
                entity.discard();
                return;
            }
        }
        // 兜底（vanilla 的两个实现都会给出 owner；这里防第三方 BaseSpawner 返回 null）。
        level.destroyBlock(pos, false);
    }
}
