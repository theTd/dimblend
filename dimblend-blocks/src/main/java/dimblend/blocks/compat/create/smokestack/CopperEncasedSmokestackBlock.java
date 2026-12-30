package dimblend.blocks.compat.create.smokestack;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllSoundEvents;
import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 套铜机壳的裸露烟囱方块（{@code dimblend_blocks:copper_encased_smokestack}）。
 *
 * <p>零 Cold Sweat 编译依赖：按注册名与标签键（{@code #cold_sweat:connects_smokestack}、
 * {@code #cold_sweat:thermal_source}）解析邻接关系与还原目标，单独加载本模组时不会触发类加载失败。</p>
 *
 * <ul>
 *   <li>{@code end=true}（非出风口）：完整 16×16×16 铜机壳；</li>
 *   <li>{@code end=false}（出风口）：7/8 格高（14 px）铜机壳，露出 2 px 烟囱口；</li>
 *   <li>任意邻接变化导致 {@code (facing, end, base)} 改变（含变为弯头）→ 脱落铜机壳并还原为
 *       {@code cold_sweat:smokestack}（完整保留 {@code waterlogged} 状态）；</li>
 *   <li>潜行扳手拆除铜机壳并还原为 {@code cold_sweat:smokestack}。</li>
 * </ul>
 */
public class CopperEncasedSmokestackBlock extends Block implements IWrenchable, SimpleWaterloggedBlock {

    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final BooleanProperty END = BooleanProperty.create("end");
    public static final BooleanProperty BASE = BooleanProperty.create("base");
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;

    public static final ResourceLocation COLD_SWEAT_SMOKESTACK_ID =
            ResourceLocation.fromNamespaceAndPath("cold_sweat", "smokestack");

    public static final TagKey<Block> CONNECTS_SMOKESTACK = TagKey.create(
            Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("cold_sweat", "connects_smokestack"));
    public static final TagKey<Block> THERMAL_SOURCE = TagKey.create(
            Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("cold_sweat", "thermal_source"));

    private static final VoxelShape SHAPE_OUTLET_UP = Shapes.or(
            Block.box(0, 0, 0, 16, 14, 16), Block.box(4, 14, 4, 12, 16, 12));
    private static final VoxelShape SHAPE_OUTLET_DOWN = Shapes.or(
            Block.box(0, 2, 0, 16, 16, 16), Block.box(4, 0, 4, 12, 2, 12));
    private static final VoxelShape SHAPE_OUTLET_NORTH = Shapes.or(
            Block.box(0, 0, 2, 16, 16, 16), Block.box(4, 4, 0, 12, 12, 2));
    private static final VoxelShape SHAPE_OUTLET_SOUTH = Shapes.or(
            Block.box(0, 0, 0, 16, 16, 14), Block.box(4, 4, 14, 12, 12, 16));
    private static final VoxelShape SHAPE_OUTLET_WEST = Shapes.or(
            Block.box(2, 0, 0, 16, 16, 16), Block.box(0, 4, 4, 2, 12, 12));
    private static final VoxelShape SHAPE_OUTLET_EAST = Shapes.or(
            Block.box(0, 0, 0, 14, 16, 16), Block.box(14, 4, 4, 16, 12, 12));

    public CopperEncasedSmokestackBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.UP)
                .setValue(END, false)
                .setValue(BASE, false)
                .setValue(WATERLOGGED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, END, BASE, WATERLOGGED);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (!CopperEncasedSmokestackRules.isOutlet(state.getValue(END))) {
            return Shapes.block();
        }
        return switch (state.getValue(FACING)) {
            case UP -> SHAPE_OUTLET_UP;
            case DOWN -> SHAPE_OUTLET_DOWN;
            case NORTH -> SHAPE_OUTLET_NORTH;
            case SOUTH -> SHAPE_OUTLET_SOUTH;
            case WEST -> SHAPE_OUTLET_WEST;
            case EAST -> SHAPE_OUTLET_EAST;
        };
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
            LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) {
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        if (!level.isClientSide()) {
            level.scheduleTick(pos, this, 1);
        }
        return state;
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock,
            BlockPos neighborPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        if (!level.isClientSide) {
            level.scheduleTick(pos, this, 1);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        Direction facing = state.getValue(FACING);
        boolean end = state.getValue(END);
        boolean base = state.getValue(BASE);
        boolean waterlogged = state.getValue(WATERLOGGED);
        CopperEncasedSmokestackRules.NeighborInfo[] neighbors = readNeighborsNonBlocking(level, pos);
        if (neighbors == null) {
            // 邻区块尚未就位：绝不阻塞同步加载；按 20 tick 有界重试，待邻区块就位后自动补跑一次复核
            level.scheduleTick(pos, this, 20);
            return;
        }
        CopperEncasedSmokestackRules.ComputedState recomputed =
                CopperEncasedSmokestackRules.recompute(facing, neighbors);
        if (!CopperEncasedSmokestackRules.hasStateChanged(facing, end, base, recomputed)) {
            return;
        }
        BlockState restored = buildVanillaSmokestackState(recomputed, waterlogged);
        if (restored == null) {
            return;
        }
        level.setBlock(pos, restored, Block.UPDATE_ALL);
        if (CopperEncasedSmokestackRules.CONSUME_AND_DROP_CASING) {
            Block.popResource(level, pos, AllBlocks.COPPER_CASING.asStack());
        }
        level.playSound(null, pos, AllBlocks.COPPER_CASING.getDefaultState().getSoundType().getBreakSound(),
                SoundSource.BLOCKS, 0.85f, 1.0f);
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState restored = buildVanillaSmokestackState(
                new CopperEncasedSmokestackRules.ComputedState(
                        state.getValue(FACING), false, state.getValue(END), state.getValue(BASE)),
                state.getValue(WATERLOGGED));
        if (restored == null) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide) {
            level.setBlock(pos, restored, Block.UPDATE_ALL);
            Player player = context.getPlayer();
            if (CopperEncasedSmokestackRules.CONSUME_AND_DROP_CASING && (player == null || !player.isCreative())) {
                ItemStack casing = AllBlocks.COPPER_CASING.asStack();
                if (player != null) {
                    player.getInventory().placeItemBackInInventory(casing);
                } else {
                    Block.popResource(level, pos, casing);
                }
            }
            AllSoundEvents.WRENCH_REMOVE.playOnServer(level, pos, 0.75f, 1.0f);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = new ArrayList<>();
        Block smokestack = BuiltInRegistries.BLOCK.getOptional(COLD_SWEAT_SMOKESTACK_ID).orElse(null);
        if (smokestack != null) {
            drops.add(new ItemStack(smokestack));
        }
        if (CopperEncasedSmokestackRules.CONSUME_AND_DROP_CASING) {
            drops.add(AllBlocks.COPPER_CASING.asStack());
        }
        return drops;
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos,
            Player player) {
        Block smokestack = BuiltInRegistries.BLOCK.getOptional(COLD_SWEAT_SMOKESTACK_ID).orElse(null);
        return smokestack != null ? new ItemStack(smokestack) : ItemStack.EMPTY;
    }

    @Nullable
    static CopperEncasedSmokestackRules.NeighborInfo[] readNeighborsNonBlocking(ServerLevel level, BlockPos pos) {
        Direction[] dirs = Direction.values();
        // 先验证全部 6 个邻区块已就位再分配数组，避免边界等待重试期间产生无谓分配
        for (Direction dir : dirs) {
            BlockPos neighborPos = pos.relative(dir);
            if (level.getChunkSource().getChunkNow(neighborPos.getX() >> 4, neighborPos.getZ() >> 4) == null) {
                return null;
            }
        }
        CopperEncasedSmokestackRules.NeighborInfo[] infos = new CopperEncasedSmokestackRules.NeighborInfo[dirs.length];
        for (Direction dir : dirs) {
            BlockPos neighborPos = pos.relative(dir);
            LevelChunk chunk = level.getChunkSource().getChunkNow(neighborPos.getX() >> 4, neighborPos.getZ() >> 4);
            if (chunk == null) {
                return null;
            }
            BlockState neighbor = chunk.getBlockState(neighborPos);
            boolean connects = neighbor.is(CONNECTS_SMOKESTACK);
            boolean thermal = neighbor.is(THERMAL_SOURCE);
            boolean isSmokestack = false;
            Direction neighborFacing = null;
            boolean bend = false;

            if (neighbor.getBlock() instanceof CopperEncasedSmokestackBlock) {
                isSmokestack = true;
                neighborFacing = neighbor.getValue(FACING);
            } else if (COLD_SWEAT_SMOKESTACK_ID.equals(BuiltInRegistries.BLOCK.getKey(neighbor.getBlock()))) {
                isSmokestack = true;
                String facingName = readPropertySerializedName(neighbor, "facing");
                if ("bend".equals(facingName)) {
                    bend = true;
                } else if (facingName != null) {
                    neighborFacing = Direction.byName(facingName);
                }
            }

            infos[dir.ordinal()] = new CopperEncasedSmokestackRules.NeighborInfo(
                    connects, thermal, isSmokestack, neighborFacing, bend);
        }
        return infos;
    }

    @Nullable
    static BlockState buildVanillaSmokestackState(CopperEncasedSmokestackRules.ComputedState computed,
            boolean waterlogged) {
        Block smokestack = BuiltInRegistries.BLOCK.getOptional(COLD_SWEAT_SMOKESTACK_ID).orElse(null);
        if (smokestack == null) {
            return null;
        }
        BlockState state = smokestack.defaultBlockState();
        String facingName = computed.bend() || computed.facing() == null
                ? "bend"
                : computed.facing().getSerializedName();
        state = setPropertyByName(state, "facing", facingName);
        state = setBooleanByName(state, "end", !computed.bend() && computed.end());
        state = setBooleanByName(state, "base", !computed.bend() && computed.base());
        state = setBooleanByName(state, "encased", false);
        state = setBooleanByName(state, "waterlogged", waterlogged);
        return state;
    }

    @Nullable
    public static String readPropertySerializedName(BlockState state, String propertyName) {
        for (Property<?> property : state.getProperties()) {
            if (property.getName().equals(propertyName)) {
                return serializeValue(property, state.getValue(property));
            }
        }
        return null;
    }

    public static boolean readBooleanProperty(BlockState state, String propertyName) {
        for (Property<?> property : state.getProperties()) {
            if (property instanceof BooleanProperty bp && bp.getName().equals(propertyName)) {
                return state.getValue(bp);
            }
        }
        return false;
    }

    private static <T extends Comparable<T>> String serializeValue(Property<T> property, Object value) {
        return property.getName(property.getValueClass().cast(value));
    }

    private static BlockState setPropertyByName(BlockState state, String propertyName, String serializedValue) {
        for (Property<?> property : state.getProperties()) {
            if (property.getName().equals(propertyName)) {
                return applyParsedValue(state, property, serializedValue);
            }
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState applyParsedValue(BlockState state, Property<T> property,
            String serializedValue) {
        return property.getValue(serializedValue).map(v -> state.setValue(property, v)).orElse(state);
    }

    private static BlockState setBooleanByName(BlockState state, String propertyName, boolean value) {
        for (Property<?> property : state.getProperties()) {
            if (property instanceof BooleanProperty bp && bp.getName().equals(propertyName)) {
                return state.setValue(bp, value);
            }
        }
        return state;
    }
}
