package dimblend.experience.mixin.compat.cookery;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dimblend.experience.compat.cookery.TeapotFloatingTextRules;
import dimblend.experience.compat.cookery.TeapotWaterBoilingRules;
import dimblend.experience.compat.cookery.TeapotWaterPurityBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Preserves world water source purity (including dirty water {@code Purity=0}) when scooping water
 * with {@code TeapotItem#use} and persists {@code DimBlendWaterPurity} in {@code TeapotItem#fillFluid}.
 */
@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopecookery.item.TeapotItem", remap = false)
public abstract class TeapotItemWaterPurityMixin {

    /**
     * A finished/prepared teapot item ({@code Status != 0}) must fail <b>before</b>
     * {@code pickupBlock}: otherwise a finished teapot whose {@code TeaFluidId} is empty passes the
     * original fluid check, consumes a world water source, and then fails {@code fillFluid}.
     */
    @Inject(
            method = "use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResultHolder;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$failBeforeScoopWhenTeapotNotIdle(
            Level level, Player player, InteractionHand hand,
            CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir) {
        ItemStack stack = player.getItemInHand(hand);
        CustomData data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
        if (data != null && TeapotWaterPurityBridge.shouldFailUseBeforeScoop(data.copyTag())) {
            cir.setReturnValue(InteractionResultHolder.fail(stack));
        }
    }

    /**
     * Water stored in a teapot item carries inherited purity in {@code BLOCK_ENTITY_DATA}.
     * Show it in the item tooltip ({@code 水 - 生水}) instead of the bare fluid name.
     */
    @WrapOperation(
            method = "appendHoverText(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/Item$TooltipContext;Ljava/util/List;Lnet/minecraft/world/item/TooltipFlag;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/chat/Component;translatable(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;"),
            require = 1, allow = 1)
    private static MutableComponent dimblend$showInheritedPurityInHoverText(
            String key, Operation<MutableComponent> original,
            @Local(argsOnly = true) ItemStack stack) {
        MutableComponent translated = original.call(key);
        CustomData data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
        if (data == null) {
            return translated;
        }
        CompoundTag tag = data.copyTag();
        if (TeapotWaterPurityBridge.shouldShowInheritedPurityInHover(tag)) {
            return TeapotFloatingTextRules.hoverFluidWithPurity(
                    translated, TeapotWaterPurityBridge.readItemWaterPurity(tag));
        }
        return translated;
    }

    @WrapOperation(
            method = "use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResultHolder;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/BucketPickup;pickupBlock(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1, allow = 1)
    private ItemStack dimblend$captureWorldWaterPurityOnScoop(
            BucketPickup bucketPickup, Player player, LevelAccessor levelAccessor, BlockPos pos,
            BlockState blockState, Operation<ItemStack> original,
            @Share("dimblend$scoopedPurity") LocalIntRef scoopedPurity) {
        int purity = TeapotWaterBoilingRules.PURITY_UNKNOWN;
        if (levelAccessor instanceof Level level && blockState.getFluidState().is(Fluids.WATER)) {
            purity = TeapotWaterPurityBridge.readWorldWaterPurity(level, pos);
        }
        ItemStack pickup = original.call(bucketPickup, player, levelAccessor, pos, blockState);
        if (purity < 0 && !pickup.isEmpty()) {
            purity = TeapotWaterPurityBridge.extractInputWaterPurity(pickup);
        }
        scoopedPurity.set(purity);
        return pickup;
    }

    @WrapOperation(
            method = "use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResultHolder;",
            at = @At(value = "INVOKE",
                    target = "Lcom/github/ysbbbbbb/kaleidoscopecookery/item/TeapotItem;fillFluid(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/material/Fluid;Lnet/minecraft/world/entity/LivingEntity;)Z"),
            require = 1, allow = 1)
    private boolean dimblend$passScoopedPurityIntoFillFluid(
            ItemStack stack, Fluid fluid, LivingEntity user, Operation<Boolean> original,
            @Share("dimblend$scoopedPurity") LocalIntRef scoopedPurity) {
        if (fluid == Fluids.WATER) {
            return TeapotWaterPurityBridge.withinScoopPurity(
                    scoopedPurity.get(), () -> original.call(stack, fluid, user));
        }
        return original.call(stack, fluid, user);
    }

    @WrapOperation(
            method = "fillFluid(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/material/Fluid;Lnet/minecraft/world/entity/LivingEntity;)Z",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/item/BlockItem;setBlockEntityData(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/nbt/CompoundTag;)V"),
            require = 1, allow = 1)
    private static void dimblend$writeWaterPurityToTeapotItem(
            ItemStack stack, BlockEntityType<?> type, CompoundTag tag, Operation<Void> original,
            @Local(argsOnly = true) Fluid fluid) {
        TeapotWaterPurityBridge.writeScoopedPurity(
                tag, fluid == Fluids.WATER, TeapotWaterPurityBridge.currentScoopPurityOrDefault());
        original.call(stack, type, tag);
    }
}
