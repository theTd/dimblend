package dimblend.experience.mixin.compat.create;

import com.simibubi.create.content.kinetics.deployer.DeployerItemHandler;
import dimblend.experience.compat.create.DeployerRestockRules;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 机械手手持 ≥ 8 时拒收外部物流。
 *
 * <p>Create 6.0.10 {@code javap} 实测：所有自动化插入都走 {@code insertItem}；溢出槽占
 * {@code 0..overflowItems.size()-1}，手持槽是最后一格，{@code getSlots()} 恒为
 * {@code 1 + overflowItems.size()}。玩家右键换手与 {@code extractItem} 不经过这里。</p>
 */
@Mixin(value = DeployerItemHandler.class, remap = false)
public abstract class DeployerItemHandlerRestockMixin {

    @Shadow
    public abstract int getSlots();

    @Shadow
    public abstract ItemStack getHeld();

    @Inject(
            method = "insertItem(ILnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1, remap = false)
    private void dimblend$stopRestockAtThreshold(int slot, ItemStack stack, boolean simulate,
            CallbackInfoReturnable<ItemStack> cir) {
        // 空手的 getCount() 为 0，不会触发。
        if (DeployerRestockRules.shouldRejectExternalInsert(slot, getSlots() - 1, getHeld().getCount())) {
            cir.setReturnValue(stack);
        }
    }
}
