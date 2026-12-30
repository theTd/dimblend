package dimblend.experience.mixin.client.compat.coldsweat;

import com.momosoftworks.coldsweat.client.gui.IceboxScreen;
import com.momosoftworks.coldsweat.common.container.IceboxContainer;
import dimblend.experience.compat.coldsweat.PumpDrivenHvacAccess;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 冷冻盒处于泵驱集中温控模式时，将物品槽 1..9 的槽位底板压暗提示"仅保留燃料槽、物品槽禁入仅可手动取出"。
 */
@Mixin(value = IceboxScreen.class, remap = false)
public abstract class IceboxScreenPumpLockMixin {

    @Inject(method = "renderBg(Lnet/minecraft/client/gui/GuiGraphics;FII)V",
            at = @At("RETURN"), require = 1, allow = 1)
    private void dimblend$dimLockedItemSlots(GuiGraphics graphics, float partialTicks, int mouseX, int mouseY,
            CallbackInfo ci) {
        @SuppressWarnings("unchecked")
        AbstractContainerScreen<IceboxContainer> screen = (AbstractContainerScreen<IceboxContainer>) (Object) this;
        IceboxContainer menu = screen.getMenu();
        if (!PumpDrivenHvacAccess.isPumpAttached(menu.te)) {
            return;
        }
        int left = screen.getGuiLeft();
        int top = screen.getGuiTop();
        for (int i = 1; i < 10; i++) {
            int x = left - 10 + i * 18;
            int y = top + 35;
            graphics.fill(x, y, x + 16, y + 16, 0x70222222);
        }
    }
}
