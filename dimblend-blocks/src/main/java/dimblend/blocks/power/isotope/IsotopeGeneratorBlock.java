package dimblend.blocks.power.isotope;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 同位素发电机核心（真 3D 中心）：3×3×3 多方块的中心格，持有能量、储能面板与音效/动画状态。
 *
 * <p>{@link #ACTIVE} 属性默认 {@code false}，由核心 BE 每 tick 按工作维度判定写入并与 26 个结构块
 * 一起同步（ColdSweat 等外部模组/资源包可以读取该属性做体温/粒子联动）。核心格与 26 个结构块均使用
 * 完整 1×1×1 方块碰撞/选框形状（{@link #SHAPE}），同时 {@code noOcclusion} 保持遮挡为空，
 * 渲染包围盒由 BER 覆写 {@code getRenderBoundingBox} 撑到 {@code inflate(1.0)}。</p>
 */
public class IsotopeGeneratorBlock extends Block implements EntityBlock {
    /** 是否运行中；默认 false，核心 BE 切换时同步核心与所有结构块。 */
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");

    /** 核心格碰撞与选框形状：与 3×3×3 多方块每格一致的完整整格，遮挡仍保持空（{@code noOcclusion}）。 */
    public static final VoxelShape SHAPE = Shapes.block();

    public IsotopeGeneratorBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(ACTIVE, Boolean.FALSE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ACTIVE);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return Shapes.empty();
    }

    /** 结构块占据中心格上空的一部分位置，不能让核心格遮挡它们的渲染面。 */
    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return 0;
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // 手动放置核心（如 /setblock、创造中键物品单独放置）不会经过 BlockItem 的 3×3×3 流程；
        // 此时只放一个核心格并保持 ACTIVE=false。正常流程由 IsotopeGeneratorBlockItem.useOn 先放结构再放核心。
        return defaultBlockState().setValue(ACTIVE, Boolean.FALSE);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return IsotopeGenerators.newIsotopeBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide()) {
            return null;
        }
        return (lvl, pos, st, be) -> {
            if (be instanceof IsotopeGeneratorBlockEntity generator && lvl instanceof ServerLevel serverLevel) {
                generator.serverTick(serverLevel, pos, st);
            }
        };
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
            IsotopeGeneratorStructure.onCellRemoved(serverLevel, pos, IsotopeGeneratorLayout.CENTER_PART, true);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    /** 中键选取（含指向结构块时由 {@link IsotopeGeneratorStructuralBlock#getCloneItemStack} 转来）永远给发电机物品。 */
    @Override
    public net.minecraft.world.item.ItemStack getCloneItemStack(net.minecraft.world.level.LevelReader level,
            BlockPos pos, BlockState state) {
        return new net.minecraft.world.item.ItemStack(IsotopeGenerators.ISOTOPE_GENERATOR_ITEM.get());
    }
}