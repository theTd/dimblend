package dimblend.blocks.power.isotope;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 同位素发电机结构块（26 格，不注册物品、无 BlockEntity）。
 *
 * <p>用 {@link #PART}（0..26，中心 13 不使用）记录自己在 3×3×3 中的相对位置，纯几何反推核心坐标。
 * 自身渲染形状 {@link RenderShape#INVISIBLE}、遮挡形状为空、碰撞与选框为完整整格 {@code Shapes.block()}：
 * 视觉上由核心的 3×3×3 BER 表现，结构块负责 3×3×3 完整体积碰撞、能量端口能力与拆除协调。</p>
 */
public class IsotopeGeneratorStructuralBlock extends Block {
    /** 与核心同名的 ACTIVE 属性（默认 false），由核心 BE 同步。 */
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
    /** 在 3×3×3 中的 part 编号（0..26，中心 13 不放置结构块）。 */
    public static final IntegerProperty PART = IntegerProperty.create("part", 0, IsotopeGeneratorLayout.PART_COUNT - 1);

    public IsotopeGeneratorStructuralBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
                .setValue(PART, 0)
                .setValue(ACTIVE, Boolean.FALSE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART, ACTIVE);
    }

    /** 该状态是否是 part 对应位置的结构块（核心格 part 13 恒为 false）。 */
    public static boolean matchesPart(BlockState state, int part) {
        return state.getBlock() instanceof IsotopeGeneratorStructuralBlock
                && state.hasProperty(PART)
                && state.getValue(PART) == part;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        // 结构块自身不渲染方块模型：外观全部来自核心的巨型 3×3×3 BER 模型。
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    @Override
    protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        // 空遮挡形状：避免结构块把核心的巨型 3×3×3 模型相邻面剔除或挡住邻居渲染。
        return Shapes.empty();
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return 0;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide) {
            boolean dropItem = !player.isCreative() && player.hasCorrectToolForDrops(state);
            IsotopeGeneratorStructure.recordPlayerBreak(pos, dropItem);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (level instanceof ServerLevel serverLevel && !state.is(newState.getBlock())) {
            int part = state.hasProperty(PART) ? state.getValue(PART) : -1;
            if (part >= 0 && part != IsotopeGeneratorLayout.CENTER_PART) {
                IsotopeGeneratorStructure.onCellRemoved(serverLevel, pos, part, false);
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    /** 中键选取结构块 → 给发电机物品（引导玩家重新放置整台机器）。 */
    @Nullable
    @Override
    public ItemStack getCloneItemStack(net.minecraft.world.level.LevelReader level, BlockPos pos, BlockState state) {
        return new ItemStack(IsotopeGenerators.ISOTOPE_GENERATOR_ITEM.get());
    }
}