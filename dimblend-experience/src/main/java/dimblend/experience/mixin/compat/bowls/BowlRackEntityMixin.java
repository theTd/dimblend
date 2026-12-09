package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.bowls.BowlRack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.bmt.kaleidoscope_chinesefood.block.entity.BowlStackBlockEntity", remap = false)
abstract class BowlRackEntityMixin {
    @Shadow @Final private ItemStackHandler itemHandler;

    @Inject(method = "<init>", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$seedStateOnlyRack(BlockPos pos, BlockState state, CallbackInfo ci) {
        ItemStack stored = BowlRack.stateBowls(state);
        if (!stored.isEmpty()) {
            this.itemHandler.setStackInSlot(0, stored);
        }
    }

    @WrapMethod(method = "initializeFromBlockState", require = 1, allow = 1)
    private void dimblend$initialize(BlockState state, Operation<Void> original) {
        if (this.itemHandler.getStackInSlot(0).isEmpty()) {
            original.call(state);
        }
    }

    @WrapOperation(method = "initializeFromBlockState", at = @At(value = "NEW",
            target = "(Lnet/minecraft/world/level/ItemLike;I)Lnet/minecraft/world/item/ItemStack;"),
            require = 1, allow = 1)
    private ItemStack dimblend$legacyCount(ItemLike item, int count, Operation<ItemStack> original) {
        return BowlRack.storedBowl(original.call(item, count));
    }

    @WrapOperation(method = "addBowl", at = @At(value = "NEW",
            target = "(Lnet/minecraft/world/level/ItemLike;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1, allow = 1)
    private ItemStack dimblend$newBowl(ItemLike item, Operation<ItemStack> original) {
        return BowlRack.storedBowl(original.call(item));
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$migrate(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        ItemStack current = this.itemHandler.getStackInSlot(0);
        if (current.is(Items.BOWL)) {
            this.itemHandler.setStackInSlot(0, BowlRack.storedBowl(current));
        } else if (!tag.contains("Inventory") && current.isEmpty()) {
            BlockState state = ((BlockEntity) (Object) this).getBlockState();
            ItemStack stored = BowlRack.stateBowls(state);
            if (!stored.isEmpty()) {
                this.itemHandler.setStackInSlot(0, stored);
            }
        }
    }

    @WrapMethod(method = "tryPullBowlFromBelow", require = 1, allow = 1)
    private void dimblend$pull(Operation<Void> original) {
        BlockEntity rack = (BlockEntity) (Object) this;
        if (rack.getLevel() != null) {
            BowlRack.pullFromBelow(rack.getLevel(), rack.getBlockPos(), this.itemHandler);
        }
    }
}
