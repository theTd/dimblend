package dimblend.experience.mixin.client.compat.createitemdrawers;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.createitemdrawers.DrawerEnchantedBookDisplay;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 抽屉 Jade 提示增强（客户端）：{@code Waila$WailaDrawer#appendTooltip} 内有 2 处
 * {@code ItemStack#getHoverName()}（ordinal 0 = upgrade，ordinal 1 = slot.getStoredItem()）。
 * 仅对 ordinal 1 包装：当槽位存的是单魔咒附魔书时，把书名扩展为「附魔书 (魔咒名 等级)」。
 */
@Pseudo
@Mixin(targets = "dev.emythiel.createitemdrawers.compat.Waila$WailaDrawer", remap = false)
public abstract class DrawerWailaEnchantmentMixin {

    @WrapOperation(
            method = "appendTooltip(Lsnownee/jade/api/ITooltip;"
                    + "Lsnownee/jade/api/BlockAccessor;"
                    + "Lsnownee/jade/api/config/IPluginConfig;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/ItemStack;getHoverName()Lnet/minecraft/network/chat/Component;",
                    ordinal = 1
            ),
            require = 1,
            allow = 1
    )
    private Component dimblend$appendSingleEnchantmentToDrawerJade(
            ItemStack storedItem, Operation<Component> original) {
        Component formatted = DrawerEnchantedBookDisplay.formatLabel(storedItem);
        return formatted.getString().isEmpty() ? original.call(storedItem) : formatted;
    }
}
