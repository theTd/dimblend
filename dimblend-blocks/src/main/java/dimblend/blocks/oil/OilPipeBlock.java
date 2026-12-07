package dimblend.blocks.oil;

import java.util.Set;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 抽油管道（{@code dimblend_blocks:oil_pipe}）：只有竖直两个连接方向的纯方块，没有方块实体。
 *
 * <p>刻意继承 {@link Block} 而不是 Create 的 {@code FluidPipeBlock}/{@code PipeBlock}：
 * 它不参与 Create 的流体管网，也不需要 {@code WATERLOGGED}。因此对 Create 的一整套交互天然免疫——</p>
 * <ul>
 *   <li>扳手拆/转向：不在 {@code create:wrench_pickup} tag 内，也不实现 {@code IWrenchable}；</li>
 *   <li>包壳（encasing）：不是 {@code EncasableBlock}；</li>
 *   <li>支架（bracket）：{@code BracketBlockItem#useOn} 只认 {@code FluidPipeBlock}；</li>
 *   <li>玻璃化（glassing）：同上，只发生在 {@code FluidPipeBlock} 上；</li>
 *   <li>右键编辑：方块本身没有 {@code useItemOn}，交互一律透传给手上物品；</li>
 *   <li>活塞推动：{@code PushReaction.BLOCK}；</li>
 *   <li>Create 装置捕捉：注册处另行向 {@code BlockMovementChecks} 登记 FAIL（见 {@code OilPipeMovement}）。</li>
 * </ul>
 *
 * <p><b>连接判定只认 id / tag，零硬类依赖</b>：本方块自身、{@code #createdieselgenerators:pumpjack_pipe}
 * 标签、以及 {@link #CONNECTABLE_IDS} 里那些 Create / CDG 方块 id。缺 mod 时 id 天然不匹配，不会崩。</p>
 *
 * <p>{@code up}/{@code down} 只用来决定 blockstate 画不画端面（见 multipart），不参与 CDG 的
 * 抽油杆长度扫描——那边是按 {@code #createdieselgenerators:pumpjack_pipe} 标签逐格 {@code continue} 的。</p>
 */
public class OilPipeBlock extends Block {

    public static final MapCodec<OilPipeBlock> CODEC = simpleCodec(OilPipeBlock::new);

    public static final BooleanProperty UP = BlockStateProperties.UP;
    public static final BooleanProperty DOWN = BlockStateProperties.DOWN;

    /** CDG 抽油杆柱的方块标签；本方块在场即代表"这一段是管道"。 */
    public static final TagKey<Block> PUMPJACK_PIPE = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "pumpjack_pipe"));

    /**
     * 允许竖直对接的外来方块 id（Create 流体管系与 CDG 抽油机本体）。
     * 用 id 而不是类，是为了在不装 Create / CDG 的环境里也能安全加载本类。
     */
    public static final Set<ResourceLocation> CONNECTABLE_IDS = Set.of(
            ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "pumpjack_hole"),
            ResourceLocation.fromNamespaceAndPath("create", "fluid_pipe"),
            ResourceLocation.fromNamespaceAndPath("create", "encased_fluid_pipe"),
            ResourceLocation.fromNamespaceAndPath("create", "glass_fluid_pipe"),
            ResourceLocation.fromNamespaceAndPath("create", "mechanical_pump"),
            ResourceLocation.fromNamespaceAndPath("create", "smart_fluid_pipe"),
            ResourceLocation.fromNamespaceAndPath("create", "fluid_valve"));

    /** 8×8 的竖管截面（`[4,0,4]..[12,16,12]`），整段等高，堆叠时侧壁共面不重叠。 */
    private static final VoxelShape SHAPE = Block.box(4.0D, 0.0D, 4.0D, 12.0D, 16.0D, 12.0D);

    public OilPipeBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(UP, false).setValue(DOWN, false));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(UP, DOWN);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    /** 竖直邻居是否算"接管"。只查 UP/DOWN 两个方向，横向一律不连。 */
    public boolean connectsTo(BlockState neighborState) {
        return connectsTo(neighborState, this);
    }

    /** 纯判定版本：测试与 {@link #derive} 用，不依赖实例字段。 */
    public static boolean connectsTo(BlockState neighborState, Block self) {
        if (neighborState.is(self)) {
            return true;
        }
        if (neighborState.is(PUMPJACK_PIPE)) {
            return true;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(neighborState.getBlock());
        return id != null && CONNECTABLE_IDS.contains(id);
    }

    /** 按上下邻居重算 {@code up}/{@code down}；放置、邻居变化与自愈 tick 都走这一条。 */
    public static BlockState derive(BlockState state, BlockGetter level, BlockPos pos) {
        Block self = state.getBlock();
        return state
                .setValue(UP, connectsTo(level.getBlockState(pos.above()), self))
                .setValue(DOWN, connectsTo(level.getBlockState(pos.below()), self));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return derive(defaultBlockState(), context.getLevel(), context.getClickedPos());
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
            LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (direction == Direction.UP) {
            return state.setValue(UP, connectsTo(neighborState));
        }
        if (direction == Direction.DOWN) {
            return state.setValue(DOWN, connectsTo(neighborState));
        }
        return state;
    }

    /**
     * 放下去就排一次 tick 自愈：抽油杆柱的转换代码是整列批量 {@code setBlock(默认状态)}，
     * 那一刻本方块自己的 {@code updateShape} 不会被调（它只更新邻居），不补这一下会留下
     * "整列断开"的视觉状态，直到某个邻居再变。
     */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        if (!oldState.is(state.getBlock())) {
            level.scheduleTick(pos, this, 1);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlockState derived = derive(state, level, pos);
        if (!derived.equals(state)) {
            level.setBlock(pos, derived, Block.UPDATE_CLIENTS);
        }
    }
}
