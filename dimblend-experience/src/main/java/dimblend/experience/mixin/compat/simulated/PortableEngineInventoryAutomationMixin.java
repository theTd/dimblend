package dimblend.experience.mixin.compat.simulated;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 便携式引擎（simulated）禁全部自动化 I/O（2026-12-28 用户需求）：漏斗/管道/储物网络等
 * NeoForge {@code Capabilities.ItemHandler.BLOCK}、Create 机械臂、其它走
 * {@code SimInventoryService} 的路径，最终都落在 {@code PortableEngineInventory}
 * （extends {@code SingleSlotContainer}）的 insert/extract 方法上，故在基类
 * {@code SingleSlotContainer} 统一拦截，仅当实例恰为 {@code PortableEngineInventory}
 * 时生效（simulated 1.3.0 字节码核实：{@code SimArmInteractions$PortableEngineInteractionPoint#insert}
 * 调 {@code insertSlot}，{@code ContainerWrapper}（IItemHandler 包装）调 {@code insertSlot/extractSlot/setItem}，
 * 玩家手动右键 {@code PortableEngineBlock#useItemOn} 直接读写 {@code inventory.slot} 的
 * ContainerSlot，不经过这些方法——因此手动取放与拆方块掉落（onRemove / PortableEngineFuelDrop）完全不受影响）。
 *
 * <p>simulated 是 jarjar 内嵌、不在编译期 classpath，故 {@code @Pseudo} + 字符串目标 + 类名运行期判定。
 * 所有 {@code @Inject} 回调都是零目标形参 + MixinExtras {@code @Local} 捕获，避免未知类型进方法描述符。</p>
 */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.multiloader.inventory.SingleSlotContainer", remap = false)
public abstract class PortableEngineInventoryAutomationMixin {

    private static final String dimblend$PORTABLE_ENGINE_INVENTORY =
            "dev.simulated_team.simulated.content.blocks.portable_engine.PortableEngineInventory";

    private boolean dimblend$isPortableEngineInventory() {
        return getClass().getName().equals(dimblend$PORTABLE_ENGINE_INVENTORY);
    }

    /** 插入（IItemHandler / 机械臂 insertSlot）：原样返回输入栈 = 一个都没插进去。 */
    @Inject(method = "insertSlot(Lnet/minecraft/world/item/ItemStack;IZ)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockInsertSlot(CallbackInfoReturnable<ItemStack> cir,
            @Local(argsOnly = true) ItemStack stack) {
        if (dimblend$isPortableEngineInventory()) {
            cir.setReturnValue(stack);
        }
    }

    /** 取出（IItemHandler / 机械臂 extractSlot）：恒空。 */
    @Inject(method = "extractSlot(IIZ)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockExtractSlot(CallbackInfoReturnable<ItemStack> cir) {
        if (dimblend$isPortableEngineInventory()) {
            cir.setReturnValue(ItemStack.EMPTY);
        }
    }

    /**
     * 通用插入：真实写入返回 0（模拟查询保留原逻辑——PortableEngineBlockEntity#canOpenHatch
     * 用 simulate=true 探测玩家手持物能否放进，纯客户端舱门动画提示，不落任何物品）。
     */
    @Inject(method = "insertGeneral(Ldev/simulated_team/simulated/multiloader/inventory/ItemInfoWrapper;IZ)I",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockInsertGeneral(CallbackInfoReturnable<Integer> cir,
            @Local(argsOnly = true) boolean simulate) {
        if (!simulate && dimblend$isPortableEngineInventory()) {
            cir.setReturnValue(0);
        }
    }

    /** 通用取出：恒 0。 */
    @Inject(method = "extractGeneral(Ldev/simulated_team/simulated/multiloader/inventory/ItemInfoWrapper;IZ)I",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockExtractGeneral(CallbackInfoReturnable<Integer> cir) {
        if (dimblend$isPortableEngineInventory()) {
            cir.setReturnValue(0);
        }
    }

    /** setStackInSlot（IItemHandler 直接覆写槽位）：对便携式引擎直接吞掉。 */
    @Inject(method = "setItem(ILnet/minecraft/world/item/ItemStack;)V",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockSetItem(CallbackInfo ci) {
        if (dimblend$isPortableEngineInventory()) {
            ci.cancel();
        }
    }
}