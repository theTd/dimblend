package dimblend.experience.compat.cookery;

import java.util.List;
import javax.annotation.Nullable;
import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;

/**
 * {@code dimblend_experience:steamer_campfire}: a full 16x16x16 campfire-base + iron-grate +
 * cookery stockpot stove created when a cookery stockpot ({@code kaleidoscope_cookery:stockpot})
 * is used on a plain vanilla campfire. It has zero vanilla campfire behavior, but behaves exactly
 * like a Kaleidoscope stove (smoldering ignition, fuel tracking, shovel extinguish, rain/water
 * extinguishing, light emission, ColdSweat heat, Jade tooltip) plus a 1500 mB insert-only,
 * manual-right-click-only water tank. Breaking it reverts to an extinguished campfire and drops
 * the cookery stockpot again.
 */
public class SteamerCampfireBlock extends BaseEntityBlock {

    public static final BooleanProperty SMOLDERING = StoveSmolderProperty.SMOLDERING;
    public static final BooleanProperty HAS_WATER = BooleanProperty.create("has_water");
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public static final String TOOLTIP_KEY = "tooltip.dimblend_experience.steamer.campfire_water";
    public static final MapCodec<SteamerCampfireBlock> CODEC = simpleCodec(SteamerCampfireBlock::new);

    public SteamerCampfireBlock(BlockBehaviour.Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(LIT, Boolean.FALSE)
                .setValue(SMOLDERING, Boolean.FALSE)
                .setValue(HAS_WATER, Boolean.FALSE));
    }

    public static BlockBehaviour.Properties defaultProperties() {
        return BlockBehaviour.Properties.of()
                .mapColor(net.minecraft.world.level.material.MapColor.STONE)
                .strength(2.0F, 2.0F)
                .sound(net.minecraft.world.level.block.SoundType.WOOD)
                .lightLevel(SteamerCampfireBlock::lightLevel)
                .randomTicks()
                .noOcclusion();
    }

    private static int lightLevel(BlockState state) {
        return StoveSmolderProperty.lightEmission(state);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT, SMOLDERING, HAS_WATER);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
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
        return Shapes.empty();
    }

    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        return StoveSmolderProperty.lightEmission(state);
    }

    @Override
    public boolean hasDynamicLightEmission(BlockState state) {
        return StoveSmolderProperty.isSmoldering(state) || super.hasDynamicLightEmission(state);
    }

    @Nullable
    @Override
    public BlockState getToolModifiedState(BlockState state, UseOnContext context, ItemAbility itemAbility, boolean simulate) {
        if (itemAbility == ItemAbilities.FIRESTARTER_LIGHT && !StoveSmolderProperty.isActive(state)) {
            return StoveSmolderProperty.toSmoldering(state);
        }
        if (itemAbility == ItemAbilities.SHOVEL_DOUSE && StoveSmolderProperty.isActive(state)) {
            if (!simulate && context.getLevel() instanceof ServerLevel serverLevel) {
                StoveFuelTracker.clearFuel(serverLevel, context.getClickedPos());
            }
            return StoveSmolderProperty.toExtinguished(state);
        }
        return super.getToolModifiedState(state, context, itemAbility, simulate);
    }

    @Override
    protected void onProjectileHit(Level level, BlockState state, BlockHitResult hit, Projectile projectile) {
        if (!level.isClientSide && projectile.isOnFire() && projectile.mayInteract(level, hit.getBlockPos())
                && !StoveSmolderProperty.isActive(state)) {
            level.setBlock(hit.getBlockPos(), StoveSmolderProperty.toSmoldering(state), Block.UPDATE_ALL_IMMEDIATE);
        }
    }

    @Override
    public boolean onDestroyedByPlayer(
            BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest, FluidState fluid) {
        if (level instanceof ServerLevel serverLevel) {
            StoveFuelTracker.clearFuel(serverLevel, pos);
        }
        BlockState restored = Blocks.CAMPFIRE.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, state.getValue(FACING))
                .setValue(BlockStateProperties.LIT, Boolean.FALSE)
                .setValue(BlockStateProperties.WATERLOGGED, fluid.getType() == Fluids.WATER);
        return level.setBlock(pos, restored,
                level.isClientSide() ? Block.UPDATE_ALL_IMMEDIATE : Block.UPDATE_ALL);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel) {
            StoveFuelTracker.clearFuel(serverLevel, pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(LIT, Boolean.FALSE)
                .setValue(SMOLDERING, Boolean.FALSE)
                .setValue(HAS_WATER, Boolean.FALSE);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SteamerCampfireBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return createTickerHelper(type, SteamerCampfireBlocks.STEAMER_CAMPFIRE_ENTITY.get(),
                SteamerCampfireBlockEntity::serverTick);
    }

    @Override
    protected ItemInteractionResult useItemOn(
            ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hitResult) {
        // 1) Stove-equivalent shovel extinguish / fuel insertion on active (lit or smoldering) states.
        ItemInteractionResult activeUse = StoveInteractionHelper.tryHandleActiveStoveUse(state, level, pos, player, hand);
        if (activeUse != null) {
            return activeUse;
        }
        // 2) Fill the water tank from a portable water container.
        ItemInteractionResult waterUse = SteamerCampfireWater.tryFill(state, level, pos, player, hand);
        if (waterUse != null) {
            return waterUse;
        }
        // 3) Ignite an extinguished block into the smoldering state with cookery/CDG/slime igniters.
        ItemInteractionResult igniteUse = SteamerCampfireIgnition.tryIgnite(state, level, pos, player, hand);
        if (igniteUse != null) {
            return igniteUse;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return SteamerCampfireRules.isRandomTickActive(
                StoveSmolderProperty.isLit(state), StoveSmolderProperty.isSmoldering(state));
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        boolean lit = StoveSmolderProperty.isLit(state);
        boolean smoldering = StoveSmolderProperty.isSmoldering(state);
        if (SteamerCampfireRules.shouldExtinguishInRain(lit, smoldering)
                && !StoveSmolderProperty.isRainWaterImmune(state)
                && isRainOrWaterAbove(level, pos)) {
            StoveFuelTracker.clearFuel(level, pos);
            level.setBlockAndUpdate(pos, StoveSmolderProperty.toExtinguished(state));
            level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0F, 1.0F);
            return;
        }
        if (lit && StoveFuelTracker.getRemainingTicks(level, pos) <= 0) {
            StoveFuelTracker.trackIfLit(level, pos);
        }
    }

    private static boolean isRainOrWaterAbove(ServerLevel level, BlockPos pos) {
        return level.isRainingAt(pos.above()) || level.isWaterAt(pos.above());
    }

    @Override
    protected BlockState updateShape(
            BlockState state, Direction direction, BlockState neighborState,
            LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        BlockState superState = super.updateShape(state, direction, neighborState, level, pos, neighborPos);
        if (direction == Direction.UP && level instanceof ServerLevel serverLevel) {
            if (SteamerCampfireRules.shouldExtinguishInRain(
                            StoveSmolderProperty.isLit(superState),
                            StoveSmolderProperty.isSmoldering(superState))
                    && !StoveSmolderProperty.isRainWaterImmune(superState)
                    && isRainOrWaterAbove(serverLevel, pos)) {
                StoveFuelTracker.clearFuel(serverLevel, pos);
                BlockState extinguished = StoveSmolderProperty.toExtinguished(superState);
                serverLevel.setBlockAndUpdate(pos, extinguished);
                serverLevel.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0F, 1.0F);
                return extinguished;
            }
            if (SteamerCampfireRules.shouldRestoreCampfireOnSteamerRemoved()
                    && !isCookerySteamer(neighborState)) {
                return restoredCampfireState(serverLevel, pos, superState);
            }
        }
        return superState;
    }

    private static boolean isCookerySteamer(BlockState state) {
        return state != null
                && SteamerCampfireRules.COOKERY_STEAMER_ID.equals(
                        BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
    }

    private static BlockState restoredCampfireState(ServerLevel level, BlockPos pos, BlockState state) {
        return Blocks.CAMPFIRE.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, state.getValue(FACING))
                .setValue(BlockStateProperties.LIT, Boolean.FALSE);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!StoveSmolderProperty.isLit(state) && StoveSmolderProperty.isSmoldering(state)) {
            StoveSmolderProperty.spawnSmolderingParticles(level, pos, random);
            return;
        }
        if (!StoveSmolderProperty.isLit(state)) {
            return;
        }
        double x = pos.getX() + 0.5;
        double y = pos.getY();
        double z = pos.getZ() + 0.5;
        if (random.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.SMOKE,
                    x + (random.nextDouble() - 0.5) * 0.4,
                    y + 1.02 + random.nextDouble() * 0.1,
                    z + (random.nextDouble() - 0.5) * 0.4,
                    0.0, 0.03, 0.0);
        }
        if (random.nextInt(4) == 0) {
            level.addParticle(ParticleTypes.FLAME,
                    x + (random.nextDouble() - 0.5) * 0.35,
                    y + 0.85 + random.nextDouble() * 0.15,
                    z + (random.nextDouble() - 0.5) * 0.35,
                    0.0, 0.0, 0.0);
        }
        if (random.nextInt(40) == 0) {
            SoundEvent crackle = SoundEvents.CAMPFIRE_CRACKLE;
            level.playLocalSound(x, y + 0.5, z, crackle, SoundSource.BLOCKS,
                    0.5F + random.nextFloat(), random.nextFloat() * 0.7F + 0.6F, false);
        }
    }

    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        String sourceId = level.getBlockEntity(pos) instanceof SteamerCampfireBlockEntity be
                ? be.getSourceCampfireId()
                : CookwareHeatRules.CAMPFIRE_ID;
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(
                SteamerCampfireRules.normalizeSourceCampfireId(sourceId)));
        if (item == Items.AIR) {
            return new ItemStack(Items.CAMPFIRE);
        }
        return new ItemStack(item);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(TOOLTIP_KEY).withStyle(ChatFormatting.GRAY));
    }
}