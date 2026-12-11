package dimblend.blocks.compat.create.pullswitch;

import com.simibubi.create.AllItems;
import com.simibubi.create.AllShapes;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.foundation.block.IBE;

import dimblend.blocks.api.PullRingPulledEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class PullRingSwitchBlock extends Block implements IBE<PullRingSwitchBlockEntity>, IWrenchable {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    public static final BooleanProperty HANDLE_ROTATED = BooleanProperty.create("handle_rotated");

    private static final VoxelShape OUTLINE = box(4, -8, 4, 12, 16, 12);
    private static final VoxelShape POWERED_PICK_SHAPE = box(4, -14, 4, 12, 16, 12);

    public PullRingSwitchBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH)
                .setValue(POWERED, false).setValue(HANDLE_ROTATED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, POWERED, HANDLE_ROTATED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        if (context.getClickedFace() != Direction.DOWN) {
            return null;
        }
        BlockState state = defaultBlockState().setValue(FACING, context.getHorizontalDirection());
        return state.canSurvive(context.getLevel(), context.getClickedPos()) ? state : null;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return !level.getBlockState(pos.above()).canBeReplaced();
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level,
            BlockPos pos, BlockPos neighborPos) {
        return direction == Direction.UP && neighbor.canBeReplaced() ? Blocks.AIR.defaultBlockState() : state;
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
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return AllShapes.REDSTONE_BRIDGE.get(Direction.DOWN);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return OUTLINE;
    }

    @Override
    protected VoxelShape getInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return OUTLINE;
    }

    public static VoxelShape pickingShape(BlockState state) {
        return state.getValue(POWERED) ? POWERED_PICK_SHAPE : OUTLINE;
    }

    public static float modelYaw(BlockState state) {
        return (state.getValue(FACING).toYRot() + 180.0F) % 360.0F;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hit) {
        if (player.isShiftKeyDown() || AllItems.WRENCH.isIn(stack) || isPassingToOffhandWrench(player, hand)) {
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        }
        if (stack.isEmpty()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        pull(level, pos, player);
        return ItemInteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
            BlockHitResult hit) {
        if (player.isShiftKeyDown() || isPassingToOffhandWrench(player, InteractionHand.MAIN_HAND)) {
            return InteractionResult.PASS;
        }
        pull(level, pos, player);
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    public static boolean isPassingToOffhandWrench(Player player, InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND && player.getMainHandItem().isEmpty()
                && AllItems.WRENCH.isIn(player.getOffhandItem());
    }

    /**
     * 一次「拉下」的唯一入口：客户端只回报欠一次释放包，服务端由 BE 记住保持时长。
     *
     * <p>前置判定（潜行、扳手、副手扳手递让）都在 {@link #useItemOn} / {@link #useWithoutItem}
     * 里做完，空手与手持物品两条路径最终都收敛到这里；{@link PullRingPulledEvent} 由
     * {@code PullRingSwitchBlockEntity#pull} 在登记保持时长之后、通知红石之前发一次，
     * 既不会双发、不会发在客户端，也保证监听者先于汽笛的同步 {@code neighborChanged}
     * 收到这次拉下（汽笛判定依赖这个顺序）。</p>
     */
    private void pull(Level level, BlockPos pos, Player player) {
        if (level.isClientSide()) {
            // The server keeps the authoritative hold; the client only needs to remember it owes a release packet.
            PullRingSwitchClientBridge.notifyClientPull();
            return;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        withBlockEntityDo(level, pos, blockEntity -> blockEntity.pull(serverLevel, player));
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        Level level = context.getLevel();
        if (!level.isClientSide()) {
            BlockPos pos = context.getClickedPos();
            level.setBlock(pos, state.cycle(HANDLE_ROTATED), Block.UPDATE_CLIENTS);
            IWrenchable.playRotateSound(level, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        IBE.onRemove(state, level, pos, newState);
    }

    @Override
    public Class<PullRingSwitchBlockEntity> getBlockEntityClass() {
        return PullRingSwitchBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends PullRingSwitchBlockEntity> getBlockEntityType() {
        return PullRingSwitches.BLOCK_ENTITY.get();
    }
}
