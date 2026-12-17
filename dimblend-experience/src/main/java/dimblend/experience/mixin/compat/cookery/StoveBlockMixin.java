package dimblend.experience.mixin.compat.cookery;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.cookery.StoveFuelTracker;
import dimblend.experience.compat.cookery.StoveInteractionHelper;
import dimblend.experience.compat.cookery.StoveSmolderProperty;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Adds the {@code smoldering} state, dynamic light emission (13/3/0), smoldering smoke particles,
 * fuel insertion, ignition-to-smoldering redirect, and shovel/rain/water cleanup to Kaleidoscope
 * Cookery's {@code StoveBlock} (shared by cookery, nether, twilight, and end stoves).
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.block.kitchen.StoveBlock", remap = false)
public abstract class StoveBlockMixin extends HorizontalDirectionalBlock {

    private StoveBlockMixin(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Inject(method = "createBlockStateDefinition(Lnet/minecraft/world/level/block/state/StateDefinition$Builder;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$addSmolderingProperty(
            StateDefinition.Builder<Block, BlockState> builder, CallbackInfo ci) {
        builder.add(StoveSmolderProperty.SMOLDERING);
    }

    @Inject(method = "<init>()V", at = @At("RETURN"), require = 1, allow = 1)
    private void dimblend$initDefaultSmoldering(CallbackInfo ci) {
        BlockState defaultState = this.defaultBlockState();
        if (defaultState.hasProperty(StoveSmolderProperty.SMOLDERING)) {
            this.registerDefaultState(defaultState.setValue(StoveSmolderProperty.SMOLDERING, Boolean.FALSE));
        }
    }

    @Override
    public boolean hasDynamicLightEmission(BlockState state) {
        return StoveSmolderProperty.isSmoldering(state) || super.hasDynamicLightEmission(state);
    }

    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        return StoveSmolderProperty.lightEmission(state);
    }

    @Inject(method = "animateTick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$smolderingParticles(
            BlockState state, Level level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (StoveSmolderProperty.isSmoldering(state) && !StoveSmolderProperty.isLit(state)) {
            StoveSmolderProperty.spawnSmolderingParticles(level, pos, random);
        }
    }

    @Inject(method = "useItemOn(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/ItemInteractionResult;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$handleActiveStoveUse(
            ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hitResult,
            CallbackInfoReturnable<ItemInteractionResult> cir) {
        ItemInteractionResult handled = StoveInteractionHelper.tryHandleActiveStoveUse(
                state, level, pos, player, hand);
        if (handled != null) {
            cir.setReturnValue(handled);
        }
    }

    @WrapOperation(
            method = "useItemOn(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/ItemInteractionResult;",
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lnet/minecraft/world/level/block/state/BlockState;getValue(Lnet/minecraft/world/level/block/state/properties/Property;)Ljava/lang/Comparable;"),
            require = 1, allow = 1)
    private Comparable<?> dimblend$skipIgnitionWhenAlreadySmoldering(
            BlockState state, Property<?> property, Operation<Comparable<?>> original) {
        if (StoveSmolderProperty.isSmoldering(state)) {
            return Boolean.TRUE;
        }
        return original.call(state, property);
    }

    @WrapOperation(
            method = "useItemOn(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/ItemInteractionResult;",
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$igniteIntoSmoldering(
            Level level, BlockPos pos, BlockState litState, Operation<Boolean> original) {
        return original.call(level, pos, StoveSmolderProperty.toSmoldering(litState));
    }

    @Inject(method = "onProjectileHit(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/entity/projectile/Projectile;)V",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$skipProjectileIgnitionWhenSmoldering(
            Level level, BlockState state, BlockHitResult hitResult, Projectile projectile, CallbackInfo ci) {
        if (StoveSmolderProperty.isSmoldering(state)) {
            ci.cancel();
        }
    }

    @WrapOperation(
            method = "onProjectileHit(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/entity/projectile/Projectile;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1, allow = 1)
    private boolean dimblend$projectileIgniteIntoSmoldering(
            Level level, BlockPos pos, BlockState litState, int flags, Operation<Boolean> original) {
        return original.call(level, pos, StoveSmolderProperty.toSmoldering(litState), flags);
    }

    @WrapOperation(
            method = "randomTick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$clearFuelOnRainExtinguish(
            ServerLevel level, BlockPos pos, BlockState newState, Operation<Boolean> original) {
        StoveFuelTracker.clearFuel(level, pos);
        return original.call(level, pos, StoveSmolderProperty.toExtinguished(newState));
    }

    @Inject(method = "randomTick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$rainExtinguishSmolderingAndTrackLegacy(
            BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (StoveSmolderProperty.isLit(state)) {
            if (StoveFuelTracker.getRemainingTicks(level, pos) <= 0) {
                StoveFuelTracker.trackIfLit(level, pos);
            }
            return;
        }
        if (StoveSmolderProperty.isSmoldering(state)
                && !StoveSmolderProperty.isRainWaterImmune(state)
                && level.isRainingAt(pos.above())) {
            StoveFuelTracker.clearFuel(level, pos);
            level.setBlockAndUpdate(pos, StoveSmolderProperty.toExtinguished(state));
            level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0f, 1.0f);
        }
    }

    @WrapOperation(
            method = "updateShape(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$clearFuelOnWaterExtinguish(
            ServerLevel level, BlockPos pos, BlockState newState, Operation<Boolean> original) {
        StoveFuelTracker.clearFuel(level, pos);
        return original.call(level, pos, StoveSmolderProperty.toExtinguished(newState));
    }

    @Inject(method = "updateShape(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$waterExtinguishSmoldering(
            BlockState state, Direction direction, BlockState neighborState, LevelAccessor levelAccessor,
            BlockPos pos, BlockPos neighborPos, CallbackInfoReturnable<BlockState> cir) {
        if (StoveSmolderProperty.isSmoldering(state)
                && !StoveSmolderProperty.isRainWaterImmune(state)
                && levelAccessor.isWaterAt(pos.above())
                && levelAccessor instanceof ServerLevel serverLevel) {
            StoveFuelTracker.clearFuel(serverLevel, pos);
            serverLevel.setBlockAndUpdate(pos, StoveSmolderProperty.toExtinguished(state));
            serverLevel.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0f, 1.0f);
        }
    }
}
