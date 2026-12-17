package dimblend.experience.mixin.compat.cookery;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dimblend.experience.compat.cookery.TeapotWaterBoilingAccess;
import dimblend.experience.compat.cookery.TeapotWaterBoilingRules;
import dimblend.experience.compat.cookery.TeapotWaterPurityBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Tracks YAT water purity ({@code 0..3}) inside Kaleidoscope Cookery's {@code TeapotBlockEntity}
 * and boils plain water (purity {@code 0..2}, no tea ingredients, on an active heat source) into
 * {@code dimblend_experience:hot_kettle} or {@code dimblend_experience:muddy_hot_kettle} while
 * leaving all native tea recipes untouched.
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.blockentity.kitchen.TeapotBlockEntity", remap = false)
public abstract class TeapotBlockEntityWaterBoilingMixin extends BlockEntity implements TeapotWaterBoilingAccess {

    @Shadow
    private ItemStack input;

    @Shadow
    private ResourceLocation teaFluidId;

    @Shadow
    private int status;

    @Shadow
    private int currentTick;

    @Shadow
    public abstract boolean hasHeatSource(Level level);

    @Shadow
    public abstract ResourceLocation getTeaFluidId();

    @Shadow
    public abstract ItemStack getInput();

    @Shadow
    private void onProcessingEffects(Level level) {
        throw new AssertionError();
    }

    @Unique
    private int dimblend$waterPurity = TeapotWaterBoilingRules.PURITY_UNKNOWN;

    @Unique
    private boolean dimblend$boilingWater = false;

    private TeapotBlockEntityWaterBoilingMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public int dimblend$getWaterPurity() {
        return this.dimblend$waterPurity;
    }

    @Override
    public void dimblend$setWaterPurity(int purity) {
        this.dimblend$waterPurity = TeapotWaterBoilingRules.clampStoredPurity(purity);
        this.dimblend$boilingWater = false;
    }

    @Override
    public void dimblend$setWaterPurityFromFluid(FluidStack stack) {
        this.dimblend$waterPurity = TeapotWaterPurityBridge.extractFluidPurity(stack);
        this.dimblend$boilingWater = false;
    }

    @Override
    public boolean dimblend$isBoilingWater() {
        return this.dimblend$boilingWater;
    }

    @Override
    public ResourceLocation dimblend$getTeapotFluidId() {
        return this.getTeaFluidId();
    }

    @Override
    public ItemStack dimblend$getTeapotInput() {
        return this.getInput();
    }

    @Unique
    private void dimblend$refreshState() {
        this.setChanged();
        if (this.level != null) {
            BlockState state = this.level.getBlockState(this.worldPosition);
            this.level.sendBlockUpdated(this.worldPosition, state, state, Block.UPDATE_ALL);
        }
    }

    @Inject(method = "tick(Lnet/minecraft/world/level/Level;)V",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$tickPlainWaterBoiling(Level level, CallbackInfo ci) {
        if (this.status != 0) {
            if (this.dimblend$boilingWater) {
                this.dimblend$boilingWater = false;
            }
            return;
        }
        long offset = level.getGameTime() + (long) this.worldPosition.hashCode();
        if (Math.floorMod(offset, TeapotWaterBoilingRules.TICK_INTERVAL) != 0) {
            return;
        }
        if (!this.input.isEmpty()) {
            // Tea ingredients present: leave native tea recipe timing and execution untouched.
            if (this.dimblend$boilingWater) {
                this.dimblend$boilingWater = false;
                this.dimblend$refreshState();
            }
            return;
        }
        boolean hasHeat = this.hasHeatSource(level);
        TeapotWaterBoilingRules.BoilStep step = TeapotWaterBoilingRules.step(
                this.dimblend$boilingWater,
                this.currentTick,
                this.status,
                this.teaFluidId,
                true,
                hasHeat,
                this.dimblend$waterPurity);
        if (step.completed() != TeapotWaterBoilingRules.KettleOutcome.NONE) {
            this.dimblend$boilingWater = false;
            this.currentTick = -1;
            if (!level.isClientSide) {
                BlockState oldState = level.getBlockState(this.worldPosition);
                BlockState kettleState = TeapotWaterBoilingRules.buildKettleBlockState(oldState, step.completed());
                if (kettleState != null) {
                    level.playSound(null, this.worldPosition, SoundEvents.FIRE_EXTINGUISH,
                            SoundSource.BLOCKS, 0.5f, 1.0f + level.random.nextFloat() * 0.2f);
                    level.setBlock(this.worldPosition, kettleState, Block.UPDATE_ALL);
                }
            }
            ci.cancel();
            return;
        }
        boolean changed = (step.boiling() != this.dimblend$boilingWater) || (step.nextTick() != this.currentTick);
        this.dimblend$boilingWater = step.boiling();
        this.currentTick = step.nextTick();
        if (step.boiling()) {
            this.onProcessingEffects(level);
        }
        if (changed) {
            this.dimblend$refreshState();
        }
        if (step.boiling()) {
            ci.cancel();
        }
    }

    @Inject(method = "addTeaFluid(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$captureInputWaterPurity(
            Level level, LivingEntity user, ItemStack itemStack, CallbackInfoReturnable<Boolean> cir,
            @Share("dimblend$pendingWaterPurity") LocalIntRef pendingPurity) {
        pendingPurity.set(TeapotWaterPurityBridge.extractInputWaterPurity(itemStack));
    }

    @Inject(method = "addTeaFluid(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At(value = "INVOKE",
                    target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/TeapotBlockEntity;refresh()V"),
            require = 1, allow = 1)
    private void dimblend$applyCapturedWaterPurity(
            Level level, LivingEntity user, ItemStack itemStack, CallbackInfoReturnable<Boolean> cir,
            @Share("dimblend$pendingWaterPurity") LocalIntRef pendingPurity) {
        this.dimblend$waterPurity = TeapotWaterBoilingRules.isWater(this.teaFluidId)
                ? pendingPurity.get()
                : TeapotWaterBoilingRules.PURITY_UNKNOWN;
        this.dimblend$boilingWater = false;
    }

    @ModifyArg(
            method = "removeTeaFluid(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At(value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/fluids/capability/templates/FluidTank;setFluid(Lnet/neoforged/neoforge/fluids/FluidStack;)V"),
            index = 0, require = 1, allow = 1)
    private FluidStack dimblend$stampRemovedFluidPurity(FluidStack stack) {
        if (this.dimblend$waterPurity >= 0 && TeapotWaterBoilingRules.isWater(this.teaFluidId)) {
            return TeapotWaterPurityBridge.stampFluidPurity(stack, this.dimblend$waterPurity);
        }
        return stack;
    }

    @WrapOperation(
            method = "removeTeaFluid(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At(value = "INVOKE",
                    target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/util/FluidUtils;fillItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler;I)Z"),
            require = 1, allow = 1)
    private boolean dimblend$propagatePurityToFilledBucket(
            LivingEntity user, ItemStack itemStack, IFluidHandler handler, int amount,
            Operation<Boolean> original) {
        if (this.dimblend$waterPurity >= 0 && TeapotWaterBoilingRules.isWater(this.teaFluidId)) {
            return TeapotWaterPurityBridge.withinTeapotTake(
                    this.dimblend$waterPurity, () -> original.call(user, itemStack, handler, amount));
        }
        return original.call(user, itemStack, handler, amount);
    }

    @Inject(method = "removeTeaFluid(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At(value = "INVOKE",
                    target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/TeapotBlockEntity;refresh()V"),
            require = 1, allow = 1)
    private void dimblend$clearWaterPurityOnRemove(
            Level level, LivingEntity user, ItemStack itemStack, CallbackInfoReturnable<Boolean> cir) {
        this.dimblend$waterPurity = TeapotWaterBoilingRules.PURITY_UNKNOWN;
        this.dimblend$boilingWater = false;
    }

    @Inject(method = "addIngredient(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At(value = "INVOKE",
                    target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/TeapotBlockEntity;refresh()V"),
            require = 1, allow = 1)
    private void dimblend$stopBoilingWhenIngredientAdded(
            Level level, LivingEntity user, ItemStack itemStack, CallbackInfoReturnable<Boolean> cir) {
        this.dimblend$boilingWater = false;
    }

    @WrapOperation(
            method = "getDrops()Ljava/util/List;",
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lnet/minecraft/world/item/BlockItem;setBlockEntityData(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/nbt/CompoundTag;)V"),
            require = 1, allow = 1)
    private void dimblend$preservePurityInDroppedTeapot(
            ItemStack stack, BlockEntityType<?> type, CompoundTag tag, Operation<Void> original) {
        if (this.dimblend$waterPurity >= 0 && TeapotWaterBoilingRules.isWater(this.teaFluidId)) {
            tag.putInt(TeapotWaterBoilingRules.TAG_WATER_PURITY, this.dimblend$waterPurity);
        }
        original.call(stack, type, tag);
    }

    @Inject(method = "saveAdditional(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$saveWaterPurity(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        if (this.dimblend$waterPurity >= 0) {
            tag.putInt(TeapotWaterBoilingRules.TAG_WATER_PURITY, this.dimblend$waterPurity);
        }
        if (this.dimblend$boilingWater) {
            tag.putBoolean(TeapotWaterBoilingRules.TAG_BOILING_WATER, true);
        }
    }

    @Inject(method = "loadAdditional(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$loadWaterPurity(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        if (tag.contains(TeapotWaterBoilingRules.TAG_WATER_PURITY)) {
            this.dimblend$waterPurity = TeapotWaterBoilingRules.clampStoredPurity(
                    tag.getInt(TeapotWaterBoilingRules.TAG_WATER_PURITY));
        } else if (this.status == 0 && TeapotWaterBoilingRules.isWater(this.teaFluidId)) {
            this.dimblend$waterPurity = TeapotWaterBoilingRules.PURITY_DIRTY;
        } else {
            this.dimblend$waterPurity = TeapotWaterBoilingRules.PURITY_UNKNOWN;
        }
        this.dimblend$boilingWater = tag.getBoolean(TeapotWaterBoilingRules.TAG_BOILING_WATER);
    }
}
