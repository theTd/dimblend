package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dimblend.experience.compat.cdg.LighterParity;
import dimblend.experience.compat.cookery.StoveSlimeIgnition;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import static dimblend.experience.ignition.IgnitionTargets.BLOCK_USE;

/**
 * 森罗厨房灶台的点火判定：CDG 打火机（开盖且够燃料）与原版黏液球都当作「能点火的物品」。
 *
 * <p>灶台的 {@code useItemOn} 里只有未点燃分支会判 {@code held.is(LIT_STOVE)}（第一次
 * {@code ItemStack#is(TagKey)}，{@code ordinal = 0}），通过后立刻走「火焰弹」那条
 * {@code is(Items.FIRE_CHARGE)}（第一次 {@code ItemStack#is(Item)}）→ 播
 * {@code SoundEvents.FIRECHARGE_USE} → {@code held.shrink(1)}，并顺带触发厨房自己的
 * {@code lit_the_stove} 进度触发器。把黏液球并进这两个判定，就能复用整条现成分支，
 * 不必另写一套点火逻辑。</p>
 *
 * <p>消耗走 {@code shrink} 的包装（{@code ordinal = 0}，也就是火焰弹分支那一处）而不是在判定口
 * 自己扣：创造模式用 {@code Player#hasInfiniteMaterials()} 跳过扣除（与
 * {@code ImmersiveBowlReturnMixin} 同一口径），扣完再通知
 * {@link StoveSlimeIgnition#onSlimeIgnited}，留给后续批次接「美味又易燃」进度。</p>
 *
 * <p>「已点燃」不靠分支推断：灶台点火的最后一步是 {@code Level#setBlockAndUpdate}（{@code ordinal = 0}），
 * 用 MixinExtras 的 {@code @Share} 把它的返回值带到 {@code shrink} 包装里，返回 {@code false}
 * （写入失败）就不发通知——否则会把一次没点着的右键算成「美味又易燃」。</p>
 */
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.StoveBlock", remap = false)
abstract class CookeryStoveLighterMixin {
    @WrapOperation(method = BLOCK_USE, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/tags/TagKey;)Z"), require = 1, allow = 1)
    private boolean dimblend$acceptLitLighter(ItemStack held, TagKey<Item> tag, Operation<Boolean> original,
                                             ItemStack stack, BlockState state, Level level) {
        if (StoveSlimeIgnition.isSlimeIgniter(held)) {
            return true;
        }
        return LighterParity.isLighter(held) ? LighterParity.isLitLighter(held, level) : original.call(held, tag);
    }

    @WrapOperation(method = BLOCK_USE, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z"), require = 1, allow = 1)
    private boolean dimblend$acceptSlimeBall(ItemStack held, Item item, Operation<Boolean> original) {
        return StoveSlimeIgnition.isSlimeIgniter(held) || original.call(held, item);
    }

    @WrapOperation(method = BLOCK_USE, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate("
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$trackStoveLit(Level level, BlockPos pos, BlockState litState, Operation<Boolean> original,
                                           @Share("dimblend$slimeIgnited") LocalBooleanRef slimeIgnited) {
        boolean updated = original.call(level, pos, litState);
        slimeIgnited.set(updated);
        return updated;
    }

    // argsOnly：useItemOn 里有多个 ItemStack 局部（参数 held 与扣数用的那个栈），
    // Player 只有参数位一个；显式声明比隐式按类型捕获稳。
    @WrapOperation(method = BLOCK_USE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"), require = 1, allow = 1)
    private void dimblend$consumeSlimeBall(ItemStack held, int count, Operation<Void> original,
                                           @Local(argsOnly = true) Player player,
                                           @Share("dimblend$slimeIgnited") LocalBooleanRef slimeIgnited) {
        if (!StoveSlimeIgnition.isSlimeIgniter(held)) {
            original.call(held, count);
            return;
        }
        // 与 ImmersiveBowlReturnMixin 同一口径：创造模式不扣物品，但点火本身照常生效。
        if (player == null || !player.hasInfiniteMaterials()) {
            original.call(held, count);
        }
        // 只在灶台真的被点亮（LIT=true 的 setBlockAndUpdate 返回 true）后才通知进度：
        // 目标格被别的方块占住等写入失败的情形不该点亮「美味又易燃」。
        if (slimeIgnited.get()) {
            StoveSlimeIgnition.onSlimeIgnited(player);
        }
    }
}
