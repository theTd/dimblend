package dimblend.mixin.voidscape;

import dimblend.compat.VoidscapeCoopEggs;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Voidscape 鸡窝槽位放行：{@code CoopBlockEntity} 的匿名 {@code ItemStackHandler}
 * （{@code CoopBlockEntity$1}）的 {@code isItemValid} 只认 {@code Items.EGG}
 * （字节码：{@code aload_2; getstatic Items.EGG; invokevirtual ItemStack.is; ireturn}）。
 * 这里在 HEAD 放行整个产蛋池（{@link VoidscapeCoopEggs#isPoolEgg}），原逻辑保持不变；
 * 龙蛋本体永远不放行也不产出。
 */
@Mixin(targets = "tamaized.voidscape.block.entity.CoopBlockEntity$1", remap = false)
public abstract class CoopBlockEntitySlotMixin {

    @Inject(
            method = "isItemValid(ILnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void dimblend$acceptPoolEggs(int slot, ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (VoidscapeCoopEggs.isPoolEgg(stack)) {
            cir.setReturnValue(true);
        }
    }
}