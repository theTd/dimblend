package dimblend.experience.mixin.compat.cookery;

import com.google.common.collect.Lists;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dimblend.experience.compat.cookery.HotKettleBlocks;
import dimblend.experience.compat.cookery.TeapotWaterBoilingAccess;
import dimblend.experience.compat.cookery.TeapotWaterBoilingRules;
import dimblend.experience.compat.cookery.TeapotWaterPurityBridge;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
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
 * and boils plain water (purity {@code 0..2}, no tea ingredients, on an active heat source) by
 * reusing KC's native {@code status = 1 (烹煮中) -> 2 (已完成)} state machine, leaving all native
 * tea recipes untouched.
 *
 * <p>Two persistent stage flags disambiguate plain-water boiling from tea brewing:
 * {@code dimblend$boilingWater} (stage BOILING, {@code status == 1}) and
 * {@code dimblend$waterBoiled} (stage DONE, {@code status == 2}). The teapot block is never
 * replaced; instead {@code getDrops()} returns {@code hot_kettle} / {@code muddy_hot_kettle} when
 * the boiled teapot is picked up or broken.</p>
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

    @Shadow(remap = false)
    private void sendActionBarMessage(LivingEntity user, String key, Object... args) {
        throw new AssertionError();
    }

    @Unique
    private int dimblend$waterPurity = TeapotWaterBoilingRules.PURITY_UNKNOWN;

    @Unique
    private boolean dimblend$boilingWater = false;

    @Unique
    private boolean dimblend$waterBoiled = false;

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
        this.dimblend$waterBoiled = false;
    }

    @Override
    public void dimblend$setWaterPurityFromFluid(FluidStack stack) {
        this.dimblend$waterPurity = TeapotWaterPurityBridge.extractFluidPurity(stack);
        this.dimblend$boilingWater = false;
        this.dimblend$waterBoiled = false;
    }

    @Override
    public boolean dimblend$isBoilingWater() {
        return this.dimblend$boilingWater;
    }

    @Override
    public boolean dimblend$isWaterBoiled() {
        return this.dimblend$waterBoiled;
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

    /**
     * Drives plain water boiling through KC's native status machine without cancelling the
     * original {@code tick}: the HEAD injection only transitions the stage flags / {@code status}
     * and KC's own {@code status == 1} branch (23-tick cadence, processing effects, countdown to
     * {@code status == 2}) and {@code status == 2} branch (boiling animation + effects) do the rest.
     */
    @Inject(method = "tick(Lnet/minecraft/world/level/Level;)V", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$tickPlainWaterBoiling(Level level, CallbackInfo ci) {
        if (level == null || level.isClientSide) {
            return;
        }
        boolean boiling = this.dimblend$boilingWater;
        boolean boiled = this.dimblend$waterBoiled;

        // 1) Defensive guard: a water-boil stage with non-water fluid or ingredients is invalid.
        if ((boiling || boiled)
                && (!TeapotWaterBoilingRules.isWater(this.teaFluidId) || !this.input.isEmpty())) {
            this.dimblend$boilingWater = false;
            this.dimblend$waterBoiled = false;
            this.status = 0;
            this.currentTick = -1;
            this.dimblend$refreshState();
            return;
        }

        // 2) Legacy save migration: an old boiling-water teapot kept status == 0.
        if (TeapotWaterBoilingRules.shouldAdoptLegacyBoil(boiling, this.status)) {
            this.status = 1;
            if (this.currentTick <= 0) {
                this.currentTick = TeapotWaterBoilingRules.BOIL_TICKS;
            }
            this.dimblend$refreshState();
            return;
        }

        // 3) Start boiling plain water: enter KC's native "烹煮中" state.
        if (!boiling && !boiled
                && TeapotWaterBoilingRules.canBoilWater(
                        this.status,
                        this.teaFluidId,
                        this.input.isEmpty(),
                        this.hasHeatSource(level),
                        this.dimblend$waterPurity)) {
            this.status = 1;
            this.currentTick = TeapotWaterBoilingRules.BOIL_TICKS;
            this.dimblend$boilingWater = true;
            this.dimblend$refreshState();
        }
    }

    /** KC's own tick advanced {@code status} from 1 to 2: switch the stage flag to DONE. */
    @Inject(method = "tick(Lnet/minecraft/world/level/Level;)V", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$finishPlainWaterBoiling(Level level, CallbackInfo ci) {
        if (level == null || level.isClientSide) {
            return;
        }
        if (TeapotWaterBoilingRules.shouldCompleteWaterBoil(
                this.dimblend$boilingWater, this.status, this.input.isEmpty())) {
            this.dimblend$boilingWater = false;
            this.dimblend$waterBoiled = true;
            this.dimblend$refreshState();
        }
    }

    /**
     * Picking up / breaking a boiled teapot yields a hot kettle item instead of the empty-result
     * teapot item. Uses the stage flags with {@code status == 2} so contraption-driven transitions
     * (which do not run our tick tail) are covered too.
     */
    @Inject(method = "getDrops()Ljava/util/List;", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$dropHotKettleWhenWaterBoiled(CallbackInfoReturnable<List<ItemStack>> cir) {
        if (!TeapotWaterBoilingRules.shouldDropHotKettle(
                this.dimblend$boilingWater, this.dimblend$waterBoiled, this.status, this.input.isEmpty())) {
            return;
        }
        TeapotWaterBoilingRules.KettleOutcome outcome =
                TeapotWaterBoilingRules.outcomeForPurity(this.dimblend$waterPurity);
        ItemStack kettle = switch (outcome) {
            case MUDDY_HOT_KETTLE -> new ItemStack(HotKettleBlocks.MUDDY_HOT_KETTLE_ITEM.get());
            case HOT_KETTLE -> new ItemStack(HotKettleBlocks.HOT_KETTLE_ITEM.get());
            case NONE -> ItemStack.EMPTY;
        };
        if (!kettle.isEmpty()) {
            cir.setReturnValue(Lists.newArrayList(kettle));
        }
    }

    /** Before pickup, no empty bucket / empty fluid container may right-click liquid out. */
    @Inject(method = "removeTeaFluid(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockFluidRemovalWhileBoiling(
            Level level, LivingEntity user, ItemStack itemStack, CallbackInfoReturnable<Boolean> cir) {
        if (TeapotWaterBoilingRules.shouldBlockFluidRemoval(
                this.dimblend$boilingWater, this.dimblend$waterBoiled)) {
            this.sendActionBarMessage(user, "tooltip.kaleidoscope_cookery.teapot.take_tea_fluid.blocked");
            cir.setReturnValue(false);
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
        this.dimblend$waterBoiled = false;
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
        this.dimblend$waterBoiled = false;
    }

    @Inject(method = "addIngredient(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At(value = "INVOKE",
                    target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/blockentity/kitchen/TeapotBlockEntity;refresh()V"),
            require = 1, allow = 1)
    private void dimblend$stopBoilingWhenIngredientAdded(
            Level level, LivingEntity user, ItemStack itemStack, CallbackInfoReturnable<Boolean> cir) {
        this.dimblend$boilingWater = false;
        this.dimblend$waterBoiled = false;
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
        if (this.dimblend$waterBoiled) {
            tag.putBoolean(TeapotWaterBoilingRules.TAG_WATER_BOILED, true);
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
        this.dimblend$waterBoiled = tag.getBoolean(TeapotWaterBoilingRules.TAG_WATER_BOILED);
    }
}