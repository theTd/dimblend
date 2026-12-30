package dimblend.experience.mixin.compat.coldsweat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.momosoftworks.coldsweat.common.blockentity.HearthBlockEntity;
import java.util.Set;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/**
 * 修复 Cold Sweat 2.4.2 壁炉/锅炉/冷冻盒扩散时的「实心块占坑毒死空气格」缺陷（handoff 2026-12-30）。
 *
 * <p>{@code HearthBlockEntity#tickPaths(II)V} 在偏移 547 先把 {@code tryPos} 写入 {@code pathLookup}，
 * 随后偏移 575 调 {@code canSpread(level, pathPos, tryPos, fromState, ...)} 检查的是<b>出发格</b>
 * {@code fromState}。因此紧邻空气的实心墙/楼板/楼梯进入 {@code paths} 后，再向外扩展时全部走入
 * {@code canSpread == false} 分支（偏移 596 {@code invalidPaths.add(tryPos)}），把尚未被空气到达的
 * 真实空气格永久锁死在 {@code pathLookup + invalidPaths} 里。</p>
 *
 * <p>本 mixin 包裹偏移 596 处 {@code invalidPaths.add(tryPos)}：撤销刚刚在偏移 547 写入
 * {@code pathLookup} 的占位且不写 {@code invalidPaths}，使后续真实空气流仍可进入该格；同时保留
 * 空气触达实心墙本身留在 {@code pathLookup} 中的语义，确保破墙/开门触发的 {@code onBlockUpdate}
 * 照常重建。不限 {@code getClass()}，使 {@code BoilerBlockEntity}/{@code IceboxBlockEntity} 同步受益。</p>
 */
@Mixin(value = HearthBlockEntity.class, remap = false)
public abstract class HearthSpreadNoPoisonMixin {

    @WrapOperation(
            method = "tickPaths(II)V",
            slice = @Slice(
                    from = @At(
                            value = "INVOKE",
                            target = "Lcom/momosoftworks/coldsweat/common/blockentity/HearthBlockEntity;"
                                    + "canSpread(Lnet/minecraft/world/level/Level;"
                                    + "Lnet/minecraft/core/BlockPos;"
                                    + "Lnet/minecraft/core/BlockPos;"
                                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                                    + "Lnet/minecraft/core/Direction;"
                                    + "Lnet/minecraft/core/Direction;"
                                    + "Lcom/momosoftworks/coldsweat/util/world/SpreadPath;)Z"
                    )
            ),
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/Set;add(Ljava/lang/Object;)Z",
                    ordinal = 0
            ),
            require = 1,
            allow = 1)
    private boolean dimblend$releaseBlockedNeighborClaim(
            Set<BlockPos> invalidPaths, Object tryPos, Operation<Boolean> original) {
        if (tryPos instanceof BlockPos pos) {
            ((HearthBlockEntity) (Object) this).getPathLookup().remove(pos);
        }
        return false;
    }
}
