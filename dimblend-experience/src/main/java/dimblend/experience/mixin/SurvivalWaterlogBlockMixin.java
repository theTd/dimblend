package dimblend.experience.mixin;

import javax.annotation.Nullable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import dimblend.experience.water.SurvivalWaterlogRules;
import net.minecraft.advancements.critereon.ItemUsedOnLocationTrigger;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 生存 / 自动化模式下水桶不再制造含水方块，生物桶只出鱼不出水（2026-12-14 用户口径）。
 *
 * <p>与旧版最大的区别：<b>不在 {@code use} 的 HEAD 一刀切 pass</b>。原版流程整条照走
 * （{@code mayInteract} / {@code mayUseItemAt} / {@code canBlockContainFluid} / 相邻格递归全部复用），
 * 只在 {@code emptyContents} 里那几个真正往世界写水的调用点上按掉。因此：</p>
 *
 * <ul>
 *   <li>桶照样被换成空桶（{@code use} 拿到 {@code emptyContents == true} 就 {@code createFilledResult}）；</li>
 *   <li>方块保持干燥，且不再给任何文字提示（提示链路已整体删除）；</li>
 *   <li>岩浆桶 / 奶桶 / 细雪桶 / 其它模组的流体桶完全不受影响——{@code suppressWaterlog} 先看流体是不是水；</li>
 *   <li>{@code nope_water} 只在「水真的写进世界」时才触发（用线程内标记把
 *       {@code PLACED_BLOCK} 触发点跳过）。</li>
 * </ul>
 *
 * <p>{@code @WrapOperation} 的落点全部来自 {@code javap -c} 的实测偏移（NeoForge 21.1.249）：
 * {@code emptyContents} 里 {@code placeLiquid} 402 / {@code ultraWarm} 228 / {@code destroyBlock} 440 /
 * {@code setBlock} 458；{@code use} 里 {@code canBlockContainFluid} 281 / {@code PLACED_BLOCK.trigger} 339 /
 * {@code getEmptySuccessItem} 359。
 * 每个都 {@code require = 1, allow = 1}，钉死匹配数，版本一动就在启动时炸而不是悄悄失效。</p>
 *
 * <p>生物桶的三条额外包装（下界蒸发 / 拆可替换方块 / 写水源）只对
 * {@link net.minecraft.world.item.MobBucketItem} 生效：普通水桶朝空气/草方块倒水仍然是原版行为
 * （水面照样出现），用户口径只针对「含水方块」与「倒鱼」两件事。</p>
 */
@Mixin(BucketItem.class)
public abstract class SurvivalWaterlogBlockMixin {

    private static final String USE = "use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;"
            + "Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResultHolder;";

    /** NeoForge 5 参重载；4 参 {@code @Deprecated} 只是转调它，发射器也走这条。 */
    private static final String EMPTY_CONTENTS =
            "emptyContents(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/BlockHitResult;"
                    + "Lnet/minecraft/world/item/ItemStack;)Z";

    /** 本 mixin 混进去的那个桶实例（{@code @Mixin(BucketItem.class)} 合并后即真实类型）。 */
    private BucketItem dimblend$self() {
        return (BucketItem) (Object) this;
    }

    // —— 每次 use 开头清标记，成功后清标记（唯一读取点都在 use 内，见规则类 javadoc） ——

    @Inject(method = USE, at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$beginBucketUse(Level level, Player player, InteractionHand hand,
            CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir) {
        SurvivalWaterlogRules.beginBucketUse();
    }

    /**
     * 含水方块分支：{@code placeLiquid} 一压，{@code emptyContents} 后面紧跟的
     * {@code playEmptySound} + {@code return true} 全是原版自己的代码——不碰它，
     * 「桶空了但水没写」这件事就自然成立。
     *
     * <p>包 {@code placeLiquid} 而不包 {@code canPlaceLiquid}：后者被读了两次（{@code use} 里算落水格
     * 一次、{@code emptyContents} 里再判一次），改它会让落水格错位；前者只有一处调用。</p>
     */
    @WrapOperation(
            method = EMPTY_CONTENTS,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/LiquidBlockContainer;placeLiquid("
                            + "Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/world/level/material/FluidState;)Z"),
            require = 1,
            allow = 1
    )
    private boolean dimblend$skipWaterlog(LiquidBlockContainer container, LevelAccessor accessor, BlockPos pos,
            BlockState state, FluidState fluid, Operation<Boolean> original,
            @Local(argsOnly = true) @Nullable Player player) {
        if (SurvivalWaterlogRules.suppressWaterlog(dimblend$self(), player)) {
            SurvivalWaterlogRules.markSuppressed();
            return false;
        }
        return original.call(container, accessor, pos, state, fluid);
    }

    /**
     * 生物桶的落点：把「命中的方块自己就能装液体」这一条否掉，落点改用相邻那一格
     * （{@code use} 里的 {@code canBlockContainFluid(...) ? blockpos : blockpos1}）。
     *
     * <p>不加这一条的话，对着干燥台阶倒鱼会得到 {@code blockpos2 = 台阶自己}，鱼直接生成在台阶方块里，
     * 十几秒后就闷死——用户口径要的是「鱼在地上扑腾」。改落点之后鱼生成在台阶上方/旁边的空气里，
     * 自己掉到地面上。</p>
     */
    @WrapOperation(
            method = USE,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/item/BucketItem;canBlockContainFluid("
                            + "Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;"
                            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1,
            allow = 1
    )
    private boolean dimblend$landBesideWaterloggable(BucketItem bucket, Player player, Level level, BlockPos pos,
            BlockState state, Operation<Boolean> original) {
        if (SurvivalWaterlogRules.suppressesMobBucketWater(dimblend$self(), player)) {
            return false;
        }
        return original.call(bucket, player, level, pos, state);
    }

    /**
     * 下界蒸发分支：生物桶在下界倒鱼时把 {@code ultraWarm} 包成 {@code false}，
     * 让鱼走「落地」而不是「腾一朵烟就没了」。
     */
    @WrapOperation(
            method = EMPTY_CONTENTS,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/dimension/DimensionType;ultraWarm()Z"),
            require = 1,
            allow = 1
    )
    private boolean dimblend$skipNetherEvaporation(DimensionType type, Operation<Boolean> original,
            @Local(argsOnly = true) @Nullable Player player) {
        if (SurvivalWaterlogRules.suppressesMobBucketWater(dimblend$self(), player)) {
            return false;
        }
        return original.call(type);
    }

    /**
     * 可替换方块分支：生物桶落地时不要再把草/花/雪层拆掉（原版是先 {@code destroyBlock} 再写水），
     * 鱼应该落在原地面上。
     */
    @WrapOperation(
            method = EMPTY_CONTENTS,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;destroyBlock(Lnet/minecraft/core/BlockPos;Z)Z"),
            require = 1,
            allow = 1
    )
    private boolean dimblend$keepReplaceableBlock(Level level, BlockPos pos, boolean dropBlock,
            Operation<Boolean> original, @Local(argsOnly = true) @Nullable Player player) {
        if (SurvivalWaterlogRules.suppressesMobBucketWater(dimblend$self(), player)) {
            return false;
        }
        return original.call(level, pos, dropBlock);
    }

    /**
     * 写水源分支：生物桶假装 {@code setBlock} 成功（返回 {@code true}），
     * 原版于是跳过 {@code !setBlock(...) && !isSource()} 那条失败判断，直接
     * {@code playEmptySound} + {@code return true} → {@code checkExtraContent} 正常把鱼放出来。
     *
     * <p>这里同时置 {@code suppress} 标记：这一支没有触发 {@code FLUID_PLACE} game event
     * （{@code playEmptySound} 会触发，但生物桶覆写了它，只放鱼的水声），所以
     * {@code nope_water} 必须靠标记而不是靠「有没有水」来判。</p>
     */
    @WrapOperation(
            method = EMPTY_CONTENTS,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1,
            allow = 1
    )
    private boolean dimblend$pretendWaterPlaced(Level level, BlockPos pos, BlockState state, int flags,
            Operation<Boolean> original, @Local(argsOnly = true) @Nullable Player player) {
        if (SurvivalWaterlogRules.suppressesMobBucketWater(dimblend$self(), player)) {
            SurvivalWaterlogRules.markSuppressed();
            return true;
        }
        return original.call(level, pos, state, flags);
    }

    /**
     * {@code nope_water}（{@code minecraft:placed_block}）的唯一触发点：只有水真的写进世界才放行。
     *
     * <p>注意 {@code ItemUsedOnLocationTrigger#trigger} 也被 {@code BlockItem#place} 调，
     * 但本包装的 {@code method} 限定在 {@code BucketItem#use} 内，不影响放方块那条链。</p>
     */
    @WrapOperation(
            method = USE,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/advancements/critereon/ItemUsedOnLocationTrigger;trigger("
                            + "Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/item/ItemStack;)V"),
            require = 1,
            allow = 1
    )
    private void dimblend$skipPlacedBlockTrigger(ItemUsedOnLocationTrigger trigger, ServerPlayer player, BlockPos pos,
            ItemStack stack, Operation<Void> original) {
        if (SurvivalWaterlogRules.wasSuppressed()) {
            return;
        }
        original.call(trigger, player, pos, stack);
    }

    /**
     * 倒完之后的剩余物：生物桶在非创造手里换成「一桶肮脏水质的水桶」，普通水桶照旧是空桶。
     *
     * <p>只在 {@code use} 内包（{@code SolidBucketItem#useOn} 也调这个静态方法，但它走的是另一条链，
     * 不受影响）。顺带在出栈前把标记清掉。</p>
     */
    @WrapOperation(
            method = USE,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/item/BucketItem;getEmptySuccessItem("
                            + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;)"
                            + "Lnet/minecraft/world/item/ItemStack;"),
            require = 1,
            allow = 1
    )
    private ItemStack dimblend$dirtyBucketRemainder(ItemStack bucketStack, Player player, Operation<ItemStack> original) {
        try {
            if (SurvivalWaterlogRules.suppressesMobBucketWater(dimblend$self(), player)) {
                return SurvivalWaterlogRules.dirtyWaterBucket();
            }
            return original.call(bucketStack, player);
        } finally {
            SurvivalWaterlogRules.endBucketUse();
        }
    }
}
