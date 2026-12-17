package dimblend.experience.compat.cookery;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 热水壶 / 浑浊热水壶的方块形态：逐项复刻 Kaleidoscope Cookery 的 {@code TeapotBlock}
 * （形状、{@code FACING} / {@code WATERLOGGED} / {@code VARIANT} 0..2 支撑变体、放置与
 * {@code updateShape}、声音与硬度、空手右键整只收回），但<b>没有方块实体</b>：
 * 不能烧水煮茶、没有悬浮字、没有 BER 渲染、不参与任何茶壶配方。
 *
 * <p>渲染差别：Cookery 茶壶靠 {@code TeapotBlockEntityRender} 画模型（blockstate 里只有一个
 * 占位空模型），本方块没有 BE，所以 blockstate 直接把 4 个 {@code facing} 指到静态烘焙模型
 * {@code dimblend_experience:block/hot_kettle}（朝向角度与 Cookery 渲染器的
 * {@code 180 - facing*90} 一致）；三方 {@code variant} 共用同一个静态模型（无吊链/底座配件）。</p>
 */
public class HotKettleBlock extends HorizontalDirectionalBlock implements SimpleWaterloggedBlock {
    public static final MapCodec<HotKettleBlock> CODEC = simpleCodec(HotKettleBlock::new);

    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    /** 0 = 普通落地，1 = 下方无支撑（带底座），2 = 悬挂，与原版茶壶同义。 */
    public static final IntegerProperty VARIANT = IntegerProperty.create("variant", 0, 2);
    public static final int COMMON = 0;
    public static final int BASED = 1;
    public static final int CHAINED = 2;

    /** 与 Cookery {@code TeapotBlock.AABB} 同尺寸：壶身 10x6x10 + 壶颈 6x2x6。 */
    public static final VoxelShape SHAPE = Shapes.or(
            Block.box(3.0D, 0.0D, 3.0D, 13.0D, 6.0D, 13.0D),
            Block.box(5.0D, 6.0D, 5.0D, 11.0D, 8.0D, 11.0D));

    private static final float PICKUP_SOUND_VOLUME = 0.6F;
    private static final float PICKUP_SOUND_PITCH_BASE = 0.8F;
    private static final float PICKUP_SOUND_PITCH_RANGE = 0.2F;

    public HotKettleBlock(BlockBehaviour.Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(WATERLOGGED, Boolean.FALSE)
                .setValue(VARIANT, COMMON));
    }

    /** 与原版茶壶完全一致的方块属性：灯笼音效、橙色地图色、无遮挡、徒手即破。 */
    public static BlockBehaviour.Properties defaultProperties() {
        return BlockBehaviour.Properties.of()
                .sound(SoundType.LANTERN)
                .mapColor(MapColor.COLOR_ORANGE)
                .noOcclusion()
                .instabreak();
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, WATERLOGGED, VARIANT);
    }

    @Override
    public BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
            LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) {
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        int variant = state.getValue(VARIANT);
        if (direction == Direction.DOWN && variant != CHAINED) {
            if (!neighborState.isFaceSturdy(level, neighborPos, Direction.UP)) {
                return state.setValue(VARIANT, BASED);
            }
            return state.setValue(VARIANT, COMMON);
        }
        if (direction == Direction.UP && variant != BASED) {
            if (canSupportCenter(level, neighborPos, Direction.DOWN)) {
                return state.setValue(VARIANT, CHAINED);
            }
            return state.setValue(VARIANT, COMMON);
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        FluidState fluidState = level.getFluidState(context.getClickedPos());
        Direction clickFace = context.getClickedFace();
        BlockState state = this.defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(WATERLOGGED, fluidState.getType() == Fluids.WATER);
        BlockPos abovePos = context.getClickedPos().above();
        if (clickFace == Direction.DOWN && canSupportCenter(level, abovePos, Direction.DOWN)) {
            return state.setValue(VARIANT, CHAINED);
        }
        BlockPos belowPos = context.getClickedPos().below();
        if (!level.getBlockState(belowPos).isFaceSturdy(level, belowPos, Direction.UP)) {
            return state.setValue(VARIANT, BASED);
        }
        return state;
    }

    @Override
    public FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    /**
     * 空手（主手）右键收回整只热水壶：逐项复刻 Cookery {@code TeapotBlockEntity#takeTeapot}
     * 的手感（灯笼碎裂音 0.6 音量、0.8~1.0 随机音高、直接清成空气），只是没有内容物可掉。
     * 副手或手持物品时不拦截。
     */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (hand != InteractionHand.MAIN_HAND || !stack.isEmpty() || player.isSecondaryUseActive()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide()) {
            ItemStack kettle = new ItemStack(this.asItem());
            if (!player.getInventory().add(kettle)) {
                player.drop(kettle, false);
            }
            level.playSound(null, pos, SoundEvents.LANTERN_BREAK, SoundSource.BLOCKS, PICKUP_SOUND_VOLUME,
                    PICKUP_SOUND_PITCH_BASE + level.random.nextFloat() * PICKUP_SOUND_PITCH_RANGE);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide());
    }
}