package dimblend.experience.mixin.compat.starlight.alloyfurnace;

import cn.leolezury.eternalstarlight.common.block.entity.AlloyFurnaceBlockEntity;
import cn.leolezury.eternalstarlight.common.item.menu.AlloyFurnaceMenu;
import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoAccess;
import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceAutoService;
import dimblend.experience.compat.starlight.alloyfurnace.AlloyFurnaceMenuAutoAccess;
import javax.annotation.Nullable;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Eternal Starlight 合金炉菜单的自动模式拦截。
 *
 * <p>ES 的 {@code AlloyFurnaceMenu} 只覆写了 {@code quickMoveStack} / {@code stillValid} / 进度 getter，
 * {@code clicked} 与 {@code clickMenuButton} 继承自 {@code AbstractContainerMenu}，因此这里用
 * 「mixin 类 extends 目标超类 + 同名软覆写 + {@code super.xxx}」的方式接管（与仓库既有写法一致）。</p>
 */
@Mixin(value = AlloyFurnaceMenu.class, remap = false)
public abstract class AlloyFurnaceMenuMixin extends AbstractContainerMenu implements AlloyFurnaceMenuAutoAccess {

    @Shadow
    @Final
    private Container container;

    protected AlloyFurnaceMenuMixin(@Nullable MenuType<?> menuType, int containerId) {
        super(menuType, containerId);
    }

    @Override
    @Nullable
    public AlloyFurnaceAutoAccess dimblend$getAutoFurnace() {
        return this.container instanceof AlloyFurnaceBlockEntity be ? (AlloyFurnaceAutoAccess) (Object) be : null;
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        AlloyFurnaceMenu self = (AlloyFurnaceMenu) (Object) this;
        if (AlloyFurnaceAutoService.handleMenuClick(self, this.dimblend$getAutoFurnace(), player, slotId, button,
                clickType)) {
            return;
        }
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        AlloyFurnaceMenu self = (AlloyFurnaceMenu) (Object) this;
        if (AlloyFurnaceAutoService.handleMenuButton(self, this.dimblend$getAutoFurnace(), player, id)) {
            return true;
        }
        return super.clickMenuButton(player, id);
    }

    @Inject(method = "quickMoveStack(Lnet/minecraft/world/entity/player/Player;I)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true, remap = false, require = 1, allow = 1)
    private void dimblend$quickMoveStack(Player player, int index, CallbackInfoReturnable<ItemStack> cir) {
        AlloyFurnaceAutoAccess furnace = this.dimblend$getAutoFurnace();
        // 自动模式：玩家背包槽（>=14）禁止手动 shift-click 塞入炉内；炉内槽（0..13）不取消，
        // 继续走 ES 原版 quickMoveStack 把物品取到玩家背包。
        // 客户端菜单只包 SimpleContainer，furnace 为 null，由 AlloyFurnaceAutoService 的客户端钩子解析自动模式。
        if (AlloyFurnaceAutoService.shouldBlockQuickMove(this.containerId, furnace, index)) {
            cir.setReturnValue(ItemStack.EMPTY);
        }
    }
}