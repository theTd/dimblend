package dimblend.blocks.compat.createpropulsion;

import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.content.decoration.bracket.BracketBlock;
import com.simibubi.create.content.decoration.bracket.BracketBlockItem;
import com.simibubi.create.content.decoration.bracket.BracketedBlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import dev.propulsionteam.propulsionsimulated.content.cable.fe.FeCableBlock;
import dimblend.blocks.compat.rail.TrainTubeBracketRules;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * cable 支架的全部世界侧动作：安装、拆卸、形状失效掉落、替换/搬运判定。
 *
 * <p>本类只被"Create + Create Propulsion 同时在场"的路径引用；三支 mixin 由
 * {@code DimBlendBlocksMixinPlugin} 按 mod 在场性 + 目标 {@code .class} 资源门控，
 * 缺任一侧时这些方法不会被加载，不会出现 {@code NoClassDefFoundError}。</p>
 */
public final class CableBracketSupport {

    private CableBracketSupport() {
    }

    /**
     * 安装/替换支架。逐行对齐 {@code BracketBlockItem#useOn}（Create 6.0.10 字节码）：
     * <ol>
     *   <li>非支架物品原样交回默认流程；</li>
     *   <li>没有支架行为 → {@code FAIL}；本块不是 cable → 交回默认流程；</li>
     *   <li>先试点击面，不可用再试玩家视线反方向（{@code orderedByNearest(player)[0].getOpposite()}）；</li>
     *   <li>两面都不可用（含非直通形状）→ {@code SUCCESS} 但什么都不做（"右键没反应"）；</li>
     *   <li>客户端只回 {@code SUCCESS}（本地预测，真放置由服务端同一路径完成）；</li>
     *   <li>同状态重复放 → {@code SUCCESS} 不扣件；否则放音效、装支架，
     *       非创造扣一件，并把换下的旧支架返还（无玩家时掉在方块位）。</li>
     * </ol>
     *
     * <p>不能依赖 {@code BracketBlock#getSuitableBracket}：那条路的
     * {@code FluidPropagator#getStraightPipeAxis} 先用 {@code FluidPipeBlock.isPipe} 判类，
     * 对 cable 恒返回 {@code null}，于是原版物品会在 cable 上静默成功而不放置。</p>
     */
    public static ItemInteractionResult tryInstallBracket(ItemStack stack, BlockState state, Level level, BlockPos pos,
            @Nullable Player player, Direction clickedFace) {
        if (!(stack.getItem() instanceof BracketBlockItem bracketItem)
                || !(bracketItem.getBlock() instanceof BracketBlock bracketBlock)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!(state.getBlock() instanceof FeCableBlock)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        BracketedBlockEntityBehaviour behaviour =
                BlockEntityBehaviour.get(level, pos, BracketedBlockEntityBehaviour.TYPE);
        if (behaviour == null) {
            return ItemInteractionResult.FAIL;
        }

        Direction.Axis axis = CableBracketRules.straightAxis(state);
        Optional<Direction> face = TrainTubeBracketRules.resolveBracketFace(axis, clickedFace);
        if (face.isEmpty() && player != null) {
            face = TrainTubeBracketRules.resolveBracketFace(axis,
                    Direction.orderedByNearest(player)[0].getOpposite());
        }
        if (face.isEmpty()) {
            return ItemInteractionResult.SUCCESS;
        }
        if (!behaviour.canHaveBracket()) {
            return ItemInteractionResult.FAIL;
        }
        if (level.isClientSide) {
            return ItemInteractionResult.SUCCESS;
        }

        Direction bracketFace = face.get();
        BlockState bracketState = bracketBlock.defaultBlockState()
                // cable 是方形截面，按白名单口径统一用 SHAFT 底座（Create 对流体管道默认 PIPE，
                // 两种底座的区别是管口造型）；朝向与 AXIS_ALONG_FIRST_COORDINATE 仍与加压管道同一套算法。
                .setValue(BracketBlock.TYPE, BracketBlock.BracketType.SHAFT)
                .setValue(BracketBlock.FACING, bracketFace)
                .setValue(BracketBlock.AXIS_ALONG_FIRST_COORDINATE,
                        TrainTubeBracketRules.axisAlongFirstCoordinate(axis, bracketFace));
        BlockState existing = behaviour.getBracket();
        if (existing == bracketState) {
            return ItemInteractionResult.SUCCESS;
        }
        level.playSound(null, pos, bracketState.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.75f, 1.0f);
        behaviour.applyBracket(bracketState);

        if (player == null || !player.isCreative()) {
            stack.shrink(1);
            if (existing != null) {
                ItemStack previous = new ItemStack(existing.getBlock());
                if (player == null) {
                    Block.popResource(level, pos, previous);
                } else {
                    player.getInventory().placeItemBackInInventory(previous);
                }
            }
        }
        return ItemInteractionResult.SUCCESS;
    }

    /**
     * 扳手先拆支架（Create 的 {@code IWrenchableWithBracket} 通用语义）。
     *
     * <p>只有真正拆到支架才返回 {@code true}，调用方据此短路掉 cable 自己的
     * "禁用/启用点击面"逻辑，所以拆支架那一下不会顺带改形状。潜行扳手不经过这里
     * （{@code IWrenchable#onSneakWrenched} 仍走原版拆方块，支架随 {@code onRemove} 掉落）。</p>
     */
    public static boolean tryRemoveBracket(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Optional<ItemStack> removed = removeBracket(level, pos, false);
        if (removed.isEmpty()) {
            return false;
        }
        Player player = context.getPlayer();
        if (!level.isClientSide && player != null && !player.isCreative()) {
            player.getInventory().placeItemBackInInventory(removed.get());
        }
        return true;
    }

    /**
     * 摘掉支架并返回它的物品形态；没有支架返回 {@code Optional.empty()}。
     *
     * @param inOnReplacedContext 原样透传给 {@code BracketedBlockEntityBehaviour#removeBracket}（6.0.10 字节码）：
     *                            {@code true} = 方块正在被替换/破坏，只 {@code sendData()} 同步数据；
     *                            {@code false} = 玩家主动拆，另做 {@code notifyUpdate()} 与邻居形状刷新
     */
    public static Optional<ItemStack> removeBracket(Level level, BlockPos pos, boolean inOnReplacedContext) {
        BracketedBlockEntityBehaviour behaviour =
                BlockEntityBehaviour.get(level, pos, BracketedBlockEntityBehaviour.TYPE);
        if (behaviour == null) {
            return Optional.empty();
        }
        BlockState bracket = behaviour.removeBracket(inOnReplacedContext);
        if (bracket == null) {
            return Optional.empty();
        }
        return Optional.of(new ItemStack(bracket.getBlock()));
    }

    /**
     * {@code BlockBehaviour#onRemove} 的统一入口（由 {@code CableBlockOnRemoveMixin} 在 HEAD 调用）。
     *
     * <p>必须挂在 HEAD：{@code LevelChunk#setBlockState} 在 {@code blockstate.onRemove(...)}
     * （{@code LevelChunk.java:273}）之后才处理 BE（同文件 285-301），HEAD 处方块实体与
     * 支架 NBT 都还在；晚一步就只能看到已被移除的 BE。</p>
     *
     * <p>客户端不调 {@code onRemove}（同文件 272 行有 {@code !isClientSide} 守卫），这里的
     * 客户端判断只是防御。</p>
     */
    public static void onBlockRemoved(BlockState oldState, Level level, BlockPos pos, BlockState newState,
            boolean isMoving) {
        if (level.isClientSide || oldState == newState) {
            return;
        }
        if (!(oldState.getBlock() instanceof FeCableBlock)) {
            return;
        }
        Direction.Axis oldAxis = CableBracketRules.straightAxis(oldState);
        Direction.Axis newAxis = CableBracketRules.straightAxis(newState);
        boolean sameCable = newState.getBlock() == oldState.getBlock();
        if (!CableBracketRules.shouldDropForTransition(oldAxis, newAxis, sameCable, isMoving)) {
            return;
        }
        removeBracket(level, pos, true).ifPresent(stack -> Block.popResource(level, pos, stack));
    }
}
