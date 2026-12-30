package dimblend.experience.mixin.compat.createitemdrawers;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.createitemdrawers.EnchantedBookCanonicalizer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 附魔书抽屉合槽修复（{@code create_item_drawers-1.2.2}）：
 * <ol>
 *   <li>{@code matches(ItemStack)} 处用 {@link EnchantedBookCanonicalizer#matchesForDrawer} 兜底，
 *       消除战利品/拆解台/铁砧附魔书之间的隐形空组件补丁与（按默认策略）隐藏铁砧惩罚差异；</li>
 *   <li>{@code insert(ItemStack, int, boolean)} 仅在真正写入空槽模板（{@code !simulate && storedItem.isEmpty()}）
 *       调用 {@code ItemStack#copyWithCount(1)} 时对模板副本做归一化，确保被拒绝、模拟或部分剩余返还给
 *       调用方的原始物品栈绝对不被篡改。</li>
 * </ol>
 */
@Pseudo
@Mixin(targets = "dev.emythiel.createitemdrawers.storage.DrawerSlot", remap = false)
public abstract class DrawerSlotEnchantedBookMixin {

    @WrapOperation(
            method = "matches(Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/ItemStack;isSameItemSameComponents("
                            + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z"
            ),
            require = 1,
            allow = 1
    )
    private boolean dimblend$matchCanonicalEnchantedBook(
            ItemStack stored, ItemStack incoming, Operation<Boolean> original) {
        if (original.call(stored, incoming)) {
            return true;
        }
        return EnchantedBookCanonicalizer.matchesForDrawer(stored, incoming);
    }

    @WrapOperation(
            method = "insert(Lnet/minecraft/world/item/ItemStack;IZ)Lnet/minecraft/world/item/ItemStack;",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/ItemStack;copyWithCount(I)Lnet/minecraft/world/item/ItemStack;"
            ),
            require = 1,
            allow = 1
    )
    private ItemStack dimblend$canonicalizeStoredEnchantedBook(
            ItemStack stack, int count, Operation<ItemStack> original) {
        return EnchantedBookCanonicalizer.canonicalize(original.call(stack, count));
    }
}
