package dimblend.experience.mixin.compat.fluid;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 20 铜龙头仅手动：{@code fluid:copper_tap}（{@code com.adonis.fluid.block.CopperTap.CopperTapBlock}）
 * 不再接受红石信号，只保留玩家手动开关。
 *
 * <p><b>为什么要动这个方块。</b>上游把红石当第二条输入通道：放置时 {@code POWERED=OPEN=hasNeighborSignal}、
 * {@code neighborChanged} 排一个 1 tick 的 {@code scheduleTick}、{@code tick} 里按
 * {@code hasNeighborSignal} 翻转 {@code POWERED/OPEN}，并且 {@code useItemOn}/{@code onWrenched}
 * 在 {@code POWERED} 为真时直接拒绝手动操作（只放一声铁活板门关闭音）。本项锁定口径是「龙头仅手动」，
 * 所以：放置恒 {@code POWERED=false/OPEN=false}；邻居变化留支撑判定与下方目标重算，只掐掉红石 tick；
 * 历史存档残留的 {@code POWERED=true} 无声清掉；手动点击与扳手忽略红石锁存、照常翻转。
 *
 * <p><b>为什么用 {@code @Pseudo} + {@code targets} 字符串。</b>运行实例里跑的是 Create: Fluid
 * <b>2.0.1</b>，而 {@code dimblend-experience/build.gradle} 的 compileOnly 是 CurseForge 2.1.4
 * （见 {@code docs/requirements-spec.md}「libs jar 清单」）。两支 jar 的 {@code CopperTapBlock.class}
 * 字节完全一致（SHA-256 {@code 6E2BA409…3901}，20250 字节，2026-12-05 核对），但契约上仍不能假设
 * 未来版本一致：{@code @Pseudo} 让目标类缺席时本类照常加载，配合 {@code DimBlendMixinPlugin} 的
 * 「fluid 在场 + 目标 class 资源在场」双门控才是完整的 skip 语义。
 *
 * <p><b>方法形状（javap 已核对，2.0.1 与 2.1.4 同）：</b></p>
 * <ul>
 *   <li>{@code getStateForPlacement(BlockPlaceContext)BlockState}：两处
 *       {@code invokevirtual net/minecraft/world/level/Level.hasNeighborSignal(BlockPos)Z}
 *       （首选面 offset 44、fallback 面 offset 149），别无第三处。</li>
 *   <li>{@code neighborChanged(BlockState,Level,BlockPos,Block,BlockPos,boolean)V}：唯一一处
 *       {@code Level.scheduleTick(BlockPos,Block,int)V}（offset 76）。背面 {@code canSurvive} 失败
 *       {@code destroyBlock} 与下方目标 {@code onTargetChanged()} 都不经过它。</li>
 *   <li>{@code tick(BlockState,ServerLevel,BlockPos,RandomSource)V}：整段方法只做红石翻转。</li>
 *   <li>{@code useItemOn(ItemStack,BlockState,Level,BlockPos,Player,InteractionHand,BlockHitResult)
 *       ItemInteractionResult}、{@code onWrenched(BlockState,UseOnContext)InteractionResult}：
 *       {@code POWERED} 为真时提前 return。</li>
 * </ul>
 *
 * <p><b>Dedicated Server 安全：</b>零 {@code net.minecraft.client} / {@code com.mojang.blaze3d} /
 * {@code org.lwjgl} / 可选模组 client 引用；只用 common 的 BlockState/Level 与两种 MixinExtras 注入器。</p>
 */
@Pseudo
@Mixin(targets = "com.adonis.fluid.block.CopperTap.CopperTapBlock", remap = false)
public abstract class CopperTapRedstoneMixin {

    /**
     * 放置分支：两处 {@code hasNeighborSignal} 都直接给 {@code false}。
     *
     * <p>{@code require=2/allow=2} 钉死「只有这两处」——上游若加第三处红石判定，
     * 这里会以 {@code InjectionError} 在启动期炸出来，而不是静默漏掉一条输入。
     * 朝向/无流体依附返回 {@code null} 的分支完全不动：{@code false} 只替换布尔实参，
     * 两个 {@code return null} 与 {@code FACING} 的赋值都保持上游语义。</p>
     */
    @WrapOperation(
            method = "getStateForPlacement",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;hasNeighborSignal(Lnet/minecraft/core/BlockPos;)Z"),
            require = 2,
            allow = 2
    )
    private boolean dimblend$ignoreSignalWhilePlacing(Level level, BlockPos pos, Operation<Boolean> original) {
        return false;
    }

    /**
     * 邻居变化：只吞掉唯一的 {@code scheduleTick(pos, this, 1)}。
     *
     * <p>那个 tick 的唯一用途就是红石翻转（{@code tick} 整段只做这件事），所以不排它等于
     * 「红石不再是输入」。<b>不能</b>取消整个 {@code neighborChanged}：它前半段负责
     * 「背面支撑没了就 {@code destroyBlock}」，后半段负责「正下方目标变了且龙头开着就
     * {@code tapBE.onTargetChanged()}」（取消进行中的装瓶、清零冷却，让新目标立刻接管）。
     * 这两条都是手动龙头仍需要的，GameTest 里各有一条用例钉住。</p>
     */
    @WrapOperation(
            method = "neighborChanged",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;scheduleTick(Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/level/block/Block;I)V"),
            require = 1,
            allow = 1
    )
    private void dimblend$skipRedstoneTick(Level level, BlockPos pos, Block block, int delay,
            Operation<Void> original) {
        // 故意不调用 original：不排任何红石 tick。
    }

    /**
     * 原 tick 整段只做红石翻转，因此无条件取消；顺带把过去存档里已经落成 {@code POWERED=true}
     * 的龙头无声清干净（{@code UPDATE_CLIENTS}，不触发邻居更新，也不产生音效）。
     *
     * <p>写回时用的是<b>世界当前</b>状态而不是 tick 入参快照：过时 tick（方块已被替换）或
     * 重复 tick 时，入参快照可能比世界旧，照它写回会把玩家刚改过的 {@code OPEN} 回滚。
     * 所以只在「当前仍是本方块且当前仍带 POWERED=true」时写，其余情况只取消、不碰世界。</p>
     */
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$cancelRedstoneTick(BlockState state, ServerLevel level, BlockPos pos,
            RandomSource random, CallbackInfo ci) {
        if (state.is((Block) (Object) this) && state.hasProperty(BlockStateProperties.POWERED)
                && state.getValue(BlockStateProperties.POWERED)) {
            BlockState current = level.getBlockState(pos);
            if (current.is((Block) (Object) this) && current.hasProperty(BlockStateProperties.POWERED)
                    && current.getValue(BlockStateProperties.POWERED)) {
                level.setBlock(pos, current.setValue(BlockStateProperties.POWERED, false),
                        Block.UPDATE_CLIENTS);
            }
        }
        ci.cancel();
    }

    /**
     * 手动点击：先把 {@code POWERED} 归一成 {@code false} 再交给原方法。
     *
     * <p>原方法在 {@code POWERED} 为真时直接 {@code sidedSuccess} 并打一声铁活板门音、拒绝翻转，
     * 因此归一化就是「红石锁不再拦手动」的全部实现。方法体里若命中扳手分支会自调用
     * {@code onWrenched}，此时传下去的参数已不带 POWERED，那个包装器不会再写一次世界。</p>
     */
    @WrapMethod(method = "useItemOn", require = 1, allow = 1)
    private ItemInteractionResult dimblend$manualUse(ItemStack stack, BlockState state, Level level,
            BlockPos pos, Player player, InteractionHand hand, BlockHitResult hitResult,
            Operation<ItemInteractionResult> original) {
        return original.call(stack, dimblend$withoutLegacyPower(level, pos, state), level, pos, player, hand,
                hitResult);
    }

    /**
     * 潜行/普通扳手的直接入口（{@code WrenchItem#useOn} → {@code IWrenchable#onWrenched}，
     * 绕过 {@code useItemOn}）：同样归一化，保证 {@code POWERED=true} 的老龙头也能一次扳手就翻转。
     */
    @WrapMethod(method = "onWrenched", require = 1, allow = 1)
    private InteractionResult dimblend$manualWrench(BlockState state, UseOnContext context,
            Operation<InteractionResult> original) {
        return original.call(
                dimblend$withoutLegacyPower(context.getLevel(), context.getClickedPos(), state), context);
    }

    /**
     * 把入参状态里的历史红石位清掉，并在服务端把世界里的同一位一并清掉。
     *
     * <p>只有入参是 {@code POWERED=true} 时才动作：{@code useItemOn} 命中扳手分支时会带着
     * 已归一的状态再进 {@code onWrenched}，这一层就变成空转，避免同一 tick 写两次方块。
     * 世界写回同样要求「当前位置仍是本方块且仍带红石位」，过时/已替换的情况只归一入参不碰世界。</p>
     */
    @Unique
    private BlockState dimblend$withoutLegacyPower(Level level, BlockPos pos, BlockState state) {
        if (!state.hasProperty(BlockStateProperties.POWERED)
                || !state.getValue(BlockStateProperties.POWERED)) {
            return state;
        }
        BlockState normalized = state.setValue(BlockStateProperties.POWERED, false);
        if (!level.isClientSide) {
            BlockState current = level.getBlockState(pos);
            if (current.is((Block) (Object) this) && current.hasProperty(BlockStateProperties.POWERED)
                    && current.getValue(BlockStateProperties.POWERED)) {
                level.setBlock(pos, current.setValue(BlockStateProperties.POWERED, false),
                        Block.UPDATE_CLIENTS);
            }
        }
        return normalized;
    }
}
